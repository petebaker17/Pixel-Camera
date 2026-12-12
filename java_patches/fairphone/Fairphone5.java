package com.google.android.patch.cameralooks;

import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.os.Build;
import android.util.Log;

import java.util.Arrays;

public final class Fairphone5 {
    private static final String TAG = "PixelCameraFP5";

    private Fairphone5() {}

    public static boolean isFairphone5() {
        return "Fairphone".equalsIgnoreCase(Build.MANUFACTURER)
                && "FP5".equalsIgnoreCase(Build.DEVICE);
    }

    public static boolean allowLaunch() {
        boolean fairphone5 = isFairphone5();
        if (fairphone5) {
            Log.i(TAG, "Fairphone 5 camera compatibility enabled, SDK " + Build.VERSION.SDK_INT);
        }
        return fairphone5;
    }

    public static void logCamera(CameraCharacteristics camera) {
        if (!isFairphone5()) return;

        try {
            StreamConfigurationMap streams = camera.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Log.i(TAG, "Camera2 facing=" + camera.get(CameraCharacteristics.LENS_FACING)
                    + " level=" + camera.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
                    + " capabilities=" + Arrays.toString(camera.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES))
                    + " jpeg=" + supports(streams, ImageFormat.JPEG)
                    + " yuv=" + supports(streams, ImageFormat.YUV_420_888)
                    + " raw=" + supports(streams, ImageFormat.RAW_SENSOR));
        } catch (RuntimeException exception) {
            Log.w(TAG, "Camera2 capability probe failed", exception);
        }
    }

    private static boolean supports(StreamConfigurationMap streams, int format) {
        return streams != null && streams.isOutputSupportedFor(format);
    }
}
