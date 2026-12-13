package com.google.android.patch.cameralooks;

import android.content.Context;
import android.util.AtomicFile;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

public final class FairphoneHdrCaptureDiagnostics {
    private static final String TAG = "PixelCameraFairphone";
    private static final String REPORT = "fairphone-hdr-capture";
    private static final String CHECKPOINT_PREFIX = "fph1 ";
    private static final int MAX_EVENTS = 24;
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
        String event = describe(shotId, stage);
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
