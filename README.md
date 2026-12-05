# MRPL for Android

[![Build Status](https://github.com/malkbaty7-sketch/MRPL-android/actions/workflows/build.yml/badge.svg)](https://github.com/malkbaty7-sketch/MRPL-android/actions/workflows/build.yml)

MRPL is a video and audio player for Android based on [libmpv](https://github.com/mpv-player/mpv).
It is a fork of [mpv-android](https://github.com/mpv-android/mpv-android) with its own branding,
an Arabic interface and further improvements.

## Features

* Hardware and software video decoding
* Gesture-based seeking, volume/brightness control and more
* libass support for styled subtitles
* Secondary (or dual) subtitle support
* High-quality rendering with advanced settings (scalers, debanding, interpolation, ...)
* Play network streams with the "Open URL" function
* Background playback, Picture-in-Picture, keyboard input supported
* Full Arabic localization (25 locales in total)

### Library?

MRPL is **not** a library/module (AAR) you can import into your app.

If you'd like to use libmpv in your app you can use our code as inspiration.
The important parts are [`MPVLib`](app/src/main/java/is/xyz/mpv/MPVLib.kt), [`BaseMPVView`](app/src/main/java/is/xyz/mpv/BaseMPVView.kt) and the [native code](app/src/main/jni/).
Native code is built by [these scripts](buildscripts/).

## Downloads

Release builds are published in the [Releases section](https://github.com/malkbaty7-sketch/MRPL-android/releases).

**Note**: Android TV is supported. Install the APK manually since the fork is not distributed
through Google Play or F-Droid.

## Building from source

Take a look at the [README](buildscripts/README.md) inside the `buildscripts` directory.
Note that the native libraries (`libmpv`, FFmpeg, ...) are not part of this repository, so a full
build requires running `buildscripts/buildall.sh` first.

Some other documentation can be found in the [`docs`](docs/index.html) directory.
