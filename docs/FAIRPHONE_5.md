# Pixel Camera 11.3 on Fairphone 5

This preview uses the same Pixel Camera 11.3 base and Fuji Custom Looks as the Pixel release. It recognises a Fairphone 5 from Android's manufacturer and device fields. The Fairphone path passes the launch check, skips the optional Android 17 multi-camera results request and avoids an attempt to use Google's TPU. It keeps the existing camera pipeline and software Looks path. Camera2 stream combinations, native photo processing and Looks rendering still need a test on actual hardware.

## Install and test

1. Download `pixel-camera-fairphone-5-preview.mpp` from a [Fairphone 5 prerelease](https://github.com/petebaker17/Pixel-Camera/releases) and add it as a **local** Morphe source. Select the preview as the source for this patching run.
2. Patch the [complete stock Pixel Camera 11.3.038.1025013078.20 APKM](https://www.apkmirror.com/apk/google-inc/camera/pixel-camera-11-3-038-1025013078-20-release/). The patch in the bundle is still named **Pixel Camera 11.3 Custom Looks Beta**. Install Morphe's output.
3. Open the patched app, grant camera permission, and use **Photo** at **1×**. Confirm you have a live preview, then take a picture and check that its JPEG opens in the gallery.
4. In **Settings → Advanced → Custom Looks**, add **Classic Chrome** or **ETERNA**. Select it in Photo and check both the viewfinder and a saved JPEG. Test the front camera or ultrawide after the main camera works.

If the preview, shutter or gallery fails, report the Android version and how far the test got. If ADB is available, capture the preview's local diagnostic messages and the Java crash buffer after reproducing the issue.

```sh
adb logcat -d -s PixelCameraFP5
adb logcat -b crash -d -t 100
```

The diagnostic tag reports Android SDK level, camera facing, Camera2 hardware level, capabilities, and advertised JPEG, YUV and RAW formats. These advertised formats help narrow down a failure. A successful capture also depends on the camera accepting the app's combination of streams.

To build the preview locally, follow the [Fuji bundle build](FUJI_RECIPES.md#build-and-install) and pass `--fairphone-5`. The preview's GitHub prerelease is separate from the main Morphe update source.
