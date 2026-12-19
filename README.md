# PB Drop

**Turn an Android phone into a local Wi-Fi book server for e-book readers — no USB, no cloud, no internet.**

PB Drop is an Android app that shares books stored on your phone with an e-reader over a local
network. It is designed for situations where the usual ways of loading a reader are unavailable:

- the e-reader's USB port or controller is dead (it still charges, but is not recognized as a disk);
- e-mail delivery, Dropbox, or other cloud services are blocked, shut down, or simply unwanted;
- you just don't want to connect the reader to a computer at all.

Instead, the phone becomes a small HTTP file server: you pick which files or folders are visible,
the app shows the address to connect to, and the e-reader downloads books through its built-in
browser.

## How it works

1. Copy books to your phone (by any means you like — USB cable, local Wi-Fi share, etc.).
2. Open PB Drop and tap **Add files** or **Add folder**. The Android system picker opens;
   selections are stored with persistent permissions and survive reboots.
3. Turn on the phone's hotspot — or simply make sure the phone and the reader are on the same
   Wi-Fi network.
4. Press **Start server**. PB Drop runs as a foreground service and shows the live address(es);
   the app auto-detects the hotspot and Wi-Fi interfaces.
5. Connect the e-reader to the network and open the shown address in its browser,
   e.g. `http://192.168.43.1:8000`.
6. Tap a book to download it.

Everything happens on the local link: no internet connection, accounts, or telemetry involved.

## Features

- **Exactly what you choose.** Files and folders are picked through the Storage Access Framework;
  only the selected documents are exposed. No broad storage permissions.
- **Folder browsing.** The web UI walks into folders and serves their contents as a
  library-style tile grid: cover art is extracted from EPUB, MOBI/AZW, FB2, CBZ and
  other containers where the format allows it (best-effort signature scan for PDF
  and friends, placeholder art otherwise), folders and files are visually distinct,
  and entries sort newest first. See [docs/FORMATS.md](docs/FORMATS.md) for the
  per-format matrix and the extractor architecture.
- **Self-explanatory address.** Candidate addresses are auto-detected and labeled
  (hotspot / Wi-Fi / other); tap one to copy it.
- **Old-browser-friendly web UI.** Plain HTML, no JavaScript, large tap targets — built for
  e-ink browsers such as the one on PocketBook.
- **ASCII-safe filenames.** Downloads get a transliterated ASCII name (Cyrillic and other scripts
  fall back gracefully), so ancient browsers don't save garbled titles.
- **Stays alive.** Foreground service with a persistent notification, wake lock, and in-app
  guidance for aggressive battery managers (e.g. Huawei EMUI).
- **Offline by design.** Works with the phone's internet disabled or unavailable.

## Requirements

- Android 7.0+ (minSdk 21; targets SDK 34).
- An e-reader (or any device) with Wi-Fi and a basic web browser. Designed around PocketBook
  (first validation target: PocketBook Touch HD 3 / PB632); any browser-capable reader
  should work.

> Note: recent Huawei phones ship without Google services. That is fine — PB Drop has no Google
> dependencies and installs as a plain APK.

## Building

All builds run inside a devcontainer (Dockerfile with JDK 17 + Android SDK 34). No host Android
SDK is required.

```sh
./build.sh image          # build the container image (first run downloads ~2 GB)
./build.sh apk            # debug APK          -> bin/pbdrop-debug.apk
./build.sh release        # signed release APK -> bin/pbdrop-release.apk
./build.sh init-keystore  # generate the local release keystore (once)
./build.sh gradle test    # run JVM unit tests
./build.sh shell          # interactive shell inside the build container
```

Alternatively, open the project with VS Code Dev Containers or the devcontainer CLI — they use the
same `.devcontainer/` definition.

The Gradle wrapper is committed. `./build.sh apk` produces a sideload-ready debug APK in `bin/`.

### Release signing

Release builds are signed with a keystore that lives **outside the repository**, by default in
`~/.local/share/pbdrop/` (override with `PBDROP_KEYSTORE_DIR`). `./build.sh init-keystore`
generates the keystore and a `keystore.properties` with a random password (mode 600), once. The
Gradle build picks the configuration up from the `PBDROP_KEYSTORE_PROPS` environment variable (set
by `build.sh`) or from an untracked `keystore.properties` in the repository root. Without the
configuration, `./build.sh release` refuses to run; a plain `gradle assembleRelease` then produces
an unsigned APK. Never commit keystores or passwords.

A Gradle dependency cache is kept in the `pbdrop-gradle` Docker volume to speed up rebuilds.

UI smoke tests without a physical device: see [docs/EMULATOR.md](docs/EMULATOR.md).

## Installing on the phone

1. Copy the APK to the phone and install it (allow "install unknown apps" for the app you use to
   open it).
2. Launch PB Drop. On Android 13+ allow notifications so the server address stays visible.
3. If your phone kills background apps (Huawei EMUI and others), follow the in-app hint: allow
   auto-launch / background activity and lock PB Drop in the recent-tasks screen.

## Usage tips for e-readers

- **Hotspot band:** if an older reader cannot see the network, set the hotspot band to 2.4 GHz in
  the phone's tethering settings.
- **"No internet" warning:** expected and harmless — PB Drop works purely locally.
- **Where files land:** on PocketBook (e.g. Touch HD 3 / PB632, Chromium-based browser), downloads
  go to the **Downloads** folder (`/mnt/ext1/Downloads`) by default and can be re-opened from the
  browser menu → **Downloads**; downloaded books are indexed into the Library by the firmware
  scanner. The destination folder is configurable in the reader's browser settings. On other
  devices the behaviour may differ.
- **Why the web UI looks like this:** the PB632 browser handles plain HTTP, UTF-8 pages and direct
  file links best. PB Drop therefore serves JS-free HTML, uses `application/octet-stream` with
  `Content-Disposition: attachment`, ASCII-safe filenames, and never uses redirects or session
  cookies on download URLs.
- **Security:** the server is plain HTTP and reachable by anyone connected to the same network.
  Use it on trusted networks and press **Stop** when you are done.

## Why not run a server on the e-reader itself?

Community tools (KOReader, inkshelf, Easy Connect) can turn a PocketBook into a Wi-Fi file
server with SSH/FTP/OPDS. However, **every one of them must be installed by copying files into
the device's internal `applications/` folder** — reachable only through USB mass storage (or
hardware-level access such as a UART console). Stock firmware offers no network installation
path:

- the built-in browser downloads files but has no handler that installs or executes them;
- firmware updates are signature-verified, and placing an update package on the device already
  requires USB;
- known privilege-escalation research for InkView assumes code execution was achieved through
  physical access first.

So when an e-reader's USB port is dead, a phone-side server like PB Drop is the only wireless
option for loading books. If the port is ever repaired, installing KOReader or Easy Connect then
unlocks permanent Wi-Fi file transfer straight to the reader.

## Project structure

```
pbdrop/
├── .devcontainer/
│   ├── Dockerfile            # JDK 17 + Android SDK build image
│   └── devcontainer.json     # standard devcontainer definition
├── app/
│   ├── build.gradle.kts
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── java/org/pbdrop/android/
│       │   │   ├── MainActivity.kt      # single screen: roots + server control
│       │   │   ├── data/                # shared roots, SAF access
│       │   │   ├── server/              # HTTP server, service, router, HTML pages
│       │   │   ├── net/                 # local address discovery
│       │   │   └── util/                # transliteration, size formatting
│       │   └── res/                     # layout, strings, launcher/notification icons
│       └── test/                        # JVM unit tests
├── tools/
│   └── make_icon.py          # regenerates launcher and notification icons
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
├── gradlew, gradle/wrapper/...
├── build.sh                  # docker-based build entry point
├── ARCHITECTURE.md           # package layout and design notes
├── AGENTS.md
└── README.md
```

See [ARCHITECTURE.md](ARCHITECTURE.md) for the package layout and design notes.

## Tech stack

Kotlin · AndroidX AppCompat · NanoHTTPD 2.3 · AGP 8.5 · Gradle 8.7 · JDK 17

## Roadmap (ideas)

- Extract title/author from EPUB/FB2 metadata for nicer web listings
- Range/resume support for large files
- Optional access code for the web UI
- Signed release builds and an F-Droid listing

## License

MIT — see [LICENSE](LICENSE).