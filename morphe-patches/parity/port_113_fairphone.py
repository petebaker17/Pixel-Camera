"""Enable Fairphone 4 and 5 trials on the existing Pixel Camera 11.3 build."""

from pathlib import Path

from port_113_features import HELPER, HELPER_PACKAGE, replace_once


FAIRPHONE_SOURCES = Path(__file__).resolve().parents[2] / "java_patches" / "fairphone"
FAIRPHONE = f"L{HELPER_PACKAGE}/FairphoneCompatibility;"
COMPATIBILITY = f"L{HELPER_PACKAGE}/CameraCompatibility;"
STABILIZATION = f"L{HELPER_PACKAGE}/FairphoneStabilization;"
SWEEP = f"L{HELPER_PACKAGE}/FairphoneCameraSweep;"
CONSENT = f"L{HELPER_PACKAGE}/FairphoneDiagnosticsConsent;"
HDR_CAPTURE = f"L{HELPER_PACKAGE}/FairphoneHdrCaptureDiagnostics;"
JPEG_DIAGNOSTICS = f"L{HELPER_PACKAGE}/FairphoneJpegDiagnostics;"
PHOTO_ZOOM = f"L{HELPER_PACKAGE}/PhotoZoom;"
LOGICAL_ZOOM = f"L{HELPER_PACKAGE}/FairphoneLogicalZoom;"
CAMERA_REQUEST_KEY = "Landroid/hardware/camera2/CaptureRequest$Key;"
CAMERA_RESULT_KEY = "Landroid/hardware/camera2/CaptureResult$Key;"
GCAM_INIT_PARAMS = "Lcom/google/googlex/gcam/InitParams;"
GCAM_METADATA = "Lcom/google/googlex/gcam/StaticMetadata;"
GCAM_METADATA_VECTOR = "Lcom/google/googlex/gcam/StaticMetadataVector;"
ADDITIONAL_RESULTS = (
    "    sget-object p0, Landroid/hardware/camera2/CaptureRequest;"
    f"->LOGICAL_MULTI_CAMERA_ADDITIONAL_RESULTS:{CAMERA_REQUEST_KEY}"
)
GET_ADDITIONAL_RESULTS = (
    f"    invoke-static {{}}, {HELPER}->getAdditionalCameraResultsKey(){CAMERA_REQUEST_KEY}\n"
    "\n    move-result-object p0"
)


def patch_fairphone(decoded, preview_version):
    primary = decoded / "smali"
    secondary = decoded / "smali_classes2"
    camera_app = primary / "com/google/android/apps/camera/app/CameraApp.smali"
    application_start = "    move-object/from16 v0, p0\n\n"
    replace_once(camera_app, application_start, application_start + (
        f"    invoke-static {{v0}}, {FAIRPHONE}->initializeDiagnostics(Landroid/content/Context;)Z\n"
        "    move-result v1\n"
        "    if-eqz v1, :camera_application_start\n\n"
        "    invoke-super {v0}, Loaa;->onCreate()V\n"
        "    return-void\n\n"
        "    :camera_application_start\n"
    ), ".method public final onCreate()V")
    keepalive = primary / "com/google/android/apps/camera/keepalive/KeepAliveBroadcastReceiver.smali"
    replace_once(keepalive, (
        "    invoke-virtual {p1, p2}, Landroid/content/Context;"
        "->startService(Landroid/content/Intent;)Landroid/content/ComponentName;"
    ), (
        f"    invoke-static {{p1, p2}}, {FAIRPHONE}->startKeepAliveService("
        "Landroid/content/Context;Landroid/content/Intent;)V"
    ), ".method public final onReceive(Landroid/content/Context;Landroid/content/Intent;)V")

    diagnostics = decoded / "smali_classes3" / HELPER_PACKAGE / "FairphoneDiagnosticsActivity.smali"
    source = diagnostics.read_text(encoding="utf-8")
    # javac can inline the compile-time version field into the report builder.
    marker = "__FAIRPHONE_PREVIEW_VERSION__"
    if marker not in source:
        raise ValueError("Missing Fairphone diagnostics version marker")
    diagnostics.write_text(source.replace(marker, preview_version), encoding="utf-8")
    activity = primary / "ihv.smali"
    # The stock feature gate otherwise calls finish(). Leave the original
    # device identity intact for the rest of Google Camera's pipeline.
    gate = '    const-string v1, "com.google.android.feature.PIXEL_2019_EXPERIENCE"'
    replace_once(activity, gate, (
        f"    invoke-static {{}}, {FAIRPHONE}->allowLaunch()Z\n"
        "\n    move-result v1\n"
        "\n    if-nez v1, :cond_0\n\n" + gate
    ), ".method protected onCreate(Landroid/os/Bundle;)V")

    # Record the stream formats that the phone exposes to this app. This hooks
    # the read that Camera already performs, without opening a second camera.
    get_metadata = (
        "    invoke-virtual {v2, p1}, Landroid/hardware/camera2/CameraManager;"
        "->getCameraCharacteristics(Ljava/lang/String;)Landroid/hardware/camera2/CameraCharacteristics;"
        "\n\n    move-result-object v2"
    )
    replace_once(primary / "aenb.smali", get_metadata, get_metadata + (
        f"\n\n    invoke-static {{v2, p1}}, {FAIRPHONE}->logCamera("
        "Landroid/hardware/camera2/CameraCharacteristics;Ljava/lang/String;)V"
    ))

    # The optional API 37 request key doesn't exist on Android 15. Use the
    # upstream helper's version guard and skip this request on Fairphone.
    helper = decoded / "smali_classes3" / HELPER_PACKAGE / "TomteInitHelper.smali"
    sdk_check = "    sget v0, Landroid/os/Build$VERSION;->SDK_INT:I"
    replace_once(helper, sdk_check, (
        f"    invoke-static {{}}, {FAIRPHONE}->isSupportedDevice()Z\n"
        "\n    move-result v0\n"
        "\n    if-nez v0, :cond_0\n\n" + sdk_check
    ), f".method public static getAdditionalCameraResultsKey(){CAMERA_REQUEST_KEY}")
    replace_once(secondary / "ioz.smali", ADDITIONAL_RESULTS, GET_ADDITIONAL_RESULTS + (
        "\n\n    if-nez p0, :additional_results_available\n"
        "\n    invoke-static {}, Ljava/util/Collections;->emptyList()Ljava/util/List;\n"
        "\n    move-result-object p0\n"
        "\n    invoke-static {p0}, Lnoj;->P(Ljava/util/List;)Lpjn;\n"
        "\n    move-result-object p0\n"
        "\n    goto :goto_0\n"
        "\n    :additional_results_available"
    ))
    replace_once(secondary / "ino.smali", ADDITIONAL_RESULTS, GET_ADDITIONAL_RESULTS + (
        "\n\n    if-eqz p0, :cond_4"
    ))

    # Keep the existing software capture path available without requesting a
    # Google TPU delegate on a phone without the Tensor accelerator.
    delegate_gate = "    if-eqz v27, :cond_2d"
    replace_once(primary / "mvu.smali", delegate_gate, delegate_gate + (
        f"\n\n    invoke-static {{}}, {FAIRPHONE}->isSupportedDevice()Z\n"
        "\n    move-result v1\n"
        "\n    if-nez v1, :cond_2d"
    ))

    allow_fairphone_tuning_fallback(primary / "pjc.smali")
    select_fairphone_cpu_processing(primary)
    guard_android_framework_calls(primary, secondary)
    diagnose_native_camera_creation(primary / "mvu.smali")
    patch_hdr_capture_diagnostics(decoded)
    patch_failed_hdr_payload(primary)
    patch_preview_timestamp_matching(primary)
    patch_plane_backed_raw(primary)
    patch_hdr_jpeg_handoff(decoded)
    patch_preview_look_diagnostics(decoded)
    patch_phase_detection_streams(primary)
    patch_physical_camera_roles(primary)
    patch_camera_configuration(primary)
    patch_video_configuration(decoded)
    patch_burst_exposure(primary)
    patch_sensor_temperature(primary)
    patch_mode_switch_animation(secondary)
    patch_local_magic_capture(decoded)
    patch_photo_lens_switch(primary)
    patch_native_photo_zoom(primary, secondary)
    patch_logical_photo_zoom(primary, decoded / "smali_classes3")
    patch_stabilization(primary)
    patch_camera_sweep(primary)
    patch_diagnostics_entry(decoded)


def patch_failed_hdr_payload(primary):
    # The general exception handler closes Java frames but leaves the native
    # shot open. A short payload can throw after GCam has started the shot.
    payload = primary / "qam.smali"
    signature = (".method public final h(Ljava/util/List;ILpno;Luhf;IZLvpd;Lmzo;Lmzd;"
                 "Lvkq;Lymt;Lcom/google/googlex/gcam/BurstSpec;)V")
    catch = "    .catch Lvcu; {:try_start_1 .. :try_end_1} :catch_1\n"
    replace_once(payload, catch, catch + (
        "    .catch Ljava/lang/RuntimeException; {:try_start_1 .. :try_end_1} :failed_hdr_payload\n"
    ), signature)
    cleanup = "    :catchall_0\n    move-exception v0\n\n    move-object p2, v0"
    replace_once(payload, cleanup, (
        "    :failed_hdr_payload\n"
        "    move-exception v0\n"
        f"    invoke-static {{}}, {FAIRPHONE}->isFairphone4()Z\n"
        "    move-result v2\n"
        # v4 still holds the live shot. The existing capture-error handler
        # aborts it through GCam and then releases the Java frame references.
        "    if-nez v2, :goto_1\n"
        "    goto :release_payload_frames\n\n"
        "    :catchall_0\n"
        "    move-exception v0\n\n"
        "    :release_payload_frames\n"
        "    move-object p2, v0"
    ), signature)


def patch_preview_timestamp_matching(primary):
    # PRIVATE preview buffers can use the monotonic clock while Camera2
    # results use elapsed realtime. Measure that offset once per distributor.
    factory = primary / "wxn.smali"
    size = "    :goto_1\n    invoke-static {v1, v3}, Lufz;->ep(ILandroid/util/Size;)J"
    replace_once(factory, size, f"""    :goto_1
    const/16 v7, 0x22    # ImageFormat.PRIVATE
    if-ne v1, v7, :preview_clock_ready

    invoke-static {{}}, Lvrq;->a()J
    move-result-wide v7
    invoke-static {{v7, v8}}, {FAIRPHONE}->previewClockOffset(J)J
    move-result-wide v7
    cmp-long v10, v7, v14
    if-eqz v10, :preview_clock_ready

    new-instance v9, Lviu;
    invoke-direct {{v9, v14, v15, v12, v13}}, Lviu;-><init>(JJ)V
    iput-wide v7, v9, Lviu;->patchPreviewClockOffset:J

    :preview_clock_ready
    invoke-static {{v1, v3}}, Lufz;->ep(ILandroid/util/Size;)J""",
                 ".method public final a(Lvkq;Lvpn;Lveu;Lymt;ZILymt;Z)Lvja;")

    matcher = primary / "viu.smali"
    replace_once(matcher, "# direct methods", ".field patchPreviewClockOffset:J\n\n# direct methods")
    for method, locals_count, difference in (("a", 6, "p1, p3"), ("b", 0, "p3, p1")):
        subtraction = f"    sub-long/2addr {difference}"
        replace_once(matcher, f"    .locals {locals_count}\n\n{subtraction}", f"""    .locals 6

    move-wide v0, p1
    move-wide v2, p3
    iget-wide v4, p0, Lviu;->patchPreviewClockOffset:J
    invoke-static/range {{v0 .. v5}}, {FAIRPHONE}->previewTimestamp(JJJ)J
    move-result-wide p3

{subtraction}""", f".method public final {method}(JJ)Z")


def patch_plane_backed_raw(primary):
    # The Android payload wrapper already builds a RAW view from the image
    # plane. On FP4 pass that view and its original lifetime callback without
    # also offering an AHardwareBuffer to the unavailable AION import path.
    wrap = "    invoke-interface {v0}, Lvpi;->h()Landroid/hardware/HardwareBuffer;"
    replace_once(primary / "mwt.smali", wrap, (
        f"    invoke-static {{}}, {FAIRPHONE}->usePlaneBackedRaw()Z\n"
        "    move-result v10\n"
        "    if-nez v10, :cond_19\n\n" + wrap
    ), ".method public final q(Lmzd;Lvkq;ILvpd;Laado;Lvpi;Lvpi;Lvpi;Lvpi;Lymt;Lvpd;)V")


def patch_physical_camera_roles(primary):
    # A directly opened rear sensor may also appear in the stock list of
    # physical RAW streams. Seed its physical role once in that case.
    seed = "    sget-object v14, Lqfs;->a:Lqfs;"
    replace_once(primary / "nch.smali", seed, seed + f"""

    invoke-static {{v13}}, {COMPATIBILITY}->isDirectRearCamera(Ljava/lang/String;)Z
    move-result v15
    if-eqz v15, :primary_role_ready
    sget-object v14, Lqfs;->b:Lqfs;
    invoke-static {{v13}}, {COMPATIBILITY}->isRearUltrawide(Ljava/lang/String;)Z
    move-result v15
    if-eqz v15, :primary_role_ready
    sget-object v14, Lqfs;->g:Lqfs;

    :primary_role_ready""")
    # The builder has already recorded the active physical sensor. Preserve
    # the stock strict duplicate check for every other camera and caller.
    facing = "    invoke-interface {p2}, Lvkn;->m()Lvky;"
    replace_once(primary / "noj.smali", facing, f"""
    invoke-interface {{p2}}, Lvkn;->k()Lvkq;
    move-result-object v0
    invoke-virtual {{v0, p1}}, Lvkq;->equals(Ljava/lang/Object;)Z
    move-result v1
    if-eqz v1, :stock_stream_role
    iget-object v0, v0, Lvkq;->a:Ljava/lang/String;
    invoke-static {{v0}}, {COMPATIBILITY}->isDirectRearCamera(Ljava/lang/String;)Z
    move-result v0
    if-eqz v0, :stock_stream_role
    return-void

    :stock_stream_role
{facing}""".lstrip("\n"), ".method public static final M(Lqft;Lvkq;Lvkn;Lksv;Lqoc;ZZLyux;)V")


def patch_local_magic_capture(decoded):
    # Use the same stock shutter entry, launch mode and saved-media pipeline.
    # The compatibility profile uses the existing on-device capture option.
    flags = decoded / "smali_classes2/ksv.smali"
    flag_name = "    iget-object v0, p1, Lkqg;->a:Ljava/lang/String;"
    for method in ("n", "u"):
        replace_once(flags, flag_name, flag_name + (
            f"\n\n    invoke-static {{v0}}, {FAIRPHONE}->enableLocalMagicCaptureFlag(Ljava/lang/String;)Z\n"
            "    move-result v1\n"
            "    if-eqz v1, :stock_magic_capture_flag\n"
            "    return v1\n\n"
            "    :stock_magic_capture_flag"
        ), f".method public final {method}(Lkqi;)Z")

    helpers = decoded / "smali_classes3" / HELPER_PACKAGE
    local_only = f"    invoke-static {{}}, {FAIRPHONE}->localMagicCaptureOnly()Z\n"
    replace_once(helpers / "TomteCaptureOptions.smali", "    .locals 4", (
        "    .locals 4\n\n" + local_only
        + "    move-result v0\n"
        "    if-eqz v0, :read_local_preference\n"
        "    return v0\n\n"
        "    :read_local_preference"
    ), ".method private static isLocalMagicCapture(Landroid/content/Context;)Z")
    # On FP4 local capture is always selected, so the preference cannot
    # offer an off state. Other devices keep the existing switch.
    category = '    const-string v2, "pref_category_comice"'
    replace_once(helpers / "TomteCameraSettings.smali", category, local_only + (
        "    move-result v2\n"
        "    if-nez v2, :video\n\n" + category
    ))


def patch_hdr_jpeg_handoff(decoded):
    tertiary = decoded / "smali_classes3"
    gcam = "Lcom/google/googlex/gcam/"
    rgb = gcam + "InterleavedReadViewU8;"
    write_view = gcam + "InterleavedWriteViewU8;"
    options = gcam + "JpgEncodeOptions;"
    locked = gcam + "LockedHardwareBuffer;"
    metadata = gcam + "ShotMetadata;"
    resample = gcam + "imageproc/Resample;"
    jpg_helper = gcam + "imageio/JpgHelper;"
    copy_args = f"{rgb}Laaeb;{write_view}"
    copy = tertiary / "com/google/googlex/gcam/imageproc/Resample.smali"
    copy_method = f".method public static b({copy_args})V"

    # Keep the original void wrapper for its regular callers and make the
    # native copy status available to the Look pipeline.
    native_copy = (
        "    invoke-static {v0, v1, p0, v4, v5}, "
        f"{resample}->rotateInterleavedU8Impl(JIJ)Z\n\n"
        "    return-void"
    )
    replace_once(copy, native_copy, native_copy.replace(
        "    return-void", "    move-result p0\n    return p0",
    ), copy_method)
    replace_once(copy, copy_method, (
        copy_method + "\n    .locals 0\n\n"
        f"    invoke-static {{p0, p1, p2}}, {resample}->patchRotateRgb({copy_args})Z\n"
        "    return-void\n.end method\n\n"
        f".method public static patchRotateRgb({copy_args})Z"
    ), copy_method)

    helper = tertiary / HELPER_PACKAGE / "TomteInitHelper.smali"
    new_encoder = (
        f"{HELPER}->patchEncodeLookRgb({rgb}{options}Laaeb;{metadata}FFFILjava/lang/String;)[B"
    )
    encode_method = f".method public static encodeCaptureRgbJpeg({rgb}{write_view}{locked}{options}Laaeb;{metadata})Lymt;"
    replace_once(helper, "    .locals 10", f"""    .locals 10

    invoke-static {{}}, {FAIRPHONE}->isSupportedDevice()Z
    move-result v0
    if-eqz v0, :stock_rgb_encoder

    move-object v0, p0
    move-object v1, p3
    move-object v2, p4
    move-object v3, p5
    const/high16 v4, -0x40800000    # -1.0f, the stock RGB encoder defaults
    move v5, v4
    move v6, v4
    const/4 v7, 0x0
    const-string v8, "async-rgb"
    if-eqz p2, :encode_fairphone_rgb
    const-string v8, "async-hardware-rgb"
    :encode_fairphone_rgb
    invoke-static/range {{v0 .. v8}}, {new_encoder}
    move-result-object v0
    invoke-static {{v0}}, Lymt;->i(Ljava/lang/Object;)Lymt;
    move-result-object v0
    return-object v0

    :stock_rgb_encoder""", encode_method)

    encoder = decoded / "smali/mxu.smali"
    sync_method = f".method public final b(Lmxt;{metadata}{gcam}JpgEncoderMetadata;FFFI)[B"
    replace_once(encoder, "    .locals 17", "    .locals 26", sync_method)
    stock_encoder = (
        "    move-object/from16 v1, p2\n\n"
        f"    invoke-static {{v0, v1}}, {HELPER}->processJpegRgbCapture({rgb}{metadata})V\n\n"
        f"    invoke-static/range {{v8 .. v16}}, {jpg_helper}->encodeRgbToJpegAsByteArrayImpl(JJIFFFI)[B"
        "\n\n    move-result-object v0"
    )
    replace_once(encoder, stock_encoder, f"""    invoke-static {{}}, {FAIRPHONE}->isSupportedDevice()Z
    move-result v1
    if-eqz v1, :stock_rgb_encoder
    move-object/16 v17, v0
    move-object/16 v18, v3
    move-object/from16 v1, p1
    iget-object v1, v1, Lmxt;->patchJpegRotation:Laaeb;
    if-nez v1, :rgb_rotation_ready
    sget-object v1, Laaeb;->b:Laaeb;
    :rgb_rotation_ready
    move-object/16 v19, v1
    move-object/16 v20, p2
    move/16 v21, v13
    move/16 v22, v14
    move/16 v23, v15
    move/16 v24, v16
    const-string v25, "sync-rgb"
    invoke-static/range {{v17 .. v25}}, {new_encoder}
    move-result-object v0
    goto :rgb_encoded

    :stock_rgb_encoder
{stock_encoder}

    :rgb_encoded
    const-string v1, "sync-rgb"
    invoke-static {{v1, v0}}, {JPEG_DIAGNOSTICS}->observe(Ljava/lang/String;[B)V""", sync_method)
    replace_once(encoder, "    check-cast v0, [B\n    :try_end_0", (
        "    check-cast v0, [B\n"
        '    const-string v1, "sync-yuv"\n'
        f"    invoke-static {{v1, v0}}, {JPEG_DIAGNOSTICS}->observe(Ljava/lang/String;[B)V\n"
        "    :try_end_0"
    ), sync_method)
    encoded_bytes = "    check-cast v0, [B\n\n    invoke-virtual {v15, v0, v5},"
    replace_once(decoded / "smali_classes2/mzx.smali", encoded_bytes, (
        "    check-cast v0, [B\n"
        '    const-string v13, "async-rgb"\n'
        f"    invoke-static {{v13, v0}}, {JPEG_DIAGNOSTICS}->observe(Ljava/lang/String;[B)V\n\n"
        "    invoke-virtual {v15, v0, v5},"
    ), ".method public final run()V")

    implementation = Path(__file__).with_name("fairphone_look_jpeg_113.smali").read_text(encoding="utf-8")
    for token, descriptor in {
        "HELPER": HELPER, "DIAGNOSTICS": JPEG_DIAGNOSTICS, "RGB": rgb, "WRITE_VIEW": write_view,
        "OPTIONS": options, "METADATA": metadata, "IMAGE": gcam + "InterleavedImageU8;",
        "RESAMPLE": resample, "JPEG": jpg_helper,
    }.items():
        implementation = implementation.replace(f"@{token}@", descriptor)
    with helper.open("a", encoding="utf-8") as out:
        out.write("\n" + implementation)

    # Pixel rotates synchronous RGB before JPEG. Keep the original if the
    # native rotation rejects the destination and let the JPEG encoder rotate.
    mxt = decoded / "smali_classes2/mxt.smali"
    replace_once(mxt, "# instance fields", "# instance fields\n.field public patchJpegRotation:Laaeb;\n")
    rgb_prepare = f".method public final c({gcam}InterleavedImageU8;{gcam}YuvImage;{metadata}Luhf;)Lmxt;"
    replace_once(encoder, "    .locals 4", "    .locals 5\n\n    move-object v4, p3", rgb_prepare)
    replace_once(encoder, "    :cond_5\n    if-eqz p1, :cond_6", (
        "    :cond_5\n    const/4 v2, 0x0\n    if-eqz p1, :cond_6"
    ), rgb_prepare)
    rotate = f"    invoke-static {{p0, v1, p3}}, {resample}->b({copy_args})V"
    replace_once(encoder, rotate, f"""    invoke-static {{}}, {FAIRPHONE}->isSupportedDevice()Z
    move-result v3
    if-eqz v3, :stock_rotate_rgb
    invoke-static {{p0, v4}}, {HELPER}->patchProbeBeforeRotation({rgb}{metadata})V
    invoke-static {{p0, v1, p3}}, {resample}->patchRotateRgb({copy_args})Z
    move-result v3
    invoke-virtual {{p0}}, {rgb}->h()V
    invoke-virtual {{p3}}, {write_view}->c()V
    if-nez v3, :rotation_copied
    invoke-virtual {{v0}}, {gcam}InterleavedImageU8;->h()V
    move-object v2, v1
    invoke-static {{}}, {JPEG_DIAGNOSTICS}->deferRotation()V
    goto :cond_6

    :stock_rotate_rgb
{rotate}
    :rotation_copied""", rgb_prepare)
    replace_once(encoder, "    return-object p0", (
        "    iput-object v2, p0, Lmxt;->patchJpegRotation:Laaeb;\n    return-object p0"
    ), rgb_prepare)


def patch_preview_look_diagnostics(decoded):
    helper = decoded / "smali_classes3" / HELPER_PACKAGE / "TomteInitHelper.smali"
    buffer = "Landroid/hardware/HardwareBuffer;"
    grade = f"    invoke-static {{p0, v0, p1, p2, p3}}, {HELPER}->nativeGradePreview({buffer}IIJ){buffer}"
    replace_once(helper, grade + "\n\n    move-result-object v2", (
        grade + "\n\n    move-result-object v2\n"
        f"    invoke-static {{v0, p0, v2}}, {JPEG_DIAGNOSTICS}->previewLook(I{buffer}{buffer})V"
    ), f".method public static gradePreview({buffer}IJ){buffer}")
    flinger = decoded / "smali_classes2/com/google/android/apps/camera/preview/bufferflinger/SurfaceControlBufferFlinger.smali"
    close_preview = f"    invoke-static {{v4, v1}}, {HELPER}->closeGradedPreview({buffer}{buffer})V"
    replace_once(flinger, close_preview, (
        f"    invoke-static {{v1, v4, v0}}, {HELPER}->patchPreviewPresented({buffer}{buffer}Z)V\n"
        + close_preview
    ))
    with helper.open("a", encoding="utf-8") as out:
        out.write(f"""
.method public static patchPreviewPresented({buffer}{buffer}Z)V
    .locals 1

    sget v0, {HELPER}->sSelectedLookId:I
    invoke-static {{v0, p0, p1, p2}}, {JPEG_DIAGNOSTICS}->previewPresented(I{buffer}{buffer}Z)V
    return-void
.end method
""")


def patch_phase_detection_streams(primary):
    # The stock providers all pass the selected camera and format to qex.
    # Leave an unadvertised phase-detection stream out of the provider map.
    factory = primary / "ohr.smali"
    select_provider = ".method public final synthetic a()Ljava/lang/Object;"
    for missing in ("cond_1", "cond_2", "cond_3"):
        camera_present = f"    if-eqz v8, :{missing}\n\n    new-instance v6, Lqex;"
        replace_once(factory, camera_present, (
            f"    if-eqz v8, :{missing}\n\n"
            "    invoke-static {v8, v9}, Lqex;->patchHasPhaseDetectionOutput(Lvkn;I)Z\n"
            "    move-result v6\n"
            f"    if-eqz v6, :{missing}\n\n"
            "    new-instance v6, Lqex;"
        ), select_provider)

    provider = primary / "qex.smali"
    with provider.open("a", encoding="utf-8") as out:
        out.write(f"""
.method public static patchHasPhaseDetectionOutput(Lvkn;I)Z
    .locals 2

    invoke-static {{}}, {FAIRPHONE}->isSupportedDevice()Z
    move-result v0
    if-eqz v0, :supported

    invoke-interface {{p0, p1}}, Lvkn;->C(I)Ljava/util/List;
    move-result-object v0
    invoke-interface {{v0}}, Ljava/util/List;->isEmpty()Z
    move-result v0
    if-eqz v0, :supported

    invoke-interface {{p0}}, Lvkn;->k()Lvkq;
    move-result-object v1
    iget-object v1, v1, Lvkq;->a:Ljava/lang/String;
    invoke-static {{v1, p1}}, {FAIRPHONE}->logMissingPhaseDetectionOutput(Ljava/lang/String;I)V
    const/4 v0, 0x0
    return v0

    :supported
    const/4 v0, 0x1
    return v0
.end method
""")

    # Two session branches expect the main PD provider. Let them reach the
    # same continuation as the stock branches where a PD stream is optional.
    frame_server = primary / "qfh.smali"
    required_provider = (
        "    invoke-interface {v4, v0}, Ljava/util/Map;->get(Ljava/lang/Object;)Ljava/lang/Object;\n\n"
        "    move-result-object v4\n\n"
        "    check-cast v4, Ladsx;"
    )
    required_flow = required_provider + (
        "\n\n    invoke-virtual {v4}, Ljava/lang/Object;->getClass()Ljava/lang/Class;\n\n"
        "    invoke-interface {v4}, Ladsx;->a()Ljava/lang/Object;\n\n"
        "    move-result-object v4\n\n"
        "    check-cast v4, Lvfe;\n\n"
        "    invoke-interface {v13, v0, v4}, Ljava/util/Map;->put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;\n\n"
    )
    for continuation in ("    goto :goto_1\n\n    :cond_5", "    :cond_6\n    :goto_1"):
        replace_once(frame_server, required_flow + continuation, required_flow.replace(
            "    check-cast v4, Ladsx;",
            "    if-eqz v4, :cond_6\n\n    check-cast v4, Ladsx;",
        ) + continuation, select_provider)


def patch_mode_switch_animation(secondary):
    # The adjacent mode can be a FrameLayout. The stock animation only reads
    # the bounds, which are available on every View.
    animation = secondary / "sou.smali"
    signature = ".method public final onAnimationUpdate(Landroid/animation/ValueAnimator;)V"
    replace_once(animation, "    check-cast p0, Landroid/widget/TextView;\n\n", "", signature)
    for edge in ("getLeft", "getRight"):
        replace_once(animation,
                     f"    invoke-virtual {{p0}}, Landroid/widget/TextView;->{edge}()I",
                     f"    invoke-virtual {{p0}}, Landroid/view/View;->{edge}()I", signature)


def patch_hdr_capture_diagnostics(decoded):
    primary = decoded / "smali"
    secondary = decoded / "smali_classes2"
    tertiary = decoded / "smali_classes3"
    count = "    iget-object v0, v0, Lqam;->l:Ljava/lang/Integer;"
    replace_once(primary / "qam.smali", count, f"""    invoke-interface {{v10}}, Ljava/util/List;->size()I
    move-result v1
    invoke-virtual/range {{p2 .. p2}}, Lmzd;->a()I
    move-result v2
    invoke-static {{v2, v1, v4}}, {HDR_CAPTURE}->payloadFrames(III)V

{count}""", ".method public final b(Ljava/util/List;Lmzd;ZIILj$/util/Optional;Lymt;Lvkq;)I")

    failure_message = "    invoke-virtual {v5, v4}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;"
    replace_once(primary / "vgy.smali", failure_message, failure_message + """

    const-string v6, " reason="
    invoke-virtual {v5, v6}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;
    invoke-virtual {p1}, Lvjt;->a()I
    move-result v6
    invoke-virtual {v5, v6}, Ljava/lang/StringBuilder;->append(I)Ljava/lang/StringBuilder;""",
                 ".method public final declared-synchronized hm(Lvjt;)V")

    payload = primary / "mwt.smali"
    raw_input = "    move-object/from16 v8, p11\n\n    iget-object v9, v1, Lmwt;->e:Lvbr;"
    replace_once(payload, raw_input, (
        "    move-object/from16 v8, p11\n\n"
        "    invoke-static {v2, v3, v4, v0, v5}, Lmwt;->patchTraceRawFrame(Lmzd;Lvkq;ILvpi;Lvpd;)V\n\n"
        "    iget-object v9, v1, Lmwt;->e:Lvbr;"
    ), ".method public final q(Lmzd;Lvkq;ILvpd;Laado;Lvpi;Lvpi;Lvpi;Lvpi;Lymt;Lvpd;)V")
    with payload.open("a", encoding="utf-8") as out:
        out.write(f"""
.method private static patchTraceRawFrame(Lmzd;Lvkq;ILvpi;Lvpd;)V
    .locals 11

    invoke-static {{p2}}, {HDR_CAPTURE}->traceRawFrame(I)Z
    move-result v0
    if-eqz v0, :done
    invoke-virtual {{p0}}, Lmzd;->a()I
    move-result v0
    move v1, p2
    iget-object v2, p1, Lvkq;->a:Ljava/lang/String;
    if-eqz p3, :missing

    :try_start_diagnostics
    invoke-interface {{p3}}, Lvpi;->a()I
    move-result v3
    invoke-interface {{p3}}, Lvpi;->c()I
    move-result v4
    invoke-interface {{p3}}, Lvpi;->b()I
    move-result v5
    invoke-interface {{p3}}, Lvpi;->i()Ljava/util/List;
    move-result-object v10
    invoke-interface {{v10}}, Ljava/util/List;->isEmpty()Z
    move-result v6
    if-nez v6, :missing
    const/4 v6, 0x0
    invoke-interface {{v10, v6}}, Ljava/util/List;->get(I)Ljava/lang/Object;
    move-result-object v10
    check-cast v10, Laad;
    invoke-interface {{v10}}, Laad;->b()I
    move-result v6
    invoke-interface {{v10}}, Laad;->a()I
    move-result v7
    invoke-interface {{v10}}, Laad;->c()Ljava/nio/ByteBuffer;
    move-result-object v8
    const/4 v9, 0x0
    if-eqz p4, :record_sample
    invoke-interface {{p4}}, Lvpd;->l()Lhos;
    move-result-object v10
    if-eqz v10, :record_sample
    iget-object v10, v10, Lhos;->a:Ljava/lang/Object;
    instance-of p4, v10, Landroid/hardware/camera2/CaptureResult;
    if-eqz p4, :record_sample
    check-cast v10, Landroid/hardware/camera2/CaptureResult;
    move-object v9, v10

    :record_sample
    invoke-static/range {{v0 .. v9}}, {HDR_CAPTURE}->rawFrame(IILjava/lang/String;IIIIILjava/nio/ByteBuffer;Landroid/hardware/camera2/CaptureResult;)V
    :try_end_diagnostics
    .catch Ljava/lang/RuntimeException; {{:try_start_diagnostics .. :try_end_diagnostics}} :error
    goto :done

    :error
    move-exception v10
    :missing
    invoke-static {{v0, v1, v2}}, {HDR_CAPTURE}->rawFrameUnavailable(IILjava/lang/String;)V
    :done
    return-void
.end method
""")

    end_payload = (
        "    invoke-static/range {v0 .. v12}, Lcom/google/googlex/gcam/GcamModuleJNI;"
        "->Gcam_EndPayloadFrames(JLcom/google/googlex/gcam/Gcam;I"
        "JLcom/google/googlex/gcam/BurstSpec;JLcom/google/googlex/gcam/ClientShotMetadata;"
        "JLcom/google/googlex/gcam/CacheParams;)Z\n\n"
        "    move-result p1"
    )
    replace_once(payload, end_payload, (
        f"    invoke-static {{v3}}, {HDR_CAPTURE}->submitPayload(I)V\n\n"
        + end_payload + "\n\n"
        f"    invoke-static {{v3, p1}}, {HDR_CAPTURE}->payloadResult(IZ)V"
    ), ".method public final A(Lmzd;Lcom/google/googlex/gcam/BurstSpec;)Z")

    # mzb is shared with postview. Only the branch registered as
    # nativeSetFinalImageCallback reaches this label.
    final_image = "    :cond_6\n    iget-object p0, p0, Lmzb;->a:Lmzd;"
    callback = secondary / "mzb.smali"
    final_signature = ".method public final a(IJLcom/google/googlex/gcam/ShotMetadata;Laaeo;)V"
    replace_once(callback, final_image, (
        "    :cond_6\n"
        f"    invoke-static {{p1}}, {HDR_CAPTURE}->finalImage(I)V\n\n"
        f"    invoke-static {{p1, p5}}, {HDR_CAPTURE}->finalImageFormat(ILjava/lang/Object;)V\n\n"
        "    iget-object p0, p0, Lmzb;->a:Lmzd;"
    ), final_signature)
    image = "Lcom/google/googlex/gcam/InterleavedImageU8;"
    merged = f"    iget-object p2, p2, Laafq;->a:{image}"
    replace_once(callback, merged, merged + (
        "\n\n    invoke-virtual {p0}, Lmzd;->a()I\n"
        "    move-result v0\n"
        f"    invoke-static {{v0, p2}}, {HELPER}->patchProbeMergedRgb(I{image})V"
    ), final_signature)

    dng_callback = secondary / "aaio.smali"
    replace_once(dng_callback, "    .locals 0", (
        "    .locals 0\n\n"
        f"    invoke-static {{p1, p2}}, {HDR_CAPTURE}->mergedDng(ILjava/nio/ByteBuffer;)V"
    ), ".method public final onDataAvailable(ILjava/nio/ByteBuffer;II)V")

    # Read Google's own merge-failure flag after it parses the shot log.
    merge_status = "    iget-boolean v5, v5, Laajx;->d:Z"
    replace_once(tertiary / "aaja.smali", merge_status, merge_status + (
        f"\n\n    invoke-static {{p1, v5}}, {HDR_CAPTURE}->shotLog(IZ)V"
    ), ".method public final accept(I[B)V")

    for name, signature, callback in (
        ("aajb", "accept(ILjava/lang/String;)V", "shotError"),
        ("aajc", "accept(I)V", "shotAborted"),
    ):
        replace_once(tertiary / f"{name}.smali", "    .locals 2", (
            "    .locals 2\n\n"
            f"    invoke-static {{p1}}, {HDR_CAPTURE}->{callback}(I)V"
        ), f".method public final {signature}")


def patch_diagnostics_entry(decoded):
    # Preserve the original permission list and request code after the user
    # chooses whether to collect diagnostics.
    permission = (
        "    const v1, 0x906281f\n\n"
        "    invoke-virtual {p0, v0, v1}, Landroid/app/Activity;->requestPermissions([Ljava/lang/String;I)V"
    )
    replace_once(decoded / "smali/iio.smali", permission, (
        "    const v1, 0x906281f\n\n"
        f"    invoke-static {{p0, v0, v1}}, {CONSENT}->requestPermissions("
        "Landroid/app/Activity;[Ljava/lang/String;I)V"
    ))

    settings = decoded / "smali_classes3" / HELPER_PACKAGE / "TomteCameraSettings.smali"
    settings_class = f"L{HELPER_PACKAGE}/TomteCameraSettings;"
    preference = "Landroidx/preference/Preference;"
    group = "Landroidx/preference/PreferenceGroup;"
    add_preferences = f".method public static addPreferences({group})V"
    anchor = (
        f"    invoke-static {{p0}}, {settings_class}->reserveSectionOrders({group})V"
    )
    replace_once(settings, anchor, anchor + (
        f"\n\n    invoke-static {{p0}}, {settings_class}->addFairphoneDiagnostics({group})V"
    ), add_preferences)
    source = settings.read_text(encoding="utf-8")
    settings.write_text(source + f'''\n.method private static addFairphoneDiagnostics({group})V
    .locals 2

    invoke-static {{}}, {FAIRPHONE}->isSupportedDevice()Z
    move-result v0
    if-eqz v0, :done

    iget-object v0, p0, {preference}->j:Landroid/content/Context;
    new-instance v1, {preference}
    invoke-direct {{v1, v0}}, {preference}-><init>(Landroid/content/Context;)V
    invoke-static {{v0}}, {CONSENT}->settingsIntent(Landroid/content/Context;)Landroid/content/Intent;
    move-result-object v0
    iput-object v0, v1, {preference}->s:Landroid/content/Intent;
    const-string v0, "pref_fairphone_diagnostics"
    invoke-virtual {{v1, v0}}, {preference}->J(Ljava/lang/String;)V
    const-string v0, "Diagnostics"
    invoke-virtual {{v1, v0}}, {preference}->P(Ljava/lang/CharSequence;)V
    const-string v0, "Run camera tests or share a report"
    invoke-virtual {{v1, v0}}, {preference}->n(Ljava/lang/CharSequence;)V
    const/16 v0, -0x64
    invoke-virtual {{v1, v0}}, {preference}->L(I)V
    invoke-virtual {{p0, v1}}, {group}->ai({preference})V

    :done
    return-void
.end method
''', encoding="utf-8")


def patch_camera_sweep(primary):
    mode_switcher = primary / "com/google/android/apps/camera/ui/modeswitcher/ModeSwitcher.smali"
    replace_once(mode_switcher, "    .locals 2", (
        "    .locals 2\n\n"
        f"    invoke-static {{p1, p2}}, {SWEEP}->registerMode(Landroid/view/View;Ljava/lang/Enum;)V"
    ), ".method public final j(Landroid/view/View;Ltfc;)V")
    replace_once(mode_switcher, "    .locals 3", (
        "    .locals 3\n\n"
        f"    invoke-static {{p1}}, {SWEEP}->selectedMode(Ljava/lang/Enum;)V"
    ), ".method public final g(Ltfc;)V")

    # Use the same indexed callback and labels that the stock zoom row receives.
    replace_once(primary / "jzt.smali", "    .locals 22", (
        "    .locals 22\n\n"
        f"    invoke-static/range {{p0 .. p2}}, {SWEEP}->registerZoomControls(Ljava/util/List;ILjava/lang/Object;)V"
    ), ".method public static final l(Lcjh;ILadxj;FZZLbza;I)V")


def patch_stabilization(primary):
    result_callback = "    .locals 6\n\n    const-string v0, \"onCaptureCompleted\""
    replace_once(primary / "tj.smali", result_callback, (
        "    .locals 6\n\n"
        "    iget-object v0, p0, Ltj;->g:Ljava/lang/String;\n"
        f"    invoke-static {{v0, p1, p2}}, {STABILIZATION}->recordPixelFrame("
        "Ljava/lang/String;Landroid/hardware/camera2/CaptureRequest;"
        "Landroid/hardware/camera2/TotalCaptureResult;)V\n\n"
        '    const-string v0, "onCaptureCompleted"'
    ), ".method public final d(Landroid/hardware/camera2/CaptureRequest;"
       "Landroid/hardware/camera2/TotalCaptureResult;J)V")

    # Only replace a configured v4 reader on FP5. The v4 reader needs the
    # Pixel X/Y result keys from otn; the existing v2 reader uses OisSample[].
    version_method = ".method public final synthetic a()Ljava/lang/Object;"
    ois_version = primary / "msb.smali"
    facing = "    :stock_ois_version\n    invoke-interface {v0}, Lvkn;->m()Lvky;"
    replace_once(ois_version, facing, (
        "    :stock_ois_version\n"
        "    move-object v3, v0\n"
        "    invoke-interface {v0}, Lvkn;->m()Lvky;"
    ), version_method)
    configured_version = (
        "    sget-object v0, Lkqt;->x:Lkqh;\n\n"
        "    invoke-virtual {p0, v0}, Lksv;->a(Lkqh;)Lj$/util/Optional;\n\n"
        "    move-result-object p0\n\n"
        "    invoke-virtual {p0}, Lj$/util/Optional;->get()Ljava/lang/Object;\n\n"
        "    move-result-object v0\n\n"
    )
    result_key = "Landroid/hardware/camera2/CaptureResult$Key;"
    replace_once(ois_version, configured_version + "    return-object v0", configured_version + (
        f"    invoke-static {{}}, {FAIRPHONE}->isFairphone5()Z\n"
        "    move-result v1\n"
        "    if-eqz v1, :return_configured_ois_version\n"
        "    move-object v1, v0\n"
        "    check-cast v1, Ljava/lang/Integer;\n"
        "    invoke-virtual {v1}, Ljava/lang/Integer;->intValue()I\n"
        "    move-result v1\n"
        "    const/4 v2, 0x4\n"
        "    if-ne v1, v2, :return_configured_ois_version\n"
        "    invoke-interface {v3}, Lvkn;->k()Lvkq;\n"
        "    move-result-object v1\n"
        "    if-eqz v1, :return_configured_ois_version\n"
        "    iget-object v1, v1, Lvkq;->a:Ljava/lang/String;\n"
        f"    sget-object v2, Ltsf;->v:{result_key}\n"
        f"    sget-object v3, Ltsf;->w:{result_key}\n"
        f"    invoke-static {{v1, v2, v3}}, {COMPATIBILITY}->standardOisVersion("
        f"Ljava/lang/String;{result_key}{result_key})Ljava/lang/Integer;\n"
        "    move-result-object v1\n"
        "    if-nez v1, :return_standard_ois_version\n\n"
        "    :return_configured_ois_version\n"
        "    return-object v0\n\n"
        "    :return_standard_ois_version\n"
        "    return-object v1"
    ), version_method)


def patch_camera_configuration(primary):
    # Revalidate camera IDs before the stock builders read characteristics
    # and choose streams. Some modes fail to start on the FP4 logical camera.
    config = primary / "phl.smali"
    replace_once(config, "    .locals 19", (
        "    .locals 19\n\n"
        "    invoke-static/range {p1 .. p2}, Lphl;->patchConfigurationCamera(Lvkq;Ltfc;)Lvkq;\n"
        "    move-result-object p1"
    ), ".method public final a(Lvkq;Ltfc;)Lopc;")
    with config.open("a", encoding="utf-8") as out:
        out.write(f"""
.method private static patchConfigurationCamera(Lvkq;Ltfc;)Lvkq;
    .locals 2

    invoke-virtual {{p1}}, Ljava/lang/Enum;->name()Ljava/lang/String;
    move-result-object v1
    iget-object v0, p0, Lvkq;->a:Ljava/lang/String;
    invoke-static {{v0, v1}}, {COMPATIBILITY}->cameraForConfiguration(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v1
    invoke-virtual {{v0, v1}}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
    move-result v0
    if-nez v0, :done
    invoke-static {{v1}}, Lvkq;->b(Ljava/lang/String;)Lvkq;
    move-result-object p0

    :done
    return-object p0
.end method
""")


def patch_video_configuration(decoded):
    # Video picks its CameraGraph ID independently of the still-photo config.
    # Resolve it before profile selection, once the stock mode is initialized.
    # The UI also queries this selector before the first module starts.
    selector = decoded / "smali/lmb.smali"
    replace_once(selector, "    .locals 3", "    .locals 4", ".method public final c()Lvkq;")
    replace_once(selector, "    move-result-object p0\n\n    return-object p0", f"""    move-result-object v1
    if-eqz v1, :camera_selected

    invoke-static {{}}, {FAIRPHONE}->isSupportedDevice()Z
    move-result v0
    if-eqz v0, :camera_selected

    iget-object v0, p0, Llmb;->f:Ljava/lang/Object;
    check-cast v0, Ljmx;
    iget-object v0, v0, Ljmx;->a:Ltfc;
    if-eqz v0, :camera_selected

    invoke-virtual {{p0}}, Llmb;->b()Ltfc;
    move-result-object v0
    if-eqz v0, :camera_selected
    invoke-virtual {{v0}}, Ljava/lang/Enum;->name()Ljava/lang/String;
    move-result-object v0
    iget-object v2, v1, Lvkq;->a:Ljava/lang/String;
    invoke-static {{v2, v0}}, {COMPATIBILITY}->cameraForConfiguration(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v0
    invoke-virtual {{v2, v0}}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
    move-result v2
    if-nez v2, :camera_selected
    invoke-static {{v0}}, Lvkq;->b(Ljava/lang/String;)Lvkq;
    move-result-object v1

    :camera_selected
    return-object v1""", ".method public final c()Lvkq;")
    replace_once(selector, "    iget-object p0, p0, Llmb;->h:Ljava/lang/Object;\n\n"
                 "    invoke-direct {v2, p0}, Lvci;-><init>(Lvko;)V\n\n"
                 "    invoke-direct {v1, v2, p0}, Lvgi;-><init>(Lvcj;Lvko;)V", (
                     "    iget-object v3, p0, Llmb;->h:Ljava/lang/Object;\n\n"
                     "    invoke-direct {v2, v3}, Lvci;-><init>(Lvko;)V\n\n"
                     "    invoke-direct {v1, v2, v3}, Lvgi;-><init>(Lvcj;Lvko;)V"
                 ), ".method public final c()Lvkq;")
    # The primary DEX is at its method-reference limit. Keep the complete
    # CameraPipe session wrapper together in the DEX with room for its hooks.
    camera_pipe = decoded / "smali_classes3/sb.smali"
    (decoded / "smali/sb.smali").rename(camera_pipe)
    session = "    invoke-virtual {v0, v2}, Landroid/hardware/camera2/CameraDevice;->createCaptureSession("
    replace_once(camera_pipe, session, (
        f"    invoke-static {{v10, v2}}, {COMPATIBILITY}->prepareCameraSession("
        "Ljava/lang/String;Landroid/hardware/camera2/params/SessionConfiguration;)V\n\n"
        + session
    ), ".method public final e(Lvt;)Z")
    video = decoded / "smali_classes2/jek.smali"
    replace_once(video, "    :goto_d\n    invoke-virtual {v2, v3, v4}, Lljy;->o(Luws;Luwu;)Z", f"""    :goto_d
    sget-object v5, Ltfc;->f:Ltfc;
    if-ne v1, v5, :check_video_profile
    invoke-static {{}}, {FAIRPHONE}->isSupportedDevice()Z
    move-result v5
    if-eqz v5, :check_video_profile
    invoke-static {{v2, v3, v4}}, Ljek;->patchSlowMotionProfile(Lljy;Luws;Luwu;)[Ljava/lang/Object;
    move-result-object v5
    if-eqz v5, :check_video_profile
    const/4 v6, 0x0
    aget-object v3, v5, v6
    check-cast v3, Luws;
    const/4 v6, 0x1
    aget-object v4, v5, v6
    check-cast v4, Luwu;

    :check_video_profile
    invoke-virtual {{v2, v3, v4}}, Lljy;->o(Luws;Luwu;)Z""")
    replace_once(video, "    :goto_f\n    iget-object v5, v0, Ljen;->d:Luvs;", f"""    :goto_f
    sget-object v5, Ltfc;->f:Ltfc;
    if-ne v1, v5, :slow_motion_profile_ready
    invoke-static {{}}, {FAIRPHONE}->isSupportedDevice()Z
    move-result v5
    if-eqz v5, :slow_motion_profile_ready
    invoke-virtual {{v3}}, Luwu;->b()Landroid/util/Size;
    move-result-object v5
    invoke-static {{v4, v5}}, Ljek;->patchLogSlowMotionProfile(Luws;Landroid/util/Size;)V

    :slow_motion_profile_ready
    iget-object v5, v0, Ljen;->d:Luvs;""")
    with video.open("a", encoding="utf-8") as out:
        out.write(f"""
.method private static patchSlowMotionProfile(Lljy;Luws;Luwu;)[Ljava/lang/Object;
    .locals 3

    iget-object v0, p0, Lljy;->a:Ljava/lang/Object;
    check-cast v0, Ljava/util/Map;
    invoke-virtual {{p1}}, Luws;->h()Z
    move-result v1
    if-eqz v1, :fastest_rate

    # Respect a working 4x/8x choice, including when it needs a different size.
    filled-new-array {{p1}}, [Ljava/lang/Object;
    move-result-object v1
    invoke-static {{v0, p2, v1}}, {COMPATIBILITY}->selectSlowMotionProfile(Ljava/util/Map;Ljava/lang/Object;[Ljava/lang/Object;)[Ljava/lang/Object;
    move-result-object v1
    if-nez v1, :selected

    :fastest_rate
    sget-object v1, Luws;->h:Luws;
    sget-object v2, Luws;->g:Luws;
    sget-object p0, Luws;->f:Luws;
    filled-new-array {{v1, v2, p0}}, [Ljava/lang/Object;
    move-result-object v1
    invoke-static {{v0, p2, v1}}, {COMPATIBILITY}->selectSlowMotionProfile(Ljava/util/Map;Ljava/lang/Object;[Ljava/lang/Object;)[Ljava/lang/Object;
    move-result-object v1

    :selected
    return-object v1
.end method

.method private static patchLogSlowMotionProfile(Luws;Landroid/util/Size;)V
    .locals 2

    iget v0, p0, Luws;->k:I
    iget v1, p0, Luws;->l:I
    invoke-static {{v0, v1, p1}}, {COMPATIBILITY}->logSlowMotionProfile(IILjava/lang/Object;)V
    return-void
.end method
""")


def patch_burst_exposure(primary):
    current = "    iget-boolean v1, p0, Lmtm;->b:Z"
    replace_once(primary / "mtm.smali", current, current + (
        f"\n\n    sget-object v2, Ltrx;->a:{CAMERA_REQUEST_KEY}\n"
        f"    invoke-static {{v1, v2}}, {COMPATIBILITY}->recomputeBurstExposure(Z{CAMERA_REQUEST_KEY})Z\n"
        "    move-result v1"
    ), ".method public final a()Lcom/google/googlex/gcam/BuildPayloadBurstSpecOptions;")


def patch_sensor_temperature(primary):
    metadata = primary / "aais.smali"
    store_key = f"    iput-object v0, p0, Laais;->e:{CAMERA_RESULT_KEY}"
    replace_once(metadata, store_key, (
        "    invoke-interface {p1}, Lvkn;->k()Lvkq;\n"
        "    move-result-object v1\n"
        "    iget-object v1, v1, Lvkq;->a:Ljava/lang/String;\n"
        f"    invoke-static {{v1, v0}}, {COMPATIBILITY}->sensorTemperatureKey("
        f"Ljava/lang/String;{CAMERA_RESULT_KEY}){CAMERA_RESULT_KEY}\n"
        "    move-result-object v0\n\n" + store_key
    ), ".method public constructor <init>(Lvkn;Lvko;Ladbq;)V")
    get_key = f"    iget-object v2, v0, Laais;->e:{CAMERA_RESULT_KEY}"
    replace_once(metadata, get_key, get_key + "\n\n    if-eqz v2, :cond_27")


def patch_photo_lens_switch(primary):
    # Apply the selection before OneConfig reads Camera2 characteristics,
    # selects preview sizes and constructs a new Photo session.
    start = primary / "orb.smali"
    select = "    if-eqz v1, :cond_f"
    replace_once(start, select, select + (
        "\n\n    invoke-virtual {p1, v1}, Lord;->patchSelectPhotoCamera(Lvkq;)Lvkq;\n"
        "    move-result-object v1"
    ), ".method public final fl(Ljava/lang/Object;)Ljava/lang/Object;")
    # The normal first retry can reopen the wide sensor if the ultrawide HAL
    # rejects the session. The stock retry and cleanup still own the camera.
    retry = "    :cond_d\n    invoke-virtual {v9}, Lorg;->close()V"
    replace_once(start, retry, (
        "    :cond_d\n"
        "    move-object v4, v1\n"
        "    check-cast v4, Lphp;\n"
        "    invoke-virtual {v7, v4}, Lord;->patchPhotoLensFailed(Lphp;)V\n\n"
        "    invoke-virtual {v9}, Lorg;->close()V"
    ), ".method public final fl(Ljava/lang/Object;)Ljava/lang/Object;")

    module = primary / "ord.smali"
    replace_once(module, "# direct methods", (
        ".field private patchPhotoWideId:Ljava/lang/String;\n"
        ".field private patchPhotoUltrawideId:Ljava/lang/String;\n"
        ".field private patchPhotoLogicalId:Ljava/lang/String;\n"
        ".field private patchPhotoRejectedLogicalId:Ljava/lang/String;\n"
        ".field private patchPhotoUseUltrawide:Z\n"
        ".field private patchPhotoSwitchPending:Z\n"
        ".field private patchPhotoRequestedZoom:F\n\n"
        "# direct methods"
    ))
    replace_once(module, "    .locals 2", (
        "    .locals 2\n\n    invoke-direct {p0}, Lord;->patchRemovePhotoLens()V\n"
        f"    invoke-static {{}}, {LOGICAL_ZOOM}->clear()V"
    ), ".method protected final ht()V")
    # v3 becomes the constructor receiver for Loqi after this check.
    reuse = (
        "    new-instance v3, Loqi;\n\n"
        '    const-string v0, "Reusing existing camera."'
    )
    replace_once(module, "    :cond_9\n" + reuse, (
        "    :cond_9\n"
        "    invoke-virtual {v0}, Lord;->c()Lphp;\n"
        "    move-result-object v3\n"
        "    if-nez v3, :skip_photo_lens_refresh\n"
        "    invoke-direct {v0}, Lord;->patchUpdatePhotoLens()V\n\n"
        "    :skip_photo_lens_refresh\n"
        + reuse
    ), ".method public final d(Lphp;Loqr;Ladvm;)Ljava/lang/Object;")
    session = "    iput-object v6, v1, Lord;->K:Lorg;"
    replace_once(module, session, session + (
        "\n\n    invoke-direct {v1}, Lord;->patchUpdatePhotoLens()V"
    ), ".method public final R(Lphh;Loqr;Lphh;Ladvm;)Ljava/lang/Object;")
    ready = (
        "    sget-object v5, Lors;->b:Lors;\n\n"
        "    invoke-interface {v0, v5}, Luwc;->a(Ljava/lang/Object;)V"
    )
    replace_once(module, ready, ready + (
        "\n\n    iget-object v0, v1, Lord;->U:Lkow;\n"
        "    invoke-virtual {v0}, Lkow;->patchRestorePhotoZoom()V"
    ), ".method public final R(Lphh;Loqr;Lphh;Ladvm;)Ljava/lang/Object;")
    methods = Path(__file__).with_name("fairphone_photo_lens_113.smali").read_text(encoding="utf-8")
    with module.open("a", encoding="utf-8") as out:
        out.write("\n" + methods.replace("@COMPATIBILITY@", COMPATIBILITY)
                  .replace("@PHOTO_ZOOM@", PHOTO_ZOOM)
                  .replace("@LOGICAL_ZOOM@", LOGICAL_ZOOM)
                  .replace("@HELPER@", HELPER))

    # Keep the user's main rear picture-size preference when the ultrawide
    # needs a different size from its own stream configuration.
    preference_write = "    invoke-virtual {v12, v13, v3}, Lrgu;->j(Ljava/lang/String;Ljava/lang/String;)V"
    replace_once(primary / "phl.smali", preference_write, (
        f"    invoke-static {{}}, {COMPATIBILITY}->useCameraZoomStops()Z\n"
        "    move-result v5\n"
        "    if-eqz v5, :save_picture_size\n"
        "    move-object/from16 v5, p2\n"
        "    sget-object v6, Ltfc;->b:Ltfc;\n"
        "    if-ne v5, v6, :save_picture_size\n"
        "    move-object/from16 v5, p1\n"
        "    iget-object v5, v5, Lvkq;->a:Ljava/lang/String;\n"
        f"    invoke-static {{v5}}, {COMPATIBILITY}->isRearUltrawide(Ljava/lang/String;)Z\n"
        "    move-result v5\n"
        "    if-nez v5, :picture_size_ready\n\n"
        "    :save_picture_size\n" + preference_write + "\n\n"
        "    :picture_size_ready"
    ), ".method public final a(Lvkq;Ltfc;)Lopc;")


def patch_logical_photo_zoom(primary, tertiary):
    # Keep Pixel's logical zoom bounds and animator. Translate only the bound
    # and Camera2 request/result at the boundary of a tested FP4 SAT session.
    characteristics = ".method public final n(Landroid/hardware/camera2/CameraCharacteristics$Key;)Ljava/lang/Object;"
    replace_once(primary / "vkm.smali", "    .locals 0", "    .locals 1", characteristics)
    replace_once(primary / "vkm.smali", "    iget-object p0, p0, Lvkm;->l:Lvad;", (
        "    iget-object v0, p0, Lvkm;->a:Lvkq;\n"
        "    iget-object v0, v0, Lvkq;->a:Ljava/lang/String;\n"
        "    iget-object p0, p0, Lvkm;->l:Lvad;"
    ), characteristics)
    replace_once(primary / "vkm.smali", "    return-object p0", (
        f"    invoke-static {{v0, p1, p0}}, {COMPATIBILITY}->photoZoomCharacteristic("
        "Ljava/lang/String;Landroid/hardware/camera2/CameraCharacteristics$Key;Ljava/lang/Object;)Ljava/lang/Object;\n"
        "    move-result-object p0\n    return-object p0"
    ), characteristics)

    # The graph submits both repeating preview and still capture through tk.
    request = "    invoke-virtual {v8}, Landroid/hardware/camera2/CaptureRequest$Builder;->build()"
    replace_once(primary / "tk.smali", request, (
        "    invoke-interface/range {v21 .. v21}, Luj;->b()Luk;\n"
        "    move-result-object v11\n"
        "    check-cast v11, Lsb;\n"
        "    iget-object v11, v11, Lsb;->b:Ljava/lang/String;\n"
        f"    invoke-static {{v11, v8}}, {LOGICAL_ZOOM}->apply(Ljava/lang/String;"
        "Landroid/hardware/camera2/CaptureRequest$Builder;)V\n\n" + request
    ))

    read = ".method public final a(Landroid/hardware/camera2/CaptureResult$Key;)Ljava/lang/Object;"
    result = primary / "vaj.smali"
    replace_once(result, "    .locals 0", "    .locals 2", read)
    replace_once(result, "    :try_start_0", (
        "    :try_start_0\n"
        "    invoke-virtual {p0}, Lvaj;->b()Ljava/lang/String;\n"
        "    move-result-object v0\n"
        f"    invoke-static {{v0, p1}}, {LOGICAL_ZOOM}->resultKey(Ljava/lang/String;"
        "Landroid/hardware/camera2/CaptureResult$Key;)Landroid/hardware/camera2/CaptureResult$Key;\n"
        "    move-result-object v0\n"
    ), read)
    replace_once(result, "    invoke-interface {p0, p1}, Lqn;->b(", (
        "    if-eq v0, p1, :stock_zoom_result\n"
        "    invoke-interface {p0, v0}, Lqn;->b(Landroid/hardware/camera2/CaptureResult$Key;)Ljava/lang/Object;\n"
        "    move-result-object v1\n"
        "    if-eqz v1, :stock_zoom_result\n"
        "    return-object v1\n\n"
        "    :stock_zoom_result\n"
        "    invoke-interface {p0, p1}, Lqn;->b("
    ), read)
    # Camera 11.3's primary DEX has no room for these additional method references.
    for name in ("vkm", "tk", "vaj"):
        (primary / f"{name}.smali").rename(tertiary / f"{name}.smali")


def patch_native_photo_zoom(primary, secondary):
    # Share the active Photo lens with the existing zoom view models through
    # their stock coordinator. Compose observes session changes on this state.
    coordinator = primary / "kow.smali"
    replace_once(coordinator, "# direct methods", ".field public final patchPhotoZoom:Lcaw;\n\n\n# direct methods")
    # Build and validate the stock observer array before reusing its scratch
    # registers. In particular, v1 still holds index 3 during array assembly.
    observer_array = (
        "    invoke-static {v2}, Luvx;->g([Luvs;)Luvs;\n\n"
        "    move-result-object p3"
    )
    replace_once(coordinator, observer_array, observer_array + (
        "\n\n    new-instance v0, Lcbg;\n"
        "    const/4 v1, 0x0\n"
        "    sget-object v2, Lcby;->c:Lcby;\n"
        "    invoke-direct {v0, v1, v2}, Lccq;-><init>(Ljava/lang/Object;Lccr;)V\n"
        "    iput-object v0, p0, Lkow;->patchPhotoZoom:Lcaw;"
    ))

    gesture = ".method public final b(F)V"
    pinch_model = "    iget-object v1, v0, Lkmz;->b:Lknd;"
    replace_once(coordinator, pinch_model, pinch_model + (
        "\n\n    invoke-virtual {v1, v0, p1}, Lknd;->patchHandlePhotoPinch(Lkmz;F)Z\n"
        "    move-result v2\n"
        "    if-nez v2, :goto_0"
    ), gesture)
    pinch_start = "    iput v3, v1, Lkmz;->a:F"
    replace_once(coordinator, pinch_start, pinch_start + (
        "\n\n    invoke-virtual {v2, v1}, Lknd;->patchBeginPhotoPinch(Lkmz;)V"
    ), ".method public final c()V")
    with coordinator.open("a", encoding="utf-8") as out:
        out.write("""
.method public final patchRestorePhotoZoom()V
    .locals 2
    iget-object v0, p0, Lkow;->a:Ljava/util/List;
    invoke-interface {v0}, Ljava/util/List;->iterator()Ljava/util/Iterator;
    move-result-object v0

    :next
    invoke-interface {v0}, Ljava/util/Iterator;->hasNext()Z
    move-result v1
    if-eqz v1, :done
    invoke-interface {v0}, Ljava/util/Iterator;->next()Ljava/lang/Object;
    move-result-object v1
    check-cast v1, Lkmz;
    iget-object v1, v1, Lkmz;->b:Lknd;
    invoke-virtual {v1}, Lknd;->patchRestorePhotoZoom()V
    goto :next

    :done
    return-void
.end method
""")
    replace_once(primary / "kmz.smali", "# direct methods",
                 f".field public patchPinchCamera:{PHOTO_ZOOM}\n\n# direct methods")

    model = primary / "knd.smali"
    replace_once(model, ".implements Lsqa;", ".implements Lsqa;\n.implements Ladxj;")
    replace_once(model, "# direct methods", ".field private final patchZoomCoordinator:Lkow;\n\n\n# direct methods")
    connect = "    iget-object v9, v6, Lkow;->a:Ljava/util/List;"
    replace_once(model, connect, "    iput-object v6, v0, Lknd;->patchZoomCoordinator:Lkow;\n\n" + connect)
    zoom_ready = "    iput-boolean v13, v0, Lknd;->Q:Z"
    replace_once(model, zoom_ready, zoom_ready + (
        "\n\n    invoke-virtual {v0}, Lknd;->patchRestorePhotoZoom()V"
    ), ".method public final o(Lkli;)V")
    scale_label = "    invoke-static/range {v2 .. v8}, Lhml;->B(FFFFLkmh;Lqoc;Landroid/util/Range;)F\n\n    move-result p0"
    replace_once(model, scale_label, (
        "    invoke-direct {p0, v2}, Lknd;->patchZoomDisplayRatio(F)F\n"
        "    move-result p0\n"
        "    const/4 p1, 0x0\n"
        "    cmpl-float p1, p0, p1\n"
        "    if-lez p1, :photo_ratio_ready\n\n" + scale_label + "\n\n    :photo_ratio_ready"
    ), ".method public final G(FI)Ljava/lang/String;")
    patch_photo_zoom_slider(primary, model, coordinator)
    # The Camera 11.3 primary DEX is at its method-reference limit.
    (primary / "akm.smali").rename(primary.parent / "smali_classes3/akm.smali")
    methods = Path(__file__).with_name("fairphone_photo_zoom_113.smali").read_text(encoding="utf-8")
    with model.open("a", encoding="utf-8") as out:
        out.write("\n" + methods.replace("@PHOTO_ZOOM@", PHOTO_ZOOM))

    # The stock toggle row renders these labels and sends a button index. The
    # view model still owns the rendering and animation of the zoom controls.
    row = secondary / "klv.smali"
    replace_once(row, (
        "    iget-object v0, p0, Lknd;->T:Lcjh;\n\n"
        "    invoke-virtual {p0}, Lknd;->e()I\n\n"
        "    move-result v1\n\n"
        "    iget-object v2, p0, Lknd;->ad:Ladxj;"
    ), (
        "    invoke-virtual {p0}, Lknd;->patchZoomLabels()Lcjh;\n"
        "    move-result-object v0\n\n"
        "    invoke-virtual {p0}, Lknd;->patchZoomIndex()I\n"
        "    move-result v1\n\n"
        "    move-object v2, p0"
    ))
    transition = primary / "jzt.smali"
    for register in ("v3", "v4", "v2"):
        replace_once(transition, f"    iget-object {register}, v1, Lknd;->T:Lcjh;", (
            "    invoke-virtual {v1}, Lknd;->patchZoomLabels()Lcjh;\n"
            f"    move-result-object {register}"
        ))
    for register in ("v10", "v7"):
        replace_once(transition, f"    invoke-virtual {{v1}}, Lknd;->e()I\n\n    move-result {register}", (
            f"    invoke-virtual {{v1}}, Lknd;->patchZoomIndex()I\n\n    move-result {register}"
        ), ".method public static final i(Lknd;Laib;FLcla;Lbza;I)V")


def patch_photo_zoom_slider(primary, model, coordinator):
    # Build the stock ruler using local equivalents of the shared optical scale.
    # Camera2 still receives the physical lens's own request ratio.
    slider = ".method public final o(Lkli;)V"
    bounds = "    iget v1, v7, Lkli;->d:F\n\n    iget v3, v7, Lkli;->e:F"
    replace_once(model, bounds, bounds + (
        "\n\n    invoke-virtual {v0, v1}, Lknd;->patchSliderMin(F)F\n    move-result v1\n"
        "    invoke-virtual {v0, v3}, Lknd;->patchSliderMax(F)F\n    move-result v3"
    ), slider)
    source = model.read_text(encoding="utf-8")
    start = source.index(bounds, source.index(slider))
    end = source.index("    :cond_1e", start)
    slider_source = source[start:end]
    for register in ("v1", "v3", "v4", "v5"):
        read = f"    iget-object {register}, v10, Lkou;->e:Labou;"
        slider_source = slider_source.replace(read, read + (
            f"\n    invoke-direct {{v0, {register}}}, Lknd;->patchSliderStops(Ljava/util/List;)Ljava/util/List;"
            f"\n    move-result-object {register}"
        ))
    model.write_text(source[:start] + slider_source + source[end:], encoding="utf-8")

    for name, instance, lower, upper, params in (
        ("kna", "p0", "v3", "p2", "{v0, v1, v3, p2, v2}"),
        ("akm", "v0", "v6", "v2", "{v4, v5, v6, v2, v1}"),
        ("kow", "v2", "v10", "v12", "{v7, v8, v10, v12, v11}"),
    ):
        read = f"    invoke-static {params}, Lhml;->P(DFFLpqw;)Ljava/lang/Float;"
        replace_once(primary / f"{name}.smali", read, (
            f"    invoke-virtual {{{instance}, {lower}}}, Lknd;->patchSliderMin(F)F\n"
            f"    move-result {lower}\n"
            f"    invoke-virtual {{{instance}, {upper}}}, Lknd;->patchSliderMax(F)F\n"
            f"    move-result {upper}\n\n" + read
        ))
    submit = "    invoke-virtual {p0, p2, p1, p3}, Lknd;->x(FLjava/lang/Float;Ltcl;)V"
    replace_once(primary / "kna.smali", submit, (
        "    invoke-virtual {p0, p2}, Lknd;->patchSliderHandoff(F)Z\n"
        "    move-result v0\n"
        "    if-nez v0, :cond_8\n\n" + submit
    ))
    next_stop = "    if-nez v3, :cond_4\n\n    invoke-virtual {v9}, Ljava/lang/Float;->floatValue()F"
    # At the merge, v4 still holds the next zoom stop as a boxed Float.
    replace_once(coordinator, next_stop, (
        "    invoke-virtual {v2, v13}, Lknd;->patchSliderHandoff(F)Z\n"
        "    move-result v5\n"
        "    if-nez v5, :goto_0\n"
        "    if-nez v3, :cond_4\n\n    invoke-virtual {v9}, Ljava/lang/Float;->floatValue()F"
    ))


def allow_fairphone_tuning_fallback(init):
    # Stock enables this for selected build modes. Allow libgcam's own unknown
    # device path for the Fairphone profile while retaining its camera metadata.
    set_flag = (
        "    iget-wide v4, v0, " + GCAM_INIT_PARAMS + "->a:J\n\n"
        "    invoke-static {v4, v5, v0, p3}, Lcom/google/googlex/gcam/GcamModuleJNI;"
        f"->InitParams_allow_unknown_devices_set(J{GCAM_INIT_PARAMS}Z)V"
    )
    replace_once(init, set_flag, (
        f"    invoke-static {{}}, {FAIRPHONE}->isSupportedDevice()Z\n"
        "    move-result v4\n"
        "    if-eqz v4, :stock_unknown_tuning_policy\n"
        "    const/4 p3, 0x1\n\n"
        "    :stock_unknown_tuning_policy\n" + set_flag
    ), ".method public constructor <init>(Lmus;Ljava/io/File;Lksp;Lvop;)V")


def select_fairphone_cpu_processing(primary):
    # The stock initializer already has a CPU finish branch. Select it on
    # Fairphone before deciding whether to run merge and finish concurrently.
    finish_choice = (
        "    invoke-virtual {p1}, Lmus;->a()Z\n\n"
        "    move-result p3\n\n"
        "    if-eqz p3, :cond_1"
    )
    replace_once(primary / "pjc.smali", finish_choice, (
        f"    invoke-static {{}}, {FAIRPHONE}->isSupportedDevice()Z\n"
        "    move-result p3\n"
        "    if-nez p3, :cond_3\n\n" + finish_choice
    ), ".method public constructor <init>(Lmus;Ljava/io/File;Lksp;Lvop;)V")

    # Try Google's Sabre RAW burst merge on FP4, where the Spatial Merge CPU
    # route has reached finishing with a missing source address.
    processor = primary / "aaed.smali"
    field = ".field public static final a:Laaed;"
    replace_once(processor, field, field + "\n\n.field public static final cpu:Laaed;"
                 "\n\n.field public static final sabre:Laaed;")
    sabre = "    invoke-direct {v0}, Laaed;-><init>()V"
    replace_once(processor, sabre, sabre + "\n\n    sput-object v0, Laaed;->sabre:Laaed;",
                 ".method static constructor <clinit>()V")
    cpu = (
        '    const-string v1, "kSpatialMergeCpu"\n\n'
        "    invoke-direct {v0, v1}, Laaed;-><init>(Ljava/lang/String;)V"
    )
    replace_once(processor, cpu, cpu + "\n\n    sput-object v0, Laaed;->cpu:Laaed;", ".method static constructor <clinit>()V")

    merge_choice = (
        "    sget-object v1, Laaed;->a:Laaed;\n\n"
        "    move-object v2, v0\n\n"
        f"    check-cast v2, {GCAM_INIT_PARAMS}"
    )
    replace_once(primary / "mvu.smali", merge_choice, (
        f"    invoke-static {{}}, {FAIRPHONE}->isSupportedDevice()Z\n"
        "    move-result v1\n"
        "    if-eqz v1, :stock_merge_processor\n"
        f"    invoke-static {{}}, {FAIRPHONE}->isFairphone5()Z\n"
        "    move-result v1\n"
        "    if-nez v1, :spatial_merge_cpu\n"
        "    sget-object v1, Laaed;->sabre:Laaed;\n"
        "    goto :merge_processor_selected\n\n"
        "    :spatial_merge_cpu\n"
        "    sget-object v1, Laaed;->cpu:Laaed;\n"
        "    goto :merge_processor_selected\n\n"
        "    :stock_merge_processor\n"
        "    sget-object v1, Laaed;->a:Laaed;\n\n"
        "    :merge_processor_selected\n"
        f"    invoke-static {{v1}}, {FAIRPHONE}->logMergeProcessor(Ljava/lang/Object;)V\n"
        "    move-object v2, v0\n\n"
        f"    check-cast v2, {GCAM_INIT_PARAMS}"
    ), ".method public final synthetic a()Ljava/lang/Object;")

    # Both optional finishing models reported initialization failures on FP4.
    for model in ("finish_ml_walnut_enabled", "finish_tomte_grain_enabled"):
        setting = (
            "    invoke-static {v1, v2, v3, v15}, Lcom/google/googlex/gcam/GcamModuleJNI;"
            f"->InitParams_{model}_set(J{GCAM_INIT_PARAMS}Z)V"
        )
        replace_once(primary / "mvu.smali", setting, (
            f"    invoke-static {{v15}}, {FAIRPHONE}->allowFinishModel(Z)Z\n"
            "    move-result v15\n"
            + setting
        ), ".method public final synthetic a()Ljava/lang/Object;")


def diagnose_native_camera_creation(startup):
    create = (
        "    invoke-static/range {v14 .. v19}, Lcom/google/googlex/gcam/GcamModuleJNI;"
        f"->Gcam_Create(JLcom/google/googlex/gcam/InitParams;J{GCAM_METADATA_VECTOR})J"
    )
    # v19 is the metadata vector. Log the exact native inputs instead of
    # inferring them from the Camera2 discovery log alone.
    replace_once(startup, create, (
        f"    invoke-static/range {{v19 .. v19}}, Lmvu;->logFairphoneGcamMetadata({GCAM_METADATA_VECTOR})J\n"
        "    move-result-wide v22\n\n"
        + create
    ))
    ready = "    new-instance v7, Lcom/google/googlex/gcam/Gcam;"
    replace_once(startup, ready, (
        f"    invoke-static/range {{v22 .. v23}}, {FAIRPHONE}->gcamCreated(J)V\n\n"
        + ready
    ), ".method public final synthetic a()Ljava/lang/Object;")
    replace_once(startup, "    const/4 v7, 0x0\n\n    goto :goto_15\n\n    :cond_30", (
        f"    invoke-static/range {{v22 .. v23}}, {FAIRPHONE}->gcamCreationFailed(J)Ljava/lang/IllegalStateException;\n"
        "\n    move-result-object v0\n"
        "\n    throw v0\n\n    :cond_30"
    ))
    with startup.open("a", encoding="utf-8") as out:
        out.write(f"""
.method private static logFairphoneGcamMetadata({GCAM_METADATA_VECTOR})J
    .locals 6

    invoke-virtual {{p0}}, {GCAM_METADATA_VECTOR}->a()J
    move-result-wide v0
    invoke-static {{}}, {FAIRPHONE}->isSupportedDevice()Z
    move-result v2
    if-eqz v2, :done

    invoke-static {{v0, v1}}, {FAIRPHONE}->logGcamMetadataCount(J)V
    const/4 v2, 0x0

    :next_sensor
    int-to-long v3, v2
    cmp-long v5, v3, v0
    if-gez v5, :done

    invoke-virtual {{p0, v2}}, {GCAM_METADATA_VECTOR}->b(I){GCAM_METADATA}
    move-result-object v3
    invoke-virtual {{v3}}, {GCAM_METADATA}->g()Laaew;
    move-result-object v4
    invoke-virtual {{v3}}, {GCAM_METADATA}->e()Laaeg;
    move-result-object v5
    invoke-static {{v4}}, Ljava/lang/String;->valueOf(Ljava/lang/Object;)Ljava/lang/String;
    move-result-object v4
    invoke-static {{v5}}, Ljava/lang/String;->valueOf(Ljava/lang/Object;)Ljava/lang/String;
    move-result-object v5
    invoke-static {{v2, v4, v5}}, {FAIRPHONE}->logGcamSensor(ILjava/lang/String;Ljava/lang/String;)V

    add-int/lit8 v2, v2, 0x1
    goto :next_sensor

    :done
    return-wide v0
.end method
""")


def guard_android_framework_calls(primary, secondary):
    # RecyclerView compares full SDK versions. On Android 15, derive the same
    # major-version value from SDK_INT because SDK_INT_FULL was added in API 36.
    sdk_full = "    sget v0, Landroid/os/Build$VERSION;->SDK_INT_FULL:I"
    replace_once(secondary / "li.smali", "    .locals 1\n\n" + sdk_full, (
        "    .locals 2\n\n"
        "    sget v0, Landroid/os/Build$VERSION;->SDK_INT:I\n"
        "    const/16 v1, 0x24\n"
        "    if-lt v0, v1, :legacy_sdk\n\n"
        + sdk_full + "\n"
        "    return v0\n\n"
        "    :legacy_sdk\n"
        "    const v1, 100000\n"
        "    mul-int/2addr v0, v1"
    ), ".method public static a()I")

    # Android exposes this ViewTreeObserver method starting in API 36.1.
    replace_once(primary / "dfg.smali", "    .locals 0", (
        "    .locals 2\n\n"
        "    invoke-static {}, Lli;->a()I\n"
        "    move-result v0\n"
        "    const v1, 3600001\n"
        "    if-ge v0, v1, :public_scroll_dispatch\n"
        "    return-void\n\n"
        "    :public_scroll_dispatch"
    ), ".method public static final a(Landroid/view/ViewTreeObserver;)V")

    # SettingsLib can use its standard styling on Android versions without
    # the Expressive framework flag and full SDK field.
    expressive_locals = "    .locals 7"
    replace_once(secondary / "hmc.smali", expressive_locals, expressive_locals + (
        "\n\n    sget v0, Landroid/os/Build$VERSION;->SDK_INT:I\n"
        "    const/16 v1, 0x24\n"
        "    if-ge v0, v1, :expressive_available\n"
        "    const/4 v0, 0x0\n"
        "    return v0\n\n"
        "    :expressive_available"
    ), ".method public static final a(Landroid/content/Context;)Z")

    # Keep the original multi-resolution reader constructor on older Android.
    reader_gate = "    if-eqz p4, :cond_0"
    replace_once(secondary / "vkf.smali", reader_gate, (
        "    sget v0, Landroid/os/Build$VERSION;->SDK_INT:I\n"
        "    const/16 v1, 0x24\n"
        "    if-lt v0, v1, :cond_0\n\n" + reader_gate
    ), ".method public constructor <init>(Ljava/util/Collection;IILjava/lang/Long;Lvsk;)V")

    # The viewfinder jank monitor calls API 36-only SurfaceControl methods.
    # Disabling its flag also leaves the monitor's callbacks unregistered.
    monitor_flag = "    iput-boolean p8, p0, Lszo;->c:Z"
    replace_once(secondary / "szo.smali", monitor_flag, (
        "    sget v0, Landroid/os/Build$VERSION;->SDK_INT:I\n"
        "    const/16 v1, 0x24\n"
        "    if-ge v0, v1, :jank_monitor_available\n"
        "    const/4 p8, 0x0\n\n"
        "    :jank_monitor_available\n" + monitor_flag
    ), ".method public constructor <init>(Lxel;Lvbr;Landroid/view/SurfaceView;ZILandroid/util/Size;Luul;ZLjava/util/function/Consumer;)V")
