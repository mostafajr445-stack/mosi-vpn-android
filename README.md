# Rakhsh VPN (Android)

An Android VPN client for [Rakhsh](https://github.com/CluvexStudio/rakhsh) — the phone is the
**entry** node and connects to your **exit** server over Rakhsh's tunnel (shabdiz / carriers).

```
apps ──► VpnService.tun fd ──► hev-socks5-tunnel (tun2socks / lwip)
     ──► SOCKS5 127.0.0.1:1080 (rakhsh mixed inbound, in-process via JNI)
     ──► rakhsh entry (lanes, shabdiz, Noise/AES) ──► exit server ──► internet
```

## What is in here

| Path | What |
|---|---|
| `app/` | Kotlin Android app (`MainActivity`, `RakhshVpnService`, JNI bridges) |
| `app/src/main/cpp/hev-socks5-tunnel/` | vendored [hev-socks5-tunnel](https://github.com/heiher/hev-socks5-tunnel) (MIT) + its lwip/yaml submodules |
| `rust/rakhsh/` | vendored Rakhsh source, with one small patch: `cli::run_config_path()` added to `src/cli.rs` so the entry can run embedded (no clap/argv) |
| `rust/shabdiz/` | vendored shabdiz (dependency of rakhsh) |
| `rust/rakhsh-jni/` | tiny `cdylib` exposing `NativeBridge.nativeStart(path)` / `nativeStop()` |
| `.github/workflows/release.yml` | builds the Rust `.so`s with cargo-ndk, the C library with ndk-build, the APK with Gradle, and publishes it to **Releases** on `v*` tags |

All original Rakhsh/shabdiz code is AGPL-3.0-only; this repo is therefore AGPL-3.0-only too
(see `LICENSE`).

## What you need on the server side

An **exit** node built exactly as the Rakhsh README says (e.g. `bash install.sh --join rakhsh://...`).
Then the app needs the **entry** config that matches that exit: the pair `rakhsh init` prints.
The app expects the entry config to have a mixed inbound on loopback port 1080, e.g.:

```toml
role = "entry"
carrier = "wss"
sni = "www.example.com"
lanes = 4

[[peer]]
name = "de"
public = "<exit public key>"
connect = "<exit public ip>:7000"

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

(Use your real token/PSK/keys/addresses from `rakhsh init`; make sure the `[[inbound]]` has
`listen = "127.0.0.1:1080"` and `type = "mixed"`, and avoid `rule_file` paths like
`/etc/rakhsh/iran.txt` that do not exist on the phone.)

Portable carriers on Android: `tcp`, `tls`, `ws`/`wss`, `quic*`, `kcp`, `udp`. Raw-packet
carriers (`faketcp`, `l2tcp`, `icmp`, `spoof`) need Linux and are not available in the app.

## Build in GitHub (automatic)

1. Create an empty repo named `rakhsh-android` on your GitHub account (no README needed).
2. Push this directory to it (from a machine where you are logged in with `gh` or git):

```bash
cd rakhsh-android
git init -b main
git add -A
git commit -m "Rakhsh VPN Android MVP"
gh repo create rakhsh-android --public --source=. --push
# or: git remote add origin https://github.com/<you>/rakhsh-android.git && git push -u origin main
```

3. Pushing to `main` builds the APK and stores it as a workflow artifact
   (Actions → *Build APK* → `rakhsh-vpn-apk`).
4. To also create a GitHub **Release** with the APK attached:

```bash
git tag v0.1.0
git push origin v0.1.0
```

The workflow uses the repo's own `GITHUB_TOKEN` (`permissions: contents: write`) — no personal
token or account login is needed anywhere.

## Install on the phone

Download `rakhsh-vpn-<tag>.apk` from the Release (or the Actions artifact), sideload it, allow
"install unknown apps", open **Rakhsh VPN**, paste/import the entry config, press **Connect** and
accept the Android VPN permission dialog.

The APK is built with the Android debug key (installable, but not Play-Store ready). To sign
with your own release key later, configure `signingConfigs` + repository secrets.

## Limitations of this MVP

- Untested on real devices in this environment — expect one or two fix-up commits.
- One tunnel/config at a time; no subscription links, no QR, no per-app split tunneling UI.
- DNS is sent to 1.1.1.1 / 2606:4700:4700::1111 through the tunnel (UDP ASSOCIATE via rakhsh's
  mixed inbound).
- IPv4 + IPv6 are both routed into the VPN to avoid IPv6 leaks.
- Debug-signed APK; the GitHub Release is created only for `v*` tags.
- `hev-socks5-tunnel` owns the tun fd's I/O; the service owns the fd itself and closes it after
  stopping hev (hev does not close caller-provided fds).
