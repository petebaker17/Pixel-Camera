package com.google.android.patch.cameralooks;

import android.content.Context;
import android.util.Log;
import android.widget.Toast;

/** The physical lenses available to the current rear Photo session. */
public final class PhotoZoom {
    private final Object module;
    private final float ultrawideRatio;
    private final boolean ultrawide;

    public PhotoZoom(Object module, float ultrawideRatio, boolean ultrawide) {
        this.module = module;
        this.ultrawideRatio = ultrawideRatio;
        this.ultrawide = ultrawide;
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
