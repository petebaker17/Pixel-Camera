package com.google.android.patch.cameralooks;

import android.app.Activity;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Range;
import android.util.Size;
import android.view.Surface;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

final class FairphoneStabilizationTest {
    private static final int SESSION_TIMEOUT_SECONDS = 4;
    private static final int TEST_DURATION_MS = 2500;
    private static final int WARMUP_MS = 500;
    private static final int VIDEO_FPS = 30;

    private FairphoneStabilizationTest() {}

    static String run(Activity activity) throws InterruptedException {
        CameraManager manager = activity.getSystemService(CameraManager.class);
        if (manager == null) return "Android camera service unavailable.\n";

        HandlerThread thread = new HandlerThread("RearCameraTestResults");
        thread.start();
        Handler handler = new Handler(thread.getLooper());
        String handoff = "";
        try {
            handoff = FairphoneLensHandoffTest.run(activity, manager, handler) + "\n";
            List<Lens> rearCameras = new ArrayList<>();
            for (String id : manager.getCameraIdList()) {
                CameraCharacteristics info = manager.getCameraCharacteristics(id);
                if (Integer.valueOf(CameraCharacteristics.LENS_FACING_BACK)
                        .equals(info.get(CameraCharacteristics.LENS_FACING))) rearCameras.add(new Lens(id, info));
            }

            Lens logicalMain = rearCameras.stream().filter(Lens::logical)
                    .filter(lens -> Double.isFinite(lens.focalRatio))
                    .max(Comparator.comparingDouble(lens -> lens.focalRatio)).orElse(null);
            Lens main = rearCameras.stream()
                    .filter(lens -> !lens.logical() && lens.supportsOis())
                    .filter(lens -> Double.isFinite(lens.focalRatio))
                    .min(Comparator.comparingDouble(lens -> logicalMain == null ? -lens.focalRatio
                            : Math.abs(lens.focalRatio - logicalMain.focalRatio))).orElse(logicalMain);
            if (main == null) return handoff + "Could not identify the rear 1× camera from Camera2.\n";
            String mainReport = measure(manager, handler, main, false);
            Lens wide = findUltrawide(manager, rearCameras, main.focalRatio);
            String wideReport = wide == null ? "No verifiable ultrawide video route exposed to Camera2.\n"
                    : measure(manager, handler, wide, true);
            return handoff + "Main 1× OIS test\n" + mainReport + "\nUltrawide EIS test\n" + wideReport;
        } catch (CameraAccessException | RuntimeException exception) {
            return handoff + "Could not read cameras. " + exception + "\n";
        } finally {
            thread.quitSafely();
        }
    }

    private static Lens findUltrawide(CameraManager manager, List<Lens> cameras, double mainFocalRatio) {
        Lens standalone = cameras.stream()
                .filter(lens -> !lens.logical() && lens.focalRatio < mainFocalRatio * .85)
                .min(Comparator.comparingDouble(lens -> lens.focalRatio)).orElse(null);
        if (standalone != null && eisMode(standalone.info) != null) return standalone;

        for (Lens logical : cameras) {
            Range<Float> zooms = logical.info.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
            if (!logical.logical() || zooms == null || zooms.getLower() >= 1f
                    || eisMode(logical.info) == null) continue;
            Lens widest = null;
            for (String physicalId : logical.info.getPhysicalCameraIds()) {
                CameraCharacteristics info;
                try {
                    info = manager.getCameraCharacteristics(physicalId);
                } catch (IllegalArgumentException | CameraAccessException exception) {
                    continue;
                }
                Lens candidate = new Lens(physicalId, info);
                if (candidate.focalRatio < mainFocalRatio * .85
                        && (widest == null || candidate.focalRatio < widest.focalRatio)) widest = candidate;
            }
            if (widest != null) return new Lens(logical.id, logical.info, widest.id, zooms.getLower());
        }
        return standalone;
    }

    private static String measure(CameraManager manager, Handler handler, Lens lens, boolean video)
            throws InterruptedException {
        CameraCharacteristics info = lens.info;
        String target = "Camera2 ID " + lens.id + (lens.physicalId == null ? ""
                : ", targeting physical ID " + lens.physicalId + " at " + lens.zoom + "×") + "\n";
        StreamConfigurationMap streams = info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        Size[] sizes = streams == null ? null : video ? streams.getOutputSizes(MediaCodec.class)
                : streams.getOutputSizes(ImageFormat.YUV_420_888);
        if (sizes == null) return target + "Required output stream unavailable.\n";

        int pixels = video ? 1920 * 1080 : 640 * 480;
        Size size = Arrays.stream(sizes)
                .filter(candidate -> !video || candidate.getWidth() <= 1920 && candidate.getHeight() <= 1080
                        && streams.getOutputMinFrameDuration(MediaCodec.class, candidate) <= 1_000_000_000L / VIDEO_FPS + 1)
                .min(Comparator.comparingInt(candidate ->
                        Math.abs(candidate.getWidth() * candidate.getHeight() - pixels))).orElse(null);
        if (size == null) return target + "Required " + (video ? "30 fps video" : "YUV preview") + " stream unavailable.\n";

        Integer eis = eisMode(info);
        boolean oisSamples = CameraCompatibility.supportsOisSamples(info);
        if (video && eis == null) return target + "Camera2 does not advertise a usable EIS mode for this camera ID.\n";
        Range<Integer> fps = video ? videoFps(info) : null;
        String configuration = target + (video ? "H.264 input surface " + size + ", encoder target 30 fps"
                + (fps == null ? "" : ", requested AE range " + fps) + "\n"
                : "YUV preview " + size + ", OIS ON advertised " + lens.supportsOis()
                        + ", standard OIS samples advertised " + oisSamples + "\n");

        CompletableFuture<CameraDevice> opened = new CompletableFuture<>();
        CompletableFuture<CameraCaptureSession> configured = new CompletableFuture<>();
        MediaCodec encoder = null;
        ImageReader reader = null;
        Surface surface = null;
        try {
            manager.openCamera(lens.id, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice device) {
                    if (!opened.complete(device)) device.close();
                }

                @Override
                public void onDisconnected(CameraDevice device) {
                    onError(device, 0);
                }

                @Override
                public void onError(CameraDevice device, int error) {
                    device.close();
                    IllegalStateException failure = new IllegalStateException("Camera2 device error " + error);
                    opened.completeExceptionally(failure);
                    configured.completeExceptionally(failure);
                }
            }, handler);
            CameraDevice camera = opened.get(SESSION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (video) {
                encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
                MediaFormat format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC,
                        size.getWidth(), size.getHeight());
                format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
                format.setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000);
                format.setInteger(MediaFormat.KEY_FRAME_RATE, VIDEO_FPS);
                format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
                encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                surface = encoder.createInputSurface();
                encoder.start();
            } else {
                reader = ImageReader.newInstance(size.getWidth(), size.getHeight(), ImageFormat.YUV_420_888, 3);
                reader.setOnImageAvailableListener(source -> {
                    try (Image image = source.acquireLatestImage()) {
                        // Drain viewfinder buffers. Only capture metadata is used.
                    } catch (IllegalStateException ignored) {
                        // A callback can already be queued when the reader is closed.
                    }
                }, handler);
                surface = reader.getSurface();
            }

            CaptureRequest.Builder request = camera.createCaptureRequest(video
                    ? CameraDevice.TEMPLATE_RECORD : CameraDevice.TEMPLATE_PREVIEW);
            request.addTarget(surface);
            if (hasRequest(info, CaptureRequest.CONTROL_ZOOM_RATIO))
                request.set(CaptureRequest.CONTROL_ZOOM_RATIO, lens.zoom);
            if (hasRequest(info, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE))
                request.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                        !video && lens.supportsOis() ? CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON
                                : CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF);
            if (!video && oisSamples)
                request.set(CaptureRequest.STATISTICS_OIS_DATA_MODE, CameraMetadata.STATISTICS_OIS_DATA_MODE_ON);
            if (hasRequest(info, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE))
                request.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                        video ? eis : CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF);
            if (fps != null) request.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fps);

            CaptureRequest repeating = request.build();
            SessionConfiguration session = new SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
                    List.of(new OutputConfiguration(surface)), handler::post, new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(CameraCaptureSession captureSession) {
                    if (!configured.complete(captureSession)) captureSession.close();
                }

                @Override
                public void onConfigureFailed(CameraCaptureSession captureSession) {
                    captureSession.close();
                    configured.completeExceptionally(new IllegalStateException("Camera2 stream configuration failed"));
                }
            });
            session.setSessionParameters(repeating);
            camera.createCaptureSession(session);
            CameraCaptureSession captureSession = configured.get(SESSION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return configuration + collect(captureSession, repeating, handler, lens, encoder);
        } catch (TimeoutException exception) {
            return configuration + "Timed out opening or configuring Camera2. Close other camera apps and retry.\n";
        } catch (ExecutionException exception) {
            return configuration + exception.getCause() + "\n";
        } catch (IOException | CameraAccessException | RuntimeException exception) {
            return configuration + "Camera2 test failed. " + exception + "\n";
        } finally {
            closeResult(configured);
            closeResult(opened);
            if (reader != null) reader.close();
            if (encoder != null) {
                try {
                    encoder.release();
                } finally {
                    if (surface != null) surface.release();
                }
            }
        }
    }

    private static String collect(CameraCaptureSession session, CaptureRequest request, Handler handler,
            Lens lens, MediaCodec encoder) throws InterruptedException, CameraAccessException {
        FairphoneStabilization.Reading reading = new FairphoneStabilization.Reading();
        AtomicReference<RuntimeException> metadataFailure = new AtomicReference<>();
        long start = SystemClock.elapsedRealtime();
        session.setRepeatingRequest(request, new CameraCaptureSession.CaptureCallback() {
            @Override
            public void onCaptureCompleted(CameraCaptureSession session, CaptureRequest request,
                    TotalCaptureResult result) {
                if (SystemClock.elapsedRealtime() - start < WARMUP_MS) return;
                try {
                    FairphoneStabilization.Frame frame = new FairphoneStabilization.Frame(lens.id, request, result);
                    if (lens.physicalId != null && !lens.physicalId.equals(frame.activeId)) return;
                    synchronized (reading) {
                        reading.add(frame);
                    }
                } catch (RuntimeException exception) {
                    metadataFailure.compareAndSet(null, exception);
                }
            }
        }, handler);
        if (encoder == null) {
            Thread.sleep(TEST_DURATION_MS);
        } else {
            MediaCodec.BufferInfo buffer = new MediaCodec.BufferInfo();
            while (SystemClock.elapsedRealtime() - start < TEST_DURATION_MS) {
                if (Thread.interrupted()) throw new InterruptedException();
                int index = encoder.dequeueOutputBuffer(buffer, 50_000);
                if (index >= 0) encoder.releaseOutputBuffer(index, false);
            }
        }
        RuntimeException failure = metadataFailure.get();
        synchronized (reading) {
            return reading.summary() + (failure == null ? "" : "Error reading Camera2 metadata. " + failure + "\n");
        }
    }

    static <T extends AutoCloseable> void closeResult(CompletableFuture<T> result) {
        if (result.cancel(false) || result.isCompletedExceptionally()) return;
        try {
            result.getNow(null).close();
        } catch (Exception ignored) {
            // Continue releasing the remaining camera and stream resources.
        }
    }

    private static Range<Integer> videoFps(CameraCharacteristics info) {
        var ranges = info.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
        if (ranges == null) return null;
        Range<Integer> selected = null;
        for (Range<Integer> range : ranges) {
            if (range.getUpper() == VIDEO_FPS && (selected == null || range.getLower() > selected.getLower())) {
                selected = range;
            }
        }
        return selected;
    }

    private static boolean supports(int[] modes, int target) {
        return modes != null && Arrays.stream(modes).anyMatch(mode -> mode == target);
    }

    private static Integer eisMode(CameraCharacteristics info) {
        if (!hasRequest(info, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE)) return null;
        int[] modes = info.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES);
        if (supports(modes, CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON))
            return CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON;
        if (supports(modes, CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION))
            return CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION;
        return null;
    }

    private static boolean hasRequest(CameraCharacteristics info, CaptureRequest.Key<?> key) {
        var requests = info.getAvailableCaptureRequestKeys();
        return requests != null && requests.contains(key);
    }

    private static final class Lens {
        final String id;
        final CameraCharacteristics info;
        final double focalRatio;
        final String physicalId;
        final float zoom;

        Lens(String id, CameraCharacteristics info) {
            this(id, info, null, 1f);
        }

        Lens(String id, CameraCharacteristics info, String physicalId, float zoom) {
            this.id = id;
            this.info = info;
            this.focalRatio = CameraCompatibility.focalRatio(info);
            this.physicalId = physicalId;
            this.zoom = zoom;
        }

        boolean logical() {
            return !info.getPhysicalCameraIds().isEmpty();
        }

        boolean supportsOis() {
            return supports(info.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION),
                    CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)
                    && hasRequest(info, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE);
        }
    }
}
