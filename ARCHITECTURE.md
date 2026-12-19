# Architecture

PB Drop is a small Android app. The code is split into packages by
responsibility so new features (metadata scraping, new routes, a different
storage backend) can be added without touching unrelated layers.

## Packages

```
org.pbdrop.android
├── MainActivity              the only screen; delegates all logic downward
├── data/                     what is shared and how it is read
│   ├── SharedRoot/RootKind   a shared file or folder tree (persisted model)
│   ├── BookRepository        storage interface: list/add/remove roots
│   ├── SharedPrefsBookRepository
│   │                         JSON-in-SharedPreferences implementation
│   ├── DocumentEntry         a child document inside a tree
│   ├── TreeWalk              result of walking a tree (folder/file/not found)
│   └── DocumentAccess        Storage Access Framework helpers
├── server/                   HTTP serving
│   ├── BookServer            NanoHTTPD lifecycle (start/stop); Android-free
│   ├── BookServerService     foreground service: notification, wake lock, state
│   ├── BookHttpRouter        route parsing and dispatch (NanoHTTPD subclass)
│   └── web/Pages             plain HTML rendering (index, browse, messages)
├── net/                      LocalAddresses: IPv4 discovery and interface labels
└── util/                     Translit (ASCII-safe names), Formats (sizes)
```

## Request flow

```
Browser: GET /b/2/<seg>/<seg>
  → BookHttpRouter.serve splits the path and base64url-decodes segments
  → DocumentAccess.walkTree resolves document ids via DocumentsContract
  → Pages.browse renders HTML with links built through the same encoding
```

## Design notes

- **URL-safe document ids.** Raw SAF document ids may contain `/`, `%` and
  other characters, and NanoHTTPD percent-decodes request URIs before
  serving. Ids therefore travel as base64url path segments, which survive
  decoding unchanged.
- **No broad storage permissions.** Everything goes through SAF URIs picked
  by the user, held with persistent read permissions.
- **Android-free core where possible.** `BookServer`, `Translit` and
  `Formats` have no framework dependencies and are covered by JVM unit
  tests (`app/src/test`). The service and activity are thin hosts around
  them.
- **Extension points.** New routes go in `BookHttpRouter`; a Room-backed
  repository can replace `SharedPrefsBookRepository` behind the
  `BookRepository` interface; new page types go in `web/Pages`; more
  interface labels in `LocalAddresses`.

## Tests

```sh
./build.sh gradle test
```