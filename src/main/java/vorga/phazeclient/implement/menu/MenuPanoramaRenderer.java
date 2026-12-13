package vorga.phazeclient.implement.menu;

import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.renderer.CubeMap;
import net.minecraft.client.renderer.state.gui.PanoramaRenderState;
import net.minecraft.client.renderer.texture.CubeMapTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;

public final class MenuPanoramaRenderer {
    private static final Identifier OVERLAY_TEXTURE = Identifier.withDefaultNamespace("textures/gui/title/background/panorama_overlay.png");
    private static volatile int resourceGeneration = 0;

    /** The cube map of the panorama extracted for the frame being drawn; the GUI renderer takes it. */
    private static CubeMap frameCubeMap;

    private final CubeMap cubeMap;
    private final Identifier cubeMapBase;
    private final boolean resourceBacked;
    private boolean registered;
    private long lastFrameTimeNs = -1L;
    private int preparedResourceGeneration = Integer.MIN_VALUE;
    private boolean cubeMapReady;
    private float pitch;

    /** A panorama whose six faces are resources named {@code <cubeMapBase>_0.png} to {@code _5.png}. */
    public MenuPanoramaRenderer(Identifier cubeMapBase) {
        this(cubeMapBase, true);
    }

    /**
     * @param resourceBacked false when the caller registers the cube map texture at {@code cubeMapBase} itself
     */
    public MenuPanoramaRenderer(Identifier cubeMapBase, boolean resourceBacked) {
        this.cubeMap = new CubeMap(cubeMapBase);
        this.cubeMapBase = cubeMapBase;
        this.resourceBacked = resourceBacked;
    }

    /** The mod panorama extracted this frame, or null when vanilla's own cube map is to be drawn. */
    public static CubeMap takeFrameCubeMap() {
        CubeMap cubeMap = frameCubeMap;
        frameCubeMap = null;
        return cubeMap;
    }

    public void render(PhazeGraphics context, int width, int height) {
        Minecraft client = Minecraft.getInstance();
        if (client == null) {
            return;
        }
        prepareTextures(client);
        if (!cubeMapReady) return;

        long nowNs = System.nanoTime();
        float dtSeconds = lastFrameTimeNs > 0L
                ? Math.min(0.05F, (nowNs - lastFrameTimeNs) / 1_000_000_000.0F)
                : (1.0F / 60.0F);
        lastFrameTimeNs = nowNs;

        float speedMultiplier = (float) (MenuUiSettings.getInstance().getPanoramaSpeed() / 1000.0D);
        this.pitch = wrapOnce(this.pitch + dtSeconds * 72.0F * speedMultiplier, 360.0F);

        // Drawn by the GUI renderer under every GUI element, where vanilla draws its own panorama.
        client.gameRenderer.gameRenderState().guiRenderState.panoramaRenderState = new PanoramaRenderState(-this.pitch);
        frameCubeMap = this.cubeMap;
        context.blit(
                PhazeGraphics.Layer.TEXTURED,
                OVERLAY_TEXTURE,
                0,
                0,
                0.0F,
                0.0F,
                width,
                height,
                16,
                128,
                16,
                128,
                ARGB.white(1.0F)
        );
    }

    private static float wrapOnce(float value, float max) {
        return value > max ? value - max : value;
    }

    public static void onResourcesReloaded() {
        resourceGeneration++;
    }

    public void prepareTextures(Minecraft client) {
        cubeMapReady = false;
        if (client == null || MenuPanoramaRegistry.isStopped()) return;
        TextureManager textureManager = client.getTextureManager();
        if (textureManager == null) {
            return;
        }
        cubeMapReady = resourceBacked || MenuPanoramaRegistry.prepareDynamicCubeMap(client, cubeMapBase);
        if (!cubeMapReady) return;
        if (this.preparedResourceGeneration == resourceGeneration) {
            return;
        }
        textureManager.getTexture(OVERLAY_TEXTURE);
        if (this.resourceBacked && !this.registered) {
            // Registered once: the texture manager reloads it with the resources from then on.
            textureManager.registerAndLoad(this.cubeMapBase, new CubeMapTexture(this.cubeMapBase));
            this.registered = true;
        }
        this.preparedResourceGeneration = resourceGeneration;
        this.lastFrameTimeNs = -1L;
    }
}
