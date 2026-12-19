#!/usr/bin/env bash
# One-time host setup for running PB Drop in an Android emulator.
#
# Installs the Android command-line tools, the emulator, platform-tools and an
# x86_64 system image under PBDROP_EMULATOR_DIR (default:
# ~/.local/pbdrop-emulator), then creates an AVD named AVD_NAME (default:
# "pbdrop"). Nothing inside the repository is modified.
#
# KVM is required for acceptable speed. The emulator itself is a runtime only:
# builds still happen in the devcontainer via ./build.sh.
set -eu

SDK_DIR="${PBDROP_EMULATOR_DIR:-$HOME/.local/pbdrop-emulator/android-sdk}"
AVD_NAME="${AVD_NAME:-pbdrop}"
API_LEVEL="${API_LEVEL:-34}"
IMAGE="system-images;android-${API_LEVEL};default;x86_64"
CMDLINE_TOOLS_BUILD="${CMDLINE_TOOLS_BUILD:-11076708}"

if [ ! -w /dev/kvm ]; then
    echo "warning: /dev/kvm is not writable; the emulator will be very slow" >&2
fi

mkdir -p "$SDK_DIR"

# 1. Command-line tools
if [ ! -x "$SDK_DIR/cmdline-tools/latest/bin/sdkmanager" ]; then
    echo "==> downloading Android command-line tools"
    tmp="$(mktemp -d)"
    curl -fsSL -o "$tmp/cmdline-tools.zip" \
        "https://dl.google.com/android/repository/commandlinetools-linux-${CMDLINE_TOOLS_BUILD}_latest.zip"
    unzip -q "$tmp/cmdline-tools.zip" -d "$tmp"
    mkdir -p "$SDK_DIR/cmdline-tools"
    mv "$tmp/cmdline-tools" "$SDK_DIR/cmdline-tools/latest"
    rm -rf "$tmp"
fi

SDKMANAGER="$SDK_DIR/cmdline-tools/latest/bin/sdkmanager"
AVDMANAGER="$SDK_DIR/cmdline-tools/latest/bin/avdmanager"

# 2. Packages (idempotent: sdkmanager skips what is already installed)
echo "==> installing emulator, platform-tools and system image"
yes | "$SDKMANAGER" --licenses >/dev/null
"$SDKMANAGER" "emulator" "platform-tools" "$IMAGE"

# 3. AVD
if ! "$AVDMANAGER" list avd 2>/dev/null | grep -qx "Name: $AVD_NAME"; then
    echo "==> creating AVD '$AVD_NAME'"
    echo no | "$AVDMANAGER" create avd -n "$AVD_NAME" -k "$IMAGE" -d pixel_5
fi

cat <<EOF

Setup complete.

Start the emulator:
  $SDK_DIR/emulator/emulator -avd $AVD_NAME -no-audio

Install the app (from the repository root):
  $SDK_DIR/platform-tools/adb install -r bin/pbdrop-debug.apk
EOF