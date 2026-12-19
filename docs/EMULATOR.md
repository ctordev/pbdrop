# Running PB Drop in an Android emulator

For UI smoke tests without a physical device. Everything installs under
`~/.local/pbdrop-emulator/` (override with `PBDROP_EMULATOR_DIR`); nothing
inside the repository is touched. KVM is required for acceptable speed.

The emulator is a **runtime** only — builds still happen in the devcontainer
(`./build.sh apk` / `./build.sh release`).

## One-time setup

```sh
./tools/setup-emulator.sh
```

The script downloads the Android command-line tools, installs the emulator,
platform-tools and the `android-34` x86_64 system image, and creates an AVD
named `pbdrop` (override with `AVD_NAME`, `API_LEVEL`).

Manual equivalent, if you prefer:

```sh
export SDK="$HOME/.local/pbdrop-emulator/android-sdk"
mkdir -p "$SDK/cmdline-tools"
curl -fsSL -o /tmp/cmdline-tools.zip \
  "https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip"
unzip -q /tmp/cmdline-tools.zip -d "$SDK/cmdline-tools"
mv "$SDK/cmdline-tools/cmdline-tools" "$SDK/cmdline-tools/latest"

yes | "$SDK/cmdline-tools/latest/bin/sdkmanager" --licenses
"$SDK/cmdline-tools/latest/bin/sdkmanager" \
  "emulator" "platform-tools" "system-images;android-34;default;x86_64"

"$SDK/cmdline-tools/latest/bin/avdmanager" create avd \
  -n pbdrop -k "system-images;android-34;default;x86_64" -d pixel_5
```

## Start and install

```sh
export SDK="$HOME/.local/pbdrop-emulator/android-sdk"

# GUI window (first boot takes a few minutes)
"$SDK/emulator/emulator" -avd pbdrop -no-audio &

# wait for the device, then install the app from the repository root
"$SDK/platform-tools/adb wait-for-device"
"$SDK/platform-tools/adb install -r bin/pbdrop-debug.apk"
```

Open **PB Drop** from the app drawer. The system DocumentsUI picker is used
for "Add files" / "Add folder" — the same SAF flows as on a real device.

## Notes

- Check acceleration before the first start: `"$SDK/emulator/emulator"
  -accel-check`. Without KVM the x86_64 image will not run.
- To exercise the full e-reader flow (hotspot, browser download on the
  device), use a real device — see the README: "Installing on the phone" and
  "Usage tips for e-readers".
- The emulator stores its AVD under `~/.android/avd`; delete the `pbdrop`
  AVD with `avdmanager delete avd -n pbdrop` if you need a clean slate.