"""Run with `python3 -m unittest discover .claude/hooks`."""
import unittest

from pr_target import targets_other_repository

CREATE = "gh pr create --body-file body.md"
CREATE_OTHER = CREATE + " --repo JabRef/user-documentation"


class PrTargetTest(unittest.TestCase):

    def test_other_repository(self):
        for command in (
                CREATE_OTHER,
                "gh pr create -R JabRef/user-documentation --body-file body.md",
                "gh pr edit 1 --repo=https://github.com/JabRef/user-documentation.git --body-file body.md",
                "gh pr create \\\n  --repo JabRef/user-documentation \\\n  --body-file body.md",
                "cd docs && " + CREATE_OTHER + " 2>&1 | tail -1",
                CREATE_OTHER + ' --title "Fix a; b && c"',
                CREATE_OTHER + "\n" + CREATE_OTHER,
        ):
            with self.subTest(command=command):
                self.assertTrue(targets_other_repository(command))

    def test_jabref(self):
        for command in (
                CREATE,
                CREATE + " --repo JabRef/jabref",
                CREATE + " --repo jabref/JabRef",
                CREATE + " --repo someone/jabref",
                CREATE + " --repo https://github.com/JabRef/jabref.git",
                CREATE_OTHER + " && " + CREATE,
        ):
            with self.subTest(command=command):
                self.assertFalse(targets_other_repository(command))

    def test_option_of_unrelated_command(self):
        for separator in ("\n", "&&", " && ", ";", "; ", "|", " | ", " & "):
            with self.subTest(separator=separator):
                self.assertFalse(targets_other_repository(CREATE + separator + "grep -R foo src"))

    def test_command_not_understood(self):
        for command in (
                f'bash -c "{CREATE}"; {CREATE_OTHER}',
                f"/usr/bin/{CREATE} && {CREATE_OTHER}",
                f"echo $({CREATE}); {CREATE_OTHER}",
                CREATE_OTHER + ' --title "unclosed',
        ):
            with self.subTest(command=command):
                self.assertFalse(targets_other_repository(command))


if __name__ == "__main__":
    unittest.main()
