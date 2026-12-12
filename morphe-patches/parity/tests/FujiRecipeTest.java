package com.google.android.patch.cameralooks;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class FujiRecipeTest {
    public static void main(String[] args) throws IOException {
        FujiRecipe chrome = FujiRecipe.parse("""
                Classic Chrome
                Highlight Tone: -0.5
                Shadow: +1
                Colour: -2
                Color Chrome Effect: Strong
                Color Chrome FX Blue: Weak
                White Balance: 6500K, +2 Red & -6 Blue
                Dynamic Range: DR400
                Grain Effect: Strong, Large
                Sharpness: -2
                High ISO NR: -4
                Exposure Comp: +⅓
                ISO: 800
                Minimum Shutter Speed: 1/125
                Shutter Speed: 1/250
                Image Quality: Fine + RAW
                Colour Space: sRGB
                Long Exposure NR: On
                Metering: Spot
                Lens correction: Custom
                """, "");
        check("Classic Chrome".equals(chrome.profile.name), "simulation");
        check(chrome.wbTemperature() == 6500, "Kelvin");
        check(chrome.wbShift("R") == 2 && chrome.wbShift("B") == -6, "separate WB shifts");
        check(chrome.dynamicRangeStops() == 2, "DR400");
        check(Math.abs(chrome.exposure() + 5.0 / 3) < .00001, "capture EV plus highlight protection");
        check(chrome.fixedIso() == 800, "fixed ISO");
        check(chrome.slowestFrameMs() == 8 && chrome.fixedShutterNs() == 4_000_000, "shutter timings");
        check(chrome.grain() > 0 && "Large".equals(chrome.value("grainSize")), "grain strength and size");
        check(chrome.sharpness() < 1 && chrome.denoise() == 0, "detail controls");
        check(chrome.quality() == 98 && chrome.srgb(), "output settings");
        check("On".equals(chrome.value("longExposureNr")) && "Spot".equals(chrome.value("metering")),
                "unsupported settings retained");
        check("Custom".equals(chrome.additional.get("Lens correction")), "unknown setting retained");
        check(chrome.describe().contains("RAW preference retained"), "RAW status");
        FujiRecipe roundTrip = FujiRecipe.parse(chrome.editableText(), "");
        check(Arrays.equals(FujiColor.lut(chrome), FujiColor.lut(roundTrip)), "editor preserves effective colour");
        check(chrome.additional.equals(roundTrip.additional), "editor preserves additional fields");

        String xml = """
                <?xml version="1.0"?>
                <ConversionProfile><PropertyGroup label="Festival">
                <FilmSimulation>Eterna</FilmSimulation><WhiteBalance>Temperature</WhiteBalance>
                <WBColorTemp>5800K</WBColorTemp><WBShiftR>1</WBShiftR><WBShiftB>-3</WBShiftB>
                <HighlightTone>-10</HighlightTone><NoisReduction>-4</NoisReduction>
                <DynamicRange>400</DynamicRange><DRangePriority>Weak</DRangePriority>
                <ExposureBias>P0P33</ExposureBias><GrainEffectSize>SMALL</GrainEffectSize>
                <ImageSize>L3x2</ImageSize><SerialNumber>sample</SerialNumber>
                </PropertyGroup></ConversionProfile>
                """;
        FujiRecipe eterna = FujiRecipe.parse(FujiRecipe.read(new ByteArrayInputStream(
                xml.getBytes(StandardCharsets.UTF_16))), "");
        check(eterna.profile.name.startsWith("ETERNA"), "X RAW Studio simulation ID");
        check(eterna.wbTemperature() == 5800 && eterna.wbShift("B") == -3, "X RAW Studio WB");
        check(eterna.number("highlight", -2, 4) == -1, "X RAW Studio tone units");
        check(eterna.priorityStops() == 1 && Math.abs(eterna.exposure() + .67) < .00001,
                "D Range Priority takes precedence");
        check("L3x2".equals(eterna.value("imageSize")) && "sample".equals(eterna.additional.get("SerialNumber")),
                "original XML fields");
        check(Arrays.equals(FujiColor.lut(eterna), FujiColor.lut(FujiRecipe.parse(eterna.editableText(), ""))),
                "XML editing retains values");

        FujiRecipe json = FujiRecipe.parse("""
                {"name":"Acros experiment","recipe":{"filmSim":"AcrosR","monoWC":4,"monoMG":-3,
                "iso":"Auto up to 6400","colorSpace":"Adobe RGB","rawJpeg":"RAW + JPEG","extra":{"value":7}}}
                """, "");
        check(json.profile.mono && json.fixedIso() == 0, "wrapped JSON and Auto ISO");
        check(!json.srgb() && "RAW + JPEG".equals(json.value("rawJpeg")), "RAW and Adobe RGB kept");
        check(json.additional.get("extra").contains("7"), "nested metadata retained");
        check(!Arrays.equals(FujiColor.lut(json), FujiColor.lut(FujiRecipe.parse("ACROS", ""))), "mono variants");
        check(!Arrays.equals(FujiColor.lut(eterna), FujiColor.lut(chrome)), "distinct colour simulations");

        float[] neutral = FujiColor.lut(FujiRecipe.parse("Provia", ""));
        check(neutral.length == 33 * 33 * 33 * 3, "33³ RGB values");
        check(Math.abs(neutral[3] - 1f / 32) < .000001 && neutral[4] == 0, "red index varies fastest");
        for (float value : FujiColor.lut(chrome)) {
            check(Float.isFinite(value) && value >= 0 && value <= 1, "valid LUT values");
        }

        expectInvalid("Film Simulation: unknown film");
        expectInvalid("<!DOCTYPE a [<!ENTITY x SYSTEM 'file:///should-not-open'>]><a>&x;</a>");
        expectInvalid("x".repeat(131073));
        System.out.println("Fuji recipe parser and colour tests passed.");
    }

    private static void expectInvalid(String recipe) {
        try {
            FujiRecipe.parse(recipe, "");
            throw new AssertionError("Invalid recipe was accepted");
        } catch (IOException expected) {
            // Expected.
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
