.method private patchRecipeIso(Lj$/util/Optional;Lvpd;)Lj$/util/Optional;
    .locals 4

    if-eqz p2, :stock

    sget v0, Lcom/google/android/patch/cameralooks/TomteInitHelper;->sCurrentModeOrdinal:I
    const/4 v1, 0x1
    if-ne v0, v1, :stock

    sget v1, Lcom/google/android/patch/cameralooks/TomteInitHelper;->sSelectedLookId:I
    const/16 v2, 0x64
    if-lt v1, v2, :stock

    :try_start_0
    iget-object v2, p0, Lmwt;->d:Lcom/google/googlex/gcam/hdrplus/NativeMetadataConverter;
    invoke-virtual {v2, p2}, Laais;->i(Lvpd;)Lvkn;
    move-result-object v2

    sget-object v3, Landroid/hardware/camera2/CameraCharacteristics;->SENSOR_INFO_SENSITIVITY_RANGE:Landroid/hardware/camera2/CameraCharacteristics$Key;
    invoke-interface {v2, v3}, Lvkn;->n(Landroid/hardware/camera2/CameraCharacteristics$Key;)Ljava/lang/Object;
    move-result-object v2
    check-cast v2, Landroid/util/Range;

    invoke-static {v1, v0, v2}, Lcom/google/android/patch/cameralooks/FujiCapture;->fixedIso(IILandroid/util/Range;)I
    move-result v2
    if-lez v2, :stock

    invoke-static {v2}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
    move-result-object v2
    invoke-static {v2}, Lj$/util/Optional;->of(Ljava/lang/Object;)Lj$/util/Optional;
    move-result-object v2
    return-object v2
    :try_end_0
    .catch Ljava/lang/RuntimeException; {:try_start_0 .. :try_end_0} :catch_0

    :catch_0
    move-exception v2

    :stock
    return-object p1
.end method

.method private static patchRecipeWhiteBalance(Lj$/util/Optional;)Lj$/util/Optional;
    .locals 2

    sget v0, Lcom/google/android/patch/cameralooks/TomteInitHelper;->sSelectedLookId:I
    sget v1, Lcom/google/android/patch/cameralooks/TomteInitHelper;->sCurrentModeOrdinal:I
    invoke-static {v0, v1}, Lcom/google/android/patch/cameralooks/FujiCapture;->whiteBalance(II)F
    move-result v0

    invoke-static {v0}, Ljava/lang/Float;->isNaN(F)Z
    move-result v1
    if-nez v1, :stock

    invoke-static {v0}, Ljava/lang/Float;->valueOf(F)Ljava/lang/Float;
    move-result-object v1
    invoke-static {v1}, Lj$/util/Optional;->of(Ljava/lang/Object;)Lj$/util/Optional;
    move-result-object p0

    :stock
    return-object p0
.end method

.method private patchRecipeShutter(Lj$/util/Optional;Lvpd;)Lj$/util/Optional;
    .locals 5

    if-eqz p2, :stock

    sget v0, Lcom/google/android/patch/cameralooks/TomteInitHelper;->sCurrentModeOrdinal:I
    const/4 v1, 0x1
    if-ne v0, v1, :stock

    sget v1, Lcom/google/android/patch/cameralooks/TomteInitHelper;->sSelectedLookId:I
    const/16 v2, 0x64
    if-lt v1, v2, :stock

    :try_start_0
    iget-object v2, p0, Lmwt;->d:Lcom/google/googlex/gcam/hdrplus/NativeMetadataConverter;
    invoke-virtual {v2, p2}, Laais;->i(Lvpd;)Lvkn;
    move-result-object v2

    sget-object v3, Landroid/hardware/camera2/CameraCharacteristics;->SENSOR_INFO_EXPOSURE_TIME_RANGE:Landroid/hardware/camera2/CameraCharacteristics$Key;
    invoke-interface {v2, v3}, Lvkn;->n(Landroid/hardware/camera2/CameraCharacteristics$Key;)Ljava/lang/Object;
    move-result-object v2
    check-cast v2, Landroid/util/Range;

    invoke-static {v1, v0, v2}, Lcom/google/android/patch/cameralooks/FujiCapture;->fixedShutter(IILandroid/util/Range;)J
    move-result-wide v2
    const-wide/16 v0, 0x0
    cmp-long v4, v2, v0
    if-lez v4, :stock

    invoke-static {v2, v3}, Ljava/lang/Long;->valueOf(J)Ljava/lang/Long;
    move-result-object v2
    invoke-static {v2}, Lj$/util/Optional;->of(Ljava/lang/Object;)Lj$/util/Optional;
    move-result-object v2
    return-object v2
    :try_end_0
    .catch Ljava/lang/RuntimeException; {:try_start_0 .. :try_end_0} :catch_0

    :catch_0
    move-exception v2

    :stock
    return-object p1
.end method
