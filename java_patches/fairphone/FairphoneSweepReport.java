package com.google.android.patch.cameralooks;

import android.content.Context;
import android.util.AtomicFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;

final class FairphoneSweepReport {
    private static final String REPORT = "fairphone-camera-sweep.txt";
    private static final String QUEUED = "Queued: opening Pixel Camera.";
    final long started;
    private final File path;
    private final StringBuilder entries = new StringBuilder();

    private FairphoneSweepReport(File path, long started) {
        this.path = path;
        this.started = started;
    }

    static void queue(Context context) throws IOException {
        new FairphoneSweepReport(new File(context.getFilesDir(), REPORT), System.currentTimeMillis()).save(QUEUED);
    }

    static FairphoneSweepReport claim(Context context) throws IOException {
        File path = new File(context.getFilesDir(), REPORT);
        if (!path.isFile() || System.currentTimeMillis() - path.lastModified() > 30_000) return null;
        String[] fields = read(path).split("\n", 3);
        if (fields.length < 3 || !fields[1].equals(QUEUED)) return null;
        FairphoneSweepReport report = new FairphoneSweepReport(path, Long.parseLong(fields[0]));
        report.save("Running: waiting for the camera preview.");
        return report;
    }

    static String display(Context context) {
        File path = new File(context.getFilesDir(), REPORT);
        try {
            String[] fields = read(path).split("\n", 3);
            if (fields.length < 3) return "The test report could not be read.\n";
            return "Started " + Instant.ofEpochMilli(Long.parseLong(fields[0])) + "\n" + fields[1]
                    + (fields[1].startsWith("Running:") || fields[1].equals(QUEUED)
                        ? "\nIf Camera closed or stopped responding, this is the last recorded step." : "")
                    + "\n" + fields[2];
        } catch (IOException | NumberFormatException exception) {
            return "Run the camera test to check modes, lenses, saved files, and Settings.\n";
        }
    }

    void add(String result, String name, String detail) {
        entries.append(result).append(" — ").append(name).append(" — ").append(detail).append('\n');
    }

    void save(String status) throws IOException {
        AtomicFile atomic = new AtomicFile(path);
        FileOutputStream stream = null;
        try {
            stream = atomic.startWrite();
            stream.write((started + "\n" + status + "\n" + entries).getBytes(StandardCharsets.UTF_8));
            atomic.finishWrite(stream);
        } catch (IOException | RuntimeException exception) {
            if (stream != null) atomic.failWrite(stream);
            throw exception;
        }
    }

    private static String read(File path) throws IOException {
        // The diagnostics process can read while the camera writes a new checkpoint.
        return new String(Files.readAllBytes(path.toPath()), StandardCharsets.UTF_8);
    }
}
