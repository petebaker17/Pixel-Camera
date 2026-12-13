package com.google.android.patch.cameralooks;

import android.content.Context;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.OisSample;
import android.os.SystemClock;
import android.util.AtomicFile;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public final class FairphoneStabilization {
    private static final String TAG = "PixelCameraFairphone";
    private static final int SAVED_READINGS = 12;
    private static final long SESSION_GAP_MS = 2500;
    private static final Map<String, Reading> readings = new LinkedHashMap<>();
    private static volatile AtomicFile output;
    private static ScheduledExecutorService writer;
    private static boolean writePending;

    private FairphoneStabilization() {}

    static void initialize(Context context) {
        output = reportFile(context);
    }

    private static AtomicFile reportFile(Context context) {
        return new AtomicFile(new File(context.getFilesDir(), "fairphone-stabilization.txt"));
    }

    static String readPixelReport(Context context) {
        try {
            // Read the committed file directly. AtomicFile.openRead can discard
            // the temporary file while the camera process is still writing it.
            return new String(Files.readAllBytes(reportFile(context).getBaseFile().toPath()),
                    StandardCharsets.UTF_8);
        } catch (IOException exception) {
            return "No Pixel Camera capture results have been recorded yet. Run Photo or Video and return here.\n";
        }
    }

    public static void recordPixelFrame(String id, CaptureRequest request, TotalCaptureResult result) {
        if (output == null || result.getFrameNumber() % 3 != 0) return;
        try {
            FairphoneCameraSweep.observeFrame(id, result);
            if (!FairphoneDiagnosticsConsent.enabled()) return;
            Frame frame = new Frame(id, request, result);
            synchronized (readings) {
                String key = frame.id + "/" + frame.activeId + "/" + frame.intent + "/" + frame.zoomBand();
                Reading reading = readings.remove(key);
                if (reading == null) reading = new Reading();
                reading.add(frame);
                readings.put(key, reading);
                if (readings.size() > SAVED_READINGS) readings.remove(readings.keySet().iterator().next());
                if (!writePending) {
                    if (writer == null) writer = Executors.newSingleThreadScheduledExecutor();
                    writer.schedule(FairphoneStabilization::writePixelReport, 1, TimeUnit.SECONDS);
                    writePending = true;
                }
            }
        } catch (RuntimeException exception) {
            // Optional Camera2 result metadata must never interrupt the stock callback.
            Log.w(TAG, "Could not read stabilization metadata", exception);
        }
    }

    private static void writePixelReport() {
        StringBuilder report = new StringBuilder();
        synchronized (readings) {
            writePending = false;
            for (Reading reading : readings.values()) report.append(reading.summary()).append('\n');
        }
        AtomicFile file = output;
        FileOutputStream stream = null;
        try {
            stream = file.startWrite();
            stream.write(report.toString().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(stream);
        } catch (IOException | RuntimeException exception) {
            if (stream != null) file.failWrite(stream);
            Log.w(TAG, "Could not save stabilization diagnostics", exception);
        }
    }

    static final class Frame {
        final String id;
        final String activeId;
        final Integer intent;
        final Float requestedZoom;
        final Float resultZoom;
        final Integer requestedOis;
        final Integer resultOis;
        final Integer requestedOisData;
        final Integer resultOisData;
        final Integer requestedEis;
        final Integer resultEis;
        final OisSample[] samples;
        final long elapsed = SystemClock.elapsedRealtime();
        final long wallTime = System.currentTimeMillis();

        Frame(String id, CaptureRequest request, TotalCaptureResult result) {
            this.id = id;
            activeId = result.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID);
            intent = request.get(CaptureRequest.CONTROL_CAPTURE_INTENT);
            requestedZoom = request.get(CaptureRequest.CONTROL_ZOOM_RATIO);
            resultZoom = result.get(CaptureResult.CONTROL_ZOOM_RATIO);
            requestedOis = request.get(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE);
            requestedOisData = request.get(CaptureRequest.STATISTICS_OIS_DATA_MODE);
            requestedEis = request.get(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE);
            resultEis = result.get(CaptureResult.CONTROL_VIDEO_STABILIZATION_MODE);
            CaptureResult physical = activeId == null ? null : result.getPhysicalCameraTotalResults().get(activeId);
            Integer physicalOis = physical == null ? null : physical.get(CaptureResult.LENS_OPTICAL_STABILIZATION_MODE);
            resultOis = physicalOis == null ? result.get(CaptureResult.LENS_OPTICAL_STABILIZATION_MODE) : physicalOis;
            OisSample[] physicalSamples = physical == null ? null : physical.get(CaptureResult.STATISTICS_OIS_SAMPLES);
            CaptureResult sampleResult = physicalSamples == null ? result : physical;
            resultOisData = sampleResult.get(CaptureResult.STATISTICS_OIS_DATA_MODE);
            samples = physicalSamples == null ? result.get(CaptureResult.STATISTICS_OIS_SAMPLES) : physicalSamples;
        }

        String zoomBand() {
            Float zoom = resultZoom == null ? requestedZoom : resultZoom;
            if (zoom == null || !Float.isFinite(zoom)) return "unknown";
            if (Math.abs(zoom - 1f) <= .03f) return "1×";
            return zoom < 1f ? "below 1×" : "above 1×";
        }
    }

    static final class Reading {
        private Frame last;
        private int frames;
        private int sampleFrames;
        private int advancingFrames;
        private int sampleCount;
        private long newestSample;

        void add(Frame frame) {
            if (last != null && (frame.elapsed - last.elapsed > SESSION_GAP_MS
                    || !Objects.equals(frame.resultOis, last.resultOis)
                    || !Objects.equals(frame.resultOisData, last.resultOisData)
                    || !Objects.equals(frame.resultEis, last.resultEis))) {
                frames = sampleFrames = advancingFrames = sampleCount = 0;
                newestSample = 0;
            }
            last = frame;
            frames++;
            if (frame.samples == null || frame.samples.length == 0) return;

            sampleFrames++;
            sampleCount += frame.samples.length;
            long previousSample = newestSample;
            for (OisSample sample : frame.samples) newestSample = Math.max(newestSample, sample.getTimestamp());
            if (newestSample > previousSample) advancingFrames++;
        }

        String summary() {
            if (last == null) return "No matching capture results.\n";
            String freshness = advancingFrames >= 2 ? "timestamps advanced across frames"
                    : sampleFrames > 0 ? "advancing timestamps unconfirmed" : "no samples returned";
            return "Camera " + last.id + ", active physical ID "
                    + (last.activeId == null ? "not reported" : last.activeId)
                    + ", " + intent(last.intent) + ", zoom requested " + zoom(last.requestedZoom)
                    + ", reported " + zoom(last.resultZoom)
                    + "\n  OIS requested " + mode(last.requestedOis, false) + ", reported " + mode(last.resultOis, false)
                    + "\n  OIS sample reporting requested " + mode(last.requestedOisData, false)
                    + ", reported " + mode(last.resultOisData, false)
                    + "\n  OIS samples " + sampleCount + " from " + sampleFrames + "/" + frames
                    + " observed frames, " + freshness
                    + "\n  EIS requested " + mode(last.requestedEis, true) + ", reported " + mode(last.resultEis, true)
                    + "\n  Last observed " + Instant.ofEpochMilli(last.wallTime) + "\n";
        }
    }

    private static String zoom(Float value) {
        return value == null ? "not reported" : value + "×";
    }

    private static String mode(Integer value, boolean eis) {
        if (value == null) return "not reported";
        return switch (value) {
            case 0 -> "OFF";
            case 1 -> "ON";
            case 2 -> eis ? "PREVIEW_STABILIZATION" : value.toString();
            default -> value.toString();
        };
    }

    private static String intent(Integer value) {
        if (value == null) return "intent not reported";
        return switch (value) {
            case CaptureRequest.CONTROL_CAPTURE_INTENT_PREVIEW -> "preview intent";
            case CaptureRequest.CONTROL_CAPTURE_INTENT_STILL_CAPTURE -> "still capture intent";
            case CaptureRequest.CONTROL_CAPTURE_INTENT_VIDEO_RECORD -> "video record intent";
            case CaptureRequest.CONTROL_CAPTURE_INTENT_VIDEO_SNAPSHOT -> "video snapshot intent";
            default -> "Camera2 intent " + value;
        };
    }
}
