package com.google.android.patch.cameralooks;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

// Based on the MIT-licensed Fuji Recipe Converter by Sadziu and contributors.
final class FujiColor {
    static final int GRID = 33;
    private static final int[] HUES = {0, 30, 60, 120, 180, 240, 270, 300, 360};
    private static final int[] CHROME = {-6, -5, -4, -6, 0, 0, -4, -6};
    private static final int[] BLUE = {0, 0, 0, 0, -5, -10, -5, 0};
    private static final List<Profile> PROFILES = new ArrayList<>();

    static {
        try {
            JSONArray list = new JSONArray(FujiProfiles.DATA);
            for (int i = 0; i < list.length(); i++) PROFILES.add(new Profile(list.getJSONObject(i)));
        } catch (JSONException error) {
            throw new ExceptionInInitializerError(error);
        }
    }

    private FujiColor() {}

    static final class Profile {
        final String name;
        final String[] aliases;
        final boolean mono;
        final double saturation, shadow, highlight, lift;
        final double[] hue, color, luminance, mixer, split, tint;

        Profile(JSONObject item) throws JSONException {
            name = item.getString("name");
            JSONArray names = item.getJSONArray("aliases");
            aliases = new String[names.length() + 3];
            aliases[0] = FujiRecipe.token(item.getString("id"));
            aliases[1] = FujiRecipe.token(item.getString("fp"));
            aliases[2] = FujiRecipe.token(name);
            for (int i = 0; i < names.length(); i++) aliases[i + 3] = FujiRecipe.token(names.getString(i));
            mono = item.optBoolean("mono");
            saturation = item.getDouble("sat");
            shadow = item.getDouble("shadow");
            highlight = item.getDouble("high");
            lift = item.getDouble("lift");
            hue = vector(item, "hue", 8);
            color = vector(item, "satB", 8);
            luminance = vector(item, "lum", 8);
            mixer = vector(item, "mix", 8);
            split = vector(item, "grade", 4);
            tint = vector(item, "tone", 2);
        }
    }

    static Profile findProfile(String name) {
        String normalized = FujiRecipe.token(name);
        for (Profile profile : PROFILES) {
            for (String alias : profile.aliases) if (alias.equals(normalized)) return profile;
        }
        return null;
    }

    static float[] lut(FujiRecipe recipe) {
        Profile sim = recipe.profile;
        double red = Math.pow(2, .035 * recipe.wbShift("R"));
        double blue = Math.pow(2, .035 * recipe.wbShift("B"));
        double norm = luma(red, 1, blue);
        double saturation = 1 + (sim.saturation + 6 * recipe.number("color", -4, 4)) / 100;
        int chrome = recipe.strength("colorChromeEffect"), fxBlue = recipe.strength("colorChromeFxBlue");
        double[] tone = makeTone(recipe);
        double[] shadowTint = tint(sim.split[0]);
        double[] highlightTint = tint(sim.split[2]);
        double[] mono = monochromeTint(recipe);
        double[] monoTint = tint(mono[0]);
        float[] result = new float[GRID * GRID * GRID * 3];
        int offset = 0;
        double[] rLevels = levels(red / norm, tone);
        double[] gLevels = levels(1 / norm, tone);
        double[] bLevels = levels(blue / norm, tone);
        for (double bValue : bLevels) for (double gValue : gLevels) for (double rValue : rLevels) {
            double r = rValue, g = gValue, b = bValue;
            double max = Math.max(r, Math.max(g, b));
            double chroma = max - Math.min(r, Math.min(g, b));
            double y = luma(r, g, b);
            if (chroma > 1e-6) {
                double hue = 60 * (max == r ? (g - b) / chroma : max == g
                        ? 2 + (b - r) / chroma : 4 + (r - g) / chroma);
                hue = (hue + 360) % 360;
                double effect = chrome * band(CHROME, hue) + fxBlue * band(BLUE, hue);
                double chromaWeight = .009 * Math.min(1, chroma * 1.6);
                if (sim.mono) {
                    y = clamp(y * (1 + chromaWeight * (band(sim.mixer, hue) + effect)));
                } else {
                    double angle = Math.toRadians(.3 * band(sim.hue, hue));
                    double cos = Math.cos(angle), sin = Math.sin(angle) / Math.sqrt(3);
                    double o = (1 - cos) / 3;
                    double rr = r * (cos + o) + g * (o - sin) + b * (o + sin);
                    double gg = r * (o + sin) + g * (cos + o) + b * (o - sin);
                    double bb = r * (o - sin) + g * (o + sin) + b * (cos + o);
                    y = luma(rr, gg, bb);
                    double sat = saturation * (1 + band(sim.color, hue) / 100);
                    double light = 1 + chromaWeight * (band(sim.luminance, hue) + effect);
                    r = light * (y + (rr - y) * sat);
                    g = light * (y + (gg - y) * sat);
                    b = light * (y + (bb - y) * sat);
                }
            }
            if (sim.mono) r = g = b = y;
            y = clamp(luma(r, g, b));
            double shade = (1 - y) * (1 - y) * sim.split[1] * .0022;
            double light = y * y * sim.split[3] * .0022;
            double tint = (4 * y * (1 - y) + .35) * mono[1] * .0022;
            result[offset++] = (float) clamp(r + shadowTint[0] * shade + highlightTint[0] * light + monoTint[0] * tint);
            result[offset++] = (float) clamp(g + shadowTint[1] * shade + highlightTint[1] * light + monoTint[1] * tint);
            result[offset++] = (float) clamp(b + shadowTint[2] * shade + highlightTint[2] * light + monoTint[2] * tint);
        }
        return result;
    }

    private static double[] makeTone(FujiRecipe recipe) {
        Profile sim = recipe.profile;
        boolean priority = recipe.usesPriority();
        int headroom = priority ? recipe.priorityStops() : recipe.dynamicRangeStops();
        double shadows = priority ? -headroom * .035 : recipe.number("shadow", -2, 4) * .022;
        double highlights = priority ? 0 : recipe.number("highlight", -2, 4) * .022;
        // The capture bias preserves highlights; the toe/mid lift offsets some of the darkening.
        return new double[]{sim.lift,
                clamp(.25 - sim.shadow - shadows + sim.lift * .6 + headroom * .03),
                .5 + headroom * .035,
                clamp(.75 + sim.highlight + highlights + headroom * .015), 1};
    }

    private static double[] levels(double gain, double[] tone) {
        double[] result = new double[GRID];
        for (int i = 0; i < GRID; i++) {
            double x = i / (GRID - 1.0);
            double linear = x <= .04045 ? x / 12.92 : Math.pow((x + .055) / 1.055, 2.4);
            linear = Math.min(1, linear * gain);
            x = linear <= .0031308 ? 12.92 * linear : 1.055 * Math.pow(linear, 1 / 2.4) - .055;
            double position = 4 * clamp(x);
            int left = Math.min(3, (int) position);
            double u = position - left;
            double interval = tone[left + 1] - tone[left];
            double slope0 = left == 0 ? interval : slope(tone[left] - tone[left - 1], interval);
            double slope1 = left == 3 ? interval : slope(interval, tone[left + 2] - tone[left + 1]);
            result[i] = tone[left] + u * (slope0 + u * (3 * interval - 2 * slope0 - slope1
                    + u * (slope0 + slope1 - 2 * interval)));
        }
        return result;
    }

    private static double slope(double left, double right) {
        return left * right <= 0 ? 0 : 2 * left * right / (left + right);
    }

    private static double[] monochromeTint(FujiRecipe recipe) {
        if (!recipe.profile.mono) return new double[2];
        double a = recipe.number("monoWC", -18, 18), b = recipe.number("monoMG", -18, 18);
        if (a == 0 && b == 0) return recipe.profile.tint;
        double x = a * Math.cos(Math.toRadians(40)) + b * Math.cos(Math.toRadians(310));
        double y = a * Math.sin(Math.toRadians(40)) + b * Math.sin(Math.toRadians(310));
        return new double[]{(Math.toDegrees(Math.atan2(y, x)) + 360) % 360, 2.2 * Math.hypot(x, y)};
    }

    private static double[] tint(double hue) {
        double h = hue / 60;
        double x = 1 - Math.abs(h % 2 - 1);
        double[][] sectors = {{1, x, 0}, {x, 1, 0}, {0, 1, x}, {0, x, 1}, {x, 0, 1}, {1, 0, x}};
        double[] colors = sectors[(int) h % 6];
        double y = luma(colors[0], colors[1], colors[2]);
        return new double[]{colors[0] - y, colors[1] - y, colors[2] - y};
    }

    private static int hueInterval(double hue) {
        int i = 0;
        while (hue > HUES[i + 1]) i++;
        return i;
    }

    private static double band(int[] bands, double hue) {
        int i = hueInterval(hue);
        return interpolate(bands[i], bands[(i + 1) % 8], hue, i);
    }

    private static double band(double[] bands, double hue) {
        int i = hueInterval(hue);
        return interpolate(bands[i], bands[(i + 1) % 8], hue, i);
    }

    private static double interpolate(double a, double b, double hue, int i) {
        return a + (b - a) * (hue - HUES[i]) / (HUES[i + 1] - HUES[i]);
    }

    private static double[] vector(JSONObject object, String key, int length) {
        double[] values = new double[length];
        JSONArray array = object.optJSONArray(key);
        if (array != null) for (int i = 0; i < length; i++) values[i] = array.optDouble(i, 0);
        return values;
    }

    private static double luma(double r, double g, double b) { return .2126 * r + .7152 * g + .0722 * b; }
    private static double clamp(double value) { return Math.max(0, Math.min(1, value)); }
}
