package com.google.android.patch.cameralooks;

import android.content.Context;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureFailure;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.util.Range;
import android.util.Size;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Measures which rear-lens streams actually produce frames in one Camera2 session. */
final class FairphoneLensHandoffTest {
    private static final int TIMEOUT_SECONDS = 4;
    private static final int PREVIEW_PIXELS = 1024 * 768;
    private static final String CAMERA_TYPE = "com.tct.config.caminfo.cameraType";
    private static final float MIN_ZOOM = FairphoneLogicalZoom.MIN_ZOOM;
    private static final float[] ZOOM_SWEEP = {1f, .95f, .85f, .75f, .65f, MIN_ZOOM, .65f, .75f, .85f, .95f, 1f, 2f};

    private FairphoneLensHandoffTest() {}

    static String run(Context context, CameraManager manager, Handler handler) throws InterruptedException {
        StringBuilder report = new StringBuilder("Rear lens handoff (one Camera2 session)\n");
        CompletableFuture<CameraDevice> opened = new CompletableFuture<>();
        try {
            Topology topology = findTopology(manager);
            if (topology == null) {
                return report.append("No logical rear camera with a wide and ultrawide sensor.\n").toString();
            }
            report.append("Logical ID ").append(topology.logical.id).append(", optical IDs ")
                    .append(topology.wide.id).append(" (wide), ").append(topology.ultrawide.id)
                    .append(" (ultrawide), advertised zoom ")
                    .append(topology.logical.info.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)).append('\n');
            report.append("Fairphone camera type ").append(vendorCameraType(topology.logical.info)).append('\n');
            Integer sync = topology.logical.info.get(CameraCharacteristics.LOGICAL_MULTI_CAMERA_SENSOR_SYNC_TYPE);
            report.append("Physical sensor timing ")
                    .append(sync == null ? "unreported" : sync == CameraCharacteristics.LOGICAL_MULTI_CAMERA_SENSOR_SYNC_TYPE_CALIBRATED
                            ? "calibrated" : "approximate").append('\n');
            ZoomControl zoom = zoomControl(topology.logical.info, report);

            StreamSpec logical = new StreamSpec(topology.logical.id, null, ImageFormat.PRIVATE,
                    previewSize(topology.logical, ImageFormat.PRIVATE));
            StreamSpec wide = new StreamSpec(topology.wide.id, topology.wide.id, ImageFormat.YUV_420_888,
                    previewSize(topology.wide, ImageFormat.YUV_420_888));
            StreamSpec ultra = new StreamSpec(topology.ultrawide.id, topology.ultrawide.id, ImageFormat.YUV_420_888,
                    previewSize(topology.ultrawide, ImageFormat.YUV_420_888));
            List<StreamSpec> raw = rawStreams(topology);
            manager.openCamera(topology.logical.id, Runnable::run, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice camera) {
                    if (!opened.complete(camera)) camera.close();
                }

                @Override public void onDisconnected(CameraDevice camera) {
                    onError(camera, 0);
                }

                @Override public void onError(CameraDevice camera, int error) {
                    camera.close();
                    opened.completeExceptionally(new IllegalStateException("Camera2 device error " + error));
                }
            });
            CameraDevice camera = opened.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (FairphoneCompatibility.usePlaneBackedRaw()) {
                boolean ready = zoom != null && zoom.vendor != null && zoom.result != null
                        && testPixelPhotoStreams(camera, handler, topology, zoom, report);
                try {
                    FairphoneLogicalZoom.recordEvidence(context, topology.logical.id, ready);
                    report.append(ready ? "Single-session rear Photo enabled for the next Photo start.\n"
                            : "Single-session rear Photo still needs working zoom and RAW from both lenses.\n");
                } catch (IOException | RuntimeException exception) {
                    report.append("Could not save the Photo route test: ").append(exception).append('\n');
                }
            }
            if (zoom != null) {
                probe(camera, handler, "Logical preview zoom sweep", List.of(logical), List.of(), zoom, report);
                StreamSpec logicalRaw = logicalRaw(topology.logical);
                if (logicalRaw != null) {
                    probe(camera, handler, "Logical preview + logical RAW", List.of(logical),
                            List.of(logicalRaw), zoom, report);
                } else {
                    report.append("The logical camera advertises no RAW10 or RAW_SENSOR output.\n");
                }
            }
            if (raw.isEmpty()) {
                report.append("No shared RAW format on the two physical cameras.\n");
            } else {
                probe(camera, handler, "Logical preview + both physical RAW streams", List.of(logical), raw,
                        zoom, report);
                boolean complete = probe(camera, handler, "Both physical previews + both physical RAW streams",
                        List.of(wide, ultra), raw, null, report);
                if (complete) return report.toString();
            }
            probe(camera, handler, "Both physical previews", List.of(wide, ultra), List.of(), null, report);
        } catch (ExecutionException exception) {
            report.append("Opening the logical camera failed: ").append(exception.getCause()).append('\n');
        } catch (TimeoutException exception) {
            report.append("Timed out opening the logical camera. Close other camera apps and retry.\n");
        } catch (CameraAccessException | RuntimeException exception) {
            report.append("Could not test the logical camera: ").append(exception).append('\n');
        } finally {
            FairphoneStabilizationTest.closeResult(opened);
        }
        return report.toString();
    }

    private static boolean probe(CameraDevice camera, Handler handler, String label, List<StreamSpec> preview,
            List<StreamSpec> raw, ZoomControl zoom, StringBuilder report) throws InterruptedException {
        return probe(camera, handler, label, preview, raw, zoom, null, report);
    }

    private static boolean testPixelPhotoStreams(CameraDevice camera, Handler handler, Topology topology,
            ZoomControl zoom, StringBuilder report) throws InterruptedException {
        Lens lens = topology.logical;
        StreamSpec preview = requiredOutput(lens, ImageFormat.PRIVATE, new Size(1440, 1080));
        StreamSpec metering = requiredOutput(lens, ImageFormat.YUV_420_888, new Size(1024, 768));
        StreamSpec raw = requiredOutput(lens, ImageFormat.RAW10, new Size(4000, 3000));
        return probe(camera, handler, "Pixel Photo preview + metering + RAW10", List.of(preview, metering),
                List.of(raw), zoom, topology, report);
    }

    private static StreamSpec requiredOutput(Lens lens, int format, Size size) {
        return new StreamSpec(lens.id, null, format, Arrays.asList(lens.sizes(format)).contains(size) ? size : null);
    }

    private static boolean probe(CameraDevice camera, Handler handler, String label, List<StreamSpec> preview,
            List<StreamSpec> raw, ZoomControl zoom, Topology proof, StringBuilder report) throws InterruptedException {
        report.append(label).append('\n');
        List<StreamSpec> streams = new ArrayList<>(preview);
        streams.addAll(raw);
        if (streams.stream().anyMatch(stream -> stream.size == null)) {
            report.append("  Required output format unavailable.\n");
            return false;
        }
        CompletableFuture<CameraCaptureSession> configured = new CompletableFuture<>();
        List<Output> outputs = new ArrayList<>();
        String stage = "configuration";
        try {
            List<OutputConfiguration> configurations = new ArrayList<>();
            for (StreamSpec stream : streams) {
                Output output = new Output(stream, handler);
                outputs.add(output);
                configurations.add(output.configuration());
            }
            var sessionConfig = new SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
                    configurations, Runnable::run,
                    new CameraCaptureSession.StateCallback() {
                        @Override public void onConfigured(CameraCaptureSession session) {
                            if (!configured.complete(session)) session.close();
                        }

                        @Override public void onConfigureFailed(CameraCaptureSession session) {
                            session.close();
                            configured.completeExceptionally(new IllegalStateException("HAL rejected the streams"));
                        }
                    });
            camera.createCaptureSession(sessionConfig);
            CameraCaptureSession session = configured.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            stage = "preview";
            CaptureRequest.Builder request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            List<Output> previews = outputs.subList(0, preview.size());
            List<Output> rawOutputs = outputs.subList(preview.size(), outputs.size());
            for (Output output : previews) request.addTarget(output.reader.getSurface());
            if (zoom == null) {
                session.setRepeatingRequest(request.build(), null, handler);
                awaitFrames(previews);
                if (!rawOutputs.isEmpty()) {
                    stage = "RAW capture while preview is active";
                    captureRaw(camera, session, handler, previews, rawOutputs, null, 1f, null, report);
                } else {
                    Thread.sleep(350);
                }
            } else {
                boolean verified = true;
                for (int i = 0; i < ZOOM_SWEEP.length; i++) {
                    float ratio = ZOOM_SWEEP[i];
                    stage = "preview at " + ratio + "×";
                    Output viewfinder = previews.get(0);
                    int before = viewfinder.frameCount();
                    List<CompletableFuture<Void>> frames = new ArrayList<>();
                    for (Output previewOutput : previews) frames.add(previewOutput.nextFrame());
                    zoom.apply(request, ratio);
                    Results results = new Results(3);
                    session.setRepeatingRequest(request.build(), results, handler);
                    TotalCaptureResult result = results.await();
                    CompletableFuture.allOf(frames.toArray(CompletableFuture<?>[]::new))
                            .get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                    report.append("  Requested ").append(ratio).append("× ").append(zoom.describe(result))
                            .append(" preview frames +").append(viewfinder.frameCount() - before).append('\n');
                    if (proof != null) {
                        verified &= zoom.matchesRatio(result, ratio);
                        if (i == 0 || ratio == MIN_ZOOM || ratio == 2f) {
                            verified &= expectedSensor(proof, ratio).equals(activeSensor(result));
                        }
                    }
                    if (!rawOutputs.isEmpty() && (i == 0 || ratio == MIN_ZOOM || (proof != null && ratio == 2f))) {
                        stage = "RAW capture at " + ratio + "×";
                        Output activeRaw = rawOutputs.get(ratio < 1f ? rawOutputs.size() - 1 : 0);
                        boolean usable = captureRaw(camera, session, handler, previews, List.of(activeRaw),
                                zoom, ratio, proof, report);
                        if (proof != null) verified &= usable;
                    }
                }
                if (!verified) {
                    report.append("  The zoom results or RAW samples did not establish Pixel Photo compatibility.\n");
                    return false;
                }
            }
            report.append("  All configured outputs produced frames.\n");
            return true;
        } catch (TimeoutException exception) {
            report.append("  Timed out during ").append(stage).append(".\n");
        } catch (ExecutionException exception) {
            report.append("  Failed during ").append(stage).append(": ").append(exception.getCause()).append('\n');
        } catch (CameraAccessException | RuntimeException exception) {
            report.append("  Failed during ").append(stage).append(": ").append(exception).append('\n');
        } finally {
            FairphoneStabilizationTest.closeResult(configured);
            for (Output output : outputs) {
                report.append(output.summary());
                output.reader.close();
            }
        }
        return false;
    }

    private static boolean captureRaw(CameraDevice camera, CameraCaptureSession session, Handler handler,
            List<Output> previews, List<Output> raw, ZoomControl zoom, float ratio, Topology proof, StringBuilder report)
            throws CameraAccessException, InterruptedException, ExecutionException, TimeoutException {
        CaptureRequest.Builder shot = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
        if (zoom != null) zoom.apply(shot, ratio);
        for (Output output : previews) shot.addTarget(output.reader.getSurface());
        for (Output output : raw) shot.addTarget(output.reader.getSurface());
        List<CompletableFuture<RawSample>> samples = new ArrayList<>();
        for (Output output : raw) samples.add(output.nextSample());
        Results results = new Results(1);
        session.capture(shot.build(), results, handler);
        TotalCaptureResult result = results.await();
        report.append("  RAW at ").append(ratio).append("× physical metadata IDs ")
                .append(result.getPhysicalCameraResults().keySet());
        if (zoom != null) report.append(' ').append(zoom.describe(result));
        report.append('\n');
        boolean usable = proof == null || (zoom.matchesRatio(result, ratio)
                && expectedSensor(proof, ratio).equals(activeSensor(result)));
        float blackLevel = 0f;
        float[] levels = result.get(CaptureResult.SENSOR_DYNAMIC_BLACK_LEVEL);
        if (levels != null) for (float level : levels) blackLevel = Math.max(blackLevel, level);
        else if (proof != null) {
            var pattern = proof.logical.info.get(CameraCharacteristics.SENSOR_BLACK_LEVEL_PATTERN);
            if (pattern != null) {
                for (int i = 0; i < 4; i++) blackLevel = Math.max(blackLevel, pattern.getOffsetForIndex(i % 2, i / 2));
            }
        }
        for (int i = 0; i < raw.size(); i++) {
            RawSample sample = samples.get(i).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            report.append("    RAW ID ").append(raw.get(i).spec.id).append(' ').append(sample).append('\n');
            if (proof != null) {
                usable &= sample.stats.hasSceneSignal(blackLevel)
                        && Long.valueOf(sample.timestamp).equals(result.get(CaptureResult.SENSOR_TIMESTAMP));
            }
        }
        int[] atCapture = previews.stream().mapToInt(Output::frameCount).toArray();
        Thread.sleep(350);
        for (int i = 0; i < previews.size(); i++) {
            if (previews.get(i).frameCount() == atCapture[i]) {
                report.append("  No new frame on preview ID ").append(previews.get(i).spec.id)
                        .append(" in the first 350 ms after RAW arrived.\n");
            }
        }
        return usable;
    }

    private static String expectedSensor(Topology proof, float ratio) {
        return ratio < 1f ? proof.ultrawide.id : proof.wide.id;
    }

    private static String activeSensor(TotalCaptureResult result) {
        return result.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID);
    }

    private static ZoomControl zoomControl(CameraCharacteristics info, StringBuilder report) {
        FairphoneLogicalZoom.VendorControl vendor = FairphoneLogicalZoom.vendorControl(info);
        report.append("Fairphone zoom key ").append(FairphoneLogicalZoom.VENDOR_ZOOM).append(" request=")
                .append(vendor != null).append(" result=").append(vendor != null && vendor.result() != null).append('\n');
        if (vendor != null) return new ZoomControl(vendor, vendor.result());
        Range<Float> range = info.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
        if (range != null && range.contains(MIN_ZOOM) && range.contains(2f)) {
            return new ZoomControl(null, CaptureResult.CONTROL_ZOOM_RATIO);
        }
        report.append("No exposed request for a 1× to 0.6× sweep on the logical camera.\n");
        return null;
    }

    private record ZoomControl(FairphoneLogicalZoom.VendorControl vendor, CaptureResult.Key<?> result) {
        void apply(CaptureRequest.Builder builder, float ratio) {
            if (vendor != null) vendor.apply(builder, ratio);
            else builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, ratio);
        }

        boolean matchesRatio(TotalCaptureResult capture, float wanted) {
            return result != null && capture.get(result) instanceof Float actual && Math.abs(actual - wanted) <= .025f;
        }

        String describe(TotalCaptureResult capture) {
            return "reportedZoom=" + (result == null ? null : capture.get(result))
                    + " activePhysical=" + capture.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID)
                    + " focalMm=" + capture.get(CaptureResult.LENS_FOCAL_LENGTH);
        }
    }

    private static final class Results extends CameraCaptureSession.CaptureCallback {
        private final CompletableFuture<TotalCaptureResult> result = new CompletableFuture<>();
        private int remaining;

        Results(int count) {
            remaining = count;
        }

        @Override public void onCaptureCompleted(CameraCaptureSession session, CaptureRequest request,
                TotalCaptureResult capture) {
            if (--remaining == 0) result.complete(capture);
        }

        @Override public void onCaptureFailed(CameraCaptureSession session, CaptureRequest request,
                CaptureFailure failure) {
            result.completeExceptionally(new IllegalStateException("Camera2 capture failed (" + failure.getReason() + ")"));
        }

        TotalCaptureResult await() throws InterruptedException, ExecutionException, TimeoutException {
            return result.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
    }

    private static void awaitFrames(List<Output> outputs)
            throws InterruptedException, ExecutionException, TimeoutException {
        CompletableFuture.allOf(outputs.stream().map(output -> output.firstFrame)
                .toArray(CompletableFuture<?>[]::new)).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    private static Topology findTopology(CameraManager manager) throws CameraAccessException {
        Topology first = null;
        for (String id : manager.getCameraIdList()) {
            Lens logical = new Lens(id, manager.getCameraCharacteristics(id));
            if (!logical.rear() || logical.info.getPhysicalCameraIds().size() < 2) continue;
            List<Lens> physical = new ArrayList<>();
            for (String sensor : logical.info.getPhysicalCameraIds()) {
                try {
                    Lens lens = new Lens(sensor, manager.getCameraCharacteristics(sensor));
                    if (lens.rear() && Double.isFinite(lens.focalRatio())) physical.add(lens);
                } catch (IllegalArgumentException ignored) {
                    // Some HALs list hidden sensor IDs without exposing their characteristics.
                }
            }
            physical.sort(Comparator.comparingDouble(Lens::focalRatio));
            for (int i = 1; i < physical.size(); i++) {
                Lens ultra = physical.get(0);
                Lens wide = physical.get(i);
                double ratio = ultra.focalRatio() / wide.focalRatio();
                if (ratio >= .45 && ratio <= .8) {
                    Topology candidate = new Topology(logical, wide, ultra);
                    if ("SAT".equals(vendorCameraType(logical.info))) return candidate;
                    if (first == null) first = candidate;
                    break;
                }
            }
        }
        return first;
    }

    private static String vendorCameraType(CameraCharacteristics info) {
        for (CameraCharacteristics.Key<?> key : info.getKeys()) {
            if (CAMERA_TYPE.equals(key.getName()) && info.get(key) instanceof byte[] value) {
                return new String(value, StandardCharsets.UTF_8).trim();
            }
        }
        return "unreported";
    }

    private static List<StreamSpec> rawStreams(Topology topology) {
        for (int format : new int[]{ImageFormat.RAW10, ImageFormat.RAW_SENSOR}) {
            Size[] wide = topology.wide.sizes(format);
            Size[] ultra = topology.ultrawide.sizes(format);
            if (wide.length == 0 || ultra.length == 0) continue;
            Size shared = Arrays.stream(wide).filter(Arrays.asList(ultra)::contains)
                    .max(Comparator.comparingInt(FairphoneLensHandoffTest::pixels)).orElse(null);
            Size wideSize = shared == null ? largest(wide) : shared;
            Size ultraSize = shared == null ? largest(ultra) : shared;
            return List.of(new StreamSpec(topology.wide.id, topology.wide.id, format, wideSize),
                    new StreamSpec(topology.ultrawide.id, topology.ultrawide.id, format, ultraSize));
        }
        return List.of();
    }

    private static StreamSpec logicalRaw(Lens lens) {
        for (int format : new int[]{ImageFormat.RAW10, ImageFormat.RAW_SENSOR}) {
            Size[] sizes = lens.sizes(format);
            if (sizes.length != 0) return new StreamSpec(lens.id, null, format, largest(sizes));
        }
        return null;
    }

    private static Size previewSize(Lens lens, int format) {
        return Arrays.stream(lens.sizes(format))
                .min(Comparator.comparingInt(size -> Math.abs(pixels(size) - PREVIEW_PIXELS))).orElse(null);
    }

    private static Size largest(Size[] sizes) {
        return Arrays.stream(sizes).max(Comparator.comparingInt(FairphoneLensHandoffTest::pixels)).orElseThrow();
    }

    private static int pixels(Size size) {
        return size.getWidth() * size.getHeight();
    }

    private record Lens(String id, CameraCharacteristics info) {
        boolean rear() {
            return Integer.valueOf(CameraCharacteristics.LENS_FACING_BACK).equals(info.get(CameraCharacteristics.LENS_FACING));
        }

        double focalRatio() {
            return CameraCompatibility.focalRatio(info);
        }

        Size[] sizes(int format) {
            StreamConfigurationMap map = info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size[] sizes = map == null ? null : map.getOutputSizes(format);
            return sizes == null ? new Size[0] : sizes;
        }
    }

    private record Topology(Lens logical, Lens wide, Lens ultrawide) {}

    private record StreamSpec(String id, String physicalId, int format, Size size) {}

    private record RawSample(long timestamp, int rowStride, FairphoneHdrCaptureDiagnostics.RawStatistics stats) {
        @Override public String toString() {
            return "timestamp=" + timestamp + " rowStride=" + rowStride + ' ' + stats;
        }
    }

    private static final class Output {
        private final StreamSpec spec;
        private final ImageReader reader;
        private final CompletableFuture<Void> firstFrame = new CompletableFuture<>();
        private CompletableFuture<Void> nextFrame;
        private CompletableFuture<RawSample> sample;
        private int frames;
        private long lastTimestamp;
        private long maxGapNanos;

        Output(StreamSpec spec, Handler handler) {
            this.spec = spec;
            reader = ImageReader.newInstance(spec.size.getWidth(), spec.size.getHeight(), spec.format, 3);
            reader.setOnImageAvailableListener(this::read, handler);
        }

        OutputConfiguration configuration() {
            OutputConfiguration output = new OutputConfiguration(reader.getSurface());
            if (spec.physicalId != null) output.setPhysicalCameraId(spec.physicalId);
            return output;
        }

        private synchronized void read(ImageReader source) {
            try (Image image = source.acquireNextImage()) {
                if (image == null) return;
                long timestamp = image.getTimestamp();
                if (lastTimestamp > 0) maxGapNanos = Math.max(maxGapNanos, timestamp - lastTimestamp);
                lastTimestamp = timestamp;
                frames++;
                firstFrame.complete(null);
                if (nextFrame != null) nextFrame.complete(null);
                if (sample != null && !sample.isDone()) {
                    Image.Plane plane = image.getPlanes()[0];
                    int stride = plane.getRowStride();
                    sample.complete(new RawSample(timestamp, stride,
                            FairphoneHdrCaptureDiagnostics.rawStatistics(spec.format, image.getWidth(), image.getHeight(),
                                    stride, plane.getPixelStride(), plane.getBuffer())));
                }
            } catch (RuntimeException exception) {
                firstFrame.completeExceptionally(exception);
                if (nextFrame != null) nextFrame.completeExceptionally(exception);
                if (sample != null) sample.completeExceptionally(exception);
            }
        }

        synchronized CompletableFuture<RawSample> nextSample() {
            sample = new CompletableFuture<>();
            return sample;
        }

        synchronized CompletableFuture<Void> nextFrame() {
            nextFrame = new CompletableFuture<>();
            return nextFrame;
        }

        synchronized int frameCount() {
            return frames;
        }

        synchronized String summary() {
            return "  " + (spec.physicalId == null ? "logical" : "physical") + " ID " + spec.id
                    + " " + spec.size + " format=" + spec.format + " frames=" + frames
                    + (frames > 1 ? " max timestamp gap=" + TimeUnit.NANOSECONDS.toMillis(maxGapNanos) + " ms" : "")
                    + "\n";
        }
    }
}
