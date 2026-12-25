# browser-bridge — JabRef Browser-Extension Fulltext host

A loopback HTTP native-messaging host that lets [JabRef][jabref]'s
`BrowserExtensionFulltextFetcher` reach the JabRef Browser Extension via the
[Browser-Extension Fulltext Protocol][spec] (`req~bxf.*~1`).

Shipped **as source**, exactly like `jabgui/buildres/*/jabrefHost.py`: no build
step, no GraalVM/JBang/native-image, no per-OS binary. Python on Linux/macOS,
PowerShell on Windows.

**Prerequisite (Linux/macOS):** a `python3` interpreter on `PATH`, exactly as
`jabrefHost.py` already requires — no interpreter is bundled. The installer
preflight-checks for `python3` and aborts with a clear message if it is absent,
rather than failing silently when the browser later launches the host.

## Why

MV3 service workers cannot bind TCP ports. The protocol requires the provider
to host an HTTP endpoint on `127.0.0.1`. This host process owns that port and
forwards each request to the extension over native messaging.

```text
JabRef --HTTP--> jabext_host --native-messaging--> extension --> tab/PDF
```

## Naming

| Symbol                                           | Value                                 |
| ------------------------------------------------ | ------------------------------------- |
| Native-messaging host (registry / connectNative) | `jabext_bridge`                       |
| JabRef provider name (discovery file)            | `jabext-bridge`                       |
| Host script (Linux/macOS)                        | `jabext_host.py`                      |
| Host script + launcher (Windows)                 | `jabext_host.ps1` + `jabext_host.bat` |
| Firefox extension gecko id                       | `@jabfox`                             |
| Chrome/Chromium extension id (pinned)            | `bifehkofibaamoeaopjglfkddgkijdlh`    |
| Edge extension id (pinned)                       | `pgkajmkfgbehiomipedjhoddkejohfna`    |

The Chromium extension id is fixed by the `manifest.key` field in the
extension's [`wxt.config.ts`][ext] and matches the store-published JabRef
Browser Extension, so the native-messaging manifests work for dev builds and
the store install alike. Edge assigns a different id, so the Chromium manifest
lists **both** origins in `allowed_origins`; otherwise Edge's native-messaging
calls are rejected.

## Layout

| Path                                      | Role                                                                     |
| ----------------------------------------- | ------------------------------------------------------------------------ |
| `jabext_host.py`                          | The host: loopback HTTP server + native-messaging dispatch. Stdlib only. |
| `jabext_host.ps1`                         | The same host for Windows, where no Python is preinstalled               |
| `jabext_host.bat`                         | NM launcher for Windows (browsers launch only `.exe`/`.bat`)             |
| `e2e_test.py`                             | End-to-end harness; drives either host as a subprocess                   |
| `install/install.sh`                      | Development installer, Linux and macOS (Firefox + Chromium family)       |
| `install/install.ps1`                     | Development installer, Windows                                           |
| `install/install.command`                 | Starts `install.sh` on double-click in Finder                            |
| `native-messaging/firefox.json.template`  | NM manifest template, Firefox                                            |
| `native-messaging/chromium.json.template` | NM manifest template, Chromium                                           |

The two hosts implement one protocol in two languages, as `jabrefHost.py` and
`JabRefHost.ps1` do for import: Windows ships no Python, Linux and macOS no
PowerShell. `e2e_test.py` is the single definition of the expected behavior; a
change goes into both hosts and is accepted only if the same assertions pass
for both.

## Testing

```sh
python3 jabext_host.py --selftest   # in-process check: health, auth, correlation
python3 e2e_test.py                 # spawns the host as a subprocess, drives the full protocol
```

`e2e_test.py` drives *either* host: the Python host always, and the PowerShell
host wherever `pwsh` is on `PATH`. CI runs it on `ubuntu-latest` + `windows-latest`.

For a real browser round-trip, register the host (see [Installing](#installing)),
load the JabRef Browser Extension, and in JabRef run **Lookup → Search full text
documents online** on an entry with `doi = 10.1371/journal.pmed.0020124` — an
open-access PLOS article whose landing page exposes a PDF link, so no login is
needed.

## Installing

**Released JabRef registers the host automatically.** Its platform installer
drops the `jabext_bridge` native-messaging manifest into the browser
directories — macOS `postinstall`, Linux `postinst`/`postrm` (deb), `jabref.spec`
(rpm) and the snap's `connect-plug-*` hooks, Windows registry — exactly as it
registers the import host `org.jabref.jabref`.

The scripts below are **development/manual only**, for running from a source
checkout; they are excluded from the app package:

```sh
./browser-bridge/install/install.sh          # Linux, macOS
pwsh browser-bridge/install/install.ps1       # Windows
```

They register the host only for browsers that are installed for the current
user and create nothing for the others.

The installers point the native-messaging manifest at `jabext_host.py`
(Linux/macOS, run via its `#!/usr/bin/env python3` shebang) or
`jabext_host.bat` → `jabext_host.ps1` (Windows).

### Troubleshooting: JabRef does not list the extension

JabRef discovers the provider through `jabext-bridge.<port>.json` in the
`fulltext-providers` directory. The host writes that file on start and removes
it on exit, so the extension is listed under **Preferences → Web search →
External Fetchers** only while the host runs.

If it is missing, the browser most likely failed to launch the host. The
native-messaging manifest stores an **absolute** path to `jabext_host.py` /
`jabext_host.bat`; moving, deleting or re-cloning the checkout breaks the
registration silently. Tell-tales: `about:debugging` shows **Background script:
Stopped** for the extension, and its console logs `[native-bridge] connectNative
failed` or `No such native application jabext_bridge`.

Fix: re-run the installer for your platform (see above) and click **Reload** on
the extension. The discovery file should then appear; reopen the JabRef
preferences to refresh the list.

### Windows: HTTP.sys and URL reservations

`jabext_host.ps1` serves HTTP through `System.Net.HttpListener`, i.e. HTTP.sys.
A non-elevated user can bind `http://127.0.0.1:<port>/` without any URL
reservation (verified on Windows 10 22H2), so normally nothing needs to be done.
Should HTTP.sys still answer `Access is denied`, the host exits with an
actionable message on stderr (visible in the extension's console): pin a port
and reserve it once from an elevated prompt:

```powershell
setx JABEXT_PORT 47123
netsh http add urlacl url=http://127.0.0.1:47123/ user=%USERDOMAIN%\%USERNAME%
```

Then restart the browser. `JABEXT_PORT` is only read by the Windows host; the
Python host always picks an ephemeral port.

## Protocol

The spec is the canonical copy at
[`docs/requirements/browser-extension-fulltext.md`][spec] in this repo.
Identifiers (`req~bxf.*~N`) are protocol-scoped, shared across every provider
implementation. The host satisfies the provider half of `req~bxf.health~1`,
`req~bxf.fetch~1`, `req~bxf.fetch-errors~1`, `req~bxf.discovery-dir~1`,
`req~bxf.discovery-schema~1`, `req~bxf.loopback-bind~1`, `req~bxf.auth-bearer~1`,
and `req~bxf.origin-check~1`. The extension side ([`src/utils/fulltextBridge.js`][ext])
covers the browser-tab fetch loop.

`req~bxf.cancellation~1` is implemented per the spec's stated fallback: the
loopback server cannot detect mid-request client disconnect, so cancellation
flows via the provider-side fetch timeout (5 min). The spec explicitly permits
this trade-off.

## Relationship to jabrefHost.py

This host serves the fulltext direction, plus a small `POST /v1/mathscinet/open`
endpoint that asks the extension to open/focus a MathSciNet tab. The import
direction (browser → JabRef: send a BibTeX entry) is served by a separate
native-messaging host,
`org.jabref.jabref` (`jabgui/buildres/*/jabrefHost.py` and
`buildres/windows/JabRefHost.ps1`), which the extension reaches one-shot.

The two are deliberately kept separate: import is stateless and one-shot, while
this host is a long-lived server owning a loopback port and a discovery file.
See [ADR 0087](../docs/decisions/0087-separate-native-messaging-hosts-for-import-and-fulltext.md)
for the trade-offs.

## Lifecycle

The extension starts the host by calling `runtime.connectNative` on
service-worker startup. The host inherits stdin/stdout from the browser, binds
an ephemeral 127.0.0.1 port, and writes a **per-instance** discovery file
`<JabRef-config>/fulltext-providers/jabext-bridge.<port>.json` (published
atomically), then serves HTTP until stdin EOF. On EOF it deletes its own
discovery file and exits.

Because the filename is keyed by the port and JabRef enumerates every `*.json`
in the directory, several browsers/profiles each run their own host and surface
as separate providers that JabRef races — one host can no longer clobber or
strand another's discovery record. All hosts of a user share one bearer token
file. A host that is killed leaves its discovery file behind; JabRef skips it
because nothing answers the health check on that port.

[jabref]: https://github.com/JabRef/jabref
[spec]: ../docs/requirements/browser-extension-fulltext.md
[ext]: https://github.com/JabRef/JabRef-Browser-Extension-experimental
