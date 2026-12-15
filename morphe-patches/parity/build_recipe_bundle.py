#!/usr/bin/env python3
"""Build the Fuji recipe update from the official 11.3 Custom Looks 1.1.6 bundle."""

import argparse
import hashlib
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
from zipfile import ZIP_DEFLATED, ZipFile

from port_113_capture_options import patch_capture_options
from port_113_fairphone import FAIRPHONE_SOURCES, patch_fairphone
from port_113_recipes import compile_looks, patch_recipe_capture

UPSTREAM_SHA256 = "877122bf54ece01dc1d4558f4f522fd2ccd190906d3416a24f196e75d4aafc74"
PAYLOAD = "camera-11.3/"
UPDATED_DEXES = {"classes.dex": "smali", "classes2.dex": "smali_classes2", "classes3.dex": "smali_classes3"}
MANIFEST = "META-INF/MANIFEST.MF"
RESOURCES = PAYLOAD + "resources.zip"
PATCH_DEX = "classes.dex"
PATCH_CLASSES = "app/morphe/patches/pixelcamera/parity/Camera113PatchKt"


def compile_fairphone_resource_patch(args, work):
    patch_jar = work / "fairphone-resource-patch.jar"
    subprocess.run([
        args.java, f"-Djava.io.tmpdir={work}", "-cp", str(args.kotlin_lib / "*"),
        "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
        "-jvm-target", "17", "-language-version", "2.2", "-no-stdlib", "-no-reflect",
        "-classpath", args.patcher, "-d", patch_jar, Path(__file__).with_name("Camera113Patch.kt"),
    ], check=True)
    dex_dir = work / "fairphone-patcher-dex"
    dex_dir.mkdir()
    subprocess.run([
        args.d8, "--min-api", "31", "--lib", args.android_jar, "--classpath", args.patcher,
        "--output", dex_dir, patch_jar,
    ], check=True)
    return patch_jar, dex_dir / PATCH_DEX


def add_fairphone_diagnostics_launcher(args, source, work):
    manifest = work / "AndroidManifest.xml"
    with ZipFile(source) as resources:
        manifest.write_bytes(resources.read(manifest.name))
        subprocess.run([
            args.java, "--class-path", args.patcher,
            Path(__file__).with_name("FairphoneDiagnosticsManifest.java"), manifest,
        ], check=True)
        output = work / "fairphone-resources.zip"
        with ZipFile(output, "w", compression=ZIP_DEFLATED, compresslevel=6) as patched:
            for info in resources.infolist():
                if info.filename == manifest.name:
                    patched.writestr(info, manifest.read_bytes())
                else:
                    with resources.open(info) as original, patched.open(info, "w") as target:
                        shutil.copyfileobj(original, target)
    return output


def build(args):
    with args.upstream.open("rb") as original:
        if hashlib.file_digest(original, "sha256").hexdigest() != UPSTREAM_SHA256:
            raise ValueError("Select the official GitHub Pixel Camera 1.1.6 Morphe bundle.")
    if args.output == args.upstream:
        raise ValueError("Choose a separate output path.")
    args.output.parent.mkdir(parents=True, exist_ok=True)

    with ZipFile(args.upstream) as original, tempfile.TemporaryDirectory(
            prefix="fuji-recipes-", dir=args.output.parent) as directory:
        work = Path(directory)
        input_apk = work / "code.apk"
        with ZipFile(input_apk, "w") as apk:
            for name in ("classes.dex", "classes2.dex", "classes3.dex", "classes4.dex"):
                apk.writestr(name, original.read(PAYLOAD + name))
        decoded = work / "decoded"
        subprocess.run([
            args.java, "-jar", args.apktool, "d", "-r", "--no-assets", "-o", decoded, input_apk,
        ], check=True)
        extra_sources = sorted(FAIRPHONE_SOURCES.glob("*.java")) if args.fairphone else ()
        compile_looks(decoded, args.java, args.d8, args.android_jar, args.apktool,
                      extra_sources=extra_sources)
        patch_recipe_capture(decoded)
        patch_capture_options(decoded)
        if args.fairphone:
            patch_fairphone(decoded, args.version)
            with original.open(RESOURCES) as resources:
                fairphone_resources = add_fairphone_diagnostics_launcher(args, resources, work)
            fairphone_patch_code, fairphone_patch_dex = compile_fairphone_resource_patch(args, work)

        for name, source in UPDATED_DEXES.items():
            subprocess.run([
                args.java, "-cp", args.patcher, "com.android.tools.smali.smali.Main",
                "assemble", "-o", work / name, decoded / source,
            ], check=True)
        result_path = work / args.output.name
        with ZipFile(result_path, "w", compression=ZIP_DEFLATED, compresslevel=6) as result:
            for info in original.infolist():
                if info.filename == MANIFEST:
                    manifest = original.read(info).decode("utf-8")
                    name = "Pixel Camera with Fuji Recipes"
                    if args.fairphone:
                        name += " (Fairphone 4 and 5 preview)"
                    manifest = re.sub(r"(?m)^Name: .+?\r?$", f"Name: {name}\r", manifest)
                    manifest = re.sub(r"(?m)^Version: .+?\r?$", f"Version: {args.version}\r", manifest)
                    manifest = re.sub(r"(?m)^Source: .+?\r?$",
                                      "Source: https://github.com/petebaker17/Pixel-Camera\r", manifest)
                    result.writestr(info, manifest)
                elif info.filename.startswith(PAYLOAD) and info.filename[len(PAYLOAD):] in UPDATED_DEXES:
                    result.write(work / info.filename[len(PAYLOAD):], info.filename)
                elif args.fairphone and info.filename == RESOURCES:
                    result.write(fairphone_resources, RESOURCES)
                elif args.fairphone and info.filename == PATCH_DEX:
                    result.write(fairphone_patch_dex, PATCH_DEX)
                elif args.fairphone and info.filename.startswith(PATCH_CLASSES) and info.filename.endswith(".class"):
                    # The recompiled patch gets a fresh set of companion classes.
                    continue
                else:
                    with original.open(info) as source, result.open(info, "w") as target:
                        shutil.copyfileobj(source, target)
            if args.fairphone:
                with ZipFile(fairphone_patch_code) as compiled:
                    for name in compiled.namelist():
                        if name.startswith(PATCH_CLASSES) and name.endswith(".class"):
                            result.writestr(name, compiled.read(name))
                result.writestr(PAYLOAD + "fairphone-optional-aion", "")
        # Smali assembly accepts incompatible register types at branch joins.
        # Check the camera paths we patch before handing the bundle to Morphe.
        audited_classes = [
            "mtm", "mwt", "rrw", "osr", "qco", "ppc", "qow", "ksv", "ndu", "noj", "jbw", "aais",
            "vgd", "ufz", "jek", "eah", "fvt", "mg", "aenb", "tn", "vac", "kle", "iio", "qsz", "xct",
            "mus", "lxm", "msb", "qtv", "ped", "qdc", "hml",
            "raf", "rie", "rji", "qvb",
        ]
        if args.fairphone:
            audited_classes += ["mvu", "pjc", "orb", "ord", "phl", "lmb", "knd", "kow", "kmz", "klv", "jzt", "tj",
                                "nch", "ksv", "qam", "wxn", "viu", "vgy",
                                "mzb", "aaio", "aaja", "aajb", "aajc", "aaed", "ohr", "qex", "qfh", "sou", "dfg", "li", "sb",
                                "mxu", "mzx", "com/google/googlex/gcam/imageproc/Resample",
                                "com/google/android/patch/cameralooks/TomteInitHelper",
                                "com/google/android/apps/camera/app/CameraApp",
                                "com/google/android/apps/camera/preview/bufferflinger/SurfaceControlBufferFlinger",
                                "com/google/android/apps/camera/ui/modeswitcher/ModeSwitcher",
                                "com/google/android/patch/cameralooks/PhotoZoom",
                                "kna", "akm",
                                "tk", "vkm", "vaj",
                                "com/google/android/patch/cameralooks/FairphoneLogicalZoom",
                                "com/google/android/patch/cameralooks/FairphoneLogicalZoom$VendorControl",
                                "com/google/android/patch/cameralooks/FairphoneLensHandoffTest",
                                "com/google/android/patch/cameralooks/FairphoneLensHandoffTest$Output",
                                "com/google/android/patch/cameralooks/FairphoneDiagnosticsActivity",
                                "com/google/android/patch/cameralooks/TomteCaptureOptions",
                                "com/google/android/patch/cameralooks/TomteCameraSettings",
                                "com/google/android/apps/camera/keepalive/KeepAliveBroadcastReceiver"]
        subprocess.run([
            args.java, "--class-path", args.patcher, Path(__file__).with_name("CheckCameraDex.java"),
            result_path, *(f"L{name};" for name in audited_classes),
        ], check=True)
        result_path.replace(args.output)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("upstream", "java", "apktool", "d8", "android-jar", "patcher", "output"):
        parser.add_argument("--" + name, required=True, type=lambda value: Path(value).resolve())
    parser.add_argument("--version", default="1.1.6", help="Version recorded in the Morphe bundle")
    parser.add_argument("--fairphone", "--fairphone-5", action="store_true",
                        help="Build the experimental Fairphone 4 and 5 bundle")
    parser.add_argument("--kotlin-lib", type=lambda value: Path(value).resolve(),
                        help="Kotlin 2.4 compiler lib directory for the Fairphone bundle")
    args = parser.parse_args()
    if not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", args.version):
        parser.error("--version must be in major.minor.patch form")
    if args.fairphone and args.kotlin_lib is None:
        parser.error("--fairphone requires --kotlin-lib")
    build(args)


if __name__ == "__main__":
    main()
