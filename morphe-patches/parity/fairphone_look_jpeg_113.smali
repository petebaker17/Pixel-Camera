# Keep the HDR+ source alive until the processed JPEG has been checked.
.method public static patchEncodeLookRgb(@RGB@@OPTIONS@Laaeb;@METADATA@FFFILjava/lang/String;)[B
    .locals 16

    move-object/from16 v0, p0
    move-object/from16 v2, p2
    move-object/from16 v3, p3
    invoke-static {v3}, @HELPER@->captureLookState(@METADATA@)[F
    move-result-object v4
    move-object/from16 v11, p8
    invoke-static {v11, v4}, @DIAGNOSTICS@->startRgbTrace(Ljava/lang/String;[F)I
    move-result v6

    invoke-static {v3}, @HELPER@->photoTimestampCaption(@METADATA@)Ljava/lang/String;
    move-result-object v5
    const/16 v10, 0x8
    aget v13, v4, v10
    const/16 v10, 0x9
    aget v14, v4, v10

    if-nez v5, :prepare_copy
    const/high16 v10, 0x3f800000
    cmpl-float v10, v13, v10
    if-nez v10, :prepare_copy
    const/4 v10, 0x0
    cmpl-float v10, v14, v10
    if-gtz v10, :prepare_copy
    invoke-static {v4}, @HELPER@->needsCaptureGrade([F)Z
    move-result v10
    if-nez v10, :prepare_copy
    invoke-static {v4}, @HELPER@->hasCustomPhotoDenoise([F)Z
    move-result v10
    if-eqz v10, :encode_source

    :prepare_copy
    const/4 v7, 0x0
    const/4 v8, 0x0
    const/4 v9, 0x0
    const/4 v12, 0x0
    const-string v11, "source-rgb"
    invoke-static {v6, v11, v0, v2}, @HELPER@->patchProbeLookRgb(ILjava/lang/String;@RGB@Laaeb;)V

    :try_start_look
    const-string v11, "copy-rgb"
    invoke-virtual {v0}, @RGB@->d()I
    move-result v3
    invoke-virtual {v0}, @RGB@->c()I
    move-result v10
    invoke-virtual {v0}, @RGB@->b()I
    move-result v15
    new-instance v12, @IMAGE@
    invoke-direct {v12, v3, v10, v15}, @IMAGE@-><init>(III)V
    move-object v7, v12
    const/4 v12, 0x0

    invoke-virtual {v7}, @IMAGE@->g()@WRITE_VIEW@
    move-result-object v8
    sget-object v10, Laaeb;->b:Laaeb;
    invoke-static {v0, v10, v8}, @RESAMPLE@->patchRotateRgb(@RGB@Laaeb;@WRITE_VIEW@)Z
    move-result v10
    if-eqz v10, :release_copy
    invoke-virtual {v7}, @IMAGE@->f()@RGB@
    move-result-object v9
    invoke-static {v6, v11, v9, v2}, @HELPER@->patchProbeLookRgb(ILjava/lang/String;@RGB@Laaeb;)V

    const-string v11, "graded-rgb"
    invoke-static {v9, v4}, @HELPER@->gradeCapturedRgb(@RGB@[F)V
    invoke-static {v6, v11, v9, v2}, @HELPER@->patchProbeLookRgb(ILjava/lang/String;@RGB@Laaeb;)V

    const-string v11, "finished-rgb"
    invoke-static {v9, v13, v14, v4}, @HELPER@->finishJpegRgb(@RGB@FF[F)V
    if-eqz v5, :probe_finished
    move-object/from16 v3, p3
    invoke-static {v2, v3}, @HELPER@->photoTimestampOrientation(Laaeb;@METADATA@)I
    move-result v15
    invoke-static {v9, v15, v5}, @HELPER@->stampJpegRgb(@RGB@ILjava/lang/String;)V
    :probe_finished
    invoke-static {v6, v11, v9, v2}, @HELPER@->patchProbeLookRgb(ILjava/lang/String;@RGB@Laaeb;)V

    const-string v11, "look-encoded"
    move-object/from16 p0, v9
    invoke-static/range {p0 .. p7}, @HELPER@->patchEncodeRgbWithControls(@RGB@@OPTIONS@Laaeb;@METADATA@FFFI)[B
    move-result-object v12
    invoke-static {v6, v11, v12}, @DIAGNOSTICS@->rgbStage(ILjava/lang/String;[B)V
    :try_end_look
    .catch Ljava/lang/RuntimeException; {:try_start_look .. :try_end_look} :look_exception
    .catch Ljava/lang/OutOfMemoryError; {:try_start_look .. :try_end_look} :look_exception
    goto :release_copy

    :look_exception
    move-exception v10
    const/4 v12, 0x0
    invoke-static {v6, v11, v10}, @DIAGNOSTICS@->rgbError(ILjava/lang/String;Ljava/lang/Throwable;)V

    :release_copy
    if-eqz v9, :release_write
    invoke-virtual {v9}, @RGB@->h()V
    :release_write
    if-eqz v8, :release_image
    invoke-virtual {v8}, @WRITE_VIEW@->c()V
    :release_image
    if-eqz v7, :check_result
    invoke-virtual {v7}, @IMAGE@->h()V

    :check_result
    if-eqz v12, :copy_failed
    array-length v10, v12
    if-eqz v10, :copy_failed
    invoke-static {v12}, @DIAGNOSTICS@->isBlackLookCopy([B)Z
    move-result v10
    if-eqz v10, :use_look

    # A genuinely dark photo can produce a black grade and a black source.
    # Keep the requested grade unless the stock encoder recovers visible data.
    :try_start_recovery
    move-object/from16 p0, v0
    invoke-static/range {p0 .. p7}, @HELPER@->patchEncodeRgbWithControls(@RGB@@OPTIONS@Laaeb;@METADATA@FFFI)[B
    move-result-object v10
    const-string v11, "source-recovery"
    invoke-static {v6, v11, v10}, @DIAGNOSTICS@->rgbStage(ILjava/lang/String;[B)V
    invoke-static {v10}, @DIAGNOSTICS@->hasVisibleOriginal([B)Z
    move-result v11
    if-eqz v11, :use_look
    return-object v10
    :try_end_recovery
    .catch Ljava/lang/RuntimeException; {:try_start_recovery .. :try_end_recovery} :recovery_exception
    .catch Ljava/lang/OutOfMemoryError; {:try_start_recovery .. :try_end_recovery} :recovery_exception

    :recovery_exception
    move-exception v10
    const-string v11, "source-recovery"
    invoke-static {v6, v11, v10}, @DIAGNOSTICS@->rgbError(ILjava/lang/String;Ljava/lang/Throwable;)V

    :use_look
    return-object v12

    :copy_failed
    invoke-static {}, @DIAGNOSTICS@->copyFailed()V
    :encode_source
    move-object/from16 p0, v0
    invoke-static/range {p0 .. p7}, @HELPER@->patchEncodeRgbWithControls(@RGB@@OPTIONS@Laaeb;@METADATA@FFFI)[B
    move-result-object v10
    const-string v11, "source-encoded"
    invoke-static {v6, v11, v10}, @DIAGNOSTICS@->rgbStage(ILjava/lang/String;[B)V
    return-object v10
.end method

.method public static patchProbeMergedRgb(I@IMAGE@)V
    .locals 4

    if-eqz p1, :done
    invoke-static {p0}, @DIAGNOSTICS@->startMergedTrace(I)I
    move-result v0
    if-eqz v0, :done
    const/4 v1, 0x0
    const-string v2, "merged-rgb"

    :try_start_merge_probe
    invoke-virtual {p1}, @IMAGE@->f()@RGB@
    move-result-object v1
    sget-object v3, Laaeb;->b:Laaeb;
    invoke-static {v0, v2, v1, v3}, @HELPER@->patchProbeLookRgb(ILjava/lang/String;@RGB@Laaeb;)V
    :try_end_merge_probe
    .catch Ljava/lang/RuntimeException; {:try_start_merge_probe .. :try_end_merge_probe} :merge_probe_exception
    .catch Ljava/lang/OutOfMemoryError; {:try_start_merge_probe .. :try_end_merge_probe} :merge_probe_exception
    goto :close_read_view

    :merge_probe_exception
    move-exception v3
    invoke-static {v0, v2, v3}, @DIAGNOSTICS@->rgbError(ILjava/lang/String;Ljava/lang/Throwable;)V

    :close_read_view
    if-eqz v1, :done
    invoke-virtual {v1}, @RGB@->h()V
    :done
    return-void
.end method

.method public static patchProbeBeforeRotation(@RGB@@METADATA@)V
    .locals 3

    invoke-static {p1}, @HELPER@->captureLookState(@METADATA@)[F
    move-result-object v0
    const-string v1, "sync-before-rotation"
    invoke-static {v1, v0}, @DIAGNOSTICS@->startRgbTrace(Ljava/lang/String;[F)I
    move-result v0
    if-eqz v0, :done
    const-string v1, "unrotated-rgb"
    sget-object v2, Laaeb;->b:Laaeb;
    invoke-static {v0, v1, p0, v2}, @HELPER@->patchProbeLookRgb(ILjava/lang/String;@RGB@Laaeb;)V
    :done
    return-void
.end method

.method private static patchEncodeRgbWithControls(@RGB@@OPTIONS@Laaeb;@METADATA@FFFI)[B
    .locals 9

    move-object/from16 v4, p0
    iget-wide v0, v4, @RGB@->a:J
    move-object/from16 v4, p1
    iget-wide v2, v4, @OPTIONS@->a:J
    move-object/from16 v4, p2
    iget v4, v4, Laaeb;->j:I
    move/from16 v5, p4
    move/from16 v6, p5
    move/from16 v7, p6
    move/from16 v8, p7
    invoke-static/range {v0 .. v8}, @JPEG@->encodeRgbToJpegAsByteArrayImpl(JJIFFFI)[B
    move-result-object v0
    return-object v0
.end method

# Use a separate set of stock encoding options so these diagnostic JPEGs
# cannot consume or alter metadata attached to the actual capture.
.method private static patchProbeLookRgb(ILjava/lang/String;@RGB@Laaeb;)V
    .locals 2

    if-eqz p0, :done
    const/4 v0, 0x0

    :try_start_probe
    if-eqz p2, :unmapped
    invoke-virtual {p2}, @RGB@->g()Laaev;
    move-result-object v1
    if-eqz v1, :unmapped
    new-instance v1, @OPTIONS@
    invoke-direct {v1}, @OPTIONS@-><init>()V
    move-object v0, v1
    invoke-static {p2, v0, p3}, @JPEG@->a(@RGB@@OPTIONS@Laaeb;)Lymt;
    move-result-object v1
    invoke-virtual {v1}, Lymt;->c()Ljava/lang/Object;
    move-result-object v1
    check-cast v1, [B
    invoke-static {p0, p1, v1}, @DIAGNOSTICS@->rgbStage(ILjava/lang/String;[B)V
    :try_end_probe
    .catch Ljava/lang/RuntimeException; {:try_start_probe .. :try_end_probe} :probe_exception
    .catch Ljava/lang/OutOfMemoryError; {:try_start_probe .. :try_end_probe} :probe_exception
    goto :close_options

    :unmapped
    invoke-static {p0, p1}, @DIAGNOSTICS@->rgbUnmapped(ILjava/lang/String;)V
    return-void

    :probe_exception
    move-exception v1
    invoke-static {p0, p1, v1}, @DIAGNOSTICS@->rgbError(ILjava/lang/String;Ljava/lang/Throwable;)V

    :close_options
    if-eqz v0, :done
    invoke-virtual {v0}, @OPTIONS@->a()V

    :done
    return-void
.end method
