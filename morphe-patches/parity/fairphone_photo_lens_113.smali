.method public final patchSelectPhotoCamera(Lvkq;)Lvkq;
    .locals 3

    invoke-static {}, @COMPATIBILITY@->useCameraZoomStops()Z
    move-result v0
    if-eqz v0, :stock_camera
    invoke-static {}, @LOGICAL_ZOOM@->clear()V

    iget-object v0, p0, Lord;->n:Ljuz;
    invoke-virtual {v0}, Ljuz;->a()Lvky;
    move-result-object v0
    sget-object v1, Lvky;->b:Lvky;
    if-ne v0, v1, :stock_camera

    iget-object v0, p1, Lvkq;->a:Ljava/lang/String;
    invoke-static {v0}, @COMPATIBILITY@->widePhotoCamera(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v1
    iput-object v1, p0, Lord;->patchPhotoWideId:Ljava/lang/String;

    const/4 v2, 0x0
    iput-object v2, p0, Lord;->patchPhotoLogicalId:Ljava/lang/String;
    invoke-static {v2}, @HELPER@->isManualLensActive(Ljava/lang/Object;)Z
    move-result v2
    if-nez v2, :physical_camera
    iget-object v2, p0, Lord;->patchPhotoRejectedLogicalId:Ljava/lang/String;
    invoke-static {v0, v1, v2}, @COMPATIBILITY@->logicalRearPhotoCamera(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v2
    if-nez v2, :logical_camera
    iget-object v2, p0, Lord;->patchPhotoRejectedLogicalId:Ljava/lang/String;
    invoke-static {v1, v2}, @LOGICAL_ZOOM@->select(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v2
    if-eqz v2, :physical_camera

    :logical_camera
    iput-object v2, p0, Lord;->patchPhotoLogicalId:Ljava/lang/String;
    invoke-direct {p0}, Lord;->patchRemovePhotoLens()V
    move-object v1, v2
    const/4 v2, 0x0
    iput-object v2, p0, Lord;->patchPhotoUltrawideId:Ljava/lang/String;
    iput-boolean v2, p0, Lord;->patchPhotoUseUltrawide:Z
    invoke-static {v1}, @COMPATIBILITY@->logPhotoAutoRoute(Ljava/lang/String;)V
    goto :open_camera

    :physical_camera
    invoke-static {v1}, @COMPATIBILITY@->photoUltrawideCamera(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v2
    iput-object v2, p0, Lord;->patchPhotoUltrawideId:Ljava/lang/String;

    if-nez v2, :check_selection
    const/4 v2, 0x0
    iput-boolean v2, p0, Lord;->patchPhotoUseUltrawide:Z
    goto :open_camera

    :check_selection
    iget-boolean p0, p0, Lord;->patchPhotoUseUltrawide:Z
    if-eqz p0, :open_camera
    move-object v1, v2

    :open_camera
    invoke-static {v1}, @COMPATIBILITY@->logPhotoRoute(Ljava/lang/String;)V
    invoke-virtual {v0, v1}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
    move-result v0
    if-nez v0, :stock_camera
    invoke-static {v1}, Lvkq;->b(Ljava/lang/String;)Lvkq;
    move-result-object p1

    :stock_camera
    return-object p1
.end method

.method private final patchRemovePhotoLens()V
    .locals 2

    const/4 v0, 0x0
    iput-boolean v0, p0, Lord;->patchPhotoSwitchPending:Z
    iput v0, p0, Lord;->patchPhotoRequestedZoom:F
    iget-object v1, p0, Lord;->U:Lkow;
    iget-object v1, v1, Lkow;->patchPhotoZoom:Lcaw;
    invoke-interface {v1}, Lcaw;->a()Ljava/lang/Object;
    move-result-object v0
    check-cast v0, @PHOTO_ZOOM@
    if-eqz v0, :done
    invoke-virtual {v0}, @PHOTO_ZOOM@->module()Ljava/lang/Object;
    move-result-object v0
    if-ne v0, p0, :done
    const/4 v0, 0x0
    invoke-interface {v1, v0}, Lcaw;->h(Ljava/lang/Object;)V

    :done
    return-void
.end method

.method private final patchUpdatePhotoLens()V
    .locals 5

    const/4 v0, 0x0
    iput-boolean v0, p0, Lord;->patchPhotoSwitchPending:Z
    iget-object v0, p0, Lord;->patchPhotoUltrawideId:Ljava/lang/String;
    if-eqz v0, :clear
    iget-boolean v1, p0, Lixd;->t:Z
    if-eqz v1, :clear
    invoke-virtual {p0}, Lord;->Q()Lphh;
    move-result-object v1
    if-eqz v1, :clear
    iget-object v1, v1, Lphh;->b:Lphp;
    iget-object v1, v1, Lphp;->d:Lopc;
    if-eqz v1, :clear
    iget-object v2, v1, Lopc;->b:Lvky;
    sget-object v3, Lvky;->b:Lvky;
    if-ne v2, v3, :clear

    iget-object v1, v1, Lopc;->a:Lvkq;
    iget-object v1, v1, Lvkq;->a:Ljava/lang/String;
    invoke-virtual {v0, v1}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
    move-result v2
    iput-boolean v2, p0, Lord;->patchPhotoUseUltrawide:Z

    iget-object v3, p0, Lord;->patchPhotoWideId:Ljava/lang/String;
    invoke-static {v3, v0}, @COMPATIBILITY@->photoUltrawideRatio(Ljava/lang/String;Ljava/lang/String;)F
    move-result v3
    const/4 v4, 0x0
    cmpg-float v4, v3, v4
    if-lez v4, :clear

    iget v4, p0, Lord;->patchPhotoRequestedZoom:F
    const/4 v1, 0x0
    iput v1, p0, Lord;->patchPhotoRequestedZoom:F
    move-object v1, p0
    new-instance v0, @PHOTO_ZOOM@
    invoke-direct {v0, v1, v3, v2, v4}, @PHOTO_ZOOM@-><init>(Ljava/lang/Object;FZF)V
    iget-object v1, p0, Lord;->U:Lkow;
    iget-object v1, v1, Lkow;->patchPhotoZoom:Lcaw;
    invoke-interface {v1, v0}, Lcaw;->h(Ljava/lang/Object;)V
    return-void

    :clear
    invoke-direct {p0}, Lord;->patchRemovePhotoLens()V
    return-void
.end method

.method public final patchSwitchPhotoLens(ZF)Z
    .locals 2

    iget-boolean v0, p0, Lixd;->t:Z
    if-eqz v0, :done
    iget-boolean v0, p0, Lord;->patchPhotoSwitchPending:Z
    if-eqz v0, :check_lens
    iget-boolean v0, p0, Lord;->patchPhotoUseUltrawide:Z
    if-ne v0, p1, :handled
    iput p2, p0, Lord;->patchPhotoRequestedZoom:F
    goto :handled

    :check_lens
    iget-boolean v0, p0, Lord;->patchPhotoUseUltrawide:Z
    if-eq v0, p1, :done
    iget-object v0, p0, Lord;->n:Ljuz;
    invoke-virtual {v0}, Ljuz;->a()Lvky;
    move-result-object v0
    sget-object v1, Lvky;->b:Lvky;
    if-ne v0, v1, :done
    iget-object v0, p0, Lord;->m:Lsiu;
    invoke-virtual {v0}, Lsiu;->i()Z
    move-result v0
    if-nez v0, :done
    invoke-virtual {p0}, Lord;->c()Lphp;
    move-result-object v0
    if-nez v0, :done

    const/4 v0, 0x1
    iput-boolean v0, p0, Lord;->patchPhotoSwitchPending:Z
    iput-boolean p1, p0, Lord;->patchPhotoUseUltrawide:Z
    iput p2, p0, Lord;->patchPhotoRequestedZoom:F
    invoke-virtual {p0}, Lord;->hu()V

    :handled
    const/4 v0, 0x1
    return v0

    :done
    const/4 v0, 0x0
    return v0
.end method

.method public final patchPhotoLensFailed(Lphp;)V
    .locals 2

    iget-object v1, p1, Lphp;->d:Lopc;
    if-eqz v1, :done
    iget-object v1, v1, Lopc;->a:Lvkq;
    iget-object v1, v1, Lvkq;->a:Ljava/lang/String;

    iget-object v0, p0, Lord;->patchPhotoLogicalId:Ljava/lang/String;
    invoke-virtual {v1, v0}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
    move-result v0
    if-eqz v0, :check_ultrawide
    iput-object v1, p0, Lord;->patchPhotoRejectedLogicalId:Ljava/lang/String;
    invoke-static {v1}, @LOGICAL_ZOOM@->reject(Ljava/lang/String;)V
    return-void

    :check_ultrawide
    iget-object v0, p0, Lord;->patchPhotoUltrawideId:Ljava/lang/String;
    if-eqz v0, :done
    invoke-virtual {v0, v1}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
    move-result v1
    if-eqz v1, :done

    const/4 v0, 0x0
    iput-boolean v0, p0, Lord;->patchPhotoUseUltrawide:Z
    iput v0, p0, Lord;->patchPhotoRequestedZoom:F
    iget-object v1, p0, Lord;->L:Lihr;
    iget-object v1, v1, Lihr;->N:Liyf;
    iget-object v1, v1, Liyf;->e:Lcom/google/android/apps/camera/ui/layout/MainActivityLayout;
    invoke-virtual {v1}, Landroid/view/View;->getContext()Landroid/content/Context;
    move-result-object v1
    invoke-static {v1}, @PHOTO_ZOOM@->reportFailure(Landroid/content/Context;)V

    :done
    return-void
.end method
