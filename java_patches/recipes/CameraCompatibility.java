package com.google.android.patch.cameralooks;

import android.graphics.ImageFormat;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.util.Range;
import android.util.SizeF;
import android.window.BackEvent;

import java.util.Arrays;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/** Camera pipeline limits observed on the Fairphone 4. */
public final class CameraCompatibility {
    private static final String TAG = "PixelCameraFairphone";
    private static final String EIS_REGION = "com.google.pixel.experimental2020.eisTrackRegion";
    private static final boolean FAIRPHONE = "Fairphone".equalsIgnoreCase(Build.MANUFACTURER);
    private static final boolean FAIRPHONE_4 = FAIRPHONE && "FP4".equalsIgnoreCase(Build.DEVICE);
    private static final int FP4_BUFFER_SLOTS = 64;
    private static final int FP4_CAMERA_BUFFERS = 41;
    private static final ConcurrentHashMap<String, CameraCharacteristics> CAMERAS =
            new ConcurrentHashMap<>();
    private static volatile CameraManager manager;
    private static volatile boolean hasPixelEisRegion;
    private static volatile String knownPublicIds = "";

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

    public static int captureHistoryCapacity(int requested, int extraFrames) {
        // The FrameServer reserves two of the reader's image slots.
        return FAIRPHONE_4
                ? Math.min(requested, FP4_BUFFER_SLOTS - FP4_CAMERA_BUFFERS - 2 - extraFrames)
                : requested;
    }

    public static long backFrameTime(BackEvent event) {
        return Build.VERSION.SDK_INT >= 36 ? event.getFrameTimeMillis() : SystemClock.uptimeMillis();
    }

    public static boolean rejectCameraFlag(String flag) {
        if (!FAIRPHONE_4) return false;
        if ("camera.eis_tr_supported".equals(flag)) return !useEisRegion();
        // The FP4 reports standard Camera2 metadata. Pixel OIS v4 and the
        // HEVC Motion Photo function encoder require separate vendor support.
        return "ois_api_supported".equals(flag) || "camera.mts_func_encoder".equals(flag)
                || "camera.enable_vesper".equals(flag) || "camera.enable_lvesper".equals(flag)
                || "camera.enable_mvesper".equals(flag) || "camera.adaptive_vesper".equals(flag)
                || "camera.adaptive_age_vesper".equals(flag) || "camera.adaptive_linear_vesper".equals(flag);
    }

    public static boolean useFaceRetouching() {
        return !FAIRPHONE_4;
    }

    public static String motionVideoMime(String selected) {
        return FAIRPHONE_4 && "video/hevc".equals(selected) ? "video/avc" : selected;
    }

    public static void recordCamera(CameraManager cameras, String id, CameraCharacteristics info) {
        if (!FAIRPHONE) return;
        manager = cameras;
        if (CAMERAS.putIfAbsent(id, info) == null && FAIRPHONE_4 && hasEisRegion(info)) {
            hasPixelEisRegion = true;
        }
    }

    public static boolean useEisRegion() {
        return !FAIRPHONE_4 || hasPixelEisRegion;
    }

    public static String[] publicCameraIds(CameraManager cameras) throws CameraAccessException {
        String[] ids = cameras.getCameraIdList();
        if (!FAIRPHONE) return ids;
        manager = cameras;
        String snapshot = Arrays.toString(ids);
        if (!snapshot.equals(knownPublicIds)) {
            knownPublicIds = snapshot;
            Log.i(TAG, "Camera2 public IDs " + snapshot);
        }
        return ids;
    }

    public static String availableCameraForFacing(String id) {
        if (!FAIRPHONE) return id;
        CameraManager cameras = manager;
        CameraCharacteristics selected = camera(id);
        if (cameras == null || selected == null) return id;
        try {
            String[] ids = cameras.getCameraIdList();
            if (Arrays.asList(ids).contains(id)) return id;
            String best = id;
            double distance = Double.POSITIVE_INFINITY;
            double reference = focalRatio(selected);
            for (String candidate : ids) {
                CameraCharacteristics info = camera(candidate);
                if (info == null || !sameFacing(selected, info)) continue;
                double ratio = focalRatio(info);
                double difference = Double.isFinite(reference) && Double.isFinite(ratio)
                        ? Math.abs(ratio - reference) : Double.MAX_VALUE;
                if (difference < distance) {
                    best = candidate;
                    distance = difference;
                }
            }
            if (!best.equals(id)) Log.i(TAG, "Camera2 available same-facing ID " + id + " -> " + best);
            return best;
        } catch (CameraAccessException | RuntimeException ignored) {
            return id;
        }
    }

    public static String opticalZoomStops(String id) {
        if (!FAIRPHONE) return null;
        CameraCharacteristics logical = camera(id);
        if (logical == null) return null;
        Range<Float> range = logical.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
        if (range == null) return "1.0";
        double reference = focalRatio(logical);
        Set<Float> stops = new TreeSet<>();
        stops.add(range.clamp(1f));
        if (Double.isFinite(reference)) {
            for (String physicalId : logical.getPhysicalCameraIds()) {
                CameraCharacteristics physical = camera(physicalId);
                if (physical == null || !sameFacing(logical, physical)) continue;
                float ratio = (float) (focalRatio(physical) / reference);
                if (!Float.isFinite(ratio) || ratio < range.getLower() - 0.05f
                        || ratio > range.getUpper() + 0.05f || Math.abs(ratio - 1f) < 0.1f) continue;
                stops.add(range.clamp(Math.round(ratio * 10f) / 10f));
            }
        }
        StringJoiner presets = new StringJoiner(",");
        for (float ratio : stops) presets.add(Float.toString(ratio));
        return presets.toString();
    }

    public static boolean isRearUltrawide(String id) {
        if (!FAIRPHONE) return false;
        CameraCharacteristics physical = camera(id);
        if (physical == null) return false;
        for (CameraCharacteristics logical : CAMERAS.values()) {
            if (!logical.getPhysicalCameraIds().contains(id) || !sameFacing(logical, physical)) continue;
            double candidate = focalRatio(physical);
            boolean wider = false;
            for (String otherId : logical.getPhysicalCameraIds()) {
                CameraCharacteristics other = camera(otherId);
                if (other == null || !sameFacing(physical, other)) continue;
                double ratio = focalRatio(other);
                if (ratio < candidate * 0.9) return false;
                if (candidate < ratio * 0.9) wider = true;
            }
            if (wider) return true;
        }
        // The FP4 vendor stack can omit the physical relationship during startup.
        return FAIRPHONE_4 && "2".equals(id);
    }

    private static CameraCharacteristics camera(String id) {
        if (id == null) return null;
        CameraCharacteristics info = CAMERAS.get(id);
        CameraManager cameras = manager;
        if (info != null || cameras == null) return info;
        try {
            info = cameras.getCameraCharacteristics(id);
            CAMERAS.putIfAbsent(id, info);
            return info;
        } catch (CameraAccessException | RuntimeException ignored) {
            return null;
        }
    }

    private static double focalRatio(CameraCharacteristics info) {
        float[] focalLengths = info.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        SizeF sensor = info.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
        if (focalLengths == null || focalLengths.length == 0 || sensor == null
                || sensor.getWidth() <= 0 || sensor.getHeight() <= 0) return Double.NaN;
        return focalLengths[0] / Math.hypot(sensor.getWidth(), sensor.getHeight());
    }

    private static boolean sameFacing(CameraCharacteristics first, CameraCharacteristics second) {
        Integer facing = first.get(CameraCharacteristics.LENS_FACING);
        return facing != null && facing.equals(second.get(CameraCharacteristics.LENS_FACING));
    }

    private static boolean hasEisRegion(CameraCharacteristics camera) {
        try {
            var requests = camera.getAvailableCaptureRequestKeys();
            var results = camera.getAvailableCaptureResultKeys();
            return requests != null && results != null
                    && requests.stream().anyMatch(key -> EIS_REGION.equals(key.getName()))
                    && results.stream().anyMatch(key -> EIS_REGION.equals(key.getName()));
        } catch (RuntimeException ignored) {
            return false;
        }
    }
}
