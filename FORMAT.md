# TV Remote — screen format v1 (core 0.2.1)

Java core `fr.tvremote.core`, API 25, no dependency. Pages are served by the TV, opened on a phone.
The core is visually neutral; each app ships its own skin (CSS + optional templates) that copies
its TV panel. Labels arrive translated in the app's language.

The sections below follow the history of the format: the base rules, then what each version of
the core added. Nothing was removed: a page or an app of v1 works with every core.

## Addressing and security

- Base `<b>` of every route: `/` with the fixed address (`http://<ip or name.local>:<port>/`, the
  default since core 0.2.0), or `/<token>/` with the token address (128 random bits, hex, new at
  each server start). Anything else gets 404 with no body.
- No CORS headers; POST only with `Content-Type: application/json`; body ≤ 64 KB.
- Lifetime chosen by the app: `ALWAYS` (while the app runs) or `WINDOW` (while its settings screen
  is open, with an expiry).
- Server: small fixed pool (4 threads), keep-alive off, 10 s socket timeout; plus one SSE thread.

## Routes

| Route | Answer |
|---|---|
| `GET  <b>` | the app's page (skin + core JS), from the app's assets |
| `GET  <b>static/<path>` | static files of the app's assets (`tvremote/`) |
| `GET  <b>api/app` | `{format:1, core, app, version, lang, theme:{accent:"#7FA7FF", …}, root:"<screen id>", tabs:[{id, title, icon?}]}` |
| `GET  <b>api/screen/<id>?q=&offset=&limit=` | a screen (below); q/offset/limit only for paged lists |
| `POST <b>api/set` `{client, screen, id, value, q?, offset?, limit?}` | `{ok, error?, screen}` — the screen again, updated |
| `POST <b>api/action` `{client, screen, id, q?, offset?, limit?}` | `{ok, error?, screen?, open?}` — `open`: id of a screen to show |
| `POST <b>api/open` · `api/close` `{client, screen}` | `{ok:true}` |
| `GET  <b>api/events?client=<id>` | SSE: `changed {screen, by}` (`screen` `"*"`: all) · `state {…app-defined…}` · `bye` · `: ping` |
| `GET  <b>img/<key>` | an image the app serves (preset preview, poster, pack, app icon) |
| `GET  <b>manifest.webmanifest` | web app manifest, for "Add to home screen" (core 0.2.0) |

## Screen

```json
{
  "id": "options/presets",
  "title": "Presets et transitions",
  "subtitle": "",
  "items": [ … ],
  "paged": {"total": 9803, "offset": 0, "limit": 60, "search": true}   // optional
}
```

## Items — common fields

`type`, `id`, `label`, `help?`, `badge?`, `enabled` (default true), `value?` (current value).

| type | own fields | value |
|---|---|---|
| `header` | — | — |
| `info` | — | string, read only |
| `toggle` | — | bool |
| `choice` | `options: [{value, label}]` | the chosen `value` |
| `slider` | `min, max, step, format?` (`"%d %%"`, `"%d s"`) | number |
| `text` | `placeholder?, secret?` | string |
| `button` | `confirm?` (question), `opens?` (screen id) | string shown at right, optional |
| `grid` | `tiles: [{id, label, sub?, img?, checked?, badge?, enabled?}]`, `check: none\|single\|multi`, `opens?` | — ; ticking a tile = `set {id: "<grid id>/<tile id>", value: bool}`, tapping it with `opens` = `action` |
| `list` | `rows: [{id, label, sub?, img?, badge?, checked?}]`, `check`, `order?: true` (rows can be moved) | — ; move = `set {id: "<list id>", value: [ids in order]}` |

Rules:
- Conditional rows, presets, "random", resets: all done on the TV; the page shows what the screen
  returns after each set/action, with no logic of its own.
- A `confirm` button asks the question on the phone, then sends the action.
- Paged screens (preset list): the page asks for `limit` rows at a time, sends `q` when searching;
  `img` URLs are loaded lazily.

## SSE `state` (app-defined, examples)

- Lactea: `{preset: {key, name, img}, locked, favorite, ambiance, track: {title, artist}}`
- Proscenium: `{background, playlist, …}`

The skin may show it (Lactea: a "now playing" bar with next / previous / favourite buttons, which
are `action`s on a screen `live`).

## Sharing

This repository, with a version number; `sync.ps1` copies `core/*.java` (package
`fr.tvremote.core`) and `web/core.js` into each app, which keeps its own build. The tabs are listed
by `api/app` only (`AppInfo.tab`).

## Rules

1. `api/app` carries `"format": 1`; page and app detect a mismatch.
2. `text` with `secret: true` never returns its value: `"value": ""` plus `"isSet": bool` (TMDB key).
3. Every set/action runs on the TV's main thread: the core posts it and waits (5 s max) before
   building the answer.
4. `POST api/open {screen}` / `POST api/close {screen}` when the page enters / leaves a screen
   (Proscenium previews a weather style on the TV); on SSE loss the core closes that client's screens.
5. Sliders: `set` on release, or at most every 150 ms while dragging.
6. `badge: {text, kind}` (`cpu | experimental | internet | …`); the skin colours by `kind`.
7. `img/<key>`: opaque key chosen by the app, never a path; right Content-Type,
   `Cache-Control: max-age=86400`, ETag when possible.
8. At most 4 SSE clients (oldest closed); SSE ping every 20 s; `changed` goes to every client,
   including when the setting changed from the TV's remote.
9. `error`: text already translated, shown as is; optional machine `code`.
10. Tile / row ids contain no `/` (otherwise encodeURIComponent).

Proscenium `state`: `{background: {title, year, img}, playlist, weather: {city, temp, icon}, screensaver}`;
live actions: next image, previous image, start screensaver.

## Address and access (core 0.2.0)

- Two modes: open (`/` is the page, fixed port, `<name>.local` announced by mDNS) or token
  (`/<token>/`, new at each start). The page uses relative URLs and works the same in both.
- Optional HTTP Basic password: `401` with `WWW-Authenticate: Basic realm="<app>", charset="UTF-8"`;
  the browser then sends it with every fetch and EventSource of the page. After 5 failures from one
  address: `429` with `Retry-After`, the pause doubling up to 60 s.
- `Host` other than the IP, the .local name or localhost: `421`.
- `GET manifest.webmanifest`: web app manifest (name, colours, icons).

## Core 0.2.1

- `503` with `{"ok":false,"code":"busy"}` and `Retry-After`: the TV's main thread did not take the
  call within 5 s; it was dropped, the page says so and may try again.
- The page: `401` reloads it (the browser asks the password again, also when the live connection
  drops after a password change); `429` and `503` show a message instead of "connection lost".
- Every answer carries `X-Frame-Options: DENY` and `Content-Security-Policy: frame-ancestors 'none'`.
- The format is still v1: these additions change nothing for a page or an app of v1.

## Additions made while implementing (core 0.1.0)

- `api/app` lists the top-level tabs (`tabs`), in order; a screen of a tab also carries `tab`.
- Every POST carries `client` (random id of the page, also given to `api/events`). `changed` carries
  `by`: the client that made the change, which already has the new screen and ignores it.
- `set` / `action` may carry `q`, `offset`, `limit`, so the screen answered keeps the search and
  the entries already loaded.
- A button with `opens` opens the screen on the phone without sending an action.
- After a successful set/action the core sends `changed {screen}` to the other phones by itself.
- The page sends `api/open` again for all its screens when the SSE line comes back, and
  `api/close` on `pagehide`.
- `GET /<t>` (no slash) answers 302 to `<b>`. Static files: `Cache-Control: no-cache`.
- 0.1.2: a tile may carry `sub` (caption under its label, class `.tr-tile-sub`).
