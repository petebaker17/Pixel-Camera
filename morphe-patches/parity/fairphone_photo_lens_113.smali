.method public final patchSelectPhotoCamera(Lvkq;)Lvkq;
    .locals 3

    invoke-static {}, @COMPATIBILITY@->supportsPhotoLensSwitch()Z
    move-result v0
    if-eqz v0, :stock_camera

    iget-object v0, p0, Lord;->n:Ljuz;
    invoke-virtual {v0}, Ljuz;->a()Lvky;
    move-result-object v0
    sget-object v1, Lvky;->b:Lvky;
    if-ne v0, v1, :stock_camera

    iget-object v0, p1, Lvkq;->a:Ljava/lang/String;
    invoke-static {v0}, @COMPATIBILITY@->availableCameraForFacing(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v1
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
    invoke-static {v1}, @LENS_BUTTON@->logRoute(Ljava/lang/String;)V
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

    iget-object v0, p0, Lord;->patchPhotoLensButton:@LENS_BUTTON@
    if-eqz v0, :done
    const/4 v1, 0x0
    iput-object v1, p0, Lord;->patchPhotoLensButton:@LENS_BUTTON@
    invoke-virtual {v0}, @LENS_BUTTON@->detach()V

    :done
    return-void
.end method

.method private final patchUpdatePhotoLens()V
    .locals 4

    invoke-direct {p0}, Lord;->patchRemovePhotoLens()V
    iget-object v0, p0, Lord;->patchPhotoUltrawideId:Ljava/lang/String;
    if-eqz v0, :done

    iget-boolean v1, p0, Lixd;->t:Z
    if-eqz v1, :done
    invoke-virtual {p0}, Lord;->Q()Lphh;
    move-result-object v1
    if-eqz v1, :done
    iget-object v1, v1, Lphh;->b:Lphp;
    iget-object v1, v1, Lphp;->d:Lopc;
    if-eqz v1, :done
    iget-object v2, v1, Lopc;->b:Lvky;
    sget-object v3, Lvky;->b:Lvky;
    if-ne v2, v3, :done

    iget-object v1, v1, Lopc;->a:Lvkq;
    iget-object v1, v1, Lvkq;->a:Ljava/lang/String;
    invoke-virtual {v0, v1}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
    move-result v2
    iput-boolean v2, p0, Lord;->patchPhotoUseUltrawide:Z

    iget-object v1, p0, Lord;->L:Lihr;
    iget-object v1, v1, Lihr;->N:Liyf;
    iget-object v1, v1, Liyf;->e:Lcom/google/android/apps/camera/ui/layout/MainActivityLayout;
    invoke-static {v1, p0, v2}, @LENS_BUTTON@->attach(Landroid/view/View;Landroid/view/View$OnClickListener;Z)@LENS_BUTTON@
    move-result-object v0
    iput-object v0, p0, Lord;->patchPhotoLensButton:@LENS_BUTTON@

    :done
    return-void
.end method

.method public final onClick(Landroid/view/View;)V
    .locals 2

    iget-object v0, p0, Lord;->patchPhotoLensButton:@LENS_BUTTON@
    if-ne p1, v0, :done
    iget-boolean v0, p0, Lixd;->t:Z
    if-eqz v0, :done
    iget-object v0, p0, Lord;->m:Lsiu;
    invoke-virtual {v0}, Lsiu;->i()Z
    move-result v0
    if-nez v0, :done
    invoke-virtual {p0}, Lord;->c()Lphp;
    move-result-object v0
    if-nez v0, :done

    const/4 v0, 0x0
    invoke-virtual {p1, v0}, Landroid/view/View;->setEnabled(Z)V
    iget-boolean v1, p0, Lord;->patchPhotoUseUltrawide:Z
    xor-int/lit8 v1, v1, 0x1
    iput-boolean v1, p0, Lord;->patchPhotoUseUltrawide:Z
    invoke-virtual {p0}, Lord;->hu()V

    :done
    return-void
.end method

.method public final patchPhotoLensFailed(Lphp;)V
    .locals 2

    iget-object v0, p0, Lord;->patchPhotoUltrawideId:Ljava/lang/String;
    if-eqz v0, :done
    iget-object v1, p1, Lphp;->d:Lopc;
    if-eqz v1, :done
    iget-object v1, v1, Lopc;->a:Lvkq;
    iget-object v1, v1, Lvkq;->a:Ljava/lang/String;
    invoke-virtual {v0, v1}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
    move-result v1
    if-eqz v1, :done

    const/4 v0, 0x0
    iput-boolean v0, p0, Lord;->patchPhotoUseUltrawide:Z
    iget-object v1, p0, Lord;->L:Lihr;
    iget-object v1, v1, Lihr;->N:Liyf;
    iget-object v1, v1, Liyf;->e:Lcom/google/android/apps/camera/ui/layout/MainActivityLayout;
    invoke-virtual {v1}, Landroid/view/View;->getContext()Landroid/content/Context;
    move-result-object v1
    invoke-static {v1}, @LENS_BUTTON@->reportFailure(Landroid/content/Context;)V

    :done
    return-void
.end method
