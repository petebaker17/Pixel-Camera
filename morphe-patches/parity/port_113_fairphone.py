"""Enable a Fairphone 5 trial on the existing Pixel Camera 11.3 build."""

from pathlib import Path

from port_113_features import HELPER, HELPER_PACKAGE, replace_once


FAIRPHONE_SOURCE = Path(__file__).resolve().parents[2] / "java_patches" / "fairphone" / "Fairphone5.java"
FAIRPHONE = f"L{HELPER_PACKAGE}/Fairphone5;"
CAMERA_REQUEST_KEY = "Landroid/hardware/camera2/CaptureRequest$Key;"
ADDITIONAL_RESULTS = (
    "    sget-object p0, Landroid/hardware/camera2/CaptureRequest;"
    f"->LOGICAL_MULTI_CAMERA_ADDITIONAL_RESULTS:{CAMERA_REQUEST_KEY}"
)
GET_ADDITIONAL_RESULTS = (
    f"    invoke-static {{}}, {HELPER}->getAdditionalCameraResultsKey(){CAMERA_REQUEST_KEY}\n"
    "\n    move-result-object p0"
)


def patch_fairphone_5(decoded):
    primary = decoded / "smali"
    secondary = decoded / "smali_classes2"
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
        f"\n\n    invoke-static/range {{v2 .. v2}}, {FAIRPHONE}->logCamera("
        "Landroid/hardware/camera2/CameraCharacteristics;)V"
    ))

    # The optional API 37 request key doesn't exist on Android 15. Use the
    # upstream helper's version guard and skip this request on FP5's camera HAL.
    helper = decoded / "smali_classes3" / HELPER_PACKAGE / "TomteInitHelper.smali"
    sdk_check = "    sget v0, Landroid/os/Build$VERSION;->SDK_INT:I"
    replace_once(helper, sdk_check, (
        f"    invoke-static {{}}, {FAIRPHONE}->isFairphone5()Z\n"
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
        f"\n\n    invoke-static {{}}, {FAIRPHONE}->isFairphone5()Z\n"
        "\n    move-result v1\n"
        "\n    if-nez v1, :cond_2d"
    ))
