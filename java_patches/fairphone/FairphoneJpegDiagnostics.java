package com.google.android.patch.cameralooks;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;

public final class FairphoneJpegDiagnostics {
    private static final String TAG = "PixelCameraFairphone";
    private static final int BLACK = 0;
    private static final int VISIBLE = 1;
    private static final int INDETERMINATE = -1;

    private FairphoneJpegDiagnostics() {}

    public static boolean isBlackLookCopy(byte[] jpeg) {
        boolean black = FairphoneCompatibility.isSupportedDevice() && inspect(jpeg) == BLACK;
        if (black) Log.w(TAG, "Look JPEG sampled black. Checking the original HDR+ image.");
        return black;
    }

    public static boolean hasVisibleOriginal(byte[] jpeg) {
        int result = inspect(jpeg);
        if (result == VISIBLE) {
            Log.i(TAG, "Kept the original HDR+ JPEG because the Look JPEG sampled black.");
            return true;
        }
        Log.w(TAG, result == BLACK ? "The original HDR+ JPEG also sampled black."
                : "The original HDR+ JPEG check was inconclusive.");
        return false;
    }

    public static void copyFailed() {
        Log.w(TAG, "GCam could not copy the RGB image for Looks. Encoding the original HDR+ image.");
    }

    public static void observe(byte[] jpeg) {
        if (FairphoneDiagnosticsConsent.enabled() && inspect(jpeg) == BLACK) {
            Log.w(TAG, "The JPEG passed to Pixel Camera's save pipeline sampled black.");
        }
    }

    private static int inspect(byte[] jpeg) {
        if (jpeg == null || jpeg.length == 0) return INDETERMINATE;
        Bitmap bitmap = null;
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, options);
            if (options.outWidth <= 0 || options.outHeight <= 0) return INDETERMINATE;
            int longest = Math.max(options.outWidth, options.outHeight);
            options.inJustDecodeBounds = false;
            options.inSampleSize = Integer.highestOneBit(Math.max(1, longest / 128));
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            bitmap = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, options);
            if (bitmap == null) return INDETERMINATE;

            int width = bitmap.getWidth();
            int height = bitmap.getHeight();
            int[] row = new int[width];
            int brightest = 0;
            int visible = 0;
            for (int y = 0; y < height; y++) {
                bitmap.getPixels(row, 0, width, 0, y, width, 1);
                for (int pixel : row) {
                    int peak = Math.max((pixel >> 16) & 255, Math.max((pixel >> 8) & 255, pixel & 255));
                    brightest = Math.max(brightest, peak);
                    if (peak >= 16) visible++;
                }
            }
            if (brightest <= 2) return BLACK;
            return visible >= Math.max(1, width * height / 100) ? VISIBLE : INDETERMINATE;
        } catch (RuntimeException exception) {
            return INDETERMINATE;
        } finally {
            if (bitmap != null) bitmap.recycle();
        }
    }
}
