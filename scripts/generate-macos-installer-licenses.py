#!/usr/bin/env python3

import plistlib
from pathlib import Path
import struct
import subprocess


def dmg_license_plist(text):
    def resource(name, data):
        return [{"Attributes": "0x0000", "Data": data, "ID": "5000", "Name": name}]

    labels = (
        "English", "Agree", "Disagree", "Print", "Save…",
        "Read the license and privacy policy. Click Agree to open the disk image.",
    )
    labels_data = struct.pack(">H", len(labels))
    for label in labels:
        encoded = label.encode("mac_roman")
        labels_data += bytes([len(encoded)]) + encoded

    return plistlib.dumps({
        # LPic maps English (0) to resource index 0 (ID 5000) using single-byte text.
        "LPic": resource("", struct.pack(">5H", 0, 1, 0, 0, 0)),
        "STR#": resource("English buttons", labels_data),
        "TEXT": resource("English license", text.replace("\n", "\r").encode("mac_roman")),
    })


def main():
    resources = Path(__file__).resolve().parents[1] / "jabgui/buildres"
    pandoc_filter = Path(__file__).with_name("macos-installer-license.lua").resolve()
    pandoc = [
        "pandoc",
        "--from=markdown-smart",
        f"--lua-filter={pandoc_filter}",
        str(resources / "LICENSE_with_Privacy.md"),
    ]

    rtf = subprocess.check_output([*pandoc, "--to=rtf", "--standalone"])
    plain = subprocess.check_output([*pandoc, "--to=plain", "--wrap=none"]).decode("utf-8")
    plist = dmg_license_plist(plain)

    (resources / "macos/LICENSE_with_Privacy.rtf").write_bytes(rtf)
    (resources / "macos/JabRef-license.plist").write_bytes(plist)


if __name__ == "__main__":
    main()
