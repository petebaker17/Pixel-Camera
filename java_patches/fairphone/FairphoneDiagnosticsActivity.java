package com.google.android.patch.cameralooks;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.ApplicationExitInfo;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

public final class FairphoneDiagnosticsActivity extends Activity {
    private static final String TITLE = "Camera diagnostics";
    private static final String REAR_LENS_TEST = "Test rear lens handoff and stabilization";
    private static final String PREVIEW_VERSION = "__FAIRPHONE_PREVIEW_VERSION__";
    private static final int CAMERA_PERMISSION_REQUEST = 1;
    private TextView reportView;
    private Button test;
    private Button share;
    private Button copy;
    private Thread reportThread;
    private Thread testThread;
    private String testReport;
    private String displayedReport;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(savedInstanceState);
        if (!FairphoneCompatibility.isSupportedDevice()) {
            finish();
            return;
        }

        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (16 * getResources().getDisplayMetrics().density);
        screen.setPadding(padding, padding, padding, padding);

        TextView title = new TextView(this);
        title.setText(TITLE);
        title.setTextSize(24);
        screen.addView(title);

        FairphoneDiagnosticsConsent.refresh(this);
        Switch collect = new Switch(this);
        collect.setText("Collect camera diagnostics");
        collect.setChecked(FairphoneDiagnosticsConsent.enabled());
        collect.setOnClickListener(view -> {
            try {
                FairphoneDiagnosticsConsent.set(this, collect.isChecked());
                refreshReport();
            } catch (IOException | RuntimeException exception) {
                collect.setChecked(FairphoneDiagnosticsConsent.enabled());
                Toast.makeText(this, "Could not save the diagnostics choice.", Toast.LENGTH_SHORT).show();
            }
        });
        screen.addView(collect);

        reportView = new TextView(this);
        reportView.setText("Reading camera diagnostics…");
        reportView.setTextIsSelectable(true);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(reportView);
        screen.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        test = new Button(this);
        test.setText(REAR_LENS_TEST);
        test.setOnClickListener(view -> startTest());
        screen.addView(test);

        Button sweep = new Button(this);
        sweep.setText("Run camera test");
        sweep.setOnClickListener(view -> new AlertDialog.Builder(this)
                .setTitle("Run camera test")
                .setMessage("Camera will switch modes and save test photos and short clips to your gallery. "
                        + "Point the phone at a test scene and leave Camera open until the run finishes.")
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton("Run test", (dialog, which) -> launchSweep())
                .show());
        screen.addView(sweep);

        share = new Button(this);
        share.setText("Share report");
        share.setEnabled(false);
        screen.addView(share);

        share.setOnClickListener(view -> share(displayedReport));

        copy = new Button(this);
        copy.setText("Copy report");
        copy.setEnabled(false);
        screen.addView(copy);
        copy.setOnClickListener(view -> getSystemService(ClipboardManager.class)
                .setPrimaryClip(ClipData.newPlainText(TITLE, displayedReport)));
        Button issues = new Button(this);
        issues.setText("Open GitHub issues");
        issues.setOnClickListener(view -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://github.com/petebaker17/Pixel-Camera/issues/new")));
            } catch (android.content.ActivityNotFoundException exception) {
                Toast.makeText(this, "No browser is available.", Toast.LENGTH_SHORT).show();
            }
        });
        screen.addView(issues);
        setContentView(screen);
        if (savedInstanceState != null) testReport = savedInstanceState.getString("stabilization");
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (reportView != null) refreshReport();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (testThread != null) testThread.interrupt();
        testThread = null;
        if (test != null) {
            test.setEnabled(true);
            test.setText(REAR_LENS_TEST);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("stabilization", testReport);
    }

    private void refreshReport() {
        String latestTest = testReport;
        reportThread = new Thread(() -> {
            Thread worker = Thread.currentThread();
            String report = readReport(latestTest);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || reportThread != worker) return;
                displayedReport = report;
                reportView.setText(report);
                share.setEnabled(true);
                copy.setEnabled(true);
            });
        }, "CameraReport");
        reportThread.start();
    }

    private void startTest() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] { Manifest.permission.CAMERA }, CAMERA_PERMISSION_REQUEST);
            return;
        }
        test.setEnabled(false);
        test.setText("Testing rear lenses…");
        testThread = new Thread(() -> {
            Thread worker = Thread.currentThread();
            String result;
            try {
                result = FairphoneStabilizationTest.run(this);
            } catch (InterruptedException exception) {
                return;
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || testThread != worker) return;
                testThread = null;
                testReport = result;
                test.setEnabled(true);
                test.setText(REAR_LENS_TEST);
                refreshReport();
            });
        }, "CameraStabilizationTest");
        testThread.start();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != CAMERA_PERMISSION_REQUEST || test == null) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            startTest();
        } else {
            testReport = "Camera permission is needed to run the Camera2 tests.\n";
            refreshReport();
        }
    }

    private void launchSweep() {
        if (testThread != null) {
            Toast.makeText(this, "Wait for the rear lens test to finish.", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            FairphoneSweepReport.queue(this);
            startActivity(new Intent(Intent.ACTION_MAIN).setClassName(this, FairphoneCameraSweep.CAMERA)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
        } catch (IOException | RuntimeException exception) {
            Toast.makeText(this, "Could not start the camera test.", Toast.LENGTH_LONG).show();
        }
    }

    private void share(String report) {
        Intent intent = new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, TITLE)
                .putExtra(Intent.EXTRA_TEXT, report);
        startActivity(Intent.createChooser(intent, "Share camera report"));
    }

    private String readReport(String latestTest) {
        StringBuilder report = new StringBuilder(TITLE).append('\n')
                .append("Fairphone preview ").append(PREVIEW_VERSION).append('\n')
                .append("Device ").append(Build.DEVICE).append(", Android API ")
                .append(Build.VERSION.SDK_INT).append('\n')
                .append("\nPixel Camera mode tests\n")
                .append(FairphoneSweepReport.display(this))
                .append("\nCamera2 rear lens and stabilization tests\n")
                .append(latestTest == null ? "Run the test above to check both rear lenses.\n" : latestTest)
                .append("\nPixel Camera stabilization readings\n")
                .append(FairphoneDiagnosticsConsent.enabled() ? FairphoneStabilization.readPixelReport(this)
                        : "Turn on Collect camera diagnostics to log normal Pixel Camera sessions.\n")
                .append("\nGoogle HDR+ photo processing\n")
                .append(FairphoneDiagnosticsConsent.enabled() ? FairphoneHdrCaptureDiagnostics.readReport(this)
                        : "Turn on Collect camera diagnostics to record photo processing.\n").append('\n');
        ActivityManager manager = getSystemService(ActivityManager.class);
        if (manager == null) return report.append("Android crash history is unavailable.\n").toString();
        try {
            for (ApplicationExitInfo exit : manager.getHistoricalProcessExitReasons(getPackageName(), 0, 16)) {
                if (!getPackageName().equals(exit.getProcessName())) continue;
                int reason = exit.getReason();
                if (reason != ApplicationExitInfo.REASON_CRASH_NATIVE && reason != ApplicationExitInfo.REASON_CRASH
                        && reason != ApplicationExitInfo.REASON_ANR) continue;
                report.append("Android exit reason ")
                        .append(reason == ApplicationExitInfo.REASON_CRASH_NATIVE ? "native crash (signal " + exit.getStatus() + ")"
                                : reason == ApplicationExitInfo.REASON_CRASH ? "Java crash" : "app stopped responding")
                        .append('\n');
                appendState(exit, report);
                if (reason == ApplicationExitInfo.REASON_CRASH_NATIVE) appendTrace(exit, report);
                return report.toString();
            }
            report.append("No recent camera crash in Android's exit history.\n");
        } catch (RuntimeException exception) {
            report.append("Android crash history is unavailable.\n");
        }
        return report.toString();
    }

    private static void appendState(ApplicationExitInfo exit, StringBuilder report) {
        byte[] summary = exit.getProcessStateSummary();
        if (summary == null || !FairphoneDiagnosticsConsent.enabled()) return;
        String state = new String(summary, StandardCharsets.US_ASCII);
        String captureStage = FairphoneHdrCaptureDiagnostics.describeCheckpoint(state);
        if (captureStage != null) {
            report.append("Last HDR+ checkpoint before exit\n").append(captureStage).append('\n');
            return;
        }
        if (state.matches("fp1 Gcam_Create=[0-9]{1,10}( stage=(enter|ready|failed))?"
                + "( [0-9]{1,3}/-?[0-9]{1,2}/-?[0-9]{1,2}/J?Y?R?)*")) {
            report.append("Last startup checkpoint and sensor count: ").append(state.substring(4)).append('\n')
                    .append("Camera entries use ID/facing/hardware level/formats. J=JPEG, Y=YUV, R=RAW.\n");
        }
    }

    private static void appendTrace(ApplicationExitInfo exit, StringBuilder report) {
        try (InputStream trace = exit.getTraceInputStream()) {
            if (trace == null) {
                report.append("Android did not retain the native crash trace.\n");
                return;
            }
            StringBuilder backtrace = new StringBuilder();
            FairphoneTombstone.append(trace, backtrace);
            report.append(backtrace.length() == 0 ? "No crashing-thread frames in the native trace.\n" : backtrace);
        } catch (IOException | RuntimeException exception) {
            report.append("Android's native crash trace could not be read.\n");
        }
    }
}
