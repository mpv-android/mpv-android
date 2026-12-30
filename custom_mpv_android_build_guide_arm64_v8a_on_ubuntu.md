# Building Custom `mpv-android` (`arm64-v8a`) on Ubuntu

This document details the environment setup, upstream script fixes, native cross-compilation steps, and fast Kotlin/UI iteration workflow used to build this custom fork of `mpv-android` for `arm64-v8a` devices (such as the LG K62).

---

## 1. Prerequisites & System Toolchain Setup

Ubuntu's default `apt` repositories ship an older version of Meson and enforce PEP 668 (`externally-managed-environment`) on global `pip` installs, while Gradle requires a full JDK (`javac`) rather than a standalone JRE.

### 1.1 Install JDK 21 and Python `venv`
Ensure the full JDK (with `javac`) and `python3-venv` are installed:

```bash
sudo apt update
sudo apt install -y openjdk-21-jdk python3-venv
```

### 1.2 Install Modern Meson (`>= 1.11.0`) in an Isolated `venv`
`fontconfig` and other native dependencies require Meson `>= 1.11.0`, whereas Ubuntu's `apt` package provides `1.3.2`. Create a dedicated virtual environment for Meson:

```bash
python3 -m venv "$HOME/.venvs/meson"
"$HOME/.venvs/meson/bin/pip" install -U pip meson
```

Verify the isolated binary version:

```bash
"$HOME/.venvs/meson/bin/meson" --version
```

### 1.3 Configure Shell Environment Variables
Before running any build commands, ensure your `venv` `bin` directory precedes `/usr/bin` in `PATH` and that `JAVA_HOME` points to the JDK containing `javac`:

```bash
export PATH="$HOME/.venvs/meson/bin:$PATH"
export JAVA_HOME="$(dirname "$(dirname "$(readlink -f "$(which javac)")")")"
```

*(Tip: You can save those two `export` lines into `buildscripts/env.sh` and run `source ./env.sh` whenever opening a new build terminal.)*

---

## 2. Native Build Fixes (`arm64`)

### 2.1 Enable `-fPIC` in `mbedtls`
On `aarch64`, `ld.lld` refuses to link non-position-independent static archives (`libmbedcrypto.a`, `libmbedx509.a`, `libmbedtls.a`) into `libmpv.so`, failing with `relocation ... cannot be used against symbol ...; recompile with -fPIC`.

In `buildscripts/scripts/mbedtls.sh`, add `'CFLAGS=-fPIC'` to the `opts` array:

```bash
opts=(
        # prevent linking with -lpthread, which does not exist on Android
        'THREADING=bionic'
        'CFLAGS=-fPIC'
)
```

If `mbedtls` was previously compiled without `-fPIC`, remove the old static archives and rebuild `mbedtls` cleanly before linking `libmpv.so`:

```bash
cd buildscripts
rm -f prefix/arm64/usr/local/lib/libmbed*.a
./buildall.sh --arch arm64 mbedtls
```

### 2.2 Clear Stale Meson Build Caches (If Upgrading Meson)
If a previous build was interrupted while using an older Meson version, Meson will fail with `Build data file ... references functions or classes that don't exist`. Wipe all cached `_build_arm64` directories so dependencies reconfigure cleanly:

```bash
rm -rf buildscripts/deps/*/_build_arm64
```

---

## 3. Full Native Cross-Compilation & APK Packaging

With the environment exported and `mbedtls` patched, run `buildall.sh` from `buildscripts/` without a positional sub-target. This compiles all native C/C++ dependencies (`ffmpeg`, `dav1d`, `freetype`, `harfbuzz`, `fontconfig`, `libass`, `libplacebo`, `curl`, `mpv`), copies `libmpv.so` and `libplayer.so` into `app/src/main/jniLibs/arm64-v8a/`, and invokes Gradle to package the debug APKs:

```bash
cd buildscripts
./buildall.sh --arch arm64
```

### Build Outputs
Because `app/build.gradle` enables ABI splits (`splits.abi` with `universalApk true`), Gradle produces two APK files under `app/build/outputs/apk/default/debug/`:
* `app-default-arm64-v8a-debug.apk` — Targeted package for `arm64-v8a` devices (recommended for installation).
* `app-default-universal-debug.apk` — Universal fallback APK containing all built ABIs.
* `output-metadata.json` — Gradle build manifest (not needed on the device).

### Sanity Check Before Installing
Verify that the native `arm64-v8a` shared libraries were properly bundled into the APK (an APK missing `.so` files will install normally but crash immediately when opening any stream or media file):

```bash
ls -lh app/build/outputs/apk/default/debug/app-default-arm64-v8a-debug.apk
unzip -l app/build/outputs/apk/default/debug/app-default-arm64-v8a-debug.apk | grep "lib/arm64-v8a/"
```

---

## 4. Fast Iteration for UI & Kotlin Changes

Once `./buildall.sh --arch arm64` has populated `app/src/main/jniLibs/arm64-v8a/` with the compiled `.so` binaries, you do **not** need to re-run `buildall.sh` when modifying Kotlin UI code (such as `BookmarkStore.kt`, `BookmarkUi.kt`, or `MainScreenFragment.kt`).

Run Gradle directly from the repository root for fast incremental builds:

```bash
export JAVA_HOME="$(dirname "$(dirname "$(readlink -f "$(which javac)")")")"
./gradlew :app:assembleDefaultDebug
```

*(Note: If Gradle caches a stale JRE path after a JDK change, run `./gradlew --stop` and append `--no-configuration-cache` once.)*

---

## 5. Deploying to Device via KDE Connect

Push the `arm64-v8a` APK directly to your phone over the local network:

```bash
kdeconnect-cli --name "<Device_Name>" --share app/build/outputs/apk/default/debug/app-default-arm64-v8a-debug.apk
```

*(If an official release of `mpv-android` is already installed on the device, uninstall it first to avoid package signing key conflicts—or build the `allstorage` flavor if separate package coexistence is configured.)*