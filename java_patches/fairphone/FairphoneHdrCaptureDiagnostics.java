package com.google.android.patch.cameralooks;

import android.content.Context;
import android.graphics.ImageFormat;
import android.hardware.camera2.CaptureResult;
import android.util.AtomicFile;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

public final class FairphoneHdrCaptureDiagnostics {
    private static final String TAG = "PixelCameraFairphone";
    private static final String REPORT = "fairphone-hdr-capture";
    private static final String CHECKPOINT_PREFIX = "fph1 ";
    private static final int MAX_EVENTS = 64;
    private static final ArrayDeque<String> events = new ArrayDeque<>();
    private static final Executor writer = Executors.newSingleThreadExecutor(
            task -> new Thread(task, "FairphoneHdrReport"));
    private static AtomicFile report;
    private static String pending;
    private static boolean writing;

    private FairphoneHdrCaptureDiagnostics() {}

    private enum Stage {
        PAYLOAD_SUBMITTED("Sent captured frames to Google HDR+"),
        PAYLOAD_ACCEPTED("Google HDR+ accepted the captured frames"),
        PAYLOAD_REJECTED("Google HDR+ rejected the captured frames"),
        FINAL_IMAGE("Google HDR+ delivered the final processed image to Pixel Camera"),
        SHOT_LOG("Google HDR+ returned a shot log"),
        MERGE_FAILED("Google HDR+ reported a merge failure"),
        ERROR("Google HDR+ reported a processing error"),
        ABORTED("Google HDR+ reported the shot was aborted");

        final String description;

        Stage(String description) {
            this.description = description;
        }
    }

    static synchronized void initialize(Context context) {
        report = reportFile(context);
    }

    public static void submitPayload(int shotId) {
        record(shotId, Stage.PAYLOAD_SUBMITTED);
    }

    public static void payloadResult(int shotId, boolean accepted) {
        record(shotId, accepted ? Stage.PAYLOAD_ACCEPTED : Stage.PAYLOAD_REJECTED);
    }

    public static void finalImage(int shotId) {
        record(shotId, Stage.FINAL_IMAGE);
    }

    public static void payloadFrames(int shotId, int candidates, int rawFrames) {
        if (FairphoneDiagnosticsConsent.enabled()) {
            detail("HDR+ shot=" + shotId + " candidateFrames=" + candidates + " rawFrames=" + rawFrames);
        }
    }

    public static boolean traceRawFrame(int frame) {
        return FairphoneDiagnosticsConsent.enabled()
                && frame >= 0 && (frame < 8 || (frame <= 32 && frame % 8 == 0));
    }

    public static void rawFrame(int shot, int frame, String camera, int format, int width, int height,
                                int rowStride, int pixelStride, ByteBuffer plane, CaptureResult metadata) {
        String prefix = "HDR+ shot=" + shot + " frame=" + frame + " camera=" + camera + " RAW";
        if (plane == null) {
            detail(prefix + " plane unavailable");
            return;
        }
        try {
            String description = prefix + " format=" + format + " size=" + width + "x" + height
                    + " rowStride=" + rowStride + " pixelStride=" + pixelStride + " bytes=" + plane.remaining()
                    + " " + sampleRaw(format, width, height, rowStride, pixelStride, plane);
            if (metadata != null) {
                description += " exposureNs=" + metadata.get(CaptureResult.SENSOR_EXPOSURE_TIME)
                        + " iso=" + metadata.get(CaptureResult.SENSOR_SENSITIVITY)
                        + " blackLevel=" + Arrays.toString(metadata.get(CaptureResult.SENSOR_DYNAMIC_BLACK_LEVEL))
                        + " whiteLevel=" + metadata.get(CaptureResult.SENSOR_DYNAMIC_WHITE_LEVEL);
            }
            detail(description);
        } catch (RuntimeException exception) {
            detail(prefix + " sample error=" + exception.getClass().getSimpleName());
        }
    }

    static String sampleRaw(int format, int width, int height, int rowStride, int pixelStride, ByteBuffer plane) {
        return rawStatistics(format, width, height, rowStride, pixelStride, plane).toString();
    }

    static RawStatistics rawStatistics(int format, int width, int height, int rowStride, int pixelStride,
            ByteBuffer plane) {
        boolean packed = format == ImageFormat.RAW10;
        if ((!packed && (format != ImageFormat.RAW_SENSOR || pixelStride < 2))
                || width <= 0 || height <= 0 || rowStride <= 0
                || (packed && width % 4 != 0)) return new RawStatistics(0, 0, 0, 0, "unsupported-layout");
        long rowBytes = packed ? (long) width / 4 * 5 : (long) (width - 1) * pixelStride + 2;
        if (rowStride < rowBytes || (long) (height - 1) * rowStride + rowBytes > plane.remaining()) {
            return new RawStatistics(0, 0, 0, 0, "short-plane");
        }
        int minimum = Integer.MAX_VALUE;
        int maximum = 0;
        int total = 0;
        int count = 0;
        for (int y = 0; y < 16; y++) {
            int sourceRow = (int) ((long) y * height / 16);
            sourceRow = Math.min(height - 1, (sourceRow & ~1) + (y & 1));
            int row = plane.position() + sourceRow * rowStride;
            for (int x = 0; x < 16; x++) {
                int column = (int) ((long) x * width / 16);
                // Alternate positions within the Bayer pattern across the grid.
                column = Math.min(width - 1, (column & ~1) + (x & 1));
                int sample;
                if (packed) {
                    int group = row + column / 4 * 5;
                    int index = column % 4;
                    sample = ((plane.get(group + index) & 255) << 2)
                            | ((plane.get(group + 4) >>> (index * 2)) & 3);
                } else {
                    int index = row + column * pixelStride;
                    sample = (plane.get(index) & 255) | ((plane.get(index + 1) & 255) << 8);
                }
                minimum = Math.min(minimum, sample);
                maximum = Math.max(maximum, sample);
                total += sample;
                count++;
            }
        }
        return new RawStatistics(count, minimum, total / count, maximum, null);
    }

    record RawStatistics(int count, int min, int mean, int max, String error) {
        boolean hasSceneSignal(float blackLevel) {
            return count > 0 && max > mean && max > blackLevel + 8;
        }

        @Override public String toString() {
            return error == null ? "samples=" + count + " min=" + min + " mean=" + mean + " max=" + max
                    : "samples=" + error;
        }
    }

    public static void rawFrameUnavailable(int shot, int frame, String camera) {
        detail("HDR+ shot=" + shot + " frame=" + frame + " camera=" + camera + " RAW unavailable");
    }

    public static void finalImageFormat(int shot, Object format) {
        if (FairphoneDiagnosticsConsent.enabled()) detail("HDR+ shot=" + shot + " finalFormat=" + format);
    }

    public static void mergedDng(int shot, ByteBuffer dng) {
        if (FairphoneDiagnosticsConsent.enabled()) {
            detail("HDR+ shot=" + shot + " mergedDngBytes=" + (dng == null ? 0 : dng.remaining()));
        }
    }

    public static void shotLog(int shotId, boolean mergeFailed) {
        record(shotId, mergeFailed ? Stage.MERGE_FAILED : Stage.SHOT_LOG);
    }

    public static void shotError(int shotId) {
        record(shotId, Stage.ERROR);
    }

    public static void shotAborted(int shotId) {
        record(shotId, Stage.ABORTED);
    }

    private static synchronized void record(int shotId, Stage stage) {
        if (report == null || !FairphoneDiagnosticsConsent.enabled()) return;

        // Android retains this small checkpoint with native exits, even if
        // the process dies before the report writer completes.
        FairphoneCompatibility.recordProcessCheckpoint(CHECKPOINT_PREFIX + shotId + " " + stage.name());
        detail(describe(shotId, stage));
    }

    static synchronized void detail(String event) {
        if (report == null || !FairphoneDiagnosticsConsent.enabled()) return;
        Log.i(TAG, event);
        if (events.size() == MAX_EVENTS) events.removeFirst();
        events.addLast(event);
        pending = String.join("\n", events) + "\n";
        if (!writing) {
            writing = true;
            writer.execute(() -> writeReports(report));
        }
    }

    private static void writeReports(AtomicFile file) {
        while (true) {
            String snapshot;
            synchronized (FairphoneHdrCaptureDiagnostics.class) {
                snapshot = pending;
                pending = null;
                if (snapshot == null) {
                    writing = false;
                    return;
                }
            }
            if (!FairphoneDiagnosticsConsent.enabled()) continue;
            FileOutputStream stream = null;
            try {
                stream = file.startWrite();
                stream.write(snapshot.getBytes(StandardCharsets.UTF_8));
                file.finishWrite(stream);
            } catch (IOException | RuntimeException exception) {
                if (stream != null) file.failWrite(stream);
                Log.w(TAG, "Could not save HDR+ checkpoints", exception);
            }
        }
    }

    static String describeCheckpoint(String checkpoint) {
        if (!checkpoint.startsWith(CHECKPOINT_PREFIX)) return null;
        String[] fields = checkpoint.substring(CHECKPOINT_PREFIX.length()).split(" ", -1);
        if (fields.length != 2) return null;
        try {
            return describe(Integer.parseInt(fields[0]), Stage.valueOf(fields[1]));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    static String readReport(Context context) {
        try {
            return new String(reportFile(context).readFully(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            return "No saved HDR+ checkpoints. Take a photo with diagnostics enabled.\n";
        }
    }

    private static AtomicFile reportFile(Context context) {
        return new AtomicFile(new File(context.getFilesDir(), REPORT));
    }

    private static String describe(int shotId, Stage stage) {
        return "Shot " + shotId + " · " + stage.description;
    }
}
