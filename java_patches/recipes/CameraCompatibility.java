package com.google.android.patch.cameralooks;

import android.graphics.ImageFormat;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.util.Range;
import android.util.SizeF;
import android.window.BackEvent;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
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
    private static final Map<String, String> WIDE_PHOTO_ROUTES = new ConcurrentHashMap<>();
    private static final Set<String> LOGGED_RAW_CONFIGS = ConcurrentHashMap.newKeySet();
    private static final Set<String> LOGGED_ZOOM_CAMERAS = ConcurrentHashMap.newKeySet();
    private static final Set<String> LOGGED_CONFIGURATIONS = ConcurrentHashMap.newKeySet();
    private static final Set<String> LOGGED_SLOW_MOTION = ConcurrentHashMap.newKeySet();
    private static final Set<String> LOGGED_SESSIONS = ConcurrentHashMap.newKeySet();
    private static volatile CameraManager manager;
    private static volatile LogicalPhotoZoom logicalPhotoZoom;
    private static volatile boolean hasPixelEisRegion;
    private static volatile String knownPublicIds = "";

    private CameraCompatibility() {}

    public static int videoEncoder(int preferred, int cameraProfile, boolean hdr) {
        if (FAIRPHONE_4 && !hdr && preferred == MediaRecorder.VideoEncoder.HEVC
                && cameraProfile == MediaRecorder.VideoEncoder.H264) {
            return cameraProfile;
        }
        return preferred;
    }

    public static int imageReaderCapacity(int format, int requested) {
        if (FAIRPHONE_4 && (format == ImageFormat.YUV_420_888 || format == ImageFormat.RAW10
                || format == ImageFormat.RAW_SENSOR)) {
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

    public static long previousFrameOffsetNanos(long stock) {
        // FP4 low-light preview delivered consecutive frames up to 150.5 ms
        // apart. Keep a small margin for that cadence in the motion estimator.
        return FAIRPHONE_4 ? Math.min(stock, -160_000_000L) : stock;
    }

    public static long backFrameTime(BackEvent event) {
        return Build.VERSION.SDK_INT >= 36 ? event.getFrameTimeMillis() : SystemClock.uptimeMillis();
    }

    public static boolean rejectCameraFlag(String flag) {
        if (!FAIRPHONE_4) return false;
        if ("camera.eis_tr_supported".equals(flag)) return !useEisRegion();
        // FP4 picks its OIS version per camera. Vesper's deblur and eye
        // widening instantiate the AION-dependent backend in 11.3.
        return "ois_api_supported".equals(flag) || "camera.mts_func_encoder".equals(flag)
                || "camera.data_stream".equals(flag) || "camera.data_stream_hi_res".equals(flag)
                || "camera.vesper_debl".equals(flag) || "camera.vesper_ew".equals(flag)
                || "camera.enable_lvesper".equals(flag) || "camera.enable_mvesper".equals(flag)
                || "camera.adaptive_vesper".equals(flag)
                || "camera.adaptive_age_vesper".equals(flag) || "camera.adaptive_linear_vesper".equals(flag);
    }

    public static int faceRetouchFeatures(int features) {
        return FAIRPHONE_4 ? features & ~0x6 : features;
    }

    public static Integer oisVersion(String id) {
        if (!FAIRPHONE_4) return null;
        CameraCharacteristics info = camera(id);
        if (info == null || !Integer.valueOf(CameraCharacteristics.LENS_FACING_BACK)
                .equals(info.get(CameraCharacteristics.LENS_FACING))) return -1;
        return supportsOisSamples(info) ? 2 : -1;
    }

    public static Integer standardOisVersion(String id, CaptureResult.Key<?> vendorX, CaptureResult.Key<?> vendorY) {
        CameraCharacteristics info = camera(id);
        if (info == null || !Integer.valueOf(CameraCharacteristics.LENS_FACING_BACK)
                .equals(info.get(CameraCharacteristics.LENS_FACING))) return null;
        try {
            var results = info.getAvailableCaptureResultKeys();
            boolean hasPixelKeys = results != null && vendorX != null && vendorY != null
                    && results.contains(vendorX) && results.contains(vendorY);
            if (!hasPixelKeys && supportsOisSamples(info)) {
                Log.i(TAG, "Using Pixel Camera's Camera2 OIS sample reader on ID " + id);
                return 2;
            }
        } catch (RuntimeException exception) {
            Log.w(TAG, "Could not check Pixel OIS result keys for " + id, exception);
        }
        return null;
    }

    static boolean supportsOisSamples(CameraCharacteristics info) {
        try {
            int[] modes = info.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_OIS_DATA_MODES);
            var requests = info.getAvailableCaptureRequestKeys();
            var results = info.getAvailableCaptureResultKeys();
            return modes != null && requests != null && results != null
                    && requests.contains(CaptureRequest.STATISTICS_OIS_DATA_MODE)
                    && results.contains(CaptureResult.STATISTICS_OIS_SAMPLES)
                    && Arrays.stream(modes).anyMatch(mode -> mode == CameraMetadata.STATISTICS_OIS_DATA_MODE_ON);
        } catch (RuntimeException exception) {
            Log.w(TAG, "Could not read Camera2 OIS capabilities", exception);
            return false;
        }
    }

    public static int rawStreamFormat(String id, int format) {
        if (!FAIRPHONE_4 || format != ImageFormat.RAW10) return format;
        CameraCharacteristics info = camera(id);
        if (info == null) return format;
        var streams = info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        if (streams == null) return format;
        boolean front = Integer.valueOf(CameraCharacteristics.LENS_FACING_FRONT)
                .equals(info.get(CameraCharacteristics.LENS_FACING));
        boolean rawSensor = streams.isOutputSupportedFor(ImageFormat.RAW_SENSOR);
        // The FP4 front HAL reported buffer loss on the packed RAW10 session.
        // Try its advertised unpacked Bayer stream with the same HDR+ pipeline.
        if (streams.isOutputSupportedFor(ImageFormat.RAW10) && !(front && rawSensor)) {
            if (LOGGED_RAW_CONFIGS.add(id)) Log.i(TAG, "Using stock Camera2 RAW10 on ID " + id);
            return format;
        }
        if (!rawSensor) return format;
        if (LOGGED_RAW_CONFIGS.add(id)) Log.i(TAG, "Using Camera2 RAW_SENSOR on ID " + id);
        return ImageFormat.RAW_SENSOR;
    }

    public static String motionVideoMime(String selected) {
        return FAIRPHONE_4 && "video/hevc".equals(selected) ? "video/avc" : selected;
    }

    public static void recordCamera(CameraManager cameras, String id, CameraCharacteristics info) {
        if (!FAIRPHONE) return;
        manager = cameras;
        if (CAMERAS.putIfAbsent(id, info) == null) {
            if (FAIRPHONE_4 && hasEisRegion(info)) hasPixelEisRegion = true;
            try {
                var streams = info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                StringJoiner highSpeed = new StringJoiner(", ", "[", "]");
                if (streams != null) {
                    for (var size : streams.getHighSpeedVideoSizes()) {
                        highSpeed.add(size + "=" + Arrays.toString(streams.getHighSpeedVideoFpsRangesFor(size)));
                    }
                }
                Log.i(TAG, "Camera2 topology ID " + id + " physical=" + info.getPhysicalCameraIds()
                        + " zoom=" + info.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
                        + " highSpeedFpsBySize=" + highSpeed
                        + " aeFps=" + Arrays.toString(info.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)));
            } catch (RuntimeException exception) {
                Log.w(TAG, "Could not read optional Camera2 topology for ID " + id, exception);
            }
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
        return availableCameraForFacing(id, false);
    }

    public static String widePhotoCamera(String id) {
        if (!FAIRPHONE_4) return availableCameraForFacing(id, false);
        String selected = availableCameraForFacing(id, true);
        if (!id.equals(selected)) {
            CameraCharacteristics candidate = camera(selected);
            CameraCharacteristics requested = camera(id);
            if (requested != null && supportsPhysicalPhoto(candidate)) {
                double ratio = focalRatio(candidate) / focalRatio(requested);
                if (Math.abs(ratio - 1) <= 0.12) WIDE_PHOTO_ROUTES.put(id, selected);
            }
            return selected;
        }
        // Camera2 can briefly lose its logical ID while recovering from a
        // device error. Reuse the physical route already verified by Camera2.
        return WIDE_PHOTO_ROUTES.getOrDefault(id, id);
    }

    public static boolean isDirectRearCamera(String id) {
        if (!FAIRPHONE) return false;
        CameraCharacteristics info = camera(id);
        return info != null && !isLogical(info) && Integer.valueOf(CameraCharacteristics.LENS_FACING_BACK)
                .equals(info.get(CameraCharacteristics.LENS_FACING));
    }

    private static String availableCameraForFacing(String id, boolean preferEquivalentPhysical) {
        if (!FAIRPHONE) return id;
        CameraManager cameras = manager;
        CameraCharacteristics selected = camera(id);
        if (cameras == null || selected == null) return id;
        try {
            String[] ids = cameras.getCameraIdList();
            boolean available = Arrays.asList(ids).contains(id) && readCamera(cameras, id) != null;
            boolean preferPhysical = preferEquivalentPhysical && isLogical(selected)
                    && Integer.valueOf(CameraCharacteristics.LENS_FACING_BACK)
                            .equals(selected.get(CameraCharacteristics.LENS_FACING));
            if (available && !preferPhysical) return id;
            String best = id;
            double distance = Double.POSITIVE_INFINITY;
            double reference = focalRatio(selected);
            for (String candidate : ids) {
                if (candidate.equals(id)) continue;
                CameraCharacteristics info = readCamera(cameras, candidate);
                if (info == null || !sameFacing(selected, info)) continue;
                double ratio = focalRatio(info);
                if (available && (isLogical(info) || !hasRaw(info)
                        || !Double.isFinite(ratio) || !Double.isFinite(reference)
                        || Math.abs(ratio / reference - 1) > 0.12)) continue;
                double difference = Double.isFinite(reference) && Double.isFinite(ratio)
                        ? Math.abs(ratio - reference) : Double.MAX_VALUE;
                if (difference < distance) {
                    best = candidate;
                    distance = difference;
                }
            }
            if (!best.equals(id)) Log.i(TAG, "Camera2 route " + id + " -> " + best);
            return best;
        } catch (CameraAccessException | RuntimeException ignored) {
            return id;
        }
    }

    public static boolean useCameraZoomStops() {
        return FAIRPHONE;
    }

    public static String cameraForConfiguration(String id, String mode) {
        if (!FAIRPHONE) return id;
        boolean preferPhysical = FAIRPHONE_4 && ("NIGHT_SIGHT".equals(mode) || "PORTRAIT".equals(mode)
                || "VIDEO".equals(mode) || "SLOW_MOTION".equals(mode) || "VIDEO_NIGHT_SIGHT".equals(mode)
                || "COMICE".equals(mode));
        String selected = availableCameraForFacing(id, preferPhysical);
        if (LOGGED_CONFIGURATIONS.add(mode + ":" + id + ":" + selected)) {
            Log.i(TAG, "Camera2 configuration mode=" + mode + " requested=" + id + " selected=" + selected);
        }
        return selected;
    }

    public static boolean recomputeBurstExposure(boolean stock, CaptureRequest.Key<?> hybridAe) {
        return stock || (FAIRPHONE_4 && hybridAe == null);
    }

    public static Object[] selectSlowMotionProfile(Map<?, ?> supported, Object requestedSize, Object[] rates) {
        for (Object rate : rates) {
            if (supported.get(rate) instanceof List<?> sizes && !sizes.isEmpty()) {
                return new Object[]{rate, sizes.contains(requestedSize) ? requestedSize : sizes.get(0)};
            }
        }
        return null;
    }

    public static void logSlowMotionProfile(int captureFps, int playbackFps, Object size) {
        String profile = "capture=" + captureFps + " fps playback=" + playbackFps + " fps size=" + size;
        if (LOGGED_SLOW_MOTION.add(profile)) {
            if (captureFps > playbackFps) Log.i(TAG, "Slow Motion profile " + profile);
            else Log.w(TAG, "Slow Motion has no usable high-frame-rate profile: " + profile);
        }
    }

    public static void prepareCameraSession(String cameraId, SessionConfiguration session) {
        if (!FAIRPHONE_4 || Build.VERSION.SDK_INT < 33) return;
        CameraCharacteristics camera = camera(cameraId);
        if (camera == null) return;
        long[] useCases = camera.get(CameraCharacteristics.SCALER_AVAILABLE_STREAM_USE_CASES);
        StringJoiner outputs = new StringJoiner(", ", "[", "]");
        for (OutputConfiguration output : session.getOutputConfigurations()) {
            long useCase = output.getStreamUseCase();
            if (useCase != 0 && (useCases == null || Arrays.stream(useCases).noneMatch(value -> value == useCase))) {
                output.setStreamUseCase(0);
            }
            outputs.add("useCase=" + useCase + "->" + output.getStreamUseCase()
                    + " dynamicRange=" + output.getDynamicRangeProfile()
                    + " surfaces=" + output.getSurfaces().size());
        }
        CaptureRequest request = session.getSessionParameters();
        String description = "id=" + cameraId + " type=" + session.getSessionType()
                + " fps=" + (request == null ? null : request.get(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE))
                + " stabilization=" + (request == null ? null : request.get(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE))
                + " outputs=" + outputs;
        if (LOGGED_SESSIONS.add(description)) Log.i(TAG, "Camera2 session " + description);
    }

    public static CaptureResult.Key<?> sensorTemperatureKey(String id, CaptureResult.Key<?> key) {
        if (!FAIRPHONE) return key;
        CameraCharacteristics info = camera(id);
        if (info == null) return key;
        try {
            var available = info.getAvailableCaptureResultKeys();
            if (available != null) {
                for (CaptureResult.Key<?> candidate : available) {
                    if (key.getName().equals(candidate.getName())) return candidate;
                }
                return null;
            }
        } catch (RuntimeException exception) {
            Log.w(TAG, "Could not check sensor temperature result key for " + id, exception);
        }
        return key;
    }

    public static String logicalRearPhotoCamera(String requestedId, String wideId, String rejectedId) {
        CameraManager cameras = manager;
        if (!FAIRPHONE || cameras == null) return null;
        try {
            var ids = Arrays.asList(cameras.getCameraIdList());
            if (ids.contains(requestedId) && !requestedId.equals(rejectedId)
                    && supportsLogicalPhoto(readCamera(cameras, requestedId), requestedId, wideId)) return requestedId;
            for (String id : ids) {
                if (!id.equals(requestedId) && !id.equals(rejectedId)
                        && supportsLogicalPhoto(readCamera(cameras, id), id, wideId)) return id;
            }
        } catch (CameraAccessException | RuntimeException exception) {
            Log.w(TAG, "Could not check logical camera support for Photo Auto", exception);
        }
        return null;
    }

    static void setLogicalPhotoZoom(String id, Range<Float> range) {
        logicalPhotoZoom = id == null ? null : new LogicalPhotoZoom(id, range);
    }

    public static Object photoZoomCharacteristic(String id, CameraCharacteristics.Key<?> key, Object value) {
        LogicalPhotoZoom zoom = logicalPhotoZoom;
        if (zoom != null && zoom.id.equals(id) && CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE.equals(key)) {
            return zoom.range;
        }
        return value;
    }

    private record LogicalPhotoZoom(String id, Range<Float> range) {}

    private static boolean supportsLogicalPhoto(CameraCharacteristics info, String id, String wideId) {
        if (info == null || !isLogical(info)
                || !Integer.valueOf(CameraCharacteristics.LENS_FACING_BACK)
                        .equals(info.get(CameraCharacteristics.LENS_FACING))) return false;
        CameraCharacteristics wide = camera(wideId);
        if (!id.equals(wideId) && !info.getPhysicalCameraIds().contains(wideId)) {
            if (wide == null) return false;
            double ratio = focalRatio(info) / focalRatio(wide);
            if (!Double.isFinite(ratio) || Math.abs(ratio - 1) > 0.12) return false;
        }
        Range<Float> zoomRange = info.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
        if (zoomRange == null || !(zoomRange.getLower() > 0f && zoomRange.getLower() < 1f)
                || zoomRange.getUpper() < 1f || !Float.isFinite(zoomRange.getUpper())) return false;
        var keys = info.getAvailableCaptureRequestKeys();
        return keys != null && keys.contains(CaptureRequest.CONTROL_ZOOM_RATIO) && supportsPhotoFormats(info);
    }

    public static String cameraZoomStops(String id) {
        if (!useCameraZoomStops()) return null;
        CameraCharacteristics active = camera(id);
        if (active == null) return null;
        var key = CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE;
        @SuppressWarnings("unchecked")
        Range<Float> range = (Range<Float>) photoZoomCharacteristic(id, key, active.get(key));
        if (range == null || !(range.getLower() > 0f && range.getLower() <= 1f)
                || !(range.getUpper() >= 1f && Float.isFinite(range.getUpper()))) {
            Float cropZoom = active.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
            float upper = cropZoom != null && Float.isFinite(cropZoom) ? Math.max(1f, cropZoom) : 1f;
            range = new Range<>(1f, upper);
        }
        double reference = focalRatio(active);
        NavigableSet<Float> stops = new TreeSet<>();
        stops.add(1f);
        if (reference > 0 && Double.isFinite(reference)) {
            for (String physicalId : active.getPhysicalCameraIds()) {
                CameraCharacteristics physical = camera(physicalId);
                if (physical == null || !sameFacing(active, physical)) continue;
                float ratio = (float) (focalRatio(physical) / reference);
                if (!Float.isFinite(ratio) || ratio < range.getLower() - 0.05f
                        || ratio > range.getUpper() + 0.05f || Math.abs(ratio - 1f) < 0.1f) continue;
                stops.add(range.clamp(Math.round(ratio * 10f) / 10f));
            }
        }
        if (stops.first() >= 1f && range.getLower() < 0.95f) {
            // The HAL can support zooming out even when its physical IDs
            // or focal lengths are unavailable to the app.
            stops.add(range.clamp(Math.round(range.getLower() * 10f) / 10f));
        }
        // A single optical stop can still have useful digital zoom. The maximum
        // crop factor belongs on the slider, not on a lens shortcut.
        LogicalPhotoZoom zoom = logicalPhotoZoom;
        if ((stops.size() == 1 || (zoom != null && zoom.id.equals(id))) && range.contains(2f)) stops.add(2f);
        StringJoiner presets = new StringJoiner(",");
        for (float ratio : stops) presets.add(Float.toString(ratio));
        if (LOGGED_ZOOM_CAMERAS.add(id)) {
            Log.i(TAG, "Camera2 zoom ID " + id + " range=" + range + " stops=" + presets);
        }
        return presets.toString();
    }

    public static boolean isRearUltrawide(String id) {
        if (!FAIRPHONE) return false;
        CameraCharacteristics physical = camera(id);
        if (!supportsPhysicalPhoto(physical)) return false;
        double candidate = focalRatio(physical);
        if (!Double.isFinite(candidate) || candidate <= 0) return false;
        for (CameraCharacteristics logical : CAMERAS.values()) {
            if (!logical.getPhysicalCameraIds().contains(id) || !sameFacing(logical, physical)) continue;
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
        // Some HALs omit the relationship. Infer the role when there are only
        // two independently usable rear cameras with clearly different optics.
        CameraManager cameras = manager;
        if (cameras == null) return false;
        try {
            var ids = Arrays.asList(cameras.getCameraIdList());
            if (!ids.contains(id)) return false;
            int rearCount = 0;
            double otherRatio = 0;
            for (String cameraId : ids) {
                CameraCharacteristics other = readCamera(cameras, cameraId);
                if (!supportsPhysicalPhoto(other)) continue;
                rearCount++;
                if (!id.equals(cameraId)) otherRatio = focalRatio(other);
            }
            return rearCount == 2 && Double.isFinite(otherRatio) && candidate < otherRatio * 0.85;
        } catch (CameraAccessException | RuntimeException ignored) {
            return false;
        }
    }

    public static String photoUltrawideCamera(String mainId) {
        if (!FAIRPHONE) return null;
        CameraManager cameras = manager;
        CameraCharacteristics main = camera(mainId);
        if (cameras == null || !supportsPhysicalPhoto(main)) return null;
        double mainFocalRatio = focalRatio(main);
        if (mainFocalRatio <= 0 || !Double.isFinite(mainFocalRatio)) return null;
        double widest = mainFocalRatio * 0.85;
        String ultrawide = null;
        try {
            for (String id : cameras.getCameraIdList()) {
                if (id.equals(mainId)) continue;
                CameraCharacteristics candidate = readCamera(cameras, id);
                if (!supportsPhysicalPhoto(candidate) || !isRearUltrawide(id)) continue;
                double ratio = focalRatio(candidate);
                if (ratio > 0 && ratio < widest) {
                    ultrawide = id;
                    widest = ratio;
                }
            }
        } catch (CameraAccessException | RuntimeException e) {
            Log.w(TAG, "Could not enumerate rear Photo lenses", e);
        }
        return ultrawide;
    }

    public static float photoUltrawideRatio(String mainId, String ultrawideId) {
        CameraCharacteristics main = camera(mainId);
        CameraCharacteristics ultrawide = camera(ultrawideId);
        if (main == null || ultrawide == null) return 0f;
        double ratio = focalRatio(ultrawide) / focalRatio(main);
        return ratio > 0 && ratio < 1 ? (float) ratio : 0f;
    }

    public static void logPhotoRoute(String id) {
        Log.i(TAG, "Opening rear Photo camera ID " + id);
    }

    public static void logPhotoAutoRoute(String id) {
        Log.i(TAG, "Photo Auto uses Camera2 logical camera ID " + id);
    }

    private static boolean supportsPhysicalPhoto(CameraCharacteristics info) {
        if (info == null || isLogical(info) || !Integer.valueOf(CameraCharacteristics.LENS_FACING_BACK)
                .equals(info.get(CameraCharacteristics.LENS_FACING))) return false;
        return supportsPhotoFormats(info);
    }

    private static boolean supportsPhotoFormats(CameraCharacteristics info) {
        var streams = info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        return streams != null && streams.isOutputSupportedFor(ImageFormat.JPEG)
                && streams.isOutputSupportedFor(ImageFormat.YUV_420_888) && hasRaw(info);
    }

    private static CameraCharacteristics camera(String id) {
        if (id == null) return null;
        CameraCharacteristics info = CAMERAS.get(id);
        CameraManager cameras = manager;
        if (info != null || cameras == null) return info;
        return readCamera(cameras, id);
    }

    private static CameraCharacteristics readCamera(CameraManager cameras, String id) {
        try {
            CameraCharacteristics info = cameras.getCameraCharacteristics(id);
            recordCamera(cameras, id, info);
            return info;
        } catch (CameraAccessException | RuntimeException ignored) {
            return null;
        }
    }

    static double focalRatio(CameraCharacteristics info) {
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

    private static boolean isLogical(CameraCharacteristics info) {
        int[] capabilities = info.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
        if (capabilities != null) {
            for (int capability : capabilities) {
                if (capability == CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA) {
                    return true;
                }
            }
        }
        return !info.getPhysicalCameraIds().isEmpty();
    }

    private static boolean hasRaw(CameraCharacteristics info) {
        var streams = info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        return streams != null && (streams.isOutputSupportedFor(ImageFormat.RAW_SENSOR)
                || streams.isOutputSupportedFor(ImageFormat.RAW10));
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
