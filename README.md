# GCam Kotlin — Hybrid Port

A Kotlin / Jetpack Compose Android camera application with an initial native Camera2 capture path.

## Current milestone

- Android Studio / Gradle project using Kotlin and Jetpack Compose.
- GCam-inspired viewfinder layout: top controls, zoom chips, mode selector, shutter and camera switch.
- Camera2 live preview, front/back selection, digital zoom and JPEG saving to `DCIM/GCam Kotlin`.
- GitHub Actions debug APK workflow.
- Optional native processor loading seam for a separately licensed JNI implementation.

## Migration boundary

The linked GCam 8.7 repository is an apktool-decoded application: its app implementation is primarily DEX/smali plus resources and private native libraries, not a Kotlin source project. Its decoded XML layouts were inspected to understand the screen hierarchy, but copying the decoded Google application, encrypted model assets or private native binaries into this app would not create a working Kotlin integration. Those libraries depend on GCam's internal JNI classes, dependencies, ABI and runtime assumptions.

This repository recreates the camera shell natively and keeps computational processing modular. The current Camera2 path captures standard JPEGs. HDR+, Night Sight, Portrait segmentation, video recording, Google-specific computational processing, and pixel-perfect GCam UI parity are **not implemented yet**. Night Sight / Portrait / Video are UI placeholders, not claims that those capture pipelines are active.

## Build

GitHub Actions runs:

```bash
gradle --no-daemon :app:assembleDebug
```

The generated APK is uploaded as the `GCam-Kotlin-debug` workflow artifact.

## Package

`com.sushil.gcamclone`

## Next stages

1. Match original GCam 8.7 control spacing and appearance against reference screenshots on the target device.
2. Add physical multi-camera lens discovery and lens switching.
3. Add video recording with Camera2 + MediaRecorder/MediaCodec.
4. Implement independently testable HDR / multi-frame / portrait processing modules.
5. Integrate native processing only where a compatible, legally usable library and documented JNI interface are available.

Independent project; not affiliated with Google.
