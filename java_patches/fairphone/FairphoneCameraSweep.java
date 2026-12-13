package com.google.android.patch.cameralooks;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.text.NumberFormat;
import java.text.ParsePosition;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

public final class FairphoneCameraSweep implements Application.ActivityLifecycleCallbacks {
    static final String CAMERA = "com.google.android.apps.camera.activity.main.CameraActivity";
    private static final String SETTINGS = "com.google.android.apps.camera.settings.activity.CameraGm3SettingsActivity";
    private static final String TAG = "PixelCameraFairphone";
    private static final long UI_TIMEOUT = 7000;
    private static final long SAVE_TIMEOUT = 30_000;
    private static final long FRESH_FRAME = 2000;
    private static final int WIDE = 0;
    private static final int FRONT = 1;
    private static final int ULTRAWIDE = 2;
    private static final Pattern ZOOM_LABEL = Pattern.compile("^[\\p{Nd}]+(?:[.,٫][\\p{Nd}]+)?");
    private static final Map<View, String> modes = new WeakHashMap<>();
    private static volatile FairphoneCameraSweep running;
    private static String selectedMode;
    private static ZoomControls zoomControls;
    private static long selectedModeAt;

    private static final Map<String, String> MODE_LABELS = Map.ofEntries(
            Map.entry("PHOTO", "Photo"), Map.entry("PORTRAIT", "Portrait"), Map.entry("NIGHT_SIGHT", "Night Sight"),
            Map.entry("PANORAMA", "Panorama"), Map.entry("PHOTO_SPHERE", "Photo Sphere"),
            Map.entry("COTTAGE", "Add Me"), Map.entry("VIDEO", "Video"), Map.entry("SLOW_MOTION", "Slow Motion"),
            Map.entry("TIME_LAPSE", "Time Lapse"), Map.entry("VIDEO_NIGHT_SIGHT", "Video Night Sight"),
            Map.entry("ROOSTER", "Cinematic Pan"), Map.entry("AMBER", "Portrait Video"),
            Map.entry("LANDSCAPE", "Long Exposure"), Map.entry("ACTION_PAN", "Action Pan"),
            Map.entry("COMICE", "Magic Capture"));

    private final Application app;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final CameraManager cameras;
    private volatile Activity foreground;
    private volatile Frame frame;
    private volatile Thread worker;
    private boolean claiming;

    private FairphoneCameraSweep(Application app) {
        this.app = app;
        cameras = app.getSystemService(CameraManager.class);
    }

    static void initialize(Application app) {
        app.registerActivityLifecycleCallbacks(new FairphoneCameraSweep(app));
    }

    public static void registerMode(View view, Enum<?> mode) {
        modes.put(view, mode.name());
    }

    public static void selectedMode(Enum<?> mode) {
        if (mode.name().equals(selectedMode)) return;
        selectedMode = mode.name();
        selectedModeAt = SystemClock.elapsedRealtime();
        zoomControls = null;
    }

    public static void registerZoomControls(List<?> labels, int selected, Object click) {
        zoomControls = new ZoomControls(labels, selected, click);
    }

    static void observeFrame(String id, TotalCaptureResult result) {
        FairphoneCameraSweep sweep = running;
        if (sweep == null) return;
        String physicalId = result.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID);
        Float zoom = result.get(CaptureResult.CONTROL_ZOOM_RATIO);
        sweep.frame = new Frame(id, physicalId, zoom, SystemClock.elapsedRealtime());
    }

    @Override
    public void onActivityResumed(Activity activity) {
        foreground = activity;
        if (isActivity(activity, CAMERA)) FairphoneDiagnosticsConsent.refresh(app);
        claimWhenCameraOpens(activity);
    }

    @Override
    public void onActivityPreCreated(Activity activity, Bundle state) {
        claimWhenCameraOpens(activity);
    }

    private void claimWhenCameraOpens(Activity activity) {
        if (!isActivity(activity, CAMERA) || claiming || running != null) return;
        claiming = true;
        Thread task = new Thread(() -> {
            try {
                FairphoneSweepReport report = FairphoneSweepReport.claim(app);
                if (report == null) return;
                running = this;
                worker = Thread.currentThread();
                run(report);
            } catch (Exception exception) {
                Log.w(TAG, "Camera test could not continue", exception);
            } finally {
                worker = null;
                running = null;
                handler.post(() -> claiming = false);
            }
        }, "FairphoneCameraSweep");
        task.start();
    }

    @Override
    public void onActivityPaused(Activity activity) {
        if (foreground != activity) return;
        foreground = null;
        Thread current = worker;
        if (current != null) {
            handler.postDelayed(() -> {
                if (foreground == null && worker == current) current.interrupt();
            }, UI_TIMEOUT);
        }
    }

    @Override public void onActivityCreated(Activity activity, Bundle state) {}
    @Override public void onActivityStarted(Activity activity) {}
    @Override public void onActivityStopped(Activity activity) {}
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
    @Override public void onActivityDestroyed(Activity activity) {}

    private void run(FairphoneSweepReport report) throws IOException {
        try {
            require(await(UI_TIMEOUT, () -> ui(() -> camera() != null)
                    && matchesFrame(-1, 0)), "No fresh Camera2 capture results were observed.");
            report.add("PASS", "Launch", frame.describe());

            roomForCameraAction(report, "Selecting Photo");
            if (groupStart("PHOTO", false) && select("PHOTO") && returnToWide()) {
                exercise(report, "Rear Photo", WIDE, false, 0, true);
                lensTest(report, ULTRAWIDE, false);
                lensTest(report, FRONT, false);
                visitModes(report, false, List.of("PORTRAIT", "NIGHT_SIGHT", "PANORAMA", "PHOTO_SPHERE", "COTTAGE",
                        "LANDSCAPE", "ACTION_PAN", "COMICE"));
            } else {
                report.add("FAIL", "Photo", "Stock mode switch did not confirm Photo.");
            }

            roomForCameraAction(report, "Selecting Video");
            if (groupStart("VIDEO", true) && select("VIDEO") && returnToWide()) {
                exercise(report, "Rear Video", WIDE, true, 0, true);
                lensTest(report, ULTRAWIDE, true);
                lensTest(report, FRONT, true);
                visitModes(report, true, List.of("SLOW_MOTION", "TIME_LAPSE", "VIDEO_NIGHT_SIGHT", "ROOSTER", "AMBER"));
            } else {
                report.add("FAIL", "Video", "Stock mode switch did not confirm Video.");
            }

            settings(report);
            report.save("Finished. See individual results below.");
            ui(() -> {
                Activity current = foreground;
                if (current != null && current.hasWindowFocus()) {
                    current.startActivity(new Intent(current, FairphoneDiagnosticsActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
                }
                return null;
            });
        } catch (Exception exception) {
            String reason = exception instanceof InterruptedException ? "Camera went to the background."
                    : exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
            report.add("STOPPED", "Camera test", reason);
            report.save("Stopped. See the last result below.");
        }
    }

    private boolean groupStart(String target, boolean video) throws Exception {
        return ui(() -> modeView(target) != null) || switchGroup(video);
    }

    private boolean switchGroup(boolean video) throws Exception {
        if (!ui(() -> {
            Activity activity = camera();
            View toggle = view(activity, "supermode_switcher");
            if (!usable(toggle)) return false;
            if (toggle instanceof View.OnClickListener listener) {
                listener.onClick(toggle);
                return true;
            }
            boolean right = video != (toggle.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL);
            return tap(activity, toggle, right ? .75f : .25f);
        })) return false;
        String target = video ? "VIDEO" : "PHOTO";
        return await(UI_TIMEOUT, () -> ui(() -> modeView(target) != null));
    }

    private void visitModes(FairphoneSweepReport report, boolean video, List<String> known) throws Exception {
        Set<String> order = new LinkedHashSet<>(known);
        order.addAll(ui(this::visibleModes));
        for (String mode : order) {
            if (Set.of("PHOTO", "VIDEO", "UNINITIALIZED", "SETTINGS", "IMAGE_INTENT", "VIDEO_INTENT").contains(mode))
                continue;
            String label = MODE_LABELS.getOrDefault(mode, mode.replace('_', ' '));
            roomForCameraAction(report, "Opening " + label);
            if (ui(() -> modeView(mode) == null)) {
                report.add("SKIP", label, "This mode is not exposed in the current camera controls.");
            } else if (!select(mode)) {
                report.add("FAIL", label, "The stock mode did not report selection.");
            } else {
                boolean capture = Set.of("PORTRAIT", "NIGHT_SIGHT", "SLOW_MOTION", "TIME_LAPSE",
                        "VIDEO_NIGHT_SIGHT", "ROOSTER", "AMBER").contains(mode);
                exercise(report, label, WIDE, video, 0, capture);
            }
            report.save("Running: mode checks in progress.");
        }
    }

    private void lensTest(FairphoneSweepReport report, int lens, boolean video) throws Exception {
        String label = (video ? "Video" : "Photo") + (lens == FRONT ? " / front" : " / ultrawide");
        roomForCameraAction(report, "Selecting " + label);
        long before = SystemClock.elapsedRealtime();
        boolean requested = lens == FRONT ? ui(() -> click(view(camera(), "camera_switch_button")))
                : setZoom(true);
        if (!requested) {
            report.add("SKIP", label, "The stock lens control is unavailable.");
            return;
        }
        if (await(UI_TIMEOUT, () -> matchesFrame(lens, before))) {
            exercise(report, label, lens, video, before, true);
        } else {
            report.add("FAIL", label, "No fresh Camera2 frame confirmed the selected lens.");
        }
        roomForCameraAction(report, "Returning to the rear main lens");
        if (matchesFrame(WIDE, 0)) return;
        long restoreAt = SystemClock.elapsedRealtime();
        boolean restored = lens == FRONT ? ui(() -> click(view(camera(), "camera_switch_button"))) : setZoom(false);
        require(restored && await(UI_TIMEOUT, () -> matchesFrame(WIDE, restoreAt)),
                "Could not confirm a return to the rear main lens.");
    }

    private boolean returnToWide() throws Exception {
        if (await(1500, () -> matchesFrame(WIDE, 0))) return true;
        long at = SystemClock.elapsedRealtime();
        boolean asked = matchesFrame(FRONT, 0) ? ui(() -> click(view(camera(), "camera_switch_button")))
                : setZoom(false);
        return asked && await(UI_TIMEOUT, () -> matchesFrame(WIDE, at));
    }

    private boolean setZoom(boolean ultra) throws Exception {
        return ui(() -> {
            Activity activity = camera();
            ZoomControls controls = zoomControls;
            if (activity == null || controls == null || !usable(view(activity, "compose_zoom"))) return false;
            Object action = controls.click.get();
            if (action == null) return false;
            NumberFormat numbers = NumberFormat.getInstance(activity.getResources().getConfiguration().getLocales().get(0));
            for (int index = 0; index < controls.labels.size(); index++) {
                Object label = controls.labels.get(index);
                String text = String.valueOf(label.getClass().getField("a").get(label)).trim();
                var match = ZOOM_LABEL.matcher(text);
                if (!match.find()) continue;
                Number value = numbers.parse(match.group(), new ParsePosition(0));
                if (value == null || value.doubleValue() <= 0) continue;
                double ratio = value.doubleValue();
                if (ultra ? ratio >= 1 : Math.abs(ratio - 1) > .05) continue;
                if (index == controls.selected) return true;
                // The obfuscated callback interface is public; implementations can be package-private.
                Class.forName("adxj", false, action.getClass().getClassLoader())
                        .getMethod("a", Object.class).invoke(action, Integer.valueOf(index));
                return true;
            }
            return false;
        });
    }

    private void exercise(FairphoneSweepReport report, String label, int lens, boolean video, long freshAfter,
            boolean capture) throws Exception {
        roomForCameraAction(report, "Waiting for " + label + " preview");
        long afterMode = ui(() -> selectedModeAt + 300);
        if (!await(UI_TIMEOUT, () -> matchesFrame(lens, Math.max(freshAfter, afterMode))
                && ui(() -> usable(view(camera(), "shutter_button"))))) {
            report.add("FAIL", label, "The expected lens did not deliver a live Camera2 frame with the shutter visible.");
            return;
        }
        if (!capture) {
            report.add("PARTIAL", label, "Preview opened. A complete capture requires movement or scene setup.");
            return;
        }

        roomForCameraAction(report, video ? "Starting recording in " + label : "Pressing shutter in " + label);
        Frame captureFrame = frame;
        long previous = FairphoneSweepMedia.latest(app, video, -1, 0);
        long pressed = System.currentTimeMillis();
        if (!ui(() -> tap(camera(), view(camera(), "shutter_button"), .5f))) {
            report.add("FAIL", label, "The stock shutter could not be pressed.");
            return;
        }
        if (video) {
            require(await(UI_TIMEOUT, () -> ui(() -> recording())), "No recording timer appeared for " + label + ".");
            roomForCameraAction(report, "Recording " + label);
            Thread.sleep(ui(() -> "TIME_LAPSE".equals(selectedMode)) ? 12_000 : 4500);
            roomForCameraAction(report, "Stopping recording in " + label);
            require(ui(() -> recording() && tap(camera(), view(camera(), "shutter_button"), .5f)),
                    "The recording could not be stopped with the stock shutter.");
        }

        roomForCameraAction(report, "Waiting for " + label + " to save");
        if (await(SAVE_TIMEOUT, () -> FairphoneSweepMedia.latest(app, video, previous, pressed) > previous)) {
            report.add("PASS", label, (video ? "Video" : "Photo") + " saved. " + captureFrame.describe());
        } else {
            report.add("FAIL", label, "No finished MediaStore " + (video ? "video" : "photo")
                    + " could be attributed to this shutter press within 30 seconds.");
        }
        report.save("Running: continuing the camera test.");
    }

    private void settings(FairphoneSweepReport report) throws Exception {
        roomForCameraAction(report, "Opening Camera Settings");
        require(ui(() -> {
            Activity activity = camera();
            if (activity == null) return false;
            View entry = modeView("SETTINGS");
            if (!click(entry) && !click(view(activity, "settings_btn"))) {
                activity.startActivity(new Intent().setClassName(app, SETTINGS));
            }
            return true;
        }), "The Camera Settings screen could not be opened.");
        require(await(UI_TIMEOUT, () -> ui(() -> isActivity(foreground, SETTINGS)
                && foreground.hasWindowFocus() && view(foreground, "recycler_view") != null)),
                "The stock Settings screen did not show its preference list.");
        report.add("PASS", "Settings", "Stock preference list opened.");
        roomForCameraAction(report, "Opening the Grid type options");
        if (ui(() -> {
            Activity activity = foreground;
            int title = resource(activity, "string", "setting_grid_mode");
            View item = title == 0 ? null : textView(activity.getWindow().getDecorView(), activity.getString(title));
            while (item != null && item.getId() != resource(activity, "id", "recycler_view")) {
                if (click(item)) return true;
                item = item.getParent() instanceof View parent ? parent : null;
            }
            return false;
        })) {
            require(await(UI_TIMEOUT, () -> ui(() -> isActivity(foreground, SETTINGS) && !foreground.hasWindowFocus())),
                    "A Grid type options dialog did not appear.");
            report.add("PASS", "Grid type", "Stock option picker opened.");
        } else {
            report.add("SKIP", "Grid type", "The row was not visible in the stock preference list.");
        }
        ui(() -> {
            if (isActivity(foreground, SETTINGS)) foreground.finish();
            return null;
        });
        await(UI_TIMEOUT, () -> ui(() -> camera() != null));
    }

    private boolean select(String mode) throws Exception {
        if (ui(() -> mode.equals(selectedMode))) return true;
        if (!ui(() -> click(modeView(mode)))) return false;
        return await(UI_TIMEOUT, () -> ui(() -> mode.equals(selectedMode)));
    }

    private List<String> visibleModes() {
        List<String> available = new ArrayList<>();
        Activity activity = camera();
        if (activity == null) return available;
        for (var entry : modes.entrySet()) {
            if (onScreen(activity, entry.getKey())) available.add(entry.getValue());
        }
        available.sort(String::compareTo);
        return available;
    }

    private View modeView(String mode) {
        Activity activity = camera();
        if (activity == null) return null;
        for (var entry : modes.entrySet()) {
            if (mode.equals(entry.getValue()) && onScreen(activity, entry.getKey())) return entry.getKey();
        }
        return null;
    }

    private static boolean onScreen(Activity activity, View view) {
        return view.isShown() && view.getRootView() == activity.getWindow().getDecorView();
    }

    private boolean matchesFrame(int lens, long after) throws CameraAccessException {
        Frame result = frame;
        if (result == null || result.elapsed < after || SystemClock.elapsedRealtime() - result.elapsed > FRESH_FRAME)
            return false;
        if (lens < 0) return true;
        String id = result.physical == null ? result.id : result.physical;
        var info = cameras.getCameraCharacteristics(id);
        Integer facing = info.get(CameraCharacteristics.LENS_FACING);
        if (lens == FRONT) return Integer.valueOf(CameraCharacteristics.LENS_FACING_FRONT).equals(facing);
        if (!Integer.valueOf(CameraCharacteristics.LENS_FACING_BACK).equals(facing)) return false;
        boolean ultra = CameraCompatibility.isRearUltrawide(id);
        if (lens == ULTRAWIDE) return ultra;
        return !ultra && (result.zoom == null || Math.abs(result.zoom - 1f) <= .05f);
    }

    private void roomForCameraAction(FairphoneSweepReport report, String phase) throws IOException {
        report.save("Running: " + phase + ".");
    }

    private boolean recording() {
        View timer = view(camera(), "recording_timer");
        return timer instanceof TextView text && timer.isShown() && text.length() > 0;
    }

    private Activity camera() {
        Activity activity = foreground;
        return isActivity(activity, CAMERA) && activity.hasWindowFocus() ? activity : null;
    }

    private static boolean isActivity(Activity activity, String name) {
        return activity != null && !activity.isFinishing() && name.equals(activity.getClass().getName());
    }

    private static int resource(Activity activity, String type, String name) {
        return activity.getResources().getIdentifier(name, type, activity.getPackageName());
    }

    private static View view(Activity activity, String name) {
        if (activity == null) return null;
        int id = resource(activity, "id", name);
        return id == 0 ? null : activity.findViewById(id);
    }

    private static View textView(View root, String wanted) {
        if (root instanceof TextView text && wanted.contentEquals(text.getText())) return text;
        if (root instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = textView(group.getChildAt(i), wanted);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static boolean usable(View view) {
        return view != null && view.isShown() && view.isEnabled() && view.isLaidOut()
                && view.getWidth() > 0 && view.getHeight() > 0;
    }

    private static boolean click(View view) {
        return usable(view) && view.isClickable() && view.performClick();
    }

    private static boolean tap(Activity activity, View view, float horizontal) {
        if (activity == null || !usable(view)) return false;
        int[] location = new int[2];
        view.getLocationInWindow(location);
        float x = location[0] + view.getWidth() * horizontal;
        float y = location[1] + view.getHeight() * .5f;
        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent up = MotionEvent.obtain(now, now, MotionEvent.ACTION_UP, x, y, 0);
        try {
            activity.dispatchTouchEvent(down);
            activity.dispatchTouchEvent(up);
            return true;
        } finally {
            down.recycle();
            up.recycle();
        }
    }

    private <T> T ui(Callable<T> call) throws Exception {
        FutureTask<T> task = new FutureTask<>(call);
        handler.post(task);
        try {
            return task.get(3, TimeUnit.SECONDS);
        } finally {
            task.cancel(false);
        }
    }

    private static boolean await(long limitMs, Callable<Boolean> ready) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + limitMs;
        do {
            if (ready.call()) return true;
            Thread.sleep(160);
        } while (SystemClock.elapsedRealtime() < deadline);
        return false;
    }

    private static void require(boolean condition, String reason) {
        if (!condition) throw new IllegalStateException(reason);
    }

    private static final class Frame {
        final String id;
        final String physical;
        final Float zoom;
        final long elapsed;

        Frame(String id, String physical, Float zoom, long elapsed) {
            this.id = id;
            this.physical = physical;
            this.zoom = zoom;
            this.elapsed = elapsed;
        }

        String describe() {
            return "Camera2 ID " + id + (physical == null ? "" : ", active physical " + physical)
                    + (zoom == null ? "" : ", zoom " + zoom + "×");
        }
    }

    private static final class ZoomControls {
        final List<?> labels;
        final int selected;
        final WeakReference<Object> click;

        ZoomControls(List<?> labels, int selected, Object click) {
            this.labels = labels;
            this.selected = selected;
            this.click = new WeakReference<>(click);
        }
    }
}
