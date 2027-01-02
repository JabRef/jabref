#!/usr/bin/env bash
#
# Development installer (Linux and macOS) for the JabRef Browser-Extension
# fulltext bridge host: registers the native-messaging manifest (pointing at
# jabext_host.py) for every browser that has a profile directory in $HOME.
# Released JabRef registers the host through its own installer instead.
#
# Usage:
#   ./install.sh [--host-path <path>]
#
# Default host-path: ../jabext_host.py (next to this script's parent).

set -euo pipefail

# The host runs on python3 (no interpreter is bundled); fail early and clearly.
if ! command -v python3 >/dev/null 2>&1; then
  echo "error: python3 was not found on PATH." >&2
  echo "       The fulltext host (jabext_host.py) runs on python3 via its shebang;" >&2
  echo "       install Python 3 and re-run this installer." >&2
  exit 1
fi

here="$(cd "$(dirname "$0")" && pwd)"
repo="$(cd "$here/.." && pwd)"

host_path="$repo/jabext_host.py"
while [ $# -gt 0 ]; do
  case "$1" in
    --host-path) host_path="$2"; shift 2 ;;
    *) echo "unknown arg: $1" >&2; exit 1 ;;
  esac
done

if [ ! -f "$host_path" ]; then
  echo "error: host script missing at $host_path" >&2
  exit 1
fi
chmod +x "$host_path"    # NM launches it via its #!/usr/bin/env python3 shebang

# install <firefox|chromium> <browser directory> <manifest directory below it>
# A browser without a directory is not installed (for this user): nothing is
# created for it, so the home directory is not littered.
install() {
  local template="$1" browser_dir="$2" out="$2/$3"
  if [ ! -d "$browser_dir" ]; then
    echo "[install] skipped, not found: $browser_dir"
    return
  fi
  mkdir -p "$out"
  sed "s|@BRIDGE_PATH@|$host_path|g" "$repo/native-messaging/$template.json.template" \
      > "$out/jabext_bridge.json"
  chmod 600 "$out/jabext_bridge.json"
  echo "[install] $template: $out/jabext_bridge.json"
}

case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*)
    echo "error: on Windows run:" >&2
    echo "  pwsh browser-bridge/install/install.ps1" >&2
    exit 1
    ;;
  Darwin)
    support="$HOME/Library/Application Support"
    install firefox  "$support/Mozilla"                      NativeMessagingHosts
    install chromium "$support/Google/Chrome"                NativeMessagingHosts
    install chromium "$support/Chromium"                     NativeMessagingHosts
    install chromium "$support/Microsoft Edge"               NativeMessagingHosts
    install chromium "$support/BraveSoftware/Brave-Browser"  NativeMessagingHosts
    install chromium "$support/Vivaldi"                      NativeMessagingHosts
    ;;
  *)
    install firefox  "$HOME/.mozilla"                              native-messaging-hosts
    install firefox  "$HOME/.librewolf"                            native-messaging-hosts
    install chromium "$HOME/.config/google-chrome"                 NativeMessagingHosts
    install chromium "$HOME/.config/chromium"                      NativeMessagingHosts
    install chromium "$HOME/.config/microsoft-edge"                NativeMessagingHosts
    install chromium "$HOME/.config/BraveSoftware/Brave-Browser"   NativeMessagingHosts
    install chromium "$HOME/.config/vivaldi"                       NativeMessagingHosts
    ;;
esac

echo "[install] done. Reload the JabRef Browser Extension to launch the host."
