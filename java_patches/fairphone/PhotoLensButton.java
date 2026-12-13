package com.google.android.patch.cameralooks;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.RippleDrawable;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.Toast;

public final class PhotoLensButton extends Button {
    private static final int LENS_CONTROLS_CONTAINER = 0x7f0a031d;
    private static final int LENS_BACKGROUND = 0x7f080447;
    private static final int ULTRAWIDE_LABEL = 0x7f130418;
    private static final int WIDE_LABEL = 0x7f13041a;

    private PhotoLensButton(Context context, boolean ultrawide) {
        super(context, null, android.R.attr.borderlessButtonStyle);
        setText(ultrawide ? WIDE_LABEL : ULTRAWIDE_LABEL);
        setAllCaps(false);
        setTextSize(12);
        setTextColor(Color.WHITE);
        setMinimumWidth(dp(context, 48));
        setPadding(dp(context, 10), 0, dp(context, 10), 0);
        setGravity(Gravity.CENTER);
        setBackground(new RippleDrawable(ColorStateList.valueOf(0x40ffffff),
                context.getDrawable(LENS_BACKGROUND), null));
    }

    public static PhotoLensButton attach(View activityLayout, OnClickListener listener, boolean ultrawide) {
        if (!(activityLayout.findViewById(LENS_CONTROLS_CONTAINER) instanceof FrameLayout container)) {
            return null;
        }
        Context context = container.getContext();
        PhotoLensButton button = new PhotoLensButton(context, ultrawide);
        FrameLayout.LayoutParams layout = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, dp(context, 48), Gravity.START | Gravity.BOTTOM);
        layout.setMarginStart(dp(context, 12));
        button.setOnClickListener(listener);
        container.addView(button, layout);
        return button;
    }

    public void detach() {
        if (getParent() instanceof FrameLayout container) container.removeView(this);
        setOnClickListener(null);
    }

    public static void logRoute(String id) {
        Log.i("PixelCameraFairphone", "Opening rear Photo camera ID " + id);
    }

    public static void reportFailure(Context context) {
        Log.w("PixelCameraFairphone", "Ultrawide Photo session failed; retrying the wide camera");
        Toast.makeText(context, "Ultrawide couldn’t start", Toast.LENGTH_SHORT).show();
    }

    private static int dp(Context context, int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                context.getResources().getDisplayMetrics()));
    }
}
