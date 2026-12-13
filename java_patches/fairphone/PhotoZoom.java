package com.google.android.patch.cameralooks;

import android.content.Context;
import android.util.Log;
import android.widget.Toast;

/** The physical lenses available to the current rear Photo session. */
public final class PhotoZoom {
    private final Object module;
    private final String cameraId;
    private final float ultrawideRatio;
    private final boolean ultrawide;
    private float initialLocalZoom;

    public PhotoZoom(Object module, String cameraId, float ultrawideRatio, boolean ultrawide,
                     float requestedZoom) {
        this.module = module;
        this.cameraId = cameraId;
        this.ultrawideRatio = ultrawideRatio;
        this.ultrawide = ultrawide;
        initialLocalZoom = ultrawide ? requestedZoom / ultrawideRatio : requestedZoom;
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

    public boolean matchesCamera(String id) {
        return cameraId.equals(id);
    }

    public float pinchHandoff(float localZoom) {
        if (!Float.isFinite(localZoom) || localZoom <= 0f) return 0f;
        float visibleZoom = ultrawide ? localZoom * ultrawideRatio : localZoom;
        if (ultrawide) return visibleZoom >= 1.02f ? visibleZoom : 0f;
        return visibleZoom < 1f ? Math.max(ultrawideRatio, visibleZoom) : 0f;
    }

    public float takeInitialZoom(float current, float min, float max) {
        if (initialLocalZoom <= 0f) return current;
        float zoom = Math.max(min, Math.min(initialLocalZoom, max));
        initialLocalZoom = 0f;
        return zoom;
    }

    public int localIndex(int visibleIndex) {
        if (ultrawide) return visibleIndex == 0 ? 0 : -1;
        return visibleIndex - 1;
    }

    public int visibleIndex(int localIndex) {
        return ultrawide ? 0 : localIndex + 1;
    }

    public static void reportFailure(Context context) {
        Log.w("PixelCameraFairphone", "Ultrawide Photo session failed; retrying the wide camera");
        Toast.makeText(context, "Ultrawide couldn’t start", Toast.LENGTH_SHORT).show();
    }
}
