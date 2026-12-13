package com.google.android.patch.cameralooks;

import android.content.Context;
import android.util.Log;
import android.widget.Toast;

import java.util.List;

/** Maps a shared rear Photo zoom scale to the active camera's request ratio. */
public final class PhotoZoom {
    private static final float MAX_ZOOM = 2f;
    private static final float PINCH_OFFSET = .33f;
    private final Object module;
    private final float ultrawideRatio;
    private final boolean ultrawide;
    private float initialLocalZoom;

    public PhotoZoom(Object module, float ultrawideRatio, boolean ultrawide, float requestedZoom) {
        this.module = module;
        this.ultrawideRatio = ultrawideRatio;
        this.ultrawide = ultrawide;
        initialLocalZoom = toLocal(requestedZoom);
    }

    public Object module() {
        return module;
    }

    public float ultrawideRatio() {
        return ultrawideRatio;
    }

    public boolean ultrawide() {
        return ultrawide;
    }

    public float toVisible(float localZoom) {
        return ultrawide ? localZoom * ultrawideRatio : localZoom;
    }

    public float toLocal(float visibleZoom) {
        return ultrawide ? visibleZoom / ultrawideRatio : visibleZoom;
    }

    public float limit(float visibleZoom) {
        return Math.max(ultrawideRatio, Math.min(visibleZoom, MAX_ZOOM));
    }

    public float pinch(float localZoom, float scale) {
        float visible = (toVisible(localZoom) + PINCH_OFFSET) * scale * scale - PINCH_OFFSET;
        return toLocal(limit(Float.isFinite(visible) ? visible : toVisible(localZoom)));
    }

    public List<Float> localStops() {
        return List.of(toLocal(ultrawideRatio), toLocal(1f), toLocal(MAX_ZOOM));
    }

    public float localMin() {
        return toLocal(ultrawideRatio);
    }

    public float localMax() {
        return toLocal(MAX_ZOOM);
    }

    public float stop(int index) {
        return switch (index) {
            case 0 -> ultrawideRatio;
            case 1 -> 1f;
            case 2 -> MAX_ZOOM;
            default -> 0f;
        };
    }

    public float takeInitialZoom(float current, float min, float max) {
        if (initialLocalZoom <= 0f) return current;
        float zoom = Math.max(min, Math.min(initialLocalZoom, max));
        initialLocalZoom = 0f;
        return zoom;
    }

    public int visibleIndex(float localZoom) {
        if (ultrawide) return 0;
        return localZoom >= 2f ? 2 : 1;
    }

    public static void reportFailure(Context context) {
        Log.w("PixelCameraFairphone", "Ultrawide Photo session failed; retrying the wide camera");
        Toast.makeText(context, "Ultrawide couldn’t start", Toast.LENGTH_SHORT).show();
    }
}
