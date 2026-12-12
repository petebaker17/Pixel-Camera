"""Compile the Custom Looks sources and wire Fuji controls into Pixel Camera 11.3."""

from pathlib import Path
import re
import shutil
import subprocess
import tempfile
from zipfile import ZipFile

from port_113_features import HELPER, HELPER_PACKAGE, GCAM, replace_once

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
CAPTURE = f"L{HELPER_PACKAGE}/FujiCapture;"
LOOK = f"    sget v0, {HELPER}->sSelectedLookId:I\n"
MODE = f"    sget v1, {HELPER}->sCurrentModeOrdinal:I\n"


def patch_manual_white_balance_keys(decoded):
    primary = decoded / "smali"
    secondary = decoded / "smali_classes2"
    request_key = "Landroid/hardware/camera2/CaptureRequest$Key;"
    optional = "Lj$/util/Optional;"
    factors = f"    sget-object v0, Ltsc;->b:{request_key}"
    # The vendor tag lookup can return null. Carry its absence into Losl.
    replace_once(primary / "osr.smali", (
        factors + f"\n\n    invoke-static {{v0}}, {optional}->of(Ljava/lang/Object;){optional}"
    ), (
        factors + f"\n\n    invoke-static {{v0}}, {optional}->ofNullable(Ljava/lang/Object;){optional}"
    ), ".method public final synthetic a()Ljava/lang/Object;")

    # Manual white balance sends the mode and factors as a pair. Use the
    # existing empty request set if either vendor tag is unavailable.
    has_manual_setting = (
        "    if-eqz v4, :cond_5\n\n"
        "    invoke-virtual {v0}, Lymt;->c()Ljava/lang/Object;"
    )
    replace_once(secondary / "qco.smali", has_manual_setting, (
        "    if-eqz v4, :cond_5\n\n"
        f"    iget-object v4, p0, Losl;->h:{optional}\n"
        f"    invoke-virtual {{v4}}, {optional}->isPresent()Z\n"
        "    move-result v4\n"
        "    if-eqz v4, :cond_5\n\n"
        f"    iget-object v4, p0, Losl;->i:{optional}\n"
        f"    invoke-virtual {{v4}}, {optional}->isPresent()Z\n"
        "    move-result v4\n"
        "    if-eqz v4, :cond_5\n\n"
        "    invoke-virtual {v0}, Lymt;->c()Ljava/lang/Object;"
    ), ".method public final synthetic a()Ljava/lang/Object;")

    # The live-control callbacks read the same keys directly.
    mode = f"    sget-object v1, Ltsc;->a:{request_key}"
    send = "    invoke-interface {p0, p1}, Lvec;->t(Ljava/util/Set;)V"
    for callback in (primary / "ppc.smali", secondary / "qow.smali"):
        replace_once(callback, mode, mode + "\n\n    if-eqz v1, :skip_manual_awb")
        replace_once(callback, factors, factors + "\n\n    if-eqz v0, :skip_manual_awb")
        replace_once(callback, send, send + "\n\n    :skip_manual_awb")


def patch_recipe_capture(decoded):
    patch_manual_white_balance_keys(decoded)
    helpers = decoded / "smali_classes3" / HELPER_PACKAGE / "TomteInitHelper.smali"
    # Use the same three noise-reduction paths as the existing Photo settings.
    nr = ".method public static getNoiseReductionMode()I"
    jpeg = ".method public static getJpegQuality()I"
    for signature, method, comparison in (
        (nr, "denoise(II)I", "    if-ltz v0, :recipe_stock\n"),
        (jpeg, "quality(II)I", "    if-lez v0, :recipe_stock\n"),
    ):
        text = helpers.read_text(encoding="utf-8")
        method_start = text.index(signature)
        locals_line = re.search(r"(?m)^    \.locals [23]$", text[method_start:])
        if locals_line is None:
            raise ValueError(f"Unexpected register count for {signature}")
        regs = locals_line[0]
        patch = (regs + "\n\n" + LOOK + MODE
                 + f"    invoke-static {{v0, v1}}, {CAPTURE}->{method}\n"
                 + "    move-result v0\n" + comparison + "    return v0\n"
                 + "    :recipe_stock")
        replace_once(helpers, regs, patch, signature)

    grain = f"    sget v2, {HELPER}->sFineTuneGrain:F"
    replace_once(helpers, grain, grain + (
        f"\n\n    invoke-static {{v3, v2}}, {CAPTURE}->jpegGrain(IF)F\n"
        "    move-result v2"
    ), ".method public static declared-synchronized captureLookForPhoto(Lpfv;)[F")

    mwt = decoded / "smali/mwt.smali"
    # AeShotParams drives HDR+ capture planning. The recipe applies before the burst.
    ae_return = "    return-object v0"
    replace_once(mwt, ae_return, (
        f"    sget v1, {HELPER}->sSelectedLookId:I\n"
        f"    sget v2, {HELPER}->sCurrentModeOrdinal:I\n"
        f"    invoke-static {{v1, v2}}, {CAPTURE}->exposure(II)F\n"
        "    move-result v1\n"
        "    invoke-static {v1}, Ljava/lang/Float;->isNaN(F)Z\n"
        "    move-result v2\n"
        "    if-nez v2, :recipe_stock_ev\n"
        f"    invoke-virtual {{v0, v1}}, {GCAM}AeShotParams;->j(F)V\n"
        "    :recipe_stock_ev\n" + ae_return
    ), ".method private final L(FZZ)")
    iso = "    iget-object v9, v7, Loct;->f:Lj$/util/Optional;"
    replace_once(mwt, iso, iso + (
        "\n\n    invoke-direct {v0, v9, v2}, Lmwt;->patchRecipeIso(Lj$/util/Optional;Lvpd;)Lj$/util/Optional;\n"
        "    move-result-object v9"
    ), ".method final K(FILppg;")
    shutter = "    iget-object v4, v7, Loct;->g:Lj$/util/Optional;"
    replace_once(mwt, shutter, shutter + (
        "\n\n    invoke-direct {v0, v4, v2}, Lmwt;->patchRecipeShutter(Lj$/util/Optional;Lvpd;)Lj$/util/Optional;\n"
        "    move-result-object v4"
    ), ".method final K(FILppg;")
    replace_once(mwt, "    iget-object v10, v10, Loct;->g:Lj$/util/Optional;",
                 "    move-object v10, v4", ".method final K(FILppg;")
    # Reuse Pixel Pro's own relative white-balance control and the mode
    # selection that tells Gcam to honor it. Pixel's DNG packing stays native.
    for register, source, signature in (
        ("v1", "v7", ".method final K(FILppg;"),
        ("v3", "v3", None),
    ):
        getter = f"    iget-object {register}, {source}, Loct;->h:Lj$/util/Optional;"
        replace_once(mwt, getter, getter + (
            f"\n\n    invoke-static {{{register}}}, Lmwt;->patchRecipeWhiteBalance(Lj$/util/Optional;)Lj$/util/Optional;"
            f"\n    move-result-object {register}"
        ), signature)
    with mwt.open("a", encoding="utf-8") as out:
        out.write("\n" + (HERE / "recipe_capture_113.smali").read_text(encoding="utf-8"))

    # Keep the existing P3 preference and its hardware gating for all other Looks.
    space = decoded / "smali/rrw.smali"
    replace_once(space, "    .locals 2", (
        "    .locals 2\n\n" + LOOK + MODE
        + f"    invoke-static {{v0, v1}}, {CAPTURE}->srgb(II)Z\n"
        "    move-result v0\n"
        "    if-eqz v0, :recipe_stock_space\n"
        "    const/4 v0, 0x0\n"
        "    return v0\n"
        "    :recipe_stock_space"
    ), ".method public final M()Z")

    # Track the existing planner limit so a recipe can only shorten it. A manual
    # shutter set in Pixel's Pro controls takes priority over this Auto ISO hint.
    options = decoded / "smali_classes3/com/google/googlex/gcam/BuildPayloadBurstSpecOptions.smali"
    field = ".field public transient a:J"
    replace_once(options, field, field + "\n\n.field public recipeFrameLimit:F")
    anchor = "    iget-wide v0, p0, Lcom/google/googlex/gcam/BuildPayloadBurstSpecOptions;->a:J"
    replace_once(options, anchor, (
        f"    iput p1, p0, {GCAM}BuildPayloadBurstSpecOptions;->recipeFrameLimit:F\n\n" + anchor
    ), ".method public final b(F)V")
    planner = decoded / "smali/mtm.smali"
    # The final stock guard reuses p0 for a boolean on one branch. Read the
    # manual shutter before that guard, while p0 still holds the receiver.
    leading_short_exposure_guard = "    iget-boolean v1, p0, Lmtm;->v:Z"
    replace_once(planner, leading_short_exposure_guard, (
        "    iget v1, p0, Lmtm;->n:F\n"
        "    const/4 v2, 0x0\n"
        "    cmpl-float v1, v1, v2\n"
        "    if-gtz v1, :recipe_stock_shutter\n"
        f"    sget v1, {HELPER}->sSelectedLookId:I\n"
        f"    sget v2, {HELPER}->sCurrentModeOrdinal:I\n"
        f"    iget v3, v0, {GCAM}BuildPayloadBurstSpecOptions;->recipeFrameLimit:F\n"
        f"    invoke-static {{v1, v2, v3}}, {CAPTURE}->frameLimit(IIF)F\n"
        "    move-result v1\n"
        "    cmpg-float v2, v1, v3\n"
        "    if-eqz v2, :recipe_stock_shutter\n"
        f"    invoke-virtual {{v0, v1}}, {GCAM}BuildPayloadBurstSpecOptions;->b(F)V\n"
        "    :recipe_stock_shutter\n"
        + leading_short_exposure_guard
    ), f".method public final a(){GCAM}BuildPayloadBurstSpecOptions;")

    # The obfuscated camera classes live outside the Custom Looks package.
    # Validate the assembled API before releasing a bundle that ART will reject.
    bridge = helpers.with_name("FujiCapture.smali").read_text(encoding="utf-8")
    if "public" not in bridge.splitlines()[0].split():
        raise ValueError("FujiCapture must be public for calls from Pixel Camera")
    callable_methods = set(re.findall(r"(?m)^\.method public static (\S+)$", bridge))
    references = re.compile(rf"{re.escape(CAPTURE)}->(\S+)")
    for caller in (mwt, space, planner):
        inaccessible = set(references.findall(caller.read_text(encoding="utf-8"))) - callable_methods
        if inaccessible:
            raise ValueError(f"{caller.name} calls non-public FujiCapture methods: {sorted(inaccessible)}")


def compile_looks(decoded, java, d8, android_jar, apktool, javac=None):
    # Keep Java as the editable source of truth while the 11.1 build continues
    # to consume its existing smali. The helper stub never enters the APK.
    if javac is None:
        sibling = Path(java).with_name("javac")
        javac = [sibling] if sibling.is_file() else [java, "--module", "jdk.compiler/com.sun.tools.javac.Main"]
    else:
        javac = [javac]
    with tempfile.TemporaryDirectory(prefix="pixel-looks-", dir=decoded.parent) as directory:
        work = Path(directory)
        stub = work / "TomteInitHelper.java"
        stub.write_text(
            "package com.google.android.patch.cameralooks;\n"
            "final class TomteInitHelper {\n"
            "  static void ensureNativeLoaded() {}\n"
            "  static void onUserLutDeleted(android.content.Context ctx, int id) {}\n"
            "}\n", encoding="utf-8",
        )
        classes = work / "classes"
        sources = ROOT / "java_patches"
        subprocess.run([
            *javac, "-source", "17", "-target", "17", "-classpath", android_jar, "-d", classes, stub,
            sources / "TomteLutActivity.java", sources / "TomteLutManager.java",
            *sorted((sources / "recipes").glob("*.java")),
        ], check=True)
        package = classes / HELPER_PACKAGE
        dex = work / "dex"
        dex.mkdir()
        subprocess.run([
            d8, "--min-api", "31", "--lib", android_jar,
            "--classpath", classes, "--output", dex,
            *(path for path in sorted(package.glob("*.class")) if path.name != "TomteInitHelper.class")
        ], check=True)
        stub_apk = work / "looks.apk"
        with ZipFile(stub_apk, "w") as archive:
            archive.write(dex / "classes.dex", "classes.dex")
        smali = work / "decoded"
        subprocess.run([
            java, "-jar", apktool, "d", "-r", "--no-assets", "-o", smali, stub_apk,
        ], check=True)
        destination = decoded / "smali_classes3" / HELPER_PACKAGE
        for path in destination.glob("TomteLut*.smali"):
            if (smali / "smali" / HELPER_PACKAGE / path.name).is_file() or path.name.startswith(
                    ("TomteLutActivity$", "TomteLutManager$")):
                path.unlink()
        for path in (smali / "smali" / HELPER_PACKAGE).glob("*.smali"):
            shutil.copyfile(path, destination / path.name)
