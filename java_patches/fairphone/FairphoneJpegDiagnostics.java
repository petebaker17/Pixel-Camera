package com.google.android.patch.cameralooks;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.hardware.HardwareBuffer;
import android.util.Log;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class FairphoneJpegDiagnostics {
    private static final String TAG = "PixelCameraFairphone";
    private static final int BLACK = 0;
    private static final int VISIBLE = 1;
    private static final int INDETERMINATE = -1;
    private static final int UNREADABLE = -2;
    private static final int MAX_RGB_TRACES = 6;
    private static final Set<String> TRACED_LOOKS = new HashSet<>();
    private static final Set<String> PREVIEW_OUTCOMES = ConcurrentHashMap.newKeySet();
    private static final Set<Integer> TRACED_MERGES = new HashSet<>();

    private FairphoneJpegDiagnostics() {}

    public static synchronized int startRgbTrace(String route, float[] settings) {
        if (!FairphoneDiagnosticsConsent.enabled() || TRACED_LOOKS.size() >= MAX_RGB_TRACES) return 0;
        int look = (int) settings[0];
        if (!TRACED_LOOKS.add(route + ":" + look)) return 0;
        int trace = TRACED_LOOKS.size();
        FairphoneHdrCaptureDiagnostics.detail("Look JPEG trace " + trace + " route=" + route + " lookId=" + look
                + " sharpness=" + settings[8] + " grain=" + settings[9] + " denoise=" + (int) settings[15]);
        return trace;
    }

    public static void rgbStage(int trace, String stage, byte[] jpeg) {
        if (trace == 0) return;
        String result = switch (inspect(jpeg)) {
            case BLACK -> "black";
            case VISIBLE -> "visible";
            case UNREADABLE -> "unreadable";
            default -> "dim";
        };
        String detail = " stage=" + stage + " result=" + result + " bytes=" + (jpeg == null ? 0 : jpeg.length);
        if (trace < 0) FairphoneHdrCaptureDiagnostics.detail("HDR+ shot=" + (-1 - trace) + detail);
        else FairphoneHdrCaptureDiagnostics.detail("Look JPEG trace " + trace + detail);
    }

    public static void rgbError(int trace, String stage, Throwable error) {
        String detail = " stage=" + stage + " error=" + error.getClass().getSimpleName();
        if (trace < 0) FairphoneHdrCaptureDiagnostics.detail("HDR+ shot=" + (-1 - trace) + detail);
        else if (trace > 0) FairphoneHdrCaptureDiagnostics.detail("Look JPEG trace " + trace + detail);
    }

    public static void rgbUnmapped(int trace, String stage) {
        String checkpoint = trace < 0 ? "HDR+ shot=" + (-1 - trace) : "Look JPEG trace " + trace;
        FairphoneHdrCaptureDiagnostics.detail(checkpoint + " stage=" + stage + " result=unmapped-view");
    }

    public static synchronized int startMergedTrace(int shot) {
        if (shot < 0 || !FairphoneDiagnosticsConsent.enabled() || TRACED_MERGES.size() >= MAX_RGB_TRACES
                || !TRACED_MERGES.add(shot)) return 0;
        return -1 - shot;
    }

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
        Log.w(TAG, "The processed Look JPEG could not be produced. Encoding the original HDR+ image.");
    }

    public static void deferRotation() {
        Log.w(TAG, "The native RGB rotation failed. Keeping the HDR+ source for rotation during JPEG encoding.");
    }

    public static void previewLook(int look, HardwareBuffer source, HardwareBuffer result) {
        if (look < 100 || !FairphoneDiagnosticsConsent.enabled()) return;
        String output = result == null ? "retry" : result == source ? "source" : "graded-buffer";
        if (PREVIEW_OUTCOMES.add(look + ":" + output)) {
            FairphoneHdrCaptureDiagnostics.detail("Preview Look " + look + " output=" + output);
        }
    }

    public static void previewPresented(int look, HardwareBuffer source, HardwareBuffer displayed, boolean accepted) {
        if (look < 100 || !FairphoneDiagnosticsConsent.enabled()) return;
        String buffer = source == displayed ? "source" : "graded";
        String outcome = " submitted=" + buffer + " surfaceAccepted=" + accepted;
        if (PREVIEW_OUTCOMES.add(look + outcome)) {
            FairphoneHdrCaptureDiagnostics.detail("Preview Look " + look + outcome);
        }
    }

    public static void observe(String route, byte[] jpeg) {
        if (FairphoneDiagnosticsConsent.enabled() && inspect(jpeg) == BLACK) {
            Log.w(TAG, "The " + route + " JPEG passed to Pixel Camera's save pipeline sampled black.");
        }
    }

    private static int inspect(byte[] jpeg) {
        if (jpeg == null || jpeg.length == 0) return UNREADABLE;
        Bitmap bitmap = null;
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, options);
            if (options.outWidth <= 0 || options.outHeight <= 0) return UNREADABLE;
            int longest = Math.max(options.outWidth, options.outHeight);
            options.inJustDecodeBounds = false;
            options.inSampleSize = Integer.highestOneBit(Math.max(1, longest / 128));
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            bitmap = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, options);
            if (bitmap == null) return UNREADABLE;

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
        } catch (RuntimeException | OutOfMemoryError exception) {
            return UNREADABLE;
        } finally {
            if (bitmap != null) bitmap.recycle();
        }
    }
}
