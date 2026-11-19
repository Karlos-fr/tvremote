# TV Remote

A web remote for Android TV apps. The TV serves a page on the local network; a phone (scanning a
QR code) or a computer's browser opens it to change the app's settings, browse its content and
follow what it does, live. Each app gives the page its own look.

Used by [Lactea](https://github.com/Karlos-fr/lactea) (MilkDrop visualizer, Kotlin) and
[Proscenium](https://github.com/Karlos-fr/proscenium) (launcher, Java).

- **Small and self-contained**: plain Java for Android 7.1 (API 25) or later, no dependency (only
  Android's `org.json`), and one JavaScript file for the page, without framework.
- **The app describes, the page draws**: screens of typed items (toggle, choice, slider, text,
  button, grid of pictures, list to reorder…). Conditional lines, presets, resets: the TV decides,
  and the page shows the screen it gets back.
- **Live**: a setting changed with the TV's remote shows at once on every phone (Server-Sent
  Events); the app can also push its own state (what plays now…).
- **A fixed address**: `http://<name>.local:<port>/`, announced on the network (mDNS), and the TV's IP
  address in the QR code; or a random address at each start.
- **Safe enough for a home network**: optional password, only the TV's own names accepted, no
  orders from other web sites (see [Security](#security)).

The protocol between the page and the TV is in [FORMAT.md](FORMAT.md).

## Contents

| Path | |
|---|---|
| `core/` | The Java core, package `fr.tvremote.core` |
| `web/core.js` | The page's engine: screens, navigation, controls, live updates. No style |
| `sync.ps1` | Copies the core into an app (see [Using it in an app](#using-it-in-an-app)) |
| `test/` | Tests of the plain-Java parts, run on a PC |
| `FORMAT.md` | Routes, screens, items, live events |
| `VERSION` | Version of the core (also in `TvRemote.VERSION` and in the first line of each copy) |

## Using it in an app

1. Copy the core into the app (Windows PowerShell 5.1 or later):

   ```powershell
   .\sync.ps1 -Java ..\myapp\app\src\main\java -Assets ..\myapp\app\src\main\assets
   ```

   The Java files go to `<Java>\fr\tvremote\core\`, `core.js` to `<Assets>\tvremote\core.js`. The
   copies are not edited in the app: changes are made here, then synced again. `sync.ps1` records a
   fingerprint of each copy (`sync.sha256`, to commit with them); a copy changed by hand stops the
   next sync (`-Force` overwrites it).

2. Add the permissions:

   ```xml
   <uses-permission android:name="android.permission.INTERNET" />
   <!-- the .local name (mDNS) -->
   <uses-permission android:name="android.permission.CHANGE_WIFI_MULTICAST_STATE" />
   ```

3. Put the page in the app's assets, folder `tvremote/`: an `index.html` that loads
   `static/core.js` and the skin, the skin itself (CSS, pictures), and optionally `icon-192.png` and
   `icon-512.png` for "Add to home screen".

4. Implement `TvRemote.App` and start the server (below).

### Java side

```java
TvRemote remote = TvRemote.start(context, new TvRemote.App() {
    public AppInfo info() {
        return new AppInfo("MyApp", "1.0", "home").lang("fr").accent(0xFF7FA7FF)
                .theme("background", "#0B0F2E")
                .tab("home", "Accueil", "static/icons/home.svg")
                .tab("settings", "Réglages", null);
    }
    public Screen screen(String id, TvRemote.Query q) {
        switch (id) {
            case "home": return Screen.of("home", "Accueil")
                    .add(Item.header("Météo"))
                    .add(Item.toggle("lens", "Gouttes sur l'écran", settings.lens).help("…"))
                    .add(Item.slider("amount", "Intensité", settings.amount, 0, 200, 10).format("%d %%"))
                    .add(Item.button("styles", "Réglages de la météo").opens("styles"));
        }
        return null;                                   // 404
    }
    public Result set(String screen, String id, Object value) {
        if (id.equals("lens")) settings.lens = (Boolean) value;
        else if (id.equals("amount")) settings.amount = ((Number) value).intValue();
        else return Result.error("Inconnu");           // translated text, shown as is
        settings.save();
        return Result.ok();                            // the phone gets the screen again, updated
    }
    public Result action(String screen, String id) { return Result.ok(); }
    @Override public void opened(String screen) { /* e.g. preview on the TV */ }
    @Override public void closed(String screen) { }
    @Override public Image image(String key) { return null; }   // server thread
}, new TvRemote.Options()
        .port(8770)                                    // fixed with Access.OPEN: busy -> start() null, lastError()
        .access(TvRemote.Access.OPEN)                  // or Access.TOKEN: /<random token>/, new at each start
        .hostname("myapp")                             // myapp.local (mDNS); "myapp-2"… if taken
        .password("")                                  // HTTP Basic, empty: none; remote.setPassword() later
        .realm("MyApp")                                // shown by the browser's login box
        .onAddressChanged(() -> refreshQr()));         // new IP or .local name (main thread)

remote.url();                // http://<ip>:<port>/ — for the QR code; remote.qrBitmap(px) draws it
remote.localName();          // http://<name>.local:<port>/ — to type or bookmark
remote.changed("home");      // a setting changed on the TV: phones showing "home" refresh it
remote.state(json);          // live state, to every phone (and to each new one)
remote.stop();
```

All `App` methods run on the TV's main thread, except `image`, which runs on a server thread so
that pictures can be read or encoded there. A call the main thread does not take within 5 s is
dropped (it will not run later) and the phone is told the TV is busy.

The items: `header`, `info`, `toggle`, `choice` (`.option(value, label)`), `slider` (`.format`),
`text`, `secret` (a value that never leaves the TV), `button` (`.confirm(question)`,
`.opens(screen)`), `grid` of tiles with pictures and `list` of rows (`Item.Check.NONE / SINGLE /
MULTI`, `.order(true)` to reorder). Every item takes `.help`, `.badge(text, kind)`, `.enabled`.
Long lists are paged and searched on the TV: `Screen.paged(total, offset, limit, search)`.

### Page side

```html
<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<link rel="stylesheet" href="static/skin.css">
<link rel="manifest" href="manifest.webmanifest">
<div id="app"></div>
<script src="static/core.js"></script>
<script>
  TVRemote.start(document.getElementById('app'), {
    state: function (s) { /* now-playing bar… */ },
    render: { /* type: function (item, ctx) { return element } — to replace a control */ }
  });
</script>
```

The classes produced (`.tr-screen`, `.tr-item.tr-toggle`, `.tr-badge-cpu`…) are listed at the top of
`web/core.js`. The accent colour arrives as the CSS variable `--tr-accent`; a slider sets `--tr-fill`
(filled part, in %) on itself. The page's own few words exist in English, French, German, Italian,
Spanish and Swedish, following the app's language.

## Address

- **`Access.OPEN`** (default): `http://<ip>:<port>/` and `http://<name>.local:<port>/`, the same at
  each start; the port is fixed. **`Access.TOKEN`**: `http://<ip>:<port>/<random token>/`, new at
  each start (another port is taken if the preferred one is busy).
- **The .local name**: Android's own mDNS daemon only publishes services, under a host name apps
  cannot choose, so the core has its own minimal responder. It probes the name first and takes
  `<name>-2`… when another device holds it, probes for it at the same time with a greater address,
  or claims it later; then it announces the name, answers A queries (AAAA ones get an NSEC: no
  IPv6), says goodbye when stopped, and holds a Wi-Fi multicast lock meanwhile.
- **Who resolves .local names**: iOS, macOS, Windows 10 and 11, Linux with Avahi, Android 12 or later
  (unevenly). The QR code therefore carries the IP address.
- **IP change** (DHCP, Wi-Fi ↔ Ethernet): checked every 10 s; the responder starts again on the new
  interface and `onAddressChanged` runs. The address chosen is Ethernet's, then Wi-Fi's; VPNs, mobile
  data and virtual interfaces come last.
- **Add to home screen**: `manifest.webmanifest` is made from `info()` (name, theme `accent` and
  `background`) with the icons `icon-192.png` / `icon-512.png` of the page folder.

## Security

Made for a home network, where everything travels over plain HTTP.

- **Optional password**: HTTP Basic (any user name), compared in constant time; after 5 wrong
  passwords from one address, a pause that doubles up to 60 s. It travels in clear on the local
  network.
- **No orders from other web sites**: POST only as `application/json` and no CORS answer, so that a
  web page opened on a computer of the home cannot send orders to the TV.
- **Only the TV's names**: the `Host` header must be its IP, its .local name or localhost (against
  DNS rebinding); otherwise `421`.
- **No framing**: every answer forbids being shown inside another site's page.
- **Secrets**: `Item.secret` values (an API key…) are never sent to the page.
- **Files**: only the page folder of the app's assets is served, paths checked after decoding;
  pictures are served by the app under keys it chooses, never paths.

Without a password, any device of the network can use the remote: the apps say so next to the
setting.

## Structure

| File | Role |
|---|---|
| `TvRemote.java` | Public API (`start`, `url`, `changed`, `state`…), routes, calls to the app on the main thread |
| `Http.java` | Reading requests, writing answers, URLs |
| `Guard.java` | Allowed host names, password, pauses after failures |
| `Sse.java` | The phones' live connections |
| `Mdns.java` / `MdnsMessage.java` | The .local name: the responder / its messages |
| `Net.java` | The TV's address |
| `Item`, `Screen`, `AppInfo`, `Result`, `Image` | What the app describes |
| `QrCode.java` | QR code of the address (byte mode, level M, versions 1 to 6) |

## Tests

```powershell
.\test\run.ps1
```

The parts without Android (`Http`, `Guard`, `MdnsMessage`, `Net`, `QrCode`) are tested on a PC with
a JDK 11 or later, without framework: requests and URLs, host names and password pauses, mDNS
messages (compressed names, malformed packets, tie-break), address choice, QR code structure and
output.

## Version

`VERSION` is raised with each change of the core; `TvRemote.VERSION` and the first line of each copy
carry it. Each version is tagged (`v0.2.1`…); the copies and `sync.sha256` name the tag and commit
they come from (`+modified` if the core had uncommitted changes), so that each app tells exactly
which core it holds. The format of the page stays v1: the additions of each version change nothing for a page
or an app made for an earlier one (see [FORMAT.md](FORMAT.md)). Deprecated since 0.2.1, still
compiling: the strings `ACCESS_OPEN` / `ACCESS_TOKEN` and `Item.CHECK_*` (use `TvRemote.Access` and
`Item.Check`), and `Screen.tab()` (tabs come from `AppInfo.tab()`).

## License

[MIT](LICENSE).
