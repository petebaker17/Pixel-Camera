# Fuji recipes in Pixel Camera 11.3 Custom Looks

In **Settings → Advanced → Custom Looks**, choose **Add look**. Open an X RAW Studio `.FP1`, `.FP2` or `.FP3` file, open a recipe JSON or text file, paste a recipe, or start with Classic Chrome or ETERNA. The resulting Look appears in the existing Camera Looks picker. Tap its row in Custom Looks to open its polish controls and **Recipe details**. The details show how each value is applied, let you edit the recipe in place, and keep a copy of the original import. The existing `.cube` file picker and Looks controls are still available.

## How settings are applied

| Setting | Pixel behaviour |
| --- | --- |
| Film simulation, colour, Color Chrome Effect, Color Chrome FX Blue | Approximate transforms through the existing Custom Looks renderer for the viewfinder and JPEG. The film simulations are based on the MIT-licensed Fuji Recipe Converter profiles. |
| Monochrome filters and both tint axes | Independent render controls for the applicable monochrome simulations. |
| White balance | Kelvin and standard illuminants use the native Photo white-balance factor with an approximate temperature mapping. Auto, custom samples, and Fuji Auto WB priority modes keep Pixel's own white balance. Separate red and blue shifts use the colour transform. |
| Highlight Tone, Shadow Tone, DR and D Range Priority | Highlight and shadow adjustments are part of the Look. DR200/400 and Weak/Strong D Range Priority also bias Photo's HDR+ exposure planning for highlight headroom. Explicit D Range Priority takes precedence over the recipe tone dials. Pixel's HDR+ handles Auto. |
| Grain and sharpness | Grain strength and sharpness use the existing Pixel Looks controls. Grain size and clarity are retained as reference. |
| Noise reduction | Reduced High ISO NR settings map to Off or Minimal on Pixel. Pixel's own reduction handles default and stronger settings. Long-exposure NR stays a reference field. |
| EV, ISO, shutter and metering | A single EV value enters the HDR+ shot planner. A single ISO or shutter speed uses Pixel's manual capture route within the active sensor's capabilities. Minimum shutter speed caps Photo burst frame time when fixed shutter is absent. Auto ISO limits, metering and suggested EV ranges are retained as reference. |
| Output | JPEG quality maps to the existing encoder and sRGB disables the Photo P3 path. Adobe RGB, aspect ratio, output size and RAW+JPEG preference are retained as reference. The existing camera controls still govern RAW+JPEG and image geometry. |

Recipe presets and previews are generated on the phone. The recipe code has no model or server dependency. The rest of the camera retains its existing connectivity and backup behaviour. The film rendering is in the JPEG. RAW remains an editable DNG and reflects any sensor-level capture choices the camera used.

These are uncalibrated film simulation approximations. Capture controls are scoped to ordinary **Photo** mode. The colour transform can render anywhere the mod supports the selected Custom Look. A device test is still needed to check how the capture controls interact with lens selection, Pixel HDR+, the live viewfinder, and saved EXIF.

## Add the Morphe source

[Add Pixel Camera Fuji Recipes to Morphe](https://morphe.software/add-source?github=petebaker17/Pixel-Camera&name=Pixel%20Camera%20Fuji%20Recipes&app=com.google.android.GoogleCamera), or enter `https://github.com/petebaker17/Pixel-Camera` in **Sources → Add → Remote**. The [Releases page](https://github.com/petebaker17/Pixel-Camera/releases) also has the bundle for local import.

The release workflow builds and checks a new version on each push to this fork's `main` branch. After the release asset is available, it updates the root Morphe source manifest and changelog. Morphe can then fetch the updated patch and repatch your camera with the same stock APKM.

## Build and install

Generate a Morphe bundle from the [official 1.1.6 Custom Looks release](https://github.com/Akshayykadam/Pixel-Camera/releases/tag/1.1.6). The builder checks the input bundle's SHA-256 and retains the upstream resources, stock APK compatibility checks and native library. Use JDK 21 or newer, APKTool 2.12.1, Android SDK Build Tools 36 and the Morphe Desktop CLI.

```sh
python3 morphe-patches/parity/build_recipe_bundle.py \
  --upstream /path/to/morphe-patches-pixelcamera-1.1.6.mpp \
  --java /path/to/jdk/bin/java \
  --apktool /path/to/apktool.jar \
  --patcher /path/to/morphe-desktop.jar \
  --d8 /path/to/android-sdk/build-tools/36.0.0/d8 \
  --android-jar /path/to/android-sdk/platforms/android-36/android.jar \
  --output build/Pixel-Camera-11.3-Fuji-Recipes.mpp
```

Select the resulting bundle in Morphe and use the complete stock Pixel Camera **11.3.038.1025013078.20 APKM** on Android 17, as required by the upstream patch. Use the same Morphe signing key as your existing Morphe-cloned camera to install an update in place.

## Verify

Run the recipe tests with a JVM copy of `org.json`, for example Maven artifact `org.json:json:20250517`.

```sh
javac -cp /path/to/json.jar -d build/recipe-tests \
  java_patches/recipes/FujiRecipe.java java_patches/recipes/FujiColor.java \
  java_patches/recipes/FujiProfiles.java morphe-patches/parity/tests/FujiRecipeTest.java
java -cp build/recipe-tests:/path/to/json.jar com.google.android.patch.cameralooks.FujiRecipeTest
```
