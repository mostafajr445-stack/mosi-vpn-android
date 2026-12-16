# Rakhsh VPN (Android)

An Android client for [Rakhsh](https://github.com/CluvexStudio/rakhsh) — the phone is the
**entry** node and connects to your **exit** server over Rakhsh's tunnel (shabdiz / carriers).

```
apps ──► VpnService.tun fd ──► hev-socks5-tunnel (tun2socks / lwip)
     ──► SOCKS5 127.0.0.1:1080 (rakhsh mixed inbound, in-process via JNI)
     ──► rakhsh entry (lanes, shabdiz, Noise/AES) ──► exit server ──► internet
```

## Features

- One-tap connect/disconnect from a dark, phone-sized UI, with a system notification
  (and a Disconnect action) while the VPN runs.
- **Live ping**: a SOCKS5 CONNECT plus a real HTTP request is sent through the tunnel every few
  seconds, and the first response byte is timed, so the number on screen is the tunnel's
  round-trip time. (The SOCKS CONNECT reply itself is local and would always show 0 ms.)
- **Server card**: shows the exit `IP:port` and role/carrier; tap **Edit** to see or change the
  full TOML, **Done** to collapse it again.
- **Editable DNS**: any numeric resolvers, comma-separated; queries go through the tunnel.
- **MTU setting** (1280–9000, default 1500).
- **IPv6 is opt-in** and off by default. A v4-only exit hangs IPv6-first apps (Google,
  Speedtest, Chrome/QUIC), which is the usual reason "the VPN connects but some sites don't
  load". Turn it on only if the exit really has working IPv6.
- **Per-app proxy**: all apps, only selected apps, or all apps except selected ones.
- **Bypass local network** (Android 13+): LAN, printers and casting stay outside the VPN.
- Paste the TOML config, import it as a file, or paste from the clipboard.
- Adaptive launcher icon + notification icon.

## What is in here

| Path | What |
|---|---|
| `app/` | Kotlin Android app (`MainActivity`, `RakhshVpnService`, `Prefs`, JNI bridges) |
| `app/src/main/cpp/hev-socks5-tunnel/` | vendored [hev-socks5-tunnel](https://github.com/heiher/hev-socks5-tunnel) (MIT) + its lwip/yaml submodules |
| `rust/rakhsh/` | vendored Rakhsh source, with one small patch: `cli::run_config_path()` added to `src/cli.rs` so the entry can run embedded (no clap/argv) |
| `rust/shabdiz/` | vendored shabdiz (dependency of rakhsh) |
| `rust/rakhsh-jni/` | tiny `cdylib` exposing `NativeBridge.nativeStart(path)` / `nativeStop()` |
| `.github/workflows/release.yml` | builds the Rust `.so`s with cargo-ndk, the C library with ndk-build, the APK with Gradle, and publishes it to **Releases** on `v*` tags |

All original Rakhsh/shabdiz code is AGPL-3.0-only; this repo is therefore AGPL-3.0-only too
(see `LICENSE`).

## Server side

The exit is a normal Rakhsh exit (install script, systemd, open `wss` port). `rakhsh init`
prints both halves; keep the entry half private. The app needs an **entry** config with a
mixed inbound on loopback port 1080. Rakhsh 0.2.0 format, with placeholders:

```toml
role = "entry"
token = "<shared token>"
static_secret = "<entry private key>"
peer_public = "<exit public key>"
carrier = "wss"
sni = "www.cloudflare.com"
ws_path = "/<random path>"
ws_credential = "<random credential>"
dial = "entry"
resume = true
tunnel_connect = "<exit ip>:443"
lanes = 4

[[inbound]]
tag = "proxy"
type = "mixed"
listen = "127.0.0.1:1080"

[[outbound]]
tag = "tunnel"
type = "tunnel"

[[outbound]]
tag = "direct"
type = "direct"

[[outbound]]
tag = "block"
type = "block"

[route]
final = "tunnel"
```

- The token and keys must match the exit's `exit.toml` byte for byte.
- `tunnel_connect` is the exit's public address and the port the exit listens on.
- Keep `listen = "127.0.0.1:1080"`; the app probes exactly this socket.
- Avoid `rule_file` paths such as `/etc/rakhsh/iran.txt` — they do not exist on the phone.
- Portable carriers on Android: `tcp`, `tls`, `ws`/`wss`, `quic*`, `kcp`, `udp`. Raw-packet
  carriers (`faketcp`, `l2tcp`, `icmp`, `spoof`) need Linux and are unavailable in the app.

On the exit, verify with:

```bash
rakhsh check -c /etc/rakhsh/exit.toml
systemctl status rakhsh
rakhsh status -c /etc/rakhsh/exit.toml
journalctl -u rakhsh -f
```

## Settings

All settings are saved when you press **Connect** and apply on the next connection.

| Setting | Default | Notes |
|---|---|---|
| DNS servers | `1.1.1.1, 8.8.8.8` | numeric IPv4/IPv6, comma-separated |
| MTU | `1500` | lower to `1400` if large downloads stall |
| Route IPv6 | **off** | enable only if the exit has IPv6; otherwise Google/Speedtest may hang |
| Bypass local network | off | Android 13+ only |
| Per-app proxy | all apps | only selected / all except selected |

## Build in GitHub (automatic)

1. Create an empty repo named `rakhsh-android` on GitHub.
2. Push this directory to it:

```bash
cd rakhsh-android
git init -b main
git add -A
git commit -m "Rakhsh VPN Android"
gh repo create rakhsh-android --public --source=. --push
```

3. Pushing to `main` builds the APK and stores it as a workflow artifact
   (Actions → *Build APK* → `rakhsh-vpn-apk`).
4. To also create a GitHub **Release** with the APK attached:

```bash
git tag v0.2.1
git push origin v0.2.1
```

The workflow uses the repo's own `GITHUB_TOKEN` (`permissions: contents: write`) — no personal
token or account login is needed anywhere.

## Install on the phone

Download `rakhsh-vpn-<tag>.apk` from the Release (or the Actions artifact), sideload it, allow
"install unknown apps", open **Rakhsh VPN**, paste/import the entry config, press **Connect** and
accept the Android VPN permission dialog. Allow notifications if asked, otherwise the ongoing
VPN notification is hidden on Android 13+.

The APK is built with the debug key in `keystore/rakhsh-debug.p12` (password `android`, alias
`rakhsh`). The key is committed on purpose so every CI build has the **same signature** and
`v0.2.0`+ can be installed over the previous release without uninstalling. It is a debug key:
replace it with your own release keystore before distributing the app to anyone else, since
anyone with this file can sign an "update" for the same package.

If you installed `v0.1.0`, uninstall it once — that build used a throwaway key generated on the
CI runner and cannot be updated in place. From `v0.2.0` onward updates install over the top.

## Troubleshooting

- **Connected but some sites fail** (especially Google/Speedtest/YouTube):
  keep **Route IPv6** off; the exit has no IPv6. If large transfers stall, try MTU `1400`.
- **Ping shows “—”**: the HTTP probe through the tunnel failed. Check the exit:
  `rakhsh status -c /etc/rakhsh/exit.toml` should show lanes up; look for handshake/lane errors
  in `journalctl -u rakhsh -n 100 --no-pager`.
- **Per-app list is empty**: only apps with a launcher icon are listed (Android package
  visibility). System services without a launcher are intentionally not shown.
- If the app shows `Error: rakhsh did not open 127.0.0.1:1080`, the pasted config is missing
  the `[[inbound]]` block above or uses another port.

## Limitations

- One tunnel/config at a time; no subscription links/QR, no multiple profiles.
- IPv6 depends entirely on the exit server; disabled by default.
- Bypass-local-network needs Android 13+ (VpnService route exclusion).
- Debug-signed APK; the GitHub Release is created only for `v*` tags.
- `hev-socks5-tunnel` owns the tun fd's I/O; the service owns the fd itself and closes it after
  stopping hev (hev does not close caller-provided fds).
