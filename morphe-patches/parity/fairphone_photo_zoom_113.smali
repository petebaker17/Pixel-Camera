.method private final patchPhotoZoom()@PHOTO_ZOOM@
    .locals 2

    iget-object v0, p0, Lknd;->h:Luvs;
    invoke-interface {v0}, Luvs;->d()Ljava/lang/Object;
    move-result-object v0
    sget-object v1, Ltfc;->b:Ltfc;
    if-ne v0, v1, :stock

    iget-object v0, p0, Lknd;->i:Luvs;
    invoke-interface {v0}, Luvs;->d()Ljava/lang/Object;
    move-result-object v0
    check-cast v0, Ljvp;
    if-eqz v0, :rear_state
    invoke-virtual {v0}, Ljvp;->a()Lvky;
    move-result-object v0
    sget-object v1, Lvky;->b:Lvky;
    if-ne v0, v1, :stock

    :rear_state
    iget-object v0, p0, Lknd;->patchZoomCoordinator:Lkow;
    if-eqz v0, :stock
    iget-object v0, v0, Lkow;->patchPhotoZoom:Lcaw;
    invoke-interface {v0}, Lcaw;->a()Ljava/lang/Object;
    move-result-object v0
    check-cast v0, @PHOTO_ZOOM@
    return-object v0

    :stock
    const/4 v0, 0x0
    return-object v0
.end method

.method public final patchZoomLabels()Lcjh;
    .locals 5

    iget-object v0, p0, Lknd;->T:Lcjh;
    invoke-direct {p0}, Lknd;->patchPhotoZoom()@PHOTO_ZOOM@
    move-result-object v1
    if-eqz v1, :stock
    invoke-virtual {v0}, Lcjh;->a()I
    move-result v2
    if-eqz v2, :stock

    new-instance v2, Lcjh;
    invoke-direct {v2}, Lcjh;-><init>()V
    iget-object p0, p0, Lknd;->A:Landroid/content/res/Resources;

    invoke-virtual {v1}, @PHOTO_ZOOM@->ultrawideRatio()F
    move-result v3
    invoke-static {v3}, Ljava/lang/Float;->valueOf(F)Ljava/lang/Float;
    move-result-object v3
    filled-new-array {v3}, [Ljava/lang/Object;
    move-result-object v3
    const v4, 0x7f130b07
    invoke-virtual {p0, v4, v3}, Landroid/content/res/Resources;->getString(I[Ljava/lang/Object;)Ljava/lang/String;
    move-result-object v3
    const v4, 0x7f130418
    invoke-virtual {p0, v4}, Landroid/content/res/Resources;->getString(I)Ljava/lang/String;
    move-result-object v4
    invoke-static {v2, v3, v4}, Lknd;->patchAddLensLabel(Lcjh;Ljava/lang/String;Ljava/lang/String;)V

    const/4 v0, 0x1
    invoke-static {v0}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
    move-result-object v0
    filled-new-array {v0}, [Ljava/lang/Object;
    move-result-object v0
    const v3, 0x7f130b08
    invoke-virtual {p0, v3, v0}, Landroid/content/res/Resources;->getString(I[Ljava/lang/Object;)Ljava/lang/String;
    move-result-object v0
    const v3, 0x7f13041a
    invoke-virtual {p0, v3}, Landroid/content/res/Resources;->getString(I)Ljava/lang/String;
    move-result-object v3
    invoke-static {v2, v0, v3}, Lknd;->patchAddLensLabel(Lcjh;Ljava/lang/String;Ljava/lang/String;)V
    const/4 v0, 0x2
    invoke-static {v0}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
    move-result-object v0
    filled-new-array {v0}, [Ljava/lang/Object;
    move-result-object v0
    const v3, 0x7f130b08
    invoke-virtual {p0, v3, v0}, Landroid/content/res/Resources;->getString(I[Ljava/lang/Object;)Ljava/lang/String;
    move-result-object v0
    invoke-static {v2, v0, v0}, Lknd;->patchAddLensLabel(Lcjh;Ljava/lang/String;Ljava/lang/String;)V
    return-object v2

    :stock
    return-object v0
.end method

.method private static patchAddLensLabel(Lcjh;Ljava/lang/String;Ljava/lang/String;)V
    .locals 1
    new-instance v0, Lkla;
    invoke-direct {v0, p1, p2}, Lkla;-><init>(Ljava/lang/String;Ljava/lang/String;)V
    invoke-virtual {p0, v0}, Lcjh;->add(Ljava/lang/Object;)Z
    return-void
.end method

.method public final patchZoomIndex()I
    .locals 2

    invoke-direct {p0}, Lknd;->patchPhotoZoom()@PHOTO_ZOOM@
    move-result-object v0
    if-eqz v0, :stock
    invoke-direct {p0}, Lknd;->patchCurrentZoom()F
    move-result v1
    invoke-virtual {v0, v1}, @PHOTO_ZOOM@->visibleIndex(F)I
    move-result v0
    return v0

    :stock
    invoke-virtual {p0}, Lknd;->e()I
    move-result v0
    return v0
.end method

.method private final patchCurrentZoom()F
    .locals 1
    iget-object v0, p0, Lknd;->l:Luwc;
    invoke-interface {v0}, Luwc;->d()Ljava/lang/Object;
    move-result-object v0
    check-cast v0, Ljava/lang/Number;
    invoke-virtual {v0}, Ljava/lang/Number;->floatValue()F
    move-result v0
    return v0
.end method

.method public final a(Ljava/lang/Object;)Ljava/lang/Object;
    .locals 7
    invoke-direct {p0}, Lknd;->patchPhotoZoom()@PHOTO_ZOOM@
    move-result-object v0
    if-eqz v0, :stock
    check-cast p1, Ljava/lang/Integer;
    invoke-virtual {p1}, Ljava/lang/Integer;->intValue()I
    move-result p1
    invoke-virtual {v0, p1}, @PHOTO_ZOOM@->stop(I)F
    move-result p1
    const/4 v1, 0x0
    cmpg-float v2, p1, v1
    if-lez v2, :handled
    invoke-static {v0, p1}, Lknd;->patchRouteVisibleZoom(@PHOTO_ZOOM@F)Z
    move-result v1
    if-nez v1, :handled

    invoke-virtual {v0, p1}, @PHOTO_ZOOM@->toLocal(F)F
    move-result v2
    invoke-direct {p0}, Lknd;->patchCurrentZoom()F
    move-result v1
    move-object v0, p0
    const/4 v3, 0x0
    const/4 v4, 0x0
    const/4 v5, 0x0
    const/16 v6, 0x3c
    invoke-static/range {v0 .. v6}, Lknd;->H(Lknd;FFILadwy;Ladxj;I)V

    :handled
    sget-object v0, Ladtr;->a:Ladtr;
    return-object v0

    :stock
    iget-object v0, p0, Lknd;->ad:Ladxj;
    invoke-interface {v0, p1}, Ladxj;->a(Ljava/lang/Object;)Ljava/lang/Object;
    move-result-object v0
    return-object v0
.end method

.method private static patchRouteVisibleZoom(@PHOTO_ZOOM@F)Z
    .locals 2
    const/high16 v0, 0x3f800000
    cmpg-float v0, p1, v0
    if-gez v0, :wide
    const/4 v0, 0x0
    goto :route
    :wide
    const/4 v0, 0x1
    :route
    xor-int/lit8 v0, v0, 0x1
    invoke-virtual {p0}, @PHOTO_ZOOM@->module()Ljava/lang/Object;
    move-result-object v1
    check-cast v1, Lord;
    invoke-virtual {v1, v0, p1}, Lord;->patchSwitchPhotoLens(ZF)Z
    move-result v1
    if-nez v1, :handled
    # A request across the boundary must stay off the current lens even
    # when the module is temporarily unable to open the other camera.
    invoke-virtual {p0}, @PHOTO_ZOOM@->ultrawide()Z
    move-result v1
    xor-int v0, v0, v1
    return v0
    :handled
    const/4 v0, 0x1
    return v0
.end method

.method public final patchSliderHandoff(F)Z
    .locals 2
    invoke-direct {p0}, Lknd;->patchPhotoZoom()@PHOTO_ZOOM@
    move-result-object v0
    if-eqz v0, :stock
    invoke-virtual {v0, p1}, @PHOTO_ZOOM@->toVisible(F)F
    move-result v1
    invoke-static {v0, v1}, Lknd;->patchRouteVisibleZoom(@PHOTO_ZOOM@F)Z
    move-result v0
    return v0
    :stock
    const/4 v0, 0x0
    return v0
.end method

.method public final patchHandlePhotoPinch(Lkmz;F)Z
    .locals 4
    invoke-direct {p0}, Lknd;->patchPhotoZoom()@PHOTO_ZOOM@
    move-result-object v0
    if-eqz v0, :stock
    iget v1, p1, Lkmz;->a:F
    iget-object v2, p1, Lkmz;->patchPinchCamera:@PHOTO_ZOOM@
    if-eq v0, v2, :scaled
    if-nez v2, :rebase
    invoke-direct {p0}, Lknd;->patchCurrentZoom()F
    move-result v1
    goto :scaled
    :rebase
    invoke-virtual {v2, v1}, @PHOTO_ZOOM@->toVisible(F)F
    move-result v1
    invoke-virtual {v0, v1}, @PHOTO_ZOOM@->toLocal(F)F
    move-result v1
    :scaled
    iput-object v0, p1, Lkmz;->patchPinchCamera:@PHOTO_ZOOM@
    invoke-virtual {v0, v1, p2}, @PHOTO_ZOOM@->pinch(FF)F
    move-result v1
    iput v1, p1, Lkmz;->a:F
    invoke-virtual {p0, v1}, Lknd;->patchSliderHandoff(F)Z
    move-result v2
    if-nez v2, :handled
    invoke-virtual {p0}, Lknd;->i()Ltbi;
    move-result-object v2
    if-eqz v2, :handled
    const/4 v2, 0x0
    sget-object v3, Ltcl;->f:Ltcl;
    invoke-virtual {p0, v1, v2, v3}, Lknd;->x(FLjava/lang/Float;Ltcl;)V
    :handled
    const/4 v0, 0x1
    return v0
    :stock
    const/4 v0, 0x0
    return v0
.end method

.method public final patchBeginPhotoPinch(Lkmz;)V
    .locals 1
    invoke-direct {p0}, Lknd;->patchPhotoZoom()@PHOTO_ZOOM@
    move-result-object v0
    iput-object v0, p1, Lkmz;->patchPinchCamera:@PHOTO_ZOOM@
    return-void
.end method

.method public final patchSliderMin(F)F
    .locals 1
    invoke-direct {p0}, Lknd;->patchPhotoZoom()@PHOTO_ZOOM@
    move-result-object v0
    if-eqz v0, :done
    invoke-virtual {v0}, @PHOTO_ZOOM@->localMin()F
    move-result p1
    :done
    return p1
.end method

.method public final patchSliderMax(F)F
    .locals 1
    invoke-direct {p0}, Lknd;->patchPhotoZoom()@PHOTO_ZOOM@
    move-result-object v0
    if-eqz v0, :done
    invoke-virtual {v0}, @PHOTO_ZOOM@->localMax()F
    move-result p1
    :done
    return p1
.end method

.method private final patchSliderStops(Ljava/util/List;)Ljava/util/List;
    .locals 1
    invoke-direct {p0}, Lknd;->patchPhotoZoom()@PHOTO_ZOOM@
    move-result-object v0
    if-eqz v0, :done
    invoke-virtual {v0}, @PHOTO_ZOOM@->localStops()Ljava/util/List;
    move-result-object p1
    :done
    return-object p1
.end method

.method public final patchRestorePhotoZoom()V
    .locals 5
    invoke-direct {p0}, Lknd;->patchPhotoZoom()@PHOTO_ZOOM@
    move-result-object v0
    if-eqz v0, :done
    invoke-virtual {p0}, Lknd;->i()Ltbi;
    move-result-object v1
    if-eqz v1, :done
    iget-object v1, p0, Lknd;->al:Lue;
    iget-object v1, v1, Lue;->d:Ljava/lang/Object;
    invoke-interface {v1}, Laejf;->c()Ljava/lang/Object;
    move-result-object v1
    check-cast v1, Lkli;
    if-eqz v1, :done
    iget v2, v1, Lkli;->d:F
    iget v3, v1, Lkli;->e:F
    iget-object v1, p0, Lknd;->l:Luwc;
    invoke-interface {v1}, Luwc;->d()Ljava/lang/Object;
    move-result-object v1
    check-cast v1, Ljava/lang/Number;
    invoke-virtual {v1}, Ljava/lang/Number;->floatValue()F
    move-result v1
    invoke-virtual {v0, v1, v2, v3}, @PHOTO_ZOOM@->takeInitialZoom(FFF)F
    move-result v2
    cmpl-float v4, v1, v2
    if-eqz v4, :done
    const/4 v1, 0x0
    sget-object v3, Ltcl;->f:Ltcl;
    invoke-virtual {p0, v2, v1, v3}, Lknd;->x(FLjava/lang/Float;Ltcl;)V

    :done
    return-void
.end method

.method private final patchZoomDisplayRatio(F)F
    .locals 1
    invoke-direct {p0}, Lknd;->patchPhotoZoom()@PHOTO_ZOOM@
    move-result-object v0
    if-eqz v0, :stock
    invoke-virtual {v0, p1}, @PHOTO_ZOOM@->toVisible(F)F
    move-result p1
    invoke-virtual {v0, p1}, @PHOTO_ZOOM@->limit(F)F
    move-result p1
    return p1
    :stock
    const/4 v0, 0x0
    return v0
.end method
