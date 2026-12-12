package com.google.android.patch.cameralooks;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.xml.sax.Attributes;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.InputSource;

final class FujiRecipe {
    private static final int MAX_BYTES = 128 * 1024;
    private static final Pattern LABEL = Pattern.compile("^(?:[-*•]\\s+)?([^:=]{1,75})\\s*[:=]\\s*(.*)$");
    private static final Pattern INTEGER = Pattern.compile("[0-9]{1,6}");
    private static final Pattern NUMBER = Pattern.compile("[+-]?(?:[0-9]+(?:[.,][0-9]+)?|[.,][0-9]+)");
    private static final Pattern BAND = Pattern.compile("^(?:DR\\s*)?(100|200|400)\\s*%?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern KELVIN = Pattern.compile("(\\d{4,5})\\s*K\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern SHIFT = Pattern.compile("([+\\-]?\\s*\\d+)\\s*([RB])(?:ed|lue)?\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern STEP = Pattern.compile("^([PM])(\\d+)P(\\d{2})$", Pattern.CASE_INSENSITIVE);
    private static final Pattern EV = Pattern.compile("^([+-]?)\\s*(?:(\\d+)\\s+)?(\\d+)\\s*/\\s*([1-9]\\d*)$");
    private static final Map<String, String> KEYS = new LinkedHashMap<>();
    static final Map<String, String> LABELS;

    static {
        Map<String, String> labels = new LinkedHashMap<>();
        field(labels, "name", "Name", "Recipe name", "Profile name");
        field(labels, "filmSim", "Film Simulation", "Simulation", "Film", "Base Simulation");
        field(labels, "color", "Color", "Colour", "Saturation");
        field(labels, "colorChromeEffect", "Color Chrome Effect", "Colour Chrome Effect", "ChromeEffect", "CCE");
        field(labels, "colorChromeFxBlue", "Color Chrome FX Blue", "Colour Chrome FX Blue", "ColorChromeBlue", "CCFXB");
        field(labels, "monoWC", "Monochrome Warm/Cool", "BlackImageTone", "MonochromaticColor_WC", "WC");
        field(labels, "monoMG", "Monochrome Magenta/Green", "MonochromaticColor_RG", "MonochromaticColor_MG", "MG");
        field(labels, "whiteBalance", "White Balance", "WB", "White Balance Mode");
        field(labels, "kelvin", "Kelvin", "WBColorTemp", "Color Temperature", "Colour Temperature");
        field(labels, "customWhiteBalance", "Custom White Balance", "Custom WB", "CustomStandard");
        field(labels, "wbShiftRed", "WB Shift Red", "WBShiftR", "Red Shift");
        field(labels, "wbShiftBlue", "WB Shift Blue", "WBShiftB", "Blue Shift");
        field(labels, "wbShift", "WB Shift", "White Balance Shift");
        field(labels, "highlight", "Highlight Tone", "Highlights", "Highlight");
        field(labels, "shadow", "Shadow Tone", "Shadows", "Shadow");
        field(labels, "dynamicRange", "Dynamic Range", "DR");
        field(labels, "drPriority", "D Range Priority", "DR Priority", "DynamicRangePriority", "DRangePriority");
        field(labels, "grainEffect", "Grain Strength", "Grain Effect", "Grain");
        field(labels, "grainSize", "Grain Size", "GrainEffectSize");
        field(labels, "sharpness", "Sharpness", "Sharpening");
        field(labels, "clarity", "Clarity");
        field(labels, "noiseReduction", "High ISO Noise Reduction", "Noise Reduction", "NoisReduction", "HighISONR");
        field(labels, "longExposureNr", "Long Exposure Noise Reduction", "Long Exposure NR", "LongExposureNR");
        field(labels, "exposureComp", "Exposure Compensation", "ExposureBias", "EV", "Exposure Comp", "Push/Pull Processing");
        field(labels, "iso", "ISO", "Sensitivity", "ISO Sensitivity");
        field(labels, "autoIso", "Auto ISO", "ISO Auto Setting");
        field(labels, "minIso", "Minimum ISO", "Base ISO", "Default Sensitivity", "Auto ISO Min");
        field(labels, "maxIso", "Maximum ISO", "Max Sensitivity", "ISO Limit", "Auto ISO Max");
        field(labels, "minShutter", "Minimum Shutter Speed", "Min Shutter Speed", "Minimum Shutter", "Min Shutter");
        field(labels, "shutter", "Shutter Speed", "Exposure Time");
        field(labels, "metering", "Metering", "Photometry", "Metering Mode");
        field(labels, "aspectRatio", "Aspect Ratio", "Image Aspect Ratio");
        field(labels, "imageSize", "Image Size", "Resolution");
        field(labels, "jpegQuality", "JPEG Quality", "Image Quality");
        field(labels, "colorSpace", "Colour Space", "Color Space");
        field(labels, "rawJpeg", "RAW + JPEG", "RawJpegPreference", "RAW Recording", "RAW");
        LABELS = Collections.unmodifiableMap(labels);
    }

    final String source;
    final String name;
    final FujiColor.Profile profile;
    final Map<String, String> values;
    final Map<String, String> additional;
    final boolean xml;

    private FujiRecipe(String source, String fallback, boolean xml, Map<String, String> fields,
                       Map<String, String> extras) throws IOException {
        this.source = source;
        this.xml = xml;
        values = Collections.unmodifiableMap(fields);
        additional = Collections.unmodifiableMap(extras);
        String simulation = value("filmSim");
        profile = FujiColor.findProfile(simulation);
        if (profile == null) {
            throw new IOException(simulation.isEmpty() ? "Specify a Film Simulation."
                    : "Unsupported film simulation: " + simulation);
        }
        name = value("name").isEmpty() ? fallback.isEmpty() ? profile.name : fallback : value("name");
    }

    private static void field(Map<String, String> labels, String key, String label, String... aliases) {
        labels.put(key, label);
        KEYS.put(token(key), key);
        KEYS.put(token(label), key);
        for (String alias : aliases) KEYS.putIfAbsent(token(alias), key);
    }

    static String token(String value) {
        return value.toLowerCase(Locale.ROOT).replace("+", "plus").replaceAll("[^a-z0-9]+", "");
    }

    static String read(InputStream input) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (bytes.size() + count > MAX_BYTES) throw new IOException("Recipe exceeds 128 KB.");
            bytes.write(buffer, 0, count);
        }
        byte[] data = bytes.toByteArray();
        if (data.length >= 2 && ((data[0] == (byte) 0xff && data[1] == (byte) 0xfe)
                || (data[0] == (byte) 0xfe && data[1] == (byte) 0xff))) {
            return new String(data, StandardCharsets.UTF_16);
        }
        return new String(data, StandardCharsets.UTF_8);
    }

    static FujiRecipe parse(String source, String fallback) throws IOException {
        if (source.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) throw new IOException("Recipe exceeds 128 KB.");
        String content = source.replaceFirst("^\uFEFF", "").trim();
        Map<String, String> fields = new LinkedHashMap<>();
        Map<String, String> extras = new LinkedHashMap<>();
        boolean xml = content.startsWith("<");
        if (xml) {
            readXml(content, fields, extras);
        } else if (content.startsWith("{")) {
            try {
                JSONObject json = new JSONObject(content);
                JSONObject recipe = json.optJSONObject("recipe");
                if (recipe != null) {
                    readJson(json, fields, extras, "recipe");
                    readJson(recipe, fields, extras, "");
                } else {
                    readJson(json, fields, extras, "");
                }
            } catch (JSONException failure) {
                throw new IOException("Invalid recipe JSON.", failure);
            }
        } else {
            for (String line : content.split("\\R")) {
                String plain = line.replace("**", "").trim();
                Matcher match = LABEL.matcher(plain);
                if (match.matches()) {
                    add(match.group(1).trim(), match.group(2), fields, extras);
                } else if (!plain.isEmpty() && !fields.containsKey("filmSim") && FujiColor.findProfile(plain) != null) {
                    fields.put("filmSim", plain);
                } else if (!plain.isEmpty() && !fields.containsKey("name") && fields.isEmpty()) {
                    fields.put("name", plain);
                }
            }
        }
        String grain = token(fields.getOrDefault("grainEffect", ""));
        if (grain.endsWith("large")) fields.putIfAbsent("grainSize", "Large");
        if (grain.endsWith("small")) fields.putIfAbsent("grainSize", "Small");
        return new FujiRecipe(source, fallback, xml, fields, extras);
    }

    private static void readJson(JSONObject json, Map<String, String> fields,
                                 Map<String, String> extras, String skip) throws JSONException {
        for (java.util.Iterator<String> keys = json.keys(); keys.hasNext();) {
            String key = keys.next();
            if (!key.equals(skip) && !json.isNull(key)) add(key, json.get(key).toString(), fields, extras);
        }
    }

    private static void readXml(String content, Map<String, String> fields,
                                Map<String, String> extras) throws IOException {
        if (content.contains("<!DOCTYPE") || content.contains("<!ENTITY")) {
            throw new IOException("Recipe XML must be self-contained.");
        }
        try {
            SAXParserFactory factory = SAXParserFactory.newInstance();
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.newSAXParser().parse(new InputSource(new StringReader(content)), new DefaultHandler() {
                int depth;
                int groupDepth;
                int groups;
                String label;
                StringBuilder text;
                @Override public void startElement(String uri, String local, String tag, Attributes attributes)
                        throws SAXException {
                    if (++depth > 40) throw new SAXException("Recipe XML is too deeply nested.");
                    if ("PropertyGroup".equals(tag)) {
                        if (++groups != 1) throw new SAXException("Select a single X RAW Studio profile.");
                        groupDepth = depth;
                        String name = attributes.getValue("label");
                        if (name != null && !name.trim().isEmpty()) fields.put("name", name.trim());
                    } else if (groupDepth > 0 && depth == groupDepth + 1) {
                        label = tag;
                        text = new StringBuilder();
                    }
                }
                @Override public void characters(char[] chars, int start, int length) {
                    if (text != null) text.append(chars, start, length);
                }
                @Override public void endElement(String uri, String local, String tag) {
                    if (groupDepth > 0 && depth == groupDepth + 1) {
                        add(label, text.toString(), fields, extras);
                        text = null;
                    }
                    if (depth == groupDepth) groupDepth = 0;
                    depth--;
                }
                @Override public InputSource resolveEntity(String publicId, String systemId) throws SAXException {
                    throw new SAXException("External recipe references are forbidden.");
                }
            });
        } catch (Exception failure) {
            throw new IOException("Invalid X RAW Studio profile. " + failure.getMessage(), failure);
        }
    }

    private static void add(String label, String value, Map<String, String> fields,
                            Map<String, String> extras) {
        String key = KEYS.get(token(label));
        if (key == null) {
            extras.put(label, value.trim());
        } else if (!value.trim().isEmpty()) {
            fields.put(key, value.trim());
        }
    }

    String value(String key) { return values.getOrDefault(key, ""); }

    private static String signs(String value) {
        return value.replace('−', '-').replace('⁄', '/').replace("⅓", "1/3").replace("⅔", "2/3").replace("½", "1/2").trim();
    }

    static double decimal(String value) {
        String clean = signs(value);
        if (!NUMBER.matcher(clean).matches()) return Double.NaN;
        try {
            double number = Double.parseDouble(clean.replace(',', '.'));
            return Double.isFinite(number) ? number : Double.NaN;
        } catch (NumberFormatException failure) {
            return Double.NaN;
        }
    }

    double number(String key, double min, double max) {
        double n = decimal(value(key));
        if (xml && ("highlight".equals(key) || "shadow".equals(key)) && Math.abs(n) > 4) n /= 10;
        return n >= min && n <= max ? n : 0;
    }

    int strength(String key) {
        String value = token(value(key));
        if (value.startsWith("strong")) return 2;
        if (value.startsWith("weak")) return 1;
        return 0;
    }

    int dynamicRangeStops() {
        Matcher band = BAND.matcher(value("dynamicRange"));
        if (!band.matches()) return 0;
        return "400".equals(band.group(1)) ? 2 : "200".equals(band.group(1)) ? 1 : 0;
    }

    int priorityStops() {
        switch (token(value("drPriority"))) {
            case "weak": return 1;
            case "strong": return 2;
            default: return 0;
        }
    }

    boolean usesPriority() {
        String mode = token(value("drPriority"));
        return mode.equals("weak") || mode.equals("strong") || mode.equals("auto");
    }

    float exposure() {
        String raw = value("exposureComp").replaceFirst("(?i)\\s*(EV|stops?)$", "").trim();
        Matcher fp = STEP.matcher(raw);
        if (fp.matches()) raw = (fp.group(1).equalsIgnoreCase("M") ? "-" : "+") + fp.group(2) + "." + fp.group(3);
        double compensation = fraction(raw);
        int headroom = usesPriority() ? priorityStops() : dynamicRangeStops();
        if (!Double.isFinite(compensation) && headroom == 0) return Float.NaN;
        return (float) Math.max(-4, Math.min(4, (Double.isFinite(compensation) ? compensation : 0) - headroom));
    }

    static double fraction(String value) {
        String raw = signs(value);
        Matcher ratio = EV.matcher(raw);
        if (!ratio.matches()) return decimal(raw);
        double whole = ratio.group(2) == null ? 0 : decimal(ratio.group(2));
        double magnitude = whole + decimal(ratio.group(3)) / decimal(ratio.group(4));
        return "-".equals(ratio.group(1)) ? -magnitude : magnitude;
    }

    int fixedIso() {
        String iso = value("iso").replaceFirst("(?i)^ISO\\s*", "");
        if (!INTEGER.matcher(iso).matches()) return 0;
        int value = Integer.parseInt(iso);
        return value >= 25 ? value : 0;
    }

    float slowestFrameMs() {
        double seconds = shutterSeconds("minShutter");
        return seconds >= .000125 && seconds <= 1.0 ? (float) (seconds * 1000) : 0;
    }

    long fixedShutterNs() {
        double seconds = shutterSeconds("shutter");
        return seconds >= .000125 && seconds <= 30 ? Math.round(seconds * 1_000_000_000) : 0;
    }

    private double shutterSeconds(String key) {
        String s = value(key).replaceFirst("(?i)\\s*(sec(?:onds?)?|s)$", "").trim();
        return fraction(s);
    }

    int quality() {
        String raw = value("jpegQuality");
        if (raw.isEmpty()) return 0;
        String mode = token(raw);
        if (mode.startsWith("superfine")) return 100;
        if (mode.startsWith("fine")) return 98;
        if (mode.startsWith("normal")) return 95;
        double n = decimal(raw.replaceFirst("%$", "").trim());
        return n >= 1 && n <= 100 ? (int) Math.round(n) : 0;
    }

    boolean srgb() { return "srgb".equals(token(value("colorSpace"))); }

    int denoise() {
        // Match the three photo ISP modes already supported by the Pixel patch.
        if (!values.containsKey("noiseReduction")) return -1;
        double value = decimal(value("noiseReduction"));
        if (value >= -4 && value <= -3) return 0;
        if (value > -3 && value < 0) return 1;
        return -1;
    }

    float grain() { return strength("grainEffect") == 2 ? .72f : strength("grainEffect") == 1 ? .34f : 0; }
    float sharpness() { return 1 + .15f * (float) number("sharpness", -4, 4); }

    int kelvin() {
        Matcher k = KELVIN.matcher(value("whiteBalance"));
        double n = decimal(value("kelvin").replaceFirst("(?i)\\s*K$", "").trim());
        if (!Double.isFinite(n) && k.find()) n = decimal(k.group(1));
        return n >= 2500 && n <= 10000 ? (int) n : 0;
    }

    double wbShift(String axis) {
        String key = "R".equals(axis) ? "wbShiftRed" : "wbShiftBlue";
        if (values.containsKey(key)) return number(key, -9, 9);
        Matcher shift = SHIFT.matcher(signs(value("whiteBalance") + " " + value("wbShift")));
        while (shift.find()) {
            if (!axis.equalsIgnoreCase(shift.group(2))) continue;
            double n = decimal(shift.group(1).replace(" ", ""));
            if (n >= -9 && n <= 9) return n;
        }
        return 0;
    }

    int wbTemperature() {
        int temperature = kelvin();
        if (temperature == 0) {
            String mode = token(value("whiteBalance"));
            if (mode.startsWith("daylight") || mode.startsWith("fine") || mode.startsWith("sunny")) temperature = 5500;
            else if (mode.startsWith("shade")) temperature = 7500;
            else if (mode.startsWith("cloudy")) temperature = 6500;
            else if (mode.startsWith("incand") || mode.startsWith("tungsten")) temperature = 2850;
            else if (mode.startsWith("fluorescent1") || mode.startsWith("flight1")) temperature = 6500;
            else if (mode.startsWith("fluorescent2") || mode.startsWith("flight2")) temperature = 4800;
            else if (mode.startsWith("fluorescent3") || mode.startsWith("flight3")) temperature = 4200;
        }
        return temperature;
    }

    String describe() {
        StringBuilder result = new StringBuilder();
        for (Map.Entry<String, String> label : LABELS.entrySet()) {
            String key = label.getKey();
            if (key.equals("name")) continue;
            String value = value(key);
            if (!value.isEmpty()) {
                result.append(label.getValue()).append(": ").append(value)
                        .append(" — ").append(status(key)).append('\n');
            }
        }
        if (values.isEmpty()) result.append("No recipe settings.\n");
        for (Map.Entry<String, String> extra : additional.entrySet()) {
            result.append(extra.getKey()).append(": ").append(extra.getValue()).append(" — reference only\n");
        }
        return result.toString();
    }

    private String status(String key) {
        switch (key) {
            case "exposureComp":
                return Double.isFinite(fraction(value(key).replaceFirst("(?i)\\s*EV$", "")))
                        || STEP.matcher(value(key)).matches()
                        ? "Photo capture (EV)" : "reference only; enter one EV value to apply";
            case "dynamicRange":
                if (usesPriority()) return "overridden by D Range Priority";
                if (dynamicRangeStops() != 0) return "Photo capture bias and tone approximation";
                return "Pixel automatic HDR; Fuji setting retained";
            case "drPriority":
                return priorityStops() != 0 ? "Photo capture bias and tone approximation"
                        : "Pixel automatic HDR; Fuji setting retained";
            case "iso": return fixedIso() != 0 ? "Photo capture, within sensor limits" : "Pixel auto ISO; Fuji setting retained";
            case "minShutter": return slowestFrameMs() != 0 ? "Photo burst frame limit" : "reference only";
            case "shutter": return fixedShutterNs() != 0 ? "Photo capture, within sensor limits" : "reference only";
            case "colorSpace": return srgb() ? "Pixel sRGB output" : "reference only";
            case "whiteBalance":
                if (wbTemperature() != 0) return "Photo white-balance control (approximate temperature)";
                return "Pixel white balance; Fuji setting retained";
            case "kelvin": return kelvin() != 0 ? "Photo white-balance control (approximate temperature)" : "reference only";
            case "noiseReduction":
                return denoise() >= 0 ? "nearest Pixel photo noise reduction mode" : "Pixel noise reduction; Fuji setting retained";
            case "jpegQuality":
                if (quality() == 0) return "reference only";
                return token(value(key)).contains("raw")
                        ? "nearest encoder quality; RAW preference retained" : "nearest Pixel encoder quality";
            case "grainEffect":
                String grain = token(value(key));
                return strength(key) != 0 || grain.equals("off") ? "Pixel grain strength" : "reference only";
            case "grainSize": return "reference only";
            case "color": return profile.mono ? "inactive for monochrome" : "rendering approximation";
            case "monoWC":
            case "monoMG": return profile.mono ? "rendering approximation" : "inactive for colour";
            case "shadow":
            case "highlight": return usesPriority() ? "overridden by D Range Priority" : "rendering approximation";
            case "filmSim":
            case "colorChromeEffect":
            case "colorChromeFxBlue":
            case "wbShiftRed":
            case "wbShiftBlue":
            case "wbShift":
            case "sharpness": return "rendering approximation";
            default: return "reference only";
        }
    }

    String editableText() {
        StringBuilder result = new StringBuilder();
        for (Map.Entry<String, String> label : LABELS.entrySet()) {
            String value = value(label.getKey());
            if (xml && ("highlight".equals(label.getKey()) || "shadow".equals(label.getKey()))
                    && Math.abs(decimal(value)) > 4) value = Double.toString(decimal(value) / 10);
            if ("name".equals(label.getKey())) value = name;
            result.append(label.getValue()).append(": ").append(value).append('\n');
        }
        for (Map.Entry<String, String> extra : additional.entrySet()) {
            result.append(extra.getKey()).append(": ").append(extra.getValue()).append('\n');
        }
        return result.toString();
    }
}
