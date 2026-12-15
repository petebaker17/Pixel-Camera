# Pixel Camera 11.3 on Fairphone 4 and 5

This preview uses the same Pixel Camera 11.3 base and Fuji Custom Looks as the Pixel release. It recognises Fairphone 4 and 5 from Android's manufacturer and device fields. On both phones the preview passes the launch check, skips the optional Android 17 multi-camera results request and avoids an attempt to use Google's TPU. It enables the native GCam fallback for devices without a tuning profile while retaining the phone's own sensor metadata. The CPU preview selects GCam's CPU merge and finish backends to test whether the engine can start on phones without the AION buffer library. Camera2 stream combinations, native photo processing and Looks rendering still need testing on each phone.

On the Fairphone 4 running Android 15 (`FP4.QREL.15.20.0`), preview 1.1.14 reached the default tuning path for all four RAW camera entries. `Gcam_Create` still aborted when it could not load `lib_aion_buffer.so`. Capture remains blocked at native initialization on this build.

The stock APKM's `split_startup_jni_split_module.apk` contains the exact `libgcastartup.so` from the Fairphone 4 crash (GNU build ID `161e6b0761662560805cd94e575570a4`). The native constructor calls AION initialization at `0x32a4f24` with the required flag set, independently of the merge and finish backend selection. Preview 1.1.16 checks the stock library's SHA-256 and changes that call to use the constructor's existing optional mode. On the FP4, `Gcam_Create` then returned a camera engine and Java reported an `IllegalArgumentException` during `Gcam_AllSensorIdsUnique` validation. Both rear physical sensors had been classified as `kRearRegular`.

Preview 1.1.17 classifies the [FP4's physical Camera2 ID `2`](https://forum.fairphone.com/t/what-is-main-camera-id-3/83734) as `kRearUltrawide` in the converter used for static metadata, frame metadata and shot keys. The FP4 log confirms four distinct sensor roles and an engine that reaches Photo mode initialization. That build then hit an `IllegalAccessError` in the shared Fuji recipe integration. Preview 1.1.18 exposes the six helper methods called from outside the Custom Looks package and checks their access modifiers during the build.

Preview 1.1.19 moves the recipe frame-limit check ahead of the stock branch that overwrites the method receiver. The first logs with a live preview also show two output queues requesting 93 and 71 buffers against a 64-slot limit. Preview 1.1.25 bounds the affected RAW10 and YUV queues and the corresponding zero-shutter-lag history, while retaining the stock post-shutter burst planners for HDR+ and Night Sight.

Preview 1.1.19 gets past the burst planner and reaches viewfinder transaction setup. The FP4 log identifies a missing Pixel vendor tag for manual white balance factors. Preview 1.1.20 treats that tag as optional and skips the paired manual white balance requests when either key is absent. The bundle build also checks the edited startup and capture methods for register conflicts before writing the release file.

Preview 1.1.20 reaches camera request setup. On the FP4, HDRnet was enabled while the vendor Hybrid AE request key was absent, leaving the viewfinder black. Preview 1.1.21 makes the HDRnet flag depend on that key and uses the standard auto-exposure preset when the enhanced preset is requested without it.

Preview 1.1.21 starts the camera engine and receives frames on the FP4. The subsequent native crash comes from the OpenCL kernel cache warm-up. Preview 1.1.22 skips that background task on the FP4 and FP5, where the preview uses CPU merge and finish. It also uses the existing focal-length lookup when a logical camera reports its own ID in place of a physical camera ID.

The [Wichaya 8.1 v1.5](https://www.celsoazevedo.com/files/android/google-camera/dev-wichaya/f/dl5/) and [Shamim 8.8 v19](https://www.celsoazevedo.com/files/android/google-camera/dev-shamim/f/dl60/) ports keep their AION loader inside their own native engines and look for the vendor library on the device. Pixel Camera 11.3 expects hundreds of additional native methods beyond the exports of either port. Shamim's engine can treat AION as optional for some components, which is a reference for investigating a fallback within 11.3.

## Fairphone 4 log audit

### 1.1.27 capture and camcorder follow-up

The continuous 1.1.26 trace reaches the viewfinder and the HDR+ shutter path. On the rear logical camera it reports a rejected stream combination, then tries to plan a burst without a RAW metering frame or Pixel AE results. The captured batch and the subsequent single-frame retry both reach GCam without Bayer payloads. Night Sight also waits on missing metering frames. The new preview prefers a publicly exposed physical rear camera with matching optics and RAW output on FP4. Where that camera advertises `RAW_SENSOR`, the preview selects this unpacked Bayer format for both FrameServer and GCam metadata. It also removes the Pixel auxiliary metadata output on FP4 so the HAL has fewer surfaces to configure. GCam's existing RAW importer, exposure calculations, burst merge and finish stages process the resulting frames. This routing limits the default rear session to the selected lens.

The same trace starts the AVC and audio codec configuration in Video and Slow Motion. `ped.a` then attempts to build a request with a null lookahead EIS key before the camcorder can submit frames. Version 1.1.27 uses the existing empty request modifier when that vendor key is absent. The stock stabilization controls and codec setup remain available. Photo saving, Night Sight, recording, and front-camera recovery still need verification on the FP4.

### 1.1.28 zoom controls

Quick zoom uses the active Camera2 session's range and focal lengths. A session with a single optical stop shows a 2× digital shortcut when it supports that ratio. On FP4, the direct rear session can only zoom with the sensor it opens. Pixel Camera's manual-lens range conversion now maps a single-value input range to a finite zoom value. The `PixelCameraFairphone` log reports the active ID, supported range, and quick stops.

### 1.1.29 ultrawide in Photo

On FP4, **Ultrawide** appears beside the zoom controls when Camera2 exposes an independently openable rear ultrawide with JPEG, YUV, and RAW output. Tap **Wide** to return. Pixel Camera closes the old session and builds the new one from the chosen camera's sensor metadata and stream sizes. Both lenses use the existing GCam Bayer capture and processing path. If the ultrawide session fails to open, the app reports it and retries the wide sensor. The `PixelCameraFairphone` log records which rear camera Photo opens.

### 1.1.30 lenses in the stock Photo zoom row

The Photo zoom row derives the ultrawide stop from Camera2 focal lengths and sensor sizes and uses **1×** for the main lens. Tapping either stop opens the corresponding physical RAW session when the phone exposes both sensors directly. The stock zoom slider controls digital zoom on the active sensor. An existing logical multi-camera session handles its own lens transitions.

### Earlier preview builds

The startup traces and four longer device logs cover older preview builds through 1.1.24. The 1.1.26 build checks the patched 11.3 bytecode. Preview, file saving and image quality still need verification on the Fairphone itself.

| Observed issue | Source trace and handling |
| --- | --- |
| Black viewfinder, shutter reports that the camera is starting, then OneCamera retries fail | Earlier builds fail at the Fuji helper access check, burst planner verification, manual white-balance request, or Hybrid AE request. The patch checks helper access and DEX register types and uses Google's standard request when the HAL omits the Pixel vendor keys. Pixel manual white balance still uses its paired vendor keys where exposed. |
| Native OpenCL crash and missing AION buffer library | The audited ARM64 binary initializes AION in required mode at engine startup. The preview uses the same constructor's optional mode, Google's CPU merge and finish, and skips the separate crashing OpenCL warm-up. GCam still receives the phone's real RAW and sensor metadata. The logs show unavailable OpenCL libraries and an unknown Fairphone tuning code. Google’s generic tuning still applies pending a matching calibrated profile. |
| Face retouching aborts the process | The abort traces through `FaceBeautificationNative_createHandle` to the AION constructor. In 11.3, bits `0x2` and `0x4` select that backend. Version 1.1.26 keeps Google's basic retouch implementation and clears those bits for deblur and eye widening on FP4. Adaptive and preview retouch variants remain gated. |
| No previous metadata throughout low-light preview | `qtv` rejected consecutive timestamps roughly 100.52 ms apart because its interval was capped just below 100 ms. The FP4 window now covers the reported 8 fps floor with a small margin. The original motion calculation receives the paired frames. Empty buffers and frame-loss reports remain visible for diagnosis. |
| Out-of-range buffer counts, missing late buffers, photo and Night Sight failing to finish | The queue and history changes address demonstrated producer limits. Frames already lost by the driver, device disconnects, and unfinished captures require on-device verification. Panorama and Photo Sphere saved on the reported test and use different capture paths. |
| Front camera fails before its first frame | The vendor service reported `unknown device 1`, then the camera reported a device error. The app now revalidates the selected ID and any same-facing alternative against Camera2, including IDs still present in the public list. If the service exposes no usable front camera, the trace still needs device-side investigation. |
| Reported logical camera ID and an `8` zoom button | Physical-lens lookup uses the stock focal-length route when a result gives the logical ID. Fairphone quick stops use sensor focal lengths, sensor sizes and the active device's Camera2 zoom range. The digital range remains available through the native zoom control. |
| `eisTrackRegion` and OIS v4 keys missing | The guarded EIS region path still uses the vendor keys where supported. Rear sensors exposing `STATISTICS_OIS_SAMPLES` can now use Google's existing Camera2 OIS v2 estimator. The `geo_cal` asset serves a separate device-calibrated stabilization path. A missing file and absent matching calibration prevent validating that path on FP4. |
| Video and Motion Photo encoder configuration | The FP4 log shows Qualcomm HEVC configure failures in both Motion Photo encoder paths. Motion Photo uses the stock AVC path. Regular SDR video now uses AVC when the active camera advertises an AVC recording profile, and keeps the stock HEVC path for HEVC profiles and HDR. Slow motion resolves an advertised size and rate before constructing its capture session. |
| Settings crashes while opening or returning | Android 15 lacks the accessibility action accessed by the old bottom-sheet initializer, and lacks `BackEvent.getFrameTimeMillis()`. The patch removes the unused action lookup and uses the frame timestamp API where available. A setting-specific failure after these changes needs its own new trace. |
| Classic Chrome missing | Classic Chrome can be created under Custom Looks and then selected in the camera. The existing original and custom looks are retained. |
| Google services, models and optional features | The logs show Mars allowlist, Google certificate and C2PA enrollment failures, unavailable Wearable API and missing Camera Hub intents. These affect their own integrations. Some models already use Google's CPU TensorFlow Lite delegate. The Tensor delegate and Pixel-calibrated vendor paths still require the matching hardware or service. |
| Remaining vendor and UI diagnostics | Missing EEPROM white-balance calibration and incomplete HAL face metadata affect the inputs available to Google processing. The app uses the sensor metadata the HAL does return. Flash choices remain subject to camera capabilities. Layout, thermal listener, MIME inventory and log tag warnings continued alongside camera startup. Preview cancellation, dead handler callbacks and PixelCopy without a source appeared during failed starts or teardown. |

## MakerNote thumbnail crash

On the FP4 running Android 15, the crash trace reaches the HDR+ post-merge thumbnail code in `libgcastartup.so` at `0x6e802e0`. This code samples the merged RAW image to build a diagnostic MakerNote thumbnail. Preview 1.1.35 checks the RAW view's CPU address before calling the thumbnail generator. If the address is absent, the shot follows GCam's existing continuation for an omitted thumbnail. An addressable RAW view still follows the original thumbnail path. The guard leaves RAW merge, finishing, and gallery output on their existing paths.

## Fairphone 4 follow-up from the .44 log

Both recorded Photo shots delivered nine nonzero RAW10 frames to Google HDR+. The second shot's first JPEG probe was already black before rotation and Classic Chrome. The FP4 patch now passes the Camera2 RAW image plane through GCam's existing RAW view and lifetime callback without supplying the extra native hardware-buffer handle. FP4 cannot load Google's AION buffer library. The original HDR+ merge and finishing path still processes the frames. Confirm the result by opening saved photos with Original and Classic Chrome at 1× and 0.6×.

The OneCamera crash listed the same physical ID as both `WIDE` and `LOGICAL`. A direct rear session now records its actual lens role once. FP4's logical camera reports 1× as its minimum. Photo uses the stock pinch handler and zoom buttons to switch between the two exposed RAW cameras and carry the requested framing into the new session. Check both pinch directions and whether the session change causes a visible preview interruption.

On FP4 the existing on-device Magic Capture route backs Google's original shutter button. Test a short recording with networking off and check the saved clip and photos.

The log also shows repeated HAL stream configuration failures in Video, a Slow Motion profile selected at 30 fps, missing Google Photos and Wear integrations, and unavailable Tensor/OpenCL delegates. Video and high-speed profiles still need testing with the actual session output combination. The Android 15 log shows Google using software or OpenGL where its own fallback is available.

## Black Photo output in preview 1.1.45

The FP4's regular Photo shot on camera ID 0 reached the original HDR+ finish and returned `kRgba`. Pixel Camera's first JPEG probe, before rotation or Looks, sampled black. The `.45` RAW10 samples were near the sensor black level (mean 63–64, black level 63–64 out of 1023), while earlier `.44` shots had RAW means of 136–171 and also produced black JPEGs.

The `.44` and `.45` logs both contain a DMA-BUF heap failure with the same native stack. With the matching stock `libgcastartup.so` (build ID `161e6b0761662560805cd94e575570a4`), the stack resolves to `RunMergeCpu`, Sabre's `spatial_merge.cc`, and `GxpImageAllocator`. The allocator returns a null address when the Pixel DMA-BUF heap is unavailable. Preview 1.1.47 redirects Sabre's three merged output allocation calls to Google's aligned CPU `ImageSampleAllocator`. The camera still feeds the existing RAW path into the same merge and finish stages. Verify on the FP4 by taking a well-lit 1× shot with the Original Look and opening the saved JPEG.

## Continuous rear zoom on Fairphone 4

In stock Pixel Camera 11.3.038.1025013078.20, Photo's `knc` zoom command uses `sde` and `Choreographer` to ease the zoom ratio over successive frames. `vjr` applies Camera2 `CONTROL_ZOOM_RATIO` within the advertised logical camera range, and `qcu` reads the active physical camera ID. The logical capture session can stay open as the HAL switches sensors. The build also has support for attaching RAW streams to specific physical cameras.

The stock Fairphone Camera `v7.00.04.0007.8.0` selects rear `SAT` using the OEM camera type. Its `ZoomManager` defines a shared minimum ratio of `0.60241`, and `BackAutoSatMode` updates zoom through the existing session. `ZoomRequestTemplate` sets the float request `com.fp.camera.zoomRatio` and `SCALER_CROP_REGION`, and `BasePhotoModule` reads back the vendor ratio from the capture result. The FP4 `.44` log shows logical camera ID 3 with physical IDs 0 and 2 and a standard Android zoom range of 1× to 8×. Preview 1.1.46 probes the OEM request through the patched package. The production Photo handoff still uses the existing per-lens RAW sessions until testing identifies a logical stream configuration that supports the handoff and produces usable RAW for Google HDR+.

The 1.1.47 device log confirms visible HDR+ output from both physical lenses. Preview 1.1.48 gives the rear Photo buttons, ruler and pinch gesture one 0.6×–2× scale. It translates the current framing into the new lens's local request at the 1× crossover. Verify the crossover in both directions during one pinch and by dragging the ruler. The transition still depends on the FP4 starting the new RAW session.

Preview 1.1.49 can use Fairphone's single-session SAT control with Pixel Camera's original Photo zoom animator. **Test rear lens handoff and stabilization** tries the Photo combination observed in the FP4 log (1440×1080 preview, 1024×768 metering, and 4000×3000 RAW10). It verifies the request and reported zoom ratio, the active sensor through the sweep, and three timed RAW samples from both lenses. Point the camera at a well-lit scene during the test. If it reports that single-session Photo is enabled, reopen Photo and check both directions through 1× and saved JPEGs at the optical stops. Test results apply to the firmware on which they were collected. The report identifies which request or stream failed for the tested configuration. If the test passes and actual Photo session setup fails, the app clears the saved result and retries on the physical camera.

The 1.1.47 log measured about 35–57 seconds between HDR+ accepting a shot and returning the finished image, with overlapping shots in the queue. The first Look capture also encoded four extra full-resolution diagnostic JPEGs, adding roughly 0.7 seconds. Preview 1.1.48 removes those four encodes and keeps the real JPEG checks and recovery path. Google HDR+ and the selected Look still process the capture.

### FP4 rear Photo failures in the 15 December log

Photo opened physical camera IDs 0 and 2. The three shutter presses (wide, ultrawide, wide) each failed during the zero-shutter-lag payload stage. Google then attempted a single-frame HDR+ retry. All three retries remained in `add_payload_frames`, with the oldest still there after 42 seconds. There was no final image in the log.

The single-frame retry can throw while processing a short payload after it has started a native shot. Preview 1.1.50 routes that FP4 failure through Google's existing shot-abort path so it releases the shot before closing the Java frames. It also accepts previous metadata up to 160 ms old in the existing motion estimator. The ultrawide trace shows consecutive frames about 130–150 ms apart, beyond the previous 130 ms limit. These changes still need capture verification on the phone.

The trace also shows Camera2 buffer loss during session changes, viewfinder surface errors, and unavailable stabilization calibration and Tensor delegates. C2PA enrollment, Mars allowlisting, Wear and Camera Hub reported separate integration errors. The trace covers rear Photo and does not include a single-session SAT test result or a usable JPEG.

### Preview 1.1.51 capture and front-camera follow-up

The second FP4 trace still reached the empty ZSL payload and stalled the single-frame HDR+ retry. On the same rear capture, the output distributor received 1440×1080 PRIVATE preview timestamps about 6,165.8 seconds behind Camera2 metadata timestamps. RAW10 and YUV timestamps were in the sensor clock domain and the later buffers were one or two frames newer. The preview now uses the measured elapsed-versus-monotonic offset when matching PRIVATE frames to metadata, with Google's existing timestamp tolerance. It records the number of RAW frames reaching the HDR+ payload builder when diagnostics are enabled.

The front switch configured camera ID 1 with 2880×2156 RAW10, then lost buffers on all three outputs before the first viewfinder frame. The retry hit a camera-service error during flush. The app then attempted to restore the rear view on logical ID 3, which the service reported as unknown. The preview uses the front camera's unpacked Bayer output when Camera2 advertises it and remembers the physical wide route for rear recovery. These changes need on-device verification. The capture failure log now includes the Camera2 reason code to distinguish a failed request from a flushed one.

## Install and test

1. Download `pixel-camera-fairphone-preview.mpp` from a [Fairphone 4 and 5 prerelease](https://github.com/petebaker17/Pixel-Camera/releases) and add it as a **local** Morphe source. Select the preview as the source for this patching run.
2. Patch the [complete stock Pixel Camera 11.3.038.1025013078.20 APKM](https://www.apkmirror.com/apk/google-inc/camera/pixel-camera-11-3-038-1025013078-20-release/). Morphe lists it as **Pixel Camera 11.3 Custom Looks Beta** and displays the upstream Android 17 description. The preview produces an APK with Android 15-compatible install metadata. Install Morphe's output.
3. Open the patched app, grant camera permission, and use **Photo** at **1×**. Confirm you have a live preview, then take a picture and check that its JPEG opens in the gallery.
4. In **Settings → Advanced → Custom Looks**, add **Classic Chrome** or **ETERNA**. Select it in Photo and check both the viewfinder and a saved JPEG. Test the front camera or ultrawide after the main camera works, if the phone exposes that camera to the app.

## Camera tests and reports

Open **Settings → Diagnostics** in the Fairphone preview. If Camera crashes before Settings opens, launch **Camera diagnostics** from the app drawer. The first camera permission request offers optional local collection of startup checkpoints and stabilization results. You can change this later with **Collect camera diagnostics**.

**Run camera test** exercises Photo, Video, available lens switches, and exposed modes through Pixel Camera's existing controls. It checks for fresh Camera2 results and a saved MediaStore item for automated captures. The test saves real photos and short clips to the gallery. Place the phone in front of a test scene, and keep Camera in the foreground while it runs. Some modes, including Panorama and Photo Sphere, report a preview check because a completed capture needs movement. Settings checks open the native screen and option picker. The report retains the last step if Camera closes.

**Test rear lens handoff and stabilization** tests 1× → 0.6× → 1× in one Camera2 session when the logical camera exposes a suitable zoom request. Point the phone at a well-lit scene. The report records the active sensor, preview frame timing, and RAW samples at each optical stop when the HAL accepts the stream combination. This test saves no photos.

Use **Copy report** or **Share report** to review and send the report. **Open GitHub issues** opens a new issue form where you can paste the report you copied. Nothing is uploaded by the test.

## Phone-only crash reports

With preview 1.1.15 or later, reproduce the crash and open **Camera diagnostics** from the app drawer. It starts in its own process, so it can display Android's latest report even if the camera shuts down immediately. Read the report, then use **Copy report** or **Share report**. The report stays on the phone until you choose a destination. Use a private destination if you want to keep it restricted to your collaborators.

The report includes the model, Android API level, preview version, and camera initialization state when available. A `stage=ready` checkpoint means `Gcam_Create` returned a camera engine. On Android 12 and later, the report also reads the crashing thread's native library names, relative addresses and build IDs if Android retained the trace.

For earlier builds, or failures where the app stays open, ADB can capture the preview's local diagnostics and the crash buffer.

```sh
adb logcat -d -s PixelCameraFairphone
adb logcat -b crash -d -t 100
```

The diagnostic tag reports the device, Android SDK level, camera ID and facing, Camera2 hardware level, capabilities, and advertised JPEG, YUV and RAW formats. Starting with the native diagnostics preview, it also shows the number and roles of the sensor metadata entries passed to `Gcam_Create`. If initialization fails, include those lines and nearby native GCam messages. A zero count means the capture engine received no eligible RAW camera metadata. The original Fairphone 5 preview uses the older `PixelCameraFP5` tag.

To build the preview locally, follow the [Fuji bundle build](FUJI_RECIPES.md#build-and-install) and pass `--fairphone --kotlin-lib /path/to/kotlinc/lib` with the [Kotlin 2.4.0 compiler](https://github.com/JetBrains/kotlin/releases/tag/v2.4.0). The preview's GitHub prerelease is separate from the main Morphe update source.
