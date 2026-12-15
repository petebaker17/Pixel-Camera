package com.google.android.patch.cameralooks;

import android.app.ActivityManager;
import android.app.Application;
import android.app.BackgroundServiceStartNotAllowedException;
import android.content.Context;
import android.content.Intent;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.os.Build;
import android.util.Log;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.ConcurrentSkipListMap;

public final class FairphoneCompatibility {
    private static final String TAG = "PixelCameraFairphone";
    private static final String DIAGNOSTICS_PROCESS = ":camera_diagnostics";
    private static final ConcurrentSkipListMap<String, String> CAMERAS = new ConcurrentSkipListMap<>();
    private static final boolean FAIRPHONE = "Fairphone".equalsIgnoreCase(Build.MANUFACTURER);
    private static final boolean FP4 = FAIRPHONE && "FP4".equalsIgnoreCase(Build.DEVICE);
    private static final boolean FP5 = FAIRPHONE && "FP5".equalsIgnoreCase(Build.DEVICE);
    private static final boolean SUPPORTED_DEVICE = FP4 || FP5;
    private static volatile ActivityManager activityManager;

    private FairphoneCompatibility() {}

    public static boolean isSupportedDevice() {
        return SUPPORTED_DEVICE;
    }

    public static boolean isFairphone5() {
        return FP5;
    }

    public static boolean isFairphone4() {
        return FP4;
    }

    public static long previewClockOffset(long elapsedMinusMonotonic) {
        // A small separation can be indistinguishable from queued frames.
        return FP4 && elapsedMinusMonotonic >= 1_000_000_000L ? elapsedMinusMonotonic : 0;
    }

    public static long previewTimestamp(long resultNanos, long imageNanos, long clockOffset) {
        // Match in the sensor time domain using the measured clock offset.
        // The normal matcher still checks whether the frames actually pair.
        if (clockOffset > 0 && resultNanos - imageNanos > clockOffset / 2) {
            return imageNanos + clockOffset;
        }
        return imageNanos;
    }

    public static boolean usePlaneBackedRaw() {
        return FP4;
    }

    public static boolean localMagicCaptureOnly() {
        return FP4;
    }

    public static boolean enableLocalMagicCaptureFlag(String name) {
        return localMagicCaptureOnly() && ("camera.comice_enabled".equals(name)
                || "camera.comice_enabled_switch".equals(name)
                || "camera.comice_aurora_shutter_button_enabled".equals(name));
    }

    public static void logMergeProcessor(Object processor) {
        if (SUPPORTED_DEVICE) Log.i(TAG, "Google HDR+ merge processor " + processor);
    }

    public static boolean allowFinishModel(boolean enabled) {
        return enabled && !FP4;
    }

    public static boolean initializeDiagnostics(Context context) {
        String process = Application.getProcessName();
        if (process.equals(context.getPackageName() + DIAGNOSTICS_PROCESS)) return true;
        if (SUPPORTED_DEVICE && process.equals(context.getPackageName())) {
            activityManager = context.getSystemService(ActivityManager.class);
            FairphoneLogicalZoom.initialize(context);
            FairphoneDiagnosticsConsent.refresh(context);
            FairphoneStabilization.initialize(context);
            FairphoneHdrCaptureDiagnostics.initialize(context);
            FairphoneCameraSweep.initialize((Application) context);
        }
        return false;
    }

    public static boolean allowLaunch() {
        if (SUPPORTED_DEVICE) {
            Log.i(TAG, "Camera compatibility enabled on " + Build.DEVICE + ", SDK " + Build.VERSION.SDK_INT);
        }
        return SUPPORTED_DEVICE;
    }

    public static void startKeepAliveService(Context context, Intent intent) {
        try {
            context.startService(intent);
        } catch (BackgroundServiceStartNotAllowedException exception) {
            if (!SUPPORTED_DEVICE) throw exception;
            Log.i(TAG, "Android denied optional camera prewarm while the app was in the background");
        }
    }

    public static void logCamera(CameraCharacteristics camera, String cameraId) {
        if (!SUPPORTED_DEVICE) return;

        try {
            StreamConfigurationMap streams = camera.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Integer facing = camera.get(CameraCharacteristics.LENS_FACING);
            Integer level = camera.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL);
            boolean jpeg = supports(streams, ImageFormat.JPEG);
            boolean yuv = supports(streams, ImageFormat.YUV_420_888);
            boolean raw = supports(streams, ImageFormat.RAW_SENSOR);
            Log.i(TAG, "Camera2 id=" + cameraId + " facing=" + facing + " level=" + level
                    + " capabilities=" + Arrays.toString(camera.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES))
                    + " jpeg=" + jpeg + " yuv=" + yuv + " raw=" + raw);
            if (cameraId.matches("[0-9]{1,3}")) {
                String formats = (jpeg ? "J" : "") + (yuv ? "Y" : "") + (raw ? "R" : "");
                CAMERAS.put(cameraId, cameraId + "/" + (facing == null ? -1 : facing)
                        + "/" + (level == null ? -1 : level) + "/" + formats);
            }
        } catch (RuntimeException exception) {
            Log.w(TAG, "Camera2 capability probe failed", exception);
        }
    }

    public static void logGcamMetadataCount(long count) {
        Log.i(TAG, "Gcam_Create input has " + count + " sensor metadata entries");
        recordGcamState(count, "enter");
    }

    public static void gcamCreated(long count) {
        if (!SUPPORTED_DEVICE) return;
        Log.i(TAG, "Gcam_Create returned a camera engine");
        recordGcamState(count, "ready");
    }

    private static void recordGcamState(long count, String stage) {
        if (!FairphoneDiagnosticsConsent.enabled()) return;
        StringBuilder state = new StringBuilder("fp1 Gcam_Create=" + count + " stage=" + stage);
        for (String camera : CAMERAS.values()) {
            if (state.length() + camera.length() + 1 > 128) break;
            state.append(' ').append(camera);
        }
        recordProcessCheckpoint(state.toString());
    }

    static void recordProcessCheckpoint(String checkpoint) {
        ActivityManager manager = activityManager;
        if (manager == null || !FairphoneDiagnosticsConsent.enabled()) return;
        try {
            manager.setProcessStateSummary(checkpoint.getBytes(StandardCharsets.US_ASCII));
        } catch (RuntimeException exception) {
            Log.w(TAG, "Could not record the GCam process checkpoint");
        }
    }

    public static void logGcamSensor(int index, String sensor, String facing) {
        Log.i(TAG, "Gcam_Create sensor " + index + " role=" + sensor + " facing=" + facing);
    }

    public static void logMissingPhaseDetectionOutput(String cameraId, int format) {
        Log.i(TAG, "Camera2 ID " + cameraId + " has no phase-detection output for format 0x"
                + Integer.toHexString(format));
    }

    public static IllegalStateException gcamCreationFailed(long count) {
        String message = count == 0
                ? "Gcam_Create received no RAW-capable camera metadata"
                : "Gcam_Create failed with " + count + " RAW camera metadata entries";
        recordGcamState(count, "failed");
        Log.e(TAG, message);
        return new IllegalStateException(message);
    }

    private static boolean supports(StreamConfigurationMap streams, int format) {
        return streams != null && streams.isOutputSupportedFor(format);
    }
}
