![Status](docs/app-main.png) ![Setup](docs/app-setup.png) ![Log](docs/app-log.png)

# Muse MCP (native Android app)

The Gmail-filter MCP server that used to run as `mcp-server.mjs` under Termux +
Cloudflare/serveo, now an Android app (`dev.muse.mcp`). The app owns both parts:

- the MCP HTTP server (`POST /mcp`, `GET /health`, bearer token) with the tools
  `gmail_list_filters`, `gmail_create_filter` (`from` and/or `query` plus `label`,
  optional `archive`), `gmail_delete_filter`
  (`{"id": "..."}`), `gmail_delete_label` (`{"name": "..."}`) and
  `gmail_list_labels`;
- the public tunnel, by running the bundled `cloudflared` binary.

No Node, no Termux, no Gradle. Build tools are the plain Android ones
(`aapt`, `javac`, `d8`, `zipalign`, `apksigner`) plus an `android.jar`.

## Screens

The app is three tabs so no page is crowded:

- **Status** — whether the server is running, Gmail state, tunnel state, the
  public endpoint (`<url>/mcp`) with *Copy URL*, and Start/Stop.
- **Setup** — import a setup file, MCP token (with a *Copy* button), port, tunnel
  switch and the tunnel fields. Secrets stay masked; a long press on a token field
  reveals the value until the next long press. The form scrolls; *Save and
  restart* stays pinned at the bottom, above the keyboard.
- **Log** — the service log, full height, with *Clear log*.

## Build and install

```sh
cd mcp-app
# one-time: the two tunnel binaries are git-ignored (57 MB together)
cp "$PREFIX/bin/cloudflared" assets/cloudflared   # or an arm64 Android build
cp /path/to/ngrok            assets/ngrok         # https://ngrok.com/download, linux arm64
chmod +x assets/cloudflared assets/ngrok
./build.sh
adb install --no-incremental -r build/muse-mcp.apk
```

The APK bundles cloudflared as a compressed asset and copies it to
`files/bin/cloudflared` on first start, so the tunnel needs nothing installed.

## CI and releases

- `.github/workflows/build.yml` builds the APK on every push and pull request and
  uploads it as the `muse-mcp-apk` artifact.
- `.github/workflows/release.yml` runs for a `v*` tag (or manually with a tag): it
  stamps `versionName` and `versionCode` from the tag, builds, runs
  `apksigner verify`, and attaches `muse-mcp-<version>.apk` to that GitHub
  release. Tags must look like `v1.2.3` (minor and patch below 100); the version
  code is `major*10000 + minor*100 + patch`, so `v1.2.3` is `10203` and every
  release sorts above the previous one. Configure the secrets `KEYSTORE_BASE64`,
  `KEY_ALIAS`, `KEYSTORE_PASSWORD` and `KEY_PASSWORD` for a properly signed
  release; without them the APK is debug-signed and the workflow warns about it.
  Branch builds keep the manifest's own version, so a local APK installed over a
  release needs `adb install -r -d` (older version code).

## Signing

Both workflows sign with the repository secrets `KEYSTORE_BASE64`, `KEY_ALIAS`,
`KEYSTORE_PASSWORD` and `KEY_PASSWORD`, which hold the same key the installed
app was first signed with. Artifacts and releases therefore upgrade an installed
copy in place (`adb install -r`, no uninstall, setup preserved). Without those
secrets each run falls back to a throwaway debug key and prints a warning; such
an APK cannot replace an installed one.

Keep a backup of that keystore: if it is lost, no future build can update the app
in place again.

## Setup file

One JSON file replaces `.secrets/desktop.json`, `.secrets/tokens.json` and
`.secrets/mcp-token`:

```json
{
  "token": "<MCP bearer token>",
  "port": 8787,
  "tunnel": true,
  "tunnel_token": "",
  "ngrok_authtoken": "",
  "public_url": "",
  "installed": { "client_id": "...", "client_secret": "..." },
  "tokens": { "refresh_token": "...", "access_token": "", "expiry_date": 0 }
}
```

Import it with **Import setup file** in the app (or push it and start the
activity with `--es config_json '<json>'`). Credentials are kept in the app's
private SharedPreferences; the refresh token is used to mint access tokens, so
`access_token`/`expiry_date` may be empty.

`ngrok_authtoken` (optional) runs the tunnel through the bundled ngrok binary;
  with it plus your free static domain in `public_url` the endpoint is permanent.
  `tunnel_token` (optional) is a Cloudflare *named* tunnel token, an alternative
  stable option when you own a domain on Cloudflare.

## Fixed URL with ngrok (current setup)

1. Create a free account at <https://dashboard.ngrok.com/signup>.
2. Copy the authtoken from <https://dashboard.ngrok.com/get-started/your-authtoken>
   into the app's *ngrok authtoken* field.
3. Copy the free dev domain from <https://dashboard.ngrok.com/domains> into
   *Public hostname* (e.g. `https://t-shirt-selected-stingily.ngrok-free.dev`).
4. **Save and restart**. That hostname now stays the same across restarts.

The app writes the token to `files/ngrok.yml` inside its private storage and
reads the running URL from ngrok's local API (`127.0.0.1:4040`).

## Tunnels

| Mode | Setting | Public URL |
| --- | --- | --- |
| ngrok (fixed) | `ngrok_authtoken` + `public_url` | your static ngrok domain, stable |
| Cloudflare named | `tunnel_token` + `public_url` | your hostname, stable |
| Cloudflare quick (default) | none | `https://<random>.trycloudflare.com`, new on every start |

The URL shown in the app is the MCP endpoint (`<url>/mcp`). Restarting the
service (or the phone) with a quick tunnel gives a different URL, so a client
configured against it must be updated — use a named tunnel for a permanent
endpoint.

## Checks

```sh
curl http://127.0.0.1:8787/health
curl -X POST http://127.0.0.1:8787/mcp -H "Authorization: Bearer $TOKEN" \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list"}'
curl -X POST http://127.0.0.1:8787/mcp -H "Authorization: Bearer $TOKEN" \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"gmail_list_filters","arguments":{}}}'
```

A request without the bearer token (or `?key=`) gets 401; `/health` is open and
also reports the tunnel state and public URL.

## Notes

- The server binds `0.0.0.0`, so it is also reachable on the LAN.
- It runs as a foreground service and restarts after a reboot when configured.
- Android battery optimisation can still kill background apps; exclude Muse MCP
  from optimisation if the server must never drop.
- Debug-signed APK; the keystore `debug.keystore` is generated on first build.