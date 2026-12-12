package com.google.android.patch.cameralooks;

import android.util.Range;

/** Capture controls called by the patched camera classes and Custom Looks. */
public final class FujiCapture {
    private FujiCapture() {}

    public static float exposure(int lookId, int mode) {
        FujiRecipe recipe = TomteLutManager.recipeForCapture(lookId, mode);
        return recipe == null ? Float.NaN : recipe.exposure();
    }

    public static int fixedIso(int lookId, int mode, Range<Integer> limits) {
        FujiRecipe recipe = TomteLutManager.recipeForCapture(lookId, mode);
        int requested = recipe == null ? 0 : recipe.fixedIso();
        return requested == 0 || limits == null ? 0 : limits.clamp(requested);
    }

    public static long fixedShutter(int lookId, int mode, Range<Long> limits) {
        FujiRecipe recipe = TomteLutManager.recipeForCapture(lookId, mode);
        long requested = recipe == null ? 0 : recipe.fixedShutterNs();
        return requested == 0 || limits == null ? 0 : limits.clamp(requested);
    }

    public static boolean srgb(int lookId, int mode) {
        FujiRecipe recipe = TomteLutManager.recipeForCapture(lookId, mode);
        return recipe != null && recipe.srgb();
    }

    public static float frameLimit(int lookId, int mode, float stockLimit) {
        FujiRecipe recipe = TomteLutManager.recipeForCapture(lookId, mode);
        float recipeLimit = recipe == null ? 0 : recipe.slowestFrameMs();
        if (recipeLimit <= 0) return stockLimit;
        return stockLimit > 0 ? Math.min(recipeLimit, stockLimit) : recipeLimit;
    }

    public static float whiteBalance(int lookId, int mode) {
        FujiRecipe recipe = TomteLutManager.recipeForCapture(lookId, mode);
        int kelvin = recipe == null ? 0 : recipe.wbTemperature();
        if (kelvin == 0) return Float.NaN;
        // Pixel's Pro white-balance slider accepts a relative [-1, 1] factor.
        // Convert the recipe temperature to an approximate reciprocal-temperature bias.
        double shift = (1.0 / 5500 - 1.0 / kelvin) * 4700;
        return (float) Math.max(-1, Math.min(1, shift));
    }

    static int denoise(int lookId, int mode) {
        FujiRecipe recipe = TomteLutManager.recipeForCapture(lookId, mode);
        return recipe == null ? -1 : recipe.denoise();
    }

    static float jpegGrain(int lookId, float amount) {
        // Custom Looks stores a normalized slider value. The JPEG finisher uses
        // the original Pixel grain scale with levels at 1, 2, and 3.
        return TomteLutManager.recipeForLook(lookId) == null ? amount : 3 * amount;
    }

    static int quality(int lookId, int mode) {
        FujiRecipe recipe = TomteLutManager.recipeForCapture(lookId, mode);
        return recipe == null ? 0 : recipe.quality();
    }
}
