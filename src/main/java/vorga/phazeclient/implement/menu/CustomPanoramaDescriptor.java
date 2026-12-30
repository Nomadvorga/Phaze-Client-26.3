package vorga.phazeclient.implement.menu;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.resources.Identifier;

import java.util.concurrent.CompletableFuture;

/** A descriptor belongs to exactly one scanned ZIP revision. Its preview and cube retry independently. */
final class CustomPanoramaDescriptor implements MenuUiSettings.PanoramaDescriptor {
    final PanoramaCatalog.Entry archive;
    final PanoramaTextures textures;
    private final String displayName;
    private final PanoramaJobs jobs;
    private final PanoramaJobs.Retry previewRetry = new PanoramaJobs.Retry();
    private final PanoramaJobs.Retry faceRetry = new PanoramaJobs.Retry();
    private CompletableFuture<Boolean> previewLoad;
    private CompletableFuture<Boolean> faceLoad;
    private MenuPanoramaRenderer renderer;

    CustomPanoramaDescriptor(PanoramaCatalog.Entry archive, PanoramaJobs jobs) {
        this.archive = archive;
        this.jobs = jobs;
        String name = archive.path().getFileName().toString();
        displayName = name.substring(0, name.length() - ".zip".length());
        textures = PanoramaTextures.local(archive.id());
    }

    @Override public String getId() { return archive.id(); }
    @Override public String displayName() { return displayName; }
    @Override public int previewTextureSize() { return textures.previewSize(); }
    @Override public int previewCropInset() { return 0; }
    @Override public int previewCropSize() { return textures.previewSize(); }
    @Override public boolean isCustom() { return true; }
    @Override public boolean hasPreviewTexture() { return textures.hasPreview(); }

    @Override public Identifier previewTexture() {
        loadPreview(Minecraft.getInstance(), false);
        return textures.previewId;
    }

    @Override public MenuPanoramaRenderer getRenderer() {
        if (!prepareCube(Minecraft.getInstance())) return MenuUiSettings.PanoramaPreset.VANILLA.getRenderer();
        if (renderer == null) renderer = new MenuPanoramaRenderer(textures.cubeBase);
        return renderer;
    }

    void warmup(Minecraft client, String selected) {
        if (getId().equalsIgnoreCase(selected)) loadFaces(client, false);
        loadPreview(client, false);
    }

    boolean prepareCube(Minecraft client) {
        loadFaces(client, false);
        return textures.hasCube();
    }

    CompletableFuture<Boolean> prepareSelection(Minecraft client) {
        loadFaces(client, true);
        loadPreview(client, true);
        if (faceLoad == null) return CompletableFuture.completedFuture(false);
        return faceLoad.thenApply(ok -> ok && !textures.closed() && textures.hasCube());
    }

    private void loadPreview(Minecraft client, boolean manual) {
        if (textures.closed() || textures.hasPreview() || client == null || client.getTextureManager() == null
                || (previewLoad != null && !previewLoad.isDone()) || !previewRetry.ready(manual)) return;
        previewLoad = previewRetry.track(jobs.submit(
                () -> textures.closed() ? null : PanoramaPreviews.readLocal(archive, textures.token),
                image -> textures.installPreview(client.getTextureManager(), image),
                NativeImage::close, false, false));
    }

    private void loadFaces(Minecraft client, boolean manual) {
        if (textures.closed() || textures.hasCube() || client == null || client.getTextureManager() == null
                || (faceLoad != null && !faceLoad.isDone()) || !faceRetry.ready(manual)) return;
        RenderSystem.assertOnRenderThread();
        faceLoad = faceRetry.track(jobs.submit(
                () -> textures.closed() ? null : archive.readIfUnchanged(() -> PanoramaFaces.decode(archive.path())),
                images -> textures.installCube(client.getTextureManager(), images),
                PanoramaFaces::close, true, false));
    }

    void close(Minecraft client) {
        renderer = null;
        textures.close(client != null ? client.getTextureManager() : null);
    }
}
