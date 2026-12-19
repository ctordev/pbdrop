#!/usr/bin/env bash
# Build PB Drop inside the devcontainer image; no host Android SDK required.
#
# Usage:
#   ./build.sh image             build the container image only
#   ./build.sh apk               debug APK          -> bin/pbdrop-debug.apk
#   ./build.sh release           signed release APK -> bin/pbdrop-release.apk
#   ./build.sh init-keystore     generate a local release keystore (once)
#   ./build.sh gradle <args>     run an arbitrary Gradle task (e.g. "test")
#   ./build.sh shell             interactive shell inside the build container
set -eu

IMAGE="${IMAGE:-pbdrop-builder}"
GRADLE_VOL="${GRADLE_VOL:-pbdrop-gradle}"
ROOT="$(cd "$(dirname "$0")" && pwd)"
WORKSPACE="/workspace"
DEBUG_APK="$ROOT/app/build/outputs/apk/debug/app-debug.apk"
DEBUG_OUTPUT="$ROOT/bin/pbdrop-debug.apk"
RELEASE_APK="$ROOT/app/build/outputs/apk/release/app-release.apk"
RELEASE_OUTPUT="$ROOT/bin/pbdrop-release.apk"
# Release keystore lives outside the repository; override with PBDROP_KEYSTORE_DIR.
KEYSTORE_DIR="${PBDROP_KEYSTORE_DIR:-$HOME/.local/share/pbdrop}"
KEYSTORE_PROPS="$KEYSTORE_DIR/keystore.properties"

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

require_keystore() {
    if [ ! -f "$KEYSTORE_PROPS" ]; then
        echo "error: release keystore config not found: $KEYSTORE_PROPS" >&2
        echo "run './build.sh init-keystore' first, or set PBDROP_KEYSTORE_DIR." >&2
        exit 1
    fi
}

case "${1:-apk}" in
    image)
        build_image
        ;;
    apk)
        build_image
        run_in_image ./gradlew assembleDebug
        mkdir -p "$ROOT/bin"
        cp "$DEBUG_APK" "$DEBUG_OUTPUT"
        echo
        echo "APK: bin/pbdrop-debug.apk"
        ;;
    release)
        require_keystore
        build_image
        docker run --rm \
            -v "$ROOT:$WORKSPACE" \
            -v "$GRADLE_VOL:/root/.gradle" \
            -v "$KEYSTORE_DIR:/keystore:ro" \
            -e "PBDROP_KEYSTORE_PROPS=/keystore/keystore.properties" \
            -w "$WORKSPACE" \
            "$IMAGE" ./gradlew assembleRelease
        mkdir -p "$ROOT/bin"
        cp "$RELEASE_APK" "$RELEASE_OUTPUT"
        echo
        echo "APK: bin/pbdrop-release.apk"
        ;;
    init-keystore)
        if [ -f "$KEYSTORE_PROPS" ]; then
            echo "keystore config already exists: $KEYSTORE_PROPS" >&2
            exit 1
        fi
        build_image
        mkdir -p "$KEYSTORE_DIR"
        password=$(head -c 48 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | head -c 32)
        # Run keytool as the calling user so the keystore is not root-owned.
        docker run --rm --user "$(id -u):$(id -g)" \
            -e KS_PASS="$password" \
            -v "$KEYSTORE_DIR:/keystore" \
            "$IMAGE" \
            sh -c 'keytool -genkeypair -keystore /keystore/release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias pbdrop -storepass "$KS_PASS" -keypass "$KS_PASS" -dname "CN=PB Drop"'
        (
            umask 077
            cat > "$KEYSTORE_PROPS" <<EOF
storeFile=release.jks
storePassword=$password
keyAlias=pbdrop
keyPassword=$password
EOF
        )
        echo "created:"
        echo "  $KEYSTORE_DIR/release.jks"
        echo "  $KEYSTORE_PROPS (mode 600, outside the repository)"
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
        echo "usage: $0 [image|apk|release|init-keystore|gradle <args>|shell]" >&2
        exit 2
        ;;
esac