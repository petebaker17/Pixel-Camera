"""Add capture preferences to the version-matched 11.3 Custom Looks patch."""

import re
from pathlib import Path
from shutil import copyfile

from port_113_features import HELPER_PACKAGE, replace_once
from port_113_settings import CATEGORY, GROUP, PREF, SETTINGS, add_list, add_switch

HERE = Path(__file__).resolve().parent
OPTIONS = f"L{HELPER_PACKAGE}/TomteCaptureOptions;"
LOCAL = f"    invoke-static {{}}, {OPTIONS}->isLocalMagicCapture()Z\n"


def patch_capture_options(decoded):
    # Adapt the GCamVBoost local scheduling and retry patch to 11.3. The
    # Looks build retains its own camera device and prefilter initialization.
    settings = decoded / "smali_classes2/nav.smali"
    replace_once(settings, ".field private final c:Z", (
        ".field private final c:Z\n\n.field private final patchLocalCapture:Z"
    ))
    constructor = ".method public constructor <init>(ZZZ)V"
    replace_once(settings, "    .locals 0", "    .locals 1", constructor)
    anchor = "    invoke-direct {p0}, Ljava/lang/Object;-><init>()V"
    replace_once(settings, anchor, anchor + "\n\n" + LOCAL + (
        "    move-result v0\n"
        "    iput-boolean v0, p0, Lnav;->patchLocalCapture:Z\n"
        "    if-eqz v0, :original_options\n"
        "    const/4 p1, 0x0\n"  # Magic Capture Video Boost
        "    const/4 p2, 0x0\n"  # Magic Capture Auto edit
        "    :original_options"
    ), constructor)
    equality = ".method public final equals(Ljava/lang/Object;)Z"
    cast = "    check-cast p1, Lnav;"
    replace_once(settings, cast, cast + (
        "\n\n    iget-boolean v1, p0, Lnav;->patchLocalCapture:Z\n"
        "    iget-boolean v3, p1, Lnav;->patchLocalCapture:Z\n"
        "    if-ne v1, v3, :cond_0"
    ), equality)
    hash_code = ".method public final hashCode()I"
    replace_once(settings, "    .locals 2", (
        "    .locals 3\n\n    iget-boolean v2, p0, Lnav;->patchLocalCapture:Z"
    ), hash_code)
    replace_once(settings, "    return v0", "    add-int/2addr v0, v2\n\n    return v0", hash_code)
    with settings.open("a", encoding="utf-8") as file:
        file.write("""
.method public final allowCloudSelection(Z)Z
    .locals 1

    iget-boolean v0, p0, Lnav;->patchLocalCapture:Z
    if-eqz v0, :original
    const/4 p1, 0x0

    :original
    return p1
.end method
""")

    # lqf already has a local-only branch that saves the best on-device and
    # manually selected frames and schedules the original video cleanup.
    schedule = decoded / "smali_classes2/lqf.smali"
    gate = "    if-eqz v12, :cond_16"
    replace_once(schedule, gate, (
        "    invoke-virtual {v4, v12}, Lnav;->allowCloudSelection(Z)Z\n"
        "    move-result v12\n\n" + gate
    ), ".method public final fl(Ljava/lang/Object;)Ljava/lang/Object;")

    worker = decoded / "smali_classes2/llx.smali"
    # A fresh worker can read the saved switch even when the camera UI is closed.
    anchor = ("    invoke-interface {v0}, Llfe;->i()I\n\n"
              "    move-result v0")
    replace_once(worker, anchor, anchor + (
        "\n\n    iget-object v3, v2, Lgqz;->a:Landroid/content/Context;\n"
        f"    invoke-static {{v3, v0}}, {OPTIONS}->geminiRetryBudget(Landroid/content/Context;I)I\n"
        "    move-result v0"
    ), ".method public final fl(Ljava/lang/Object;)Ljava/lang/Object;")

    # Local recordings need no permission to send frames. Leave the actual
    # cloud consent preference untouched for anyone who switches back.
    consent = decoded / "smali_classes2/lev.smali"
    anchor = "    sget-object v4, Lrgo;->F:Lrhc;"
    replace_once(consent, anchor, (
        LOCAL + "    move-result v4\n"
        "    if-nez v4, :cond_0\n\n" + anchor
    ), ".method protected final hw()V")

    patch_video_boost_startup(decoded)
    add_settings_rows(decoded)


def patch_video_boost_startup(decoded):
    # The upstream Looks patch already persists explicit Video Boost changes.
    # Apply the startup choice in the ordinary Video module, keeping its
    # eligibility, Storage Saver and Locked Folder checks for turning Boost on.
    video = decoded / "smali_classes2/oxy.smali"
    signature = ".method private final restoreVideoBoost()V"
    code = video.read_text(encoding="utf-8").split(signature, 1)[1].split(".end method", 1)[0]
    match = re.search(
        r"(sget-object v1, Lrgo;->tomteVideoBoost:Lrhc;[\s\S]+?move-result v1\n\n?)"
        r"(    if-eqz v1, (:\w+))", code,
    )
    if match is None:
        raise ValueError("Could not find the saved Video Boost restore gate")
    prefix, original, done = match.groups()
    replace_once(video, prefix + original, prefix + (
        f"    invoke-static {{v1}}, {OPTIONS}->videoBoostStartup(Z)I\n"
        "    move-result v1\n"
        f"    if-ltz v1, {done}\n"
        "    if-nez v1, :startup_video_boost_on\n"
        "    iget-object v0, p0, Loxy;->H:Luwc;\n"
        "    sget-object v1, Ljava/lang/Boolean;->FALSE:Ljava/lang/Boolean;\n"
        "    invoke-interface {v0, v1}, Luwc;->a(Ljava/lang/Object;)V\n"
        f"    goto {done}\n"
        "    :startup_video_boost_on"
    ), signature)


def add_settings_rows(decoded):
    helpers = decoded / "smali_classes3" / HELPER_PACKAGE
    copyfile(HERE / "capture_options_113.smali", helpers / "TomteCaptureOptions.smali")
    settings = helpers / "TomteCameraSettings.smali"
    signature = f".method public static addPreferences({GROUP})V"
    # The existing fragment has built both categories by the end of this call.
    text = settings.read_text(encoding="utf-8")
    start = text.index(signature)
    end = text.index(".end method", start)
    body = text[start:end]
    anchor = "    return-void"
    offset = body.rindex(anchor)
    text = text[:start + offset] + (
        f"    invoke-static {{p0}}, {SETTINGS}->addCaptureOptions({GROUP})V\n\n"
    ) + text[start + offset:]
    settings.write_text(text, encoding="utf-8")

    def find_category(key, skip):
        return (
            f'    const-string v2, "{key}"\n'
            f"    invoke-virtual {{p0, v2}}, {GROUP}->l(Ljava/lang/CharSequence;){PREF}\n"
            "    move-result-object v6\n"
            f"    instance-of v2, v6, {CATEGORY}\n"
            f"    if-eqz v2, :{skip}\n"
            f"    check-cast v6, {CATEGORY}\n"
        )

    with settings.open("a", encoding="utf-8") as file:
        file.write(
            f"\n.method private static addCaptureOptions({GROUP})V\n"
            "    .locals 7\n"
            f"    iget-object v0, p0, {PREF}->j:Landroid/content/Context;\n"
            + find_category("pref_category_comice", "video")
            + add_switch(
                "pref_camera_comice_local_only", "Keep Magic Capture on device",
                "For new captures, save the video and locally picked photos. Turns off cloud selection, Video Boost and Auto edit in Magic Capture.",
                "camera", False,
            )
            + "    :video\n"
            + find_category("pref_category_advanced_video", "done")
            + add_list(
                "pref_camera_video_boost_startup", "Video Boost on launch", "video",
                ("Remember last setting", "Always on", "Always off"),
                ("remember", "on", "off"),
                ("Restore the last Video Boost choice", "Start with Video Boost on when available",
                 "Start with Video Boost off"),
            )
            + "    :done\n    return-void\n.end method\n"
        )
