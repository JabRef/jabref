import argparse
from pathlib import Path


def main():
    parser = argparse.ArgumentParser(
        description="Rename locally built Apple Silicon JavaFX jars from mac to mac-aarch64."
    )
    parser.add_argument("version", help="Published JavaFX version to repair")
    parser.add_argument(
        "--repository",
        type=Path,
        default=Path.home() / ".m2" / "repository",
        help="Maven repository root (default: ~/.m2/repository)",
    )
    args = parser.parse_args()
    if args.version in (".", "..") or "/" in args.version or "\\" in args.version:
        parser.error("version must be a single Maven version directory name")
    openjfx = args.repository / "org" / "openjfx"
    if not openjfx.is_dir():
        parser.error(f"JavaFX repository not found: {openjfx}")

    renamed_count = 0
    for artifact in sorted(openjfx.iterdir()):
        if not artifact.is_dir() or not artifact.name.startswith(("javafx-", "jfx-incubator-")):
            continue
        version_dir = artifact / args.version
        source = version_dir / f"{artifact.name}-{args.version}-mac.jar"
        target = version_dir / f"{artifact.name}-{args.version}-mac-aarch64.jar"
        if not source.is_file():
            continue
        if target.exists():
            print(f"Skipped {source}: target already exists")
            continue
        source.rename(target)
        print(f"Renamed {source} to {target.name}")
        renamed_count += 1

    print(f"Renamed {renamed_count} JavaFX artifact(s).")


if __name__ == "__main__":
    main()
