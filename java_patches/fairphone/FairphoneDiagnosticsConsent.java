package com.google.android.patch.cameralooks;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Looper;
import android.util.AtomicFile;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

public final class FairphoneDiagnosticsConsent {
    private static final String TAG = "PixelCameraFairphone";
    private static volatile boolean enabled;
    private static boolean prompting;

    private FairphoneDiagnosticsConsent() {}

    static boolean enabled() {
        return enabled;
    }

    static void refresh(Context context) {
        enabled = "on".equals(choice(context));
    }

    static void set(Context context, boolean collect) throws IOException {
        AtomicFile file = new AtomicFile(new File(context.getFilesDir(), "fairphone-diagnostics-choice"));
        FileOutputStream stream = null;
        try {
            stream = file.startWrite();
            stream.write((collect ? "on" : "off").getBytes(StandardCharsets.US_ASCII));
            file.finishWrite(stream);
            enabled = collect;
        } catch (IOException | RuntimeException exception) {
            if (stream != null) file.failWrite(stream);
            throw exception;
        }
    }

    private static String choice(Context context) {
        try {
            return new String(Files.readAllBytes(
                    new File(context.getFilesDir(), "fairphone-diagnostics-choice").toPath()),
                    StandardCharsets.US_ASCII);
        } catch (IOException exception) {
            return "";
        }
    }

    public static Intent settingsIntent(Context context) {
        return new Intent(context, FairphoneDiagnosticsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    }

    public static void requestPermissions(Activity activity, String[] permissions, int code) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            activity.runOnUiThread(() -> requestPermissions(activity, permissions, code));
            return;
        }
        if (!FairphoneCompatibility.isSupportedDevice() || activity.isFinishing()
                || !FairphoneCameraSweep.CAMERA.equals(activity.getClass().getName())
                || !Arrays.asList(permissions).contains(Manifest.permission.CAMERA)
                || activity.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                || !choice(activity).isEmpty()) {
            activity.requestPermissions(permissions, code);
            return;
        }
        if (prompting) return;
        prompting = true;
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("Turn on camera diagnostics?")
                .setMessage("Save startup and photo processing checkpoints and stabilization readings on this phone. "
                        + "You can review them in Camera Settings → Diagnostics and choose what to share.")
                .setPositiveButton("Turn on", (which, button) -> finishPrompt(activity, permissions, code, true))
                .setNegativeButton("Keep off", (which, button) -> finishPrompt(activity, permissions, code, false))
                .setOnCancelListener(which -> finishPrompt(activity, permissions, code, false))
                .create();
        dialog.setOnDismissListener(which -> prompting = false);
        try {
            dialog.show();
        } catch (android.view.WindowManager.BadTokenException exception) {
            prompting = false;
            activity.requestPermissions(permissions, code);
        }
    }

    private static void finishPrompt(Activity activity, String[] permissions, int code, boolean collect) {
        try {
            set(activity, collect);
        } catch (IOException | RuntimeException exception) {
            Log.w(TAG, "Could not save the diagnostics choice", exception);
        }
        activity.requestPermissions(permissions, code);
    }
}
