package com.google.android.patch.cameralooks;

import android.graphics.ImageFormat;
import android.os.Build;

/** Camera pipeline limits observed on the Fairphone 4. */
public final class CameraCompatibility {
    private static final boolean FAIRPHONE_4 =
            "Fairphone".equalsIgnoreCase(Build.MANUFACTURER) && "FP4".equalsIgnoreCase(Build.DEVICE);
    private static final int FP4_BUFFER_SLOTS = 64;
    private static final int FP4_CAMERA_BUFFERS = 41;

    private CameraCompatibility() {}

    public static boolean preferAvc() {
        return FAIRPHONE_4;
    }

    public static int imageReaderCapacity(int format, int requested) {
        if (FAIRPHONE_4 && (format == ImageFormat.YUV_420_888 || format == ImageFormat.RAW10)) {
            return Math.min(requested, FP4_BUFFER_SLOTS - FP4_CAMERA_BUFFERS);
        }
        return requested;
    }
}
