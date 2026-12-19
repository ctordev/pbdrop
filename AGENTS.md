# Project rules

These rules apply to AI agents and human contributors working in this repository.

## Language

- **English only.** All code comments, identifiers, log messages, UI strings, documentation, and
  commit messages must be written in English. The project targets an international user base; do
  not add localized strings or comments in other languages without explicit discussion.

## Repository hygiene

- Never commit machine-specific or personal configuration: absolute paths, mount points, tokens,
  credentials, or personal defaults. Such values belong in local, untracked configuration
  (environment variables, untracked files, `.git/config`).
- Never commit signing keys, keystores, or secrets of any kind.
- The repository must build from a clean checkout inside the devcontainer; do not depend on
  host-installed SDKs or tools.

## Building

- All builds run inside the devcontainer (`.devcontainer/`) or through `./build.sh`, which wraps
  Docker.
- Use the committed Gradle wrapper (`./gradlew`); do not introduce system-level build
  dependencies.
- Keep the Gradle dependency cache in the named Docker volume (`pbdrop-gradle`); do not store
  caches inside the working tree.

## Commits

- Every commit must be DCO-signed (`Signed-off-by:`) — use `git commit -s`.
- If a commit was created with the assistance of an AI tool, add an `Assisted-by:` trailer naming
  the tool and the model display name verbatim (as shown by the tooling, including any trailing
  qualifiers).
- Trailer order: commit body → `Assisted-by:` → `Signed-off-by:`.