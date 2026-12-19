#!/usr/bin/env bash
# Build PB Drop inside the devcontainer image; no host Android SDK required.
#
# Usage:
#   ./build.sh image            build the container image only
#   ./build.sh apk              build the debug APK
#   ./build.sh gradle <args>    run an arbitrary Gradle task (e.g. "test")
#   ./build.sh shell            interactive shell inside the build container
set -eu

IMAGE="${IMAGE:-pbdrop-builder}"
GRADLE_VOL="${GRADLE_VOL:-pbdrop-gradle}"
ROOT="$(cd "$(dirname "$0")" && pwd)"
WORKSPACE="/workspace"
APK_PATH="$ROOT/app/build/outputs/apk/debug/app-debug.apk"
APK_OUTPUT="$ROOT/bin/pbdrop-debug.apk"

build_image() {
    docker build -f "$ROOT/.devcontainer/Dockerfile" -t "$IMAGE" "$ROOT"
}

run_in_image() {
    local tty=()
    if [ "${FORCE_TTY:-0}" = "1" ]; then
        tty=(-it)
    fi
    docker run --rm "${tty[@]}" \
        -v "$ROOT:$WORKSPACE" \
        -v "$GRADLE_VOL:/root/.gradle" \
        -w "$WORKSPACE" \
        "$IMAGE" "$@"
}

case "${1:-apk}" in
    image)
        build_image
        ;;
    apk)
        build_image
        run_in_image ./gradlew assembleDebug
        mkdir -p "$ROOT/bin"
        cp "$APK_PATH" "$APK_OUTPUT"
        echo
        echo "APK: bin/pbdrop-debug.apk"
        ;;
    gradle)
        shift
        build_image
        run_in_image ./gradlew "$@"
        ;;
    shell)
        build_image
        FORCE_TTY=1 run_in_image bash
        ;;
    *)
        echo "usage: $0 [image|apk|gradle <args>|shell]" >&2
        exit 2
        ;;
esac