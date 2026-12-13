package com.google.android.patch.cameralooks;

import android.content.Context;
import android.graphics.Rect;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.os.Build;
import android.util.AtomicFile;
import android.util.Log;
import android.util.Range;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Translates Pixel Photo's logical zoom request to the FP4 SAT camera interface. */
public final class FairphoneLogicalZoom {
    static final String VENDOR_ZOOM = "com.fp.camera.zoomRatio";
    static final float MIN_ZOOM = .60241f; // Fairphone Camera's ZoomManager.SAT_MIN_ZOOM.
    static final float MAX_ZOOM = 2f;
    private static final String TAG = "PixelCameraFairphone";
    private static final String CHECK_VERSION = "1";
    private static volatile Context application;
    private static volatile Route active;

    private FairphoneLogicalZoom() {}

    static void initialize(Context context) {
        if (FairphoneCompatibility.usePlaneBackedRaw()) application = context.getApplicationContext();
    }

    private static File evidenceFile(Context context) {
        return new File(context.getFilesDir(), "fairphone-photo-logical-zoom.txt");
    }

    static void recordEvidence(Context context, String id, boolean passed) throws IOException {
        AtomicFile file = new AtomicFile(evidenceFile(context));
        FileOutputStream output = file.startWrite();
        try {
            String record = CHECK_VERSION + "\n" + Build.FINGERPRINT + "\n" + (passed ? id : "");
            output.write(record.getBytes(StandardCharsets.UTF_8));
            file.finishWrite(output);
        } catch (IOException | RuntimeException exception) {
            file.failWrite(output);
            throw exception;
        }
    }

    public static String select(String wideId, String rejectedId) {
        Context context = application;
        if (context == null) return null;
        File file = evidenceFile(context);
        if (!file.isFile()) return null;
        try {
            String[] record = Files.readString(file.toPath()).split("\n", -1);
            if (record.length != 3 || !CHECK_VERSION.equals(record[0]) || !Build.FINGERPRINT.equals(record[1])) return null;
            String id = record[2];
            if (id.isEmpty() || id.equals(rejectedId)) return null;
            CameraManager manager = context.getSystemService(CameraManager.class);
            if (manager == null) return null;
            CameraCharacteristics info = manager.getCameraCharacteristics(id);
            if (!info.getPhysicalCameraIds().contains(wideId)) return null;
            VendorControl control = vendorControl(info);
            if (control == null || control.result == null) return null;
            active = new Route(id, control);
            CameraCompatibility.setLogicalPhotoZoom(id, new Range<>(MIN_ZOOM, MAX_ZOOM));
            Log.i(TAG, "Using the validated Fairphone single-session Photo zoom route on ID " + id);
            return id;
        } catch (IOException | android.hardware.camera2.CameraAccessException | RuntimeException exception) {
            Log.w(TAG, "Could not restore the tested Photo zoom route", exception);
            return null;
        }
    }

    public static void clear() {
        if (active == null) return;
        CameraCompatibility.setLogicalPhotoZoom(null, null);
        active = null;
    }

    public static void reject(String id) {
        Route route = active;
        if (route == null || !route.id.equals(id)) return;
        clear();
        Context context = application;
        if (context == null) return;
        try {
            recordEvidence(context, id, false);
            Log.w(TAG, "Photo could not start the tested logical camera ID " + id + "; retrying the physical camera");
        } catch (IOException | RuntimeException exception) {
            Log.w(TAG, "Could not clear the failed Photo zoom route", exception);
        }
    }

    public static void apply(String id, CaptureRequest.Builder builder) {
        Route route = active;
        if (route == null || !route.id.equals(id)) return;
        Float ratio = builder.get(CaptureRequest.CONTROL_ZOOM_RATIO);
        if (ratio != null && Float.isFinite(ratio)) route.control.apply(builder, ratio);
    }

    public static CaptureResult.Key<?> resultKey(String id, CaptureResult.Key<?> requested) {
        Route route = active;
        if (route == null || !route.id.equals(id) || !CaptureResult.CONTROL_ZOOM_RATIO.equals(requested)) return requested;
        return route.control.result;
    }

    @SuppressWarnings("unchecked") // The Fairphone APK declares this key as a float.
    static VendorControl vendorControl(CameraCharacteristics info) {
        Rect activeArray = info.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        if (activeArray == null || activeArray.width() <= 0 || activeArray.height() <= 0) return null;
        CaptureRequest.Key<?> request = info.getAvailableCaptureRequestKeys().stream()
                .filter(key -> VENDOR_ZOOM.equals(key.getName())).findFirst().orElse(null);
        if (request == null) return null;
        CaptureResult.Key<?> result = info.getAvailableCaptureResultKeys().stream()
                .filter(key -> VENDOR_ZOOM.equals(key.getName())).findFirst().orElse(null);
        return new VendorControl((CaptureRequest.Key<Float>) request, result, activeArray);
    }

    record VendorControl(CaptureRequest.Key<Float> request, CaptureResult.Key<?> result, Rect activeArray) {
        void apply(CaptureRequest.Builder builder, float requested) {
            float ratio = Math.max(MIN_ZOOM, Math.min(requested, MAX_ZOOM));
            // Fairphone's SAT template combines the zoom tag with a full crop below 1×
            // and a centered crop above 1×. The standard ratio stays at unity.
            Rect crop = new Rect(activeArray);
            if (ratio > 1f) {
                int halfWidth = Math.round(activeArray.width() / (2f * ratio));
                int halfHeight = Math.round(activeArray.height() / (2f * ratio));
                int centerX = activeArray.centerX();
                int centerY = activeArray.centerY();
                crop.set(centerX - halfWidth, centerY - halfHeight, centerX + halfWidth, centerY + halfHeight);
            }
            builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, 1f);
            builder.set(CaptureRequest.SCALER_CROP_REGION, crop);
            builder.set(request, ratio);
        }
    }

    private record Route(String id, VendorControl control) {}
}
