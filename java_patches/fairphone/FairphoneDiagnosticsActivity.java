package com.google.android.patch.cameralooks;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

public final class FairphoneDiagnosticsActivity extends Activity {
    private static final String TITLE = "Camera diagnostics";
    private static final String PREVIEW_VERSION = "__FAIRPHONE_PREVIEW_VERSION__";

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

        TextView reportView = new TextView(this);
        reportView.setText("Reading the most recent camera crash…");
        reportView.setTextIsSelectable(true);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(reportView);
        screen.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        Button share = new Button(this);
        share.setText("Share report");
        share.setEnabled(false);
        screen.addView(share);

        Button copy = new Button(this);
        copy.setText("Copy report");
        copy.setEnabled(false);
        screen.addView(copy);
        setContentView(screen);

        new Thread(() -> {
            String report = readReport();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                reportView.setText(report);
                share.setOnClickListener(view -> share(report));
                copy.setOnClickListener(view -> getSystemService(ClipboardManager.class)
                        .setPrimaryClip(ClipData.newPlainText(TITLE, report)));
                share.setEnabled(true);
                copy.setEnabled(true);
            });
        }, "CameraReport").start();
    }

    private void share(String report) {
        Intent intent = new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, TITLE)
                .putExtra(Intent.EXTRA_TEXT, report);
        startActivity(Intent.createChooser(intent, "Share camera report"));
    }

    private String readReport() {
        StringBuilder report = new StringBuilder(TITLE).append('\n')
                .append("Fairphone preview ").append(PREVIEW_VERSION).append('\n')
                .append("Device ").append(Build.DEVICE).append(", Android API ")
                .append(Build.VERSION.SDK_INT).append('\n');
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
        if (summary == null) return;
        String state = new String(summary, StandardCharsets.US_ASCII);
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
