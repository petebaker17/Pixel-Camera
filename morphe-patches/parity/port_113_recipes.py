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
COMPATIBILITY = f"L{HELPER_PACKAGE}/CameraCompatibility;"
LOOK = f"    sget v0, {HELPER}->sSelectedLookId:I\n"
MODE = f"    sget v1, {HELPER}->sCurrentModeOrdinal:I\n"
REQUEST_KEY = "Landroid/hardware/camera2/CaptureRequest$Key;"


def patch_opencl_prewarming(decoded):
    # The FP4 and FP5 preview uses CPU merge and finish. Their startup task
    # must also use the stock no-op when the OpenCL cache cannot be warmed.
    startup = decoded / "smali/jbw.smali"
    signature = ".method public final synthetic a()Ljava/lang/Object;"
    flag = "    sget-object v0, Lkqx;->aW:Lkqi;"
    replace_once(startup, flag, (
        "    sget-object v0, Landroid/os/Build;->MANUFACTURER:Ljava/lang/String;\n"
        '    const-string v1, "Fairphone"\n'
        "    invoke-virtual {v1, v0}, Ljava/lang/String;->equalsIgnoreCase(Ljava/lang/String;)Z\n"
        "    move-result v1\n"
        "    if-eqz v1, :stock_opencl_prewarm\n"
        "    sget-object v0, Landroid/os/Build;->DEVICE:Ljava/lang/String;\n"
        '    const-string v1, "FP4"\n'
        "    invoke-virtual {v1, v0}, Ljava/lang/String;->equalsIgnoreCase(Ljava/lang/String;)Z\n"
        "    move-result v1\n"
        "    if-nez v1, :skip_opencl_prewarm\n"
        '    const-string v1, "FP5"\n'
        "    invoke-virtual {v1, v0}, Ljava/lang/String;->equalsIgnoreCase(Ljava/lang/String;)Z\n"
        "    move-result v1\n"
        "    if-nez v1, :skip_opencl_prewarm\n"
        "    :stock_opencl_prewarm\n" + flag
    ), signature)
    noop = "    sget-object v0, Lixl;->k:Lixl;"
    replace_once(startup, noop, "    :skip_opencl_prewarm\n" + noop, signature)


def patch_logical_camera_resolution(decoded):
    converter = decoded / "smali/aais.smali"
    signature = ".method private static I(Lvkn;Lvko;Lvpd;Lvkq;)Lvkn;"
    physical_cameras = "    invoke-interface {p0}, Lvkn;->G()Ljava/util/Set;\n\n    move-result-object p0"
    replace_once(converter, physical_cameras, (
        "    invoke-interface {p0}, Lvkn;->k()Lvkq;\n\n"
        "    move-result-object v3\n\n" + physical_cameras
    ), signature)
    active_id = "    :goto_0\n    if-eqz v2, :cond_6"
    # A reported logical ID gives no information about the physical lens.
    # Use the stock focal-length lookup, just as for an absent active ID.
    replace_once(converter, active_id, active_id + (
        "\n\n    if-eqz v3, :lookup_physical_camera\n"
        "    iget-object v3, v3, Lvkq;->a:Ljava/lang/String;\n"
        "    invoke-virtual {v2, v3}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z\n"
        "    move-result v3\n"
        "    if-nez v3, :cond_6\n\n"
        "    :lookup_physical_camera"
    ), signature)


def patch_hybrid_ae_support(decoded):
    hybrid_ae_key = f"Ltrx;->a:{REQUEST_KEY}"
    # HDRnet depends on this vendor tag. Gate the shared flag reads so the
    # request builder and the rest of the pipeline agree on the fallback.
    flag_name = "    iget-object v0, p1, Lkqg;->a:Ljava/lang/String;"
    for method in ("n", "u"):
        replace_once(decoded / "smali_classes2/ksv.smali", flag_name, flag_name + (
            '\n\n    const-string v1, "hdrnet_enabled"\n'
            "    invoke-virtual {v1, v0}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z\n"
            "    move-result v1\n"
            "    if-eqz v1, :stock_hdrnet_policy\n"
            f"    sget-object v1, {hybrid_ae_key}\n"
            "    if-nez v1, :stock_hdrnet_policy\n"
            "    const/4 v0, 0x0\n"
            "    return v0\n"
            "    :stock_hdrnet_policy"
        ), f".method public final {method}(Lkqi;)Z")

    # Callers can also request this preset directly with a boolean. Use the
    # stock standard AE set when the enhanced preset's key is absent.
    enhanced_ae = "    if-eqz p0, :cond_0"
    replace_once(decoded / "smali/noj.smali", enhanced_ae, enhanced_ae + (
        f"\n\n    sget-object v3, {hybrid_ae_key}\n"
        "    if-eqz v3, :cond_0"
    ), ".method public static U(Z)Lyvx;")


def patch_manual_white_balance_keys(decoded):
    primary = decoded / "smali"
    secondary = decoded / "smali_classes2"
    optional = "Lj$/util/Optional;"
    factors = f"    sget-object v0, Ltsc;->b:{REQUEST_KEY}"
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
    mode = f"    sget-object v1, Ltsc;->a:{REQUEST_KEY}"
    send = "    invoke-interface {p0, p1}, Lvec;->t(Ljava/util/Set;)V"
    for callback in (primary / "ppc.smali", secondary / "qow.smali"):
        replace_once(callback, mode, mode + "\n\n    if-eqz v1, :skip_manual_awb")
        replace_once(callback, factors, factors + "\n\n    if-eqz v0, :skip_manual_awb")
        replace_once(callback, send, send + "\n\n    :skip_manual_awb")


def patch_fairphone_stream_limits(decoded):
    # On FP4 the Camera2 producer adds 41 buffers to these readers. Limit the
    # shared count before building the reader and its frame-server bookkeeping.
    stream_count = "    move-result v19\n\n    iget-object v7, v1, Lvjj;->a:Lvjg;"
    replace_once(decoded / "smali/vgd.smali", stream_count, (
        "    move-result v7\n\n"
        "    iget v6, v8, Lvfe;->e:I\n"
        f"    invoke-static {{v6, v7}}, {COMPATIBILITY}->imageReaderCapacity(II)I\n"
        "    move-result v19\n\n"
        "    iget-object v7, v1, Lvjj;->a:Lvjg;"
    ), ".method public final synthetic a()Ljava/lang/Object;")

    # Keep GCam's ZSL history and its extended history within the RAW queue.
    # The live post-shutter HDR+ and Night Sight burst planners keep their limits.
    history = decoded / "smali/mus.smali"
    signature = ".method public constructor <init>(Lljy;Lksv;)V"
    base_count = "    move-result v0\n\n    invoke-virtual {p1}, Lljy;->g()Z\n\n    move-result v2"
    replace_once(history, base_count, (
        "    move-result v0\n\n"
        f"    invoke-static {{v0, v1}}, {COMPATIBILITY}->captureHistoryCapacity(II)I\n"
        "    move-result v0\n\n"
        "    invoke-virtual {p1}, Lljy;->g()Z\n\n    move-result v2"
    ), signature)
    extended_count = "    float-to-int p1, p1\n\n    iput p1, p0, Lmus;->b:I"
    replace_once(history, extended_count, (
        "    float-to-int p1, p1\n\n"
        f"    invoke-static {{p1, v5}}, {COMPATIBILITY}->captureHistoryCapacity(II)I\n"
        "    move-result p1\n\n"
        "    iput p1, p0, Lmus;->b:I"
    ), signature)

    # Consecutive FP4 low-light results arrive about 100.5 ms apart. Keep
    # Google's motion calculation active at the camera's advertised cadence.
    frame_window = "    const-wide/32 v7, -0x5f5e0ff"
    replace_once(decoded / "smali/qtv.smali", frame_window, frame_window + (
        f"\n\n    invoke-static {{v7, v8}}, {COMPATIBILITY}->previousFrameOffsetNanos(J)J\n"
        "    move-result-wide v7"
    ), ".method public final declared-synchronized b(Lqsz;)F")

    # Prefer the camera's advertised SDR codec for video profiles where the
    # app would otherwise replace AVC with HEVC. Keep the stock HDR path.
    bitrate = "    :goto_0\n    iget p3, p1, Luxk;->g:I"
    replace_once(decoded / "smali/ufz.smali", bitrate, (
        "    :goto_0\n"
        "    iget v0, p1, Luxk;->h:I\n"
        f"    invoke-static {{p2, v0, p7}}, {COMPATIBILITY}->videoEncoder(IIZ)I\n"
        "    move-result p2\n\n"
        "    iget p3, p1, Luxk;->g:I"
    ), ".method public static eR(Luwu;Lvkq;ILuws;Lymt;Lymt;ZZ)Lymt;")


def patch_slow_motion_profile(decoded):
    settings = decoded / "smali_classes2/jek.smali"
    start = "    iget-object v4, v2, Lljy;->a:Ljava/lang/Object;\n"
    end = "    :cond_17\n"
    source = settings.read_text(encoding="utf-8")
    stock_profile = start + source.split(start, 1)[1].split(end, 1)[0]
    if stock_profile.count("Lj$/util/Optional;->get()Ljava/lang/Object;") != 2:
        raise ValueError("Unexpected 11.3 slow-motion profile selection")
    replace_once(settings, stock_profile, """    move-object/from16 v70, v4

    iget-object v5, v0, Ljen;->g:Lorn;
    invoke-virtual {v5}, Lorn;->b()Z
    move-result v5
    const/4 v6, 0x7
    if-eqz v5, :select_slow_motion_size
    const/4 v6, 0x6

    :select_slow_motion_size
    invoke-static {v2, v3, v6}, Ljek;->supportedVideoSize(Lljy;Luws;I)Luwu;
    move-result-object v4
    if-nez v4, :goto_e

    sget-object v5, Luws;->g:Luws;
    if-ne v3, v5, :select_alternate_rate
    sget-object v5, Luws;->h:Luws;

    :select_alternate_rate
    move-object v3, v5
    invoke-static {v2, v3, v6}, Ljek;->supportedVideoSize(Lljy;Luws;I)Luwu;
    move-result-object v4
    if-nez v4, :goto_e

    move-object/from16 v4, v70
    sget-object v3, Luws;->c:Luws;
    invoke-virtual {v2, v3, v4}, Lljy;->o(Luws;Luwu;)Z
    move-result v5
    if-nez v5, :goto_e

    invoke-static {v2, v3, v6}, Ljek;->supportedVideoSize(Lljy;Luws;I)Luwu;
    move-result-object v4
    if-nez v4, :goto_e
    move-object/from16 v4, v70

""", ".method public final synthetic a()Ljava/lang/Object;")
    # Stock sorts these lists and populates the high-speed entries from
    # Camera2 ranges and camcorder profiles. Keep the preferred size when it
    # exists, otherwise try an advertised size before changing the rate.
    with settings.open("a", encoding="utf-8") as out:
        out.write("""
.method private static supportedVideoSize(Lljy;Luws;I)Luwu;
    .locals 2

    iget-object v0, p0, Lljy;->a:Ljava/lang/Object;
    check-cast v0, Ljava/util/Map;
    invoke-interface {v0, p1}, Ljava/util/Map;->get(Ljava/lang/Object;)Ljava/lang/Object;
    move-result-object v0
    check-cast v0, Ljava/util/List;
    if-eqz v0, :no_size

    invoke-interface {v0}, Ljava/util/List;->isEmpty()Z
    move-result v1
    if-nez v1, :no_size

    invoke-static {v0}, Lj$/util/Collection$-EL;->stream(Ljava/util/Collection;)Lj$/util/stream/Stream;
    move-result-object v1
    new-instance p0, Lieb;
    invoke-direct {p0, p2}, Lieb;-><init>(I)V
    invoke-interface {v1, p0}, Lj$/util/stream/Stream;->filter(Ljava/util/function/Predicate;)Lj$/util/stream/Stream;
    move-result-object v1
    invoke-interface {v1}, Lj$/util/stream/Stream;->findFirst()Lj$/util/Optional;
    move-result-object v1

    const/4 p0, 0x0
    invoke-interface {v0, p0}, Ljava/util/List;->get(I)Ljava/lang/Object;
    move-result-object v0
    invoke-virtual {v1, v0}, Lj$/util/Optional;->orElse(Ljava/lang/Object;)Ljava/lang/Object;
    move-result-object v0
    check-cast v0, Luwu;
    return-object v0

    :no_size
    const/4 v0, 0x0
    return-object v0
.end method
""")


def patch_video_session_requests(decoded):
    # Video and slow motion share this lookahead EIS modifier. The empty
    # modifier preserves the rest of the capture request on standard HALs.
    key = f"    sget-object p0, Ltsc;->g:{REQUEST_KEY}"
    replace_once(decoded / "smali_classes2/ped.smali", key, key + (
        "\n\n    if-nez p0, :lookahead_eis_available\n"
        "    invoke-static {}, Lnoj;->R()Lpjn;\n"
        "    move-result-object p0\n"
        "    return-object p0\n\n"
        "    :lookahead_eis_available"
    ), ".method public final synthetic a()Ljava/lang/Object;")


def patch_bayer_stream_format(decoded):
    # Use the same Bayer format for FrameServer and GCam static metadata.
    selection = f"{COMPATIBILITY}->rawStreamFormat(Ljava/lang/String;I)I"
    replace_once(decoded / "smali/aais.smali", (
        "    :goto_0\n    invoke-interface {p0, p1}, Lvkn;->C(I)Ljava/util/List;"
    ), (
        "    :goto_0\n"
        "    invoke-interface {p0}, Lvkn;->k()Lvkq;\n"
        "    move-result-object v0\n"
        "    iget-object v0, v0, Lvkq;->a:Ljava/lang/String;\n"
        f"    invoke-static {{v0, p1}}, {selection}\n"
        "    move-result p1\n\n"
        "    invoke-interface {p0, p1}, Lvkn;->C(I)Ljava/util/List;"
    ), ".method public static k(Lvkn;Z)Lvln;")
    replace_once(decoded / "smali/qdc.smali", (
        "    :cond_5\n    invoke-static {v0, p2, p3}, Lqdc;->c(ILvkn;Z)Lvln;"
    ), (
        "    :cond_5\n"
        "    invoke-interface {p2}, Lvkn;->k()Lvkq;\n"
        "    move-result-object v1\n"
        "    iget-object v1, v1, Lvkq;->a:Ljava/lang/String;\n"
        f"    invoke-static {{v1, v0}}, {selection}\n"
        "    move-result v0\n\n"
        "    invoke-static {v0, p2, p3}, Lqdc;->c(ILvkn;Z)Lvln;"
    ), ".method public final e(Lqft;Lvkn;Z)Lvln;")


def patch_accessibility_actions(decoded):
    # This API 36.1 action is constructed and discarded. Avoid resolving it
    # when BottomSheetBehavior initializes the shared accessibility actions.
    unused_action = """    new-instance v0, Leah;

    sget v1, Ldwv;->a:I

    sget-object v1, Landroid/view/accessibility/AccessibilityNodeInfo$AccessibilityAction;->ACTION_SET_EXTENDED_SELECTION:Landroid/view/accessibility/AccessibilityNodeInfo$AccessibilityAction;

    const v2, 0x102005f

    invoke-direct/range {v0 .. v5}, Leah;-><init>(Ljava/lang/Object;ILjava/lang/CharSequence;Leat;Ljava/lang/Class;)V

"""
    replace_once(decoded / "smali/eah.smali", unused_action, "",
                 ".method static constructor <clinit>()V")


def patch_back_gesture_time(decoded):
    for filename, register, signature in (
        ("smali/fvt.smali", "p0", ".method public static ay(Landroid/window/BackEvent;)Lgcy;"),
        ("smali_classes2/mg.smali", "p1", ".method public constructor <init>(Landroid/window/BackEvent;)V"),
    ):
        replace_once(decoded / filename,
                     f"    invoke-virtual {{{register}}}, Landroid/window/BackEvent;->getFrameTimeMillis()J",
                     f"    invoke-static {{{register}}}, {COMPATIBILITY}->backFrameTime(Landroid/window/BackEvent;)J",
                     signature)


def patch_camera_topology(decoded):
    primary = decoded / "smali"
    manager = "Landroid/hardware/camera2/CameraManager;"
    characteristics = "Landroid/hardware/camera2/CameraCharacteristics;"
    camera_read = (
        f"    invoke-virtual {{v2, p1}}, {manager}->getCameraCharacteristics"
        f"(Ljava/lang/String;){characteristics}\n\n    move-result-object v2"
    )
    replace_once(primary / "aenb.smali", camera_read, (
        "    move-object v5, v2\n\n" + camera_read
        + f"\n\n    invoke-static {{v5, p1, v2}}, {COMPATIBILITY}->recordCamera"
        f"({manager}Ljava/lang/String;{characteristics})V"
    ))
    replace_once(primary / "tn.smali",
                 f"    invoke-virtual {{v0}}, {manager}->getCameraIdList()[Ljava/lang/String;",
                 f"    invoke-static {{v0}}, {COMPATIBILITY}->publicCameraIds({manager})[Ljava/lang/String;",
                 ".method public final a()Ljava/util/List;")

    # Select an exposed camera of the requested facing before the app builds
    # stream configs and request metadata for the camera ID.
    facing_match = "    if-ne v2, p1, :cond_0"
    replace_once(primary / "vac.smali", facing_match, facing_match + (
        "\n\n    move-object v2, v1\n"
        "    check-cast v2, Lvkq;\n"
        "    iget-object v2, v2, Lvkq;->a:Ljava/lang/String;\n"
        f"    invoke-static {{v2}}, {COMPATIBILITY}->availableCameraForFacing(Ljava/lang/String;)Ljava/lang/String;\n"
        "    move-result-object v3\n"
        "    if-eq v2, v3, :camera_id_selected\n"
        "    invoke-static {v3}, Lvkq;->b(Ljava/lang/String;)Lvkq;\n"
        "    move-result-object v1\n"
        "    :camera_id_selected"
    ), ".method public final e(Lvky;)Lvkq;")

    # The active Camera2 session supplies the quick stops. Pixel Camera still
    # sets the continuous zoom range for each mode.
    zoom_presets = "    iget-object v5, v0, Lkle;->F:Ljava/lang/String;"
    replace_once(primary / "kle.smali", zoom_presets, zoom_presets + (
        f"\n\n    invoke-static {{}}, {COMPATIBILITY}->useCameraZoomStops()Z\n"
        "    move-result v12\n"
        "    if-eqz v12, :zoom_stops_ready\n"
        "    iget-object v12, v0, Lkle;->m:Luvs;\n"
        "    invoke-interface {v12}, Luvs;->d()Ljava/lang/Object;\n"
        "    move-result-object v12\n"
        "    check-cast v12, Ljvp;\n"
        "    if-eqz v12, :zoom_stops_ready\n"
        "    iget-object v12, v12, Ljvp;->a:Lphq;\n"
        "    invoke-virtual {v12}, Lvkz;->k()Lvkq;\n"
        "    move-result-object v12\n"
        "    if-eqz v12, :zoom_stops_ready\n"
        "    iget-object v12, v12, Lvkq;->a:Ljava/lang/String;\n"
        f"    invoke-static {{v12}}, {COMPATIBILITY}->cameraZoomStops(Ljava/lang/String;)Ljava/lang/String;\n"
        "    move-result-object v12\n"
        "    if-eqz v12, :zoom_stops_ready\n"
        "    move-object v5, v12\n"
        "    :zoom_stops_ready"
    ), ".method public final f(Lkou;)V")

    # Manual lens selection uses this conversion in both directions. A
    # single-value input range maps to the start of the output range.
    scale = "    mul-float/2addr p0, v0\n\n    div-float/2addr p0, v1"
    replace_once(primary / "hml.smali", scale, (
        "    const/4 p2, 0x0\n\n"
        "    cmpl-float p2, v1, p2\n\n"
        "    if-nez p2, :zoom_range_has_width\n\n"
        "    return p1\n\n"
        "    :zoom_range_has_width\n" + scale
    ), ".method public static G(FLandroid/util/Range;Landroid/util/Range;)F")

    # Identify physical lenses consistently in sensor and per-frame metadata.
    role_lookup = "    :cond_2\n    invoke-interface {p0}, Lvkn;->v()Ljava/util/List;"
    replace_once(primary / "aais.smali", role_lookup, (
        "    :cond_2\n"
        "    if-nez v1, :stock_sensor_role\n\n"
        "    sget-object v7, Lvky;->b:Lvky;\n"
        "    if-ne v0, v7, :stock_sensor_role\n\n"
        "    invoke-interface {p0}, Lvkn;->k()Lvkq;\n"
        "    move-result-object v7\n"
        "    if-eqz v7, :stock_sensor_role\n\n"
        "    iget-object v7, v7, Lvkq;->a:Ljava/lang/String;\n"
        f"    invoke-static {{v7}}, {COMPATIBILITY}->isRearUltrawide(Ljava/lang/String;)Z\n"
        "    move-result v7\n"
        "    if-eqz v7, :stock_sensor_role\n\n"
        "    sget-object v7, Laaew;->o:Laaew;\n"
        "    return-object v7\n\n"
        "    :stock_sensor_role\n"
        "    invoke-interface {p0}, Lvkn;->v()Ljava/util/List;"
    ), ".method public static r(Lvkn;Lvpd;)Laaew;")


def patch_optional_pixel_paths(decoded):
    primary = decoded / "smali"
    flags = decoded / "smali_classes2/ksv.smali"
    flag_name = "    iget-object v0, p1, Lkqg;->a:Ljava/lang/String;"
    for method in ("n", "u"):
        replace_once(flags, flag_name, flag_name + (
            f"\n\n    invoke-static {{v0}}, {COMPATIBILITY}->rejectCameraFlag(Ljava/lang/String;)Z\n"
            "    move-result v1\n"
            "    if-eqz v1, :stock_camera_flag\n"
            "    const/4 v0, 0x0\n"
            "    return v0\n"
            "    :stock_camera_flag"
        ), f".method public final {method}(Lkqi;)Z")

    # Result readers also access the optional vendor tag independently.
    result_key = "Lphr;->f:Landroid/hardware/camera2/CaptureResult$Key;"
    for filename, register, missing_label in (
        ("iio.smali", "v8", "cond_10"), ("qsz.smali", "v2", "cond_f"),
    ):
        access = f"    sget-object {register}, {result_key}"
        replace_once(primary / filename, access, (
            f"    invoke-static {{}}, {COMPATIBILITY}->useEisRegion()Z\n"
            f"    move-result {register}\n"
            f"    if-eqz {register}, :{missing_label}\n\n" + access
        ))

    # This MIME selector is shared by Motion Photo prewarm and recording.
    hevc = '    const-string p0, "video/hevc"'
    replace_once(primary / "xct.smali", hevc, hevc + (
        f"\n\n    invoke-static {{p0}}, {COMPATIBILITY}->motionVideoMime(Ljava/lang/String;)Ljava/lang/String;\n"
        "    move-result-object p0"
    ), ".method public final b()Ljava/lang/String;")

    # The native FaceBeautification constructor has a basic retouch path.
    # Bits 0x2 and 0x4 select the AION-dependent deblur and widening backend.
    features = "    iput p4, p0, Llxm;->b:I"
    replace_once(decoded / "smali_classes2/lxm.smali", features, (
        f"    invoke-static {{p4}}, {COMPATIBILITY}->faceRetouchFeatures(I)I\n"
        "    move-result p4\n\n" + features
    ), ".method public constructor <init>(Lvop;Lpju;Ljava/util/concurrent/Executor;ILksv;)V")

    # Pixel Camera's existing OIS v2 implementation consumes OisSample[].
    # Select it per rear camera where the standard key is advertised.
    facing = "    invoke-interface {v0}, Lvkn;->m()Lvky;"
    replace_once(primary / "msb.smali", facing, (
        "    invoke-interface {v0}, Lvkn;->k()Lvkq;\n"
        "    move-result-object v1\n"
        "    if-eqz v1, :stock_ois_version\n"
        "    iget-object v1, v1, Lvkq;->a:Ljava/lang/String;\n"
        f"    invoke-static {{v1}}, {COMPATIBILITY}->oisVersion(Ljava/lang/String;)Ljava/lang/Integer;\n"
        "    move-result-object v1\n"
        "    if-eqz v1, :stock_ois_version\n"
        "    return-object v1\n\n"
        "    :stock_ois_version\n" + facing
    ), ".method public final synthetic a()Ljava/lang/Object;")


def patch_default_look_menu(decoded):
    primary = decoded / "smali"
    secondary = decoded / "smali_classes2"
    manager = secondary / "raf.smali"
    default_looks = "    invoke-static {}, Lqwn;->g()Lyuu;\n\n    move-result-object v0"
    replace_once(manager, default_looks, default_looks + (
        f"\n\n    invoke-static {{v0}}, {HELPER}->appendCustomLooksToImmutableList(Lyuu;)Lyuu;\n"
        "    move-result-object v0"
    ), ".method public final d(Lqym;Lqym;Ltfc;)Lrax;")

    # Append a UI-only action to the dropdown rows. It never enters Raf's
    # selectable or persisted Look lists.
    menu = secondary / "rie.smali"
    build_rows = "    :cond_0\n    invoke-static {v5}, Lzek;->ac(Ljava/util/Collection;)Lyuu;"
    replace_once(menu, build_rows, (
        "    :cond_0\n"
        "    invoke-interface {v5}, Ljava/util/List;->size()I\n"
        "    move-result v4\n"
        "    const/4 v10, 0x1\n"
        "    if-le v4, v10, :look_rows_ready\n"
        "    new-instance v4, Lrbh;\n"
        "    sget-object v8, Lqya;->a:Lqya;\n"
        "    const/4 v10, -0x1\n"
        "    invoke-direct {v4, v8, v10}, Lrbh;-><init>(Lqym;I)V\n"
        "    invoke-interface {v5, v4}, Ljava/util/Collection;->add(Ljava/lang/Object;)Z\n\n"
        "    :look_rows_ready\n"
        "    invoke-static {v5}, Lzek;->ac(Ljava/util/Collection;)Lyuu;"
    ), ".method public final c(Lrax;)Lrbb;")
    label = "    iget-object v0, p0, Lrbh;->a:Lqym;"
    replace_once(primary / "rji.smali", label, (
        "    iget v0, p0, Lrbh;->b:I\n"
        "    if-ltz v0, :add_look_label\n"
        + label + "\n"
    ), ".method public static final z(Lrbh;Lbza;)Ljava/lang/String;")
    replace_once(primary / "rji.smali", "    return-object p0", (
        "    return-object p0\n\n"
        "    :add_look_label\n"
        '    const-string v0, "+ Add look"\n'
        "    return-object v0"
    ), ".method public static final z(Lrbh;Lbza;)Ljava/lang/String;")

    action = "    :pswitch_9\n    check-cast p1, Lrbh;"
    replace_once(secondary / "qvb.smali", action, action + (
        "\n\n    iget v0, p1, Lrbh;->b:I\n"
        "    if-gez v0, :select_default_look\n"
        f"    invoke-static {{}}, {HELPER}->getApplicationContext()Landroid/content/Context;\n"
        "    move-result-object v0\n"
        f"    invoke-static {{v0}}, L{HELPER_PACKAGE}/TomteLutActivity;->launchFromLooks(Landroid/content/Context;)V\n"
        "    sget-object v0, Ladtr;->a:Ladtr;\n"
        "    return-object v0\n\n"
        "    :select_default_look"
    ), ".method public final a(Ljava/lang/Object;)Ljava/lang/Object;")
    settings = decoded / "smali_classes3" / HELPER_PACKAGE / "TomteCameraSettings.smali"
    replace_once(settings, (
        f"    invoke-static {{v6}}, {HELPER}->addLutManagerPreference(Landroidx/preference/PreferenceCategory;)V\n\n"
    ), "")


def patch_recipe_capture(decoded):
    patch_default_look_menu(decoded)
    patch_opencl_prewarming(decoded)
    patch_logical_camera_resolution(decoded)
    patch_hybrid_ae_support(decoded)
    patch_manual_white_balance_keys(decoded)
    patch_fairphone_stream_limits(decoded)
    patch_slow_motion_profile(decoded)
    patch_video_session_requests(decoded)
    patch_bayer_stream_format(decoded)
    patch_accessibility_actions(decoded)
    patch_back_gesture_time(decoded)
    patch_camera_topology(decoded)
    patch_optional_pixel_paths(decoded)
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


def compile_looks(decoded, java, d8, android_jar, apktool, javac=None, extra_sources=()):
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
            *sorted((sources / "recipes").glob("*.java")), *extra_sources,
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
