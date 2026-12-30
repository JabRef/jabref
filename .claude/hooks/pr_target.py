"""Shared helper for the PreToolUse hooks checking pull request bodies."""

REPOSITORY_NAME = "jabref"
SEPARATORS = ("&&", "||", "|", ";", "&")


def _repo_name(value):
    """Return the name of the repository given as [HOST/]OWNER/REPO or as URL."""
    return value.rstrip("/").rsplit("/", 1)[-1].removesuffix(".git").lower()


def _repo_of_command(tokens):
    """Return the value of the last `--repo`/`-R` of a single command."""
    repo = None
    for i, token in enumerate(tokens):
        if token in ("--repo", "-R") and i + 1 < len(tokens):
            repo = tokens[i + 1]
        elif token.startswith("--repo="):
            repo = token.split("=", 1)[1]
        if token in SEPARATORS or token.endswith(";"):
            break
    return repo


def targets_other_repository(tokens):
    """Check whether all `gh pr create`/`gh pr edit` calls name another repository.

    The hooks run for every command of a session started in this repository,
    also for pull requests to other repositories such as
    JabRef/user-documentation, which have their own template. Without an
    explicit `--repo`, the pull request is treated as one for JabRef. The same
    holds for forks, because they share the template.
    """
    starts = [
        i for i in range(len(tokens) - 2)
        if tokens[i] == "gh" and tokens[i + 1] == "pr" and tokens[i + 2] in ("create", "edit")
    ]
    if not starts:
        return False
    for start, end in zip(starts, starts[1:] + [len(tokens)]):
        repo = _repo_of_command(tokens[start:end])
        if not repo or _repo_name(repo) == REPOSITORY_NAME:
            return False
    return True
