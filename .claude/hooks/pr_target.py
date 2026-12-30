"""Shared helper for the PreToolUse hooks checking pull request bodies."""
import re
import shlex

REPOSITORY_NAME = "jabref"
PR_COMMAND_RE = re.compile(r"\bgh\s+pr\s+(create|edit)\b")
SEPARATOR_CHARS = set("();<>|&")


def _split_commands(command):
    """Split a shell command line into the token lists of its single commands."""
    # A line break ends a command, unless it is escaped
    command = command.replace("\\\n", " ").replace("\n", " ; ")
    lexer = shlex.shlex(command, posix=True, punctuation_chars=True)
    lexer.whitespace_split = True
    lexer.commenters = ""

    commands = [[]]
    for token in lexer:
        if token and set(token) <= SEPARATOR_CHARS:
            commands.append([])
        else:
            commands[-1].append(token)
    return commands


def _repo_name(value):
    """Return the name of the repository given as [HOST/]OWNER/REPO or as URL."""
    return value.rstrip("/").rsplit("/", 1)[-1].removesuffix(".git").lower()


def _repo_option(tokens):
    """Return the value of the last `--repo`/`-R` of a single command."""
    repo = None
    for i, token in enumerate(tokens):
        if token in ("--repo", "-R") and i + 1 < len(tokens):
            repo = tokens[i + 1]
        elif token.startswith("--repo="):
            repo = token.split("=", 1)[1]
    return repo


def targets_other_repository(command):
    """Check whether all `gh pr create`/`gh pr edit` calls name another repository.

    The hooks run for every command of a session started in this repository,
    also for pull requests to other repositories such as
    JabRef/user-documentation, which have their own template. Without an
    explicit `--repo`, the pull request is treated as one for JabRef. The same
    holds for forks, because they share the template.

    In case of doubt, the result is False, so that the hooks check the body.
    """
    try:
        commands = _split_commands(command)
    except ValueError:
        return False

    pr_commands = [
        tokens for tokens in commands
        if tokens[:2] == ["gh", "pr"] and tokens[2:3] in (["create"], ["edit"])
    ]
    # Calls that are nested or written differently, such as `bash -c "gh pr create"`, are not understood here
    if not pr_commands or len(pr_commands) != len(PR_COMMAND_RE.findall(command)):
        return False

    repos = [_repo_option(tokens) for tokens in pr_commands]
    return all(repo and _repo_name(repo) != REPOSITORY_NAME for repo in repos)
