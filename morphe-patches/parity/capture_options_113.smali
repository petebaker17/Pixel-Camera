.class public final Lcom/google/android/patch/cameralooks/TomteCaptureOptions;
.super Ljava/lang/Object;

.method public static isLocalMagicCapture()Z
    .locals 1

    invoke-static {}, Lcom/google/android/patch/cameralooks/TomteInitHelper;->getApplicationContext()Landroid/content/Context;
    move-result-object v0

    invoke-static {v0}, Lcom/google/android/patch/cameralooks/TomteCaptureOptions;->isLocalMagicCapture(Landroid/content/Context;)Z
    move-result v0
    return v0
.end method

.method private static isLocalMagicCapture(Landroid/content/Context;)Z
    .locals 4

    const/4 v0, 0x0
    if-eqz p0, :disabled

    const-string v1, "pref_camera_comice_local_only"
    invoke-static {p0}, Landroid/preference/PreferenceManager;->getDefaultSharedPreferences(Landroid/content/Context;)Landroid/content/SharedPreferences;
    move-result-object v2

    invoke-interface {v2, v1}, Landroid/content/SharedPreferences;->contains(Ljava/lang/String;)Z
    move-result v3
    if-nez v3, :read

    invoke-virtual {p0}, Landroid/content/Context;->getPackageName()Ljava/lang/String;
    move-result-object v2
    const-string v3, "_preferences_camera"
    invoke-virtual {v2, v3}, Ljava/lang/String;->concat(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v2
    invoke-virtual {p0, v2, v0}, Landroid/content/Context;->getSharedPreferences(Ljava/lang/String;I)Landroid/content/SharedPreferences;
    move-result-object v2

    :read
    invoke-interface {v2, v1, v0}, Landroid/content/SharedPreferences;->getBoolean(Ljava/lang/String;Z)Z
    move-result v0

    :disabled
    return v0
.end method

.method public static geminiRetryBudget(Landroid/content/Context;I)I
    .locals 1

    invoke-static {p0}, Lcom/google/android/patch/cameralooks/TomteCaptureOptions;->isLocalMagicCapture(Landroid/content/Context;)Z
    move-result v0
    if-eqz v0, :stock

    # A nonnegative attempt count exceeds this budget, so the worker returns
    # its existing successful empty result and lets dependent local work finish.
    const/4 p1, -0x1

    :stock
    return p1
.end method

.method public static videoBoostStartup(Z)I
    .locals 2

    const-string v0, "pref_camera_video_boost_startup"
    invoke-static {v0}, Lcom/google/android/patch/cameralooks/TomteInitHelper;->getPrefEntry(Ljava/lang/String;)Ljava/lang/Object;
    move-result-object v0

    const-string v1, "on"
    invoke-virtual {v1, v0}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
    move-result v1
    if-nez v1, :enable

    const-string v1, "off"
    invoke-virtual {v1, v0}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
    move-result v1
    if-nez v1, :disable

    if-nez p0, :enable

    # Preserve the upstream path when there is no saved On choice.
    const/4 v0, -0x1
    return v0

    :disable
    const/4 v0, 0x0
    return v0

    :enable
    const/4 v0, 0x1
    return v0
.end method
