package vorga.phazeclient.api.system.shape.implement;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import vorga.phazeclient.api.system.gfx.PhazeGfx;
import vorga.phazeclient.api.system.gfx.PhazeMesh;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import vorga.phazeclient.api.system.gfx.PhazePass;
import vorga.phazeclient.api.system.gfx.PhazePipelines;
import vorga.phazeclient.api.system.gfx.PhazeQuad;
import vorga.phazeclient.api.system.hud.BatchedHudBuffer;
import vorga.phazeclient.api.system.hud.HudBlurPlanner;
import vorga.phazeclient.api.system.hud.Render2DState;
import vorga.phazeclient.api.system.shape.Shape;
import vorga.phazeclient.api.system.shape.ShapeProperties;
import vorga.phazeclient.base.util.color.ColorUtil;
import vorga.phazeclient.implement.features.modules.client.Settings;
import vorga.phazeclient.implement.features.modules.client.Theme;

import java.util.ArrayList;
import java.util.List;

public class Blur implements Shape {
    public static final Blur INSTANCE = new Blur();
    private static final float HUD_GAUSSIAN_STRENGTH_MULTIPLIER = 2.5F;
    private static final int MAX_PREPARED_HUD_KAWASE_REGIONS = 32;
    private static final float HUD_FINE_KAWASE_THRESHOLD = 8.0F;
    private static final long MENU_BLUR_REFRESH_INTERVAL_NS = 16_666_667L;
    private static final long NAMETAG_BLUR_REFRESH_INTERVAL_NS = 8_333_333L;
    private static final int MENU_BLUR_CACHE_SLOTS = 4;
    private static final int MAX_HUD_BLUR_STATES = 32;
    private static final int MAX_PREPARED_HUD_GAUSSIAN_REGIONS = 32;

    private PhazeOffscreen input;
    private PhazeOffscreen immediateInput;
    private PhazeOffscreen menuInput;
    private PhazeOffscreen hudHalfInput;
    private PhazeOffscreen nametagInput;
    private PhazeOffscreen ping;
    private PhazeOffscreen pong;
    private PhazeOffscreen halfA;
    private PhazeOffscreen halfB;
    private PhazeOffscreen quarterA;
    private PhazeOffscreen quarterB;
    private final MenuBlurSlot[] menuBlurSlots = new MenuBlurSlot[MENU_BLUR_CACHE_SLOTS];
    private final MenuBlurSlot[] hudBlurSlots = new MenuBlurSlot[MENU_BLUR_CACHE_SLOTS];
    private final HudBlurCache hudBlurCache = new HudBlurCache();
    private final HudBlurPlanner hudBlurPlanner = new HudBlurPlanner();
    private boolean hudGroupsPrepared;
    private long hudHalfInputRevision = -1L;
    private final HudRefreshClock hudRefreshClock = new HudRefreshClock(120);
    private boolean cachedFramePrepared = false;
    private boolean hudBatchMode = false;
    private boolean forceHudRefresh = true;
    private double lastPlayerX = Double.NaN;
    private double lastPlayerY = Double.NaN;
    private double lastPlayerZ = Double.NaN;
    private long lastSpeedCheckTime = 0L;
    private float cachedPlayerSpeed = 0.0f;
    private boolean worldSpaceSpeedPrepared = false;
    private final long[] hudStateKeys = new long[MAX_HUD_BLUR_STATES];
    private final boolean[] hudStateInitialized = new boolean[MAX_HUD_BLUR_STATES];
    private int lastWorldCaptureWidth = -1;
    private int lastWorldCaptureHeight = -1;
    private boolean worldSpaceFramePrepared = false;
    private boolean nametagBlurWasActive = false;
    private long lastNametagBlurRefreshNs = 0L;
    private float lastDualKawaseRadius = -1.0f;
    private int lastDualKawaseWidth = -1;
    private int lastDualKawaseHeight = -1;
    private boolean dualKawasePrepared = false;
    private boolean menuBlurCurrentValid = false;
    private boolean menuBlurPreviousValid = false;
    private long menuBlurRegionKey = Long.MIN_VALUE;
    private long menuBlurLastRefreshNs = 0L;
    private long menuBlurTransitionStartNs = 0L;
    private float menuBlurRadius = -1.0F;
    private BlurRegion menuBlurRegion = null;
    private long menuInputLastCaptureNs = 0L;
    private long menuInputRevision = 0L;
    private PhazeOffscreen menuOverlayInput;
    private long menuOverlayRevision = 0L;
    private boolean menuOverlayValid = false;
    private boolean hudInputValid = false;
    private long hudInputRevision = 0L;
    private int hudBackgroundFps = 120;
    private boolean stableHudCapturePoint = false;
    private Object lastObservedScreen = null;
    private final long[] preparedHudGaussianRegionKeys = new long[MAX_PREPARED_HUD_GAUSSIAN_REGIONS];
    private int preparedHudGaussianRegionCount = 0;
    private final Vector3f scratchScale = new Vector3f();
    private final Vector3f scratchPosition = new Vector3f();
    private final Vector4f scratchRound = new Vector4f();
    private static final Vector4f ZERO_ROUND = new Vector4f();

    public void setHudBackgroundFps(int fps) {
        int clamped = Mth.clamp(fps, 10, 360);
        if (hudBackgroundFps == clamped) {
            return;
        }
        hudBackgroundFps = clamped;
        hudRefreshClock.setFps(clamped);
        forceHudRefresh = true;
    }

    public int getHudBackgroundFps() {
        return hudBackgroundFps;
    }

    public void cleanup() {
        PhazeOffscreen[] targets = {input, immediateInput, menuInput, hudHalfInput, nametagInput, ping, pong,
                halfA, halfB, quarterA, quarterB, menuOverlayInput};
        input = immediateInput = menuInput = hudHalfInput = nametagInput = ping = pong = null;
        halfA = halfB = quarterA = quarterB = menuOverlayInput = null;
        cachedFramePrepared = hudBatchMode = false;
        forceHudRefresh = true;
        hudInputValid = menuOverlayValid = menuBlurCurrentValid = menuBlurPreviousValid = false;
        dualKawasePrepared = worldSpaceFramePrepared = worldSpaceSpeedPrepared = nametagBlurWasActive = false;
        stableHudCapturePoint = false;
        lastObservedScreen = null;
        hudInputRevision = menuInputRevision = menuOverlayRevision = 0L;
        hudRefreshClock.reset();
        hudBlurCache.invalidate();
        hudBlurPlanner.reset();
        hudHalfInputRevision = -1L;
        hudGroupsPrepared = false;
        menuInputLastCaptureNs = menuBlurLastRefreshNs = menuBlurTransitionStartNs = 0L;
        lastNametagBlurRefreshNs = lastSpeedCheckTime = 0L;
        menuBlurRegionKey = Long.MIN_VALUE;
        menuBlurRegion = null;
        menuBlurRadius = lastDualKawaseRadius = -1.0F;
        lastWorldCaptureWidth = lastWorldCaptureHeight = lastDualKawaseWidth = lastDualKawaseHeight = -1;
        lastPlayerX = lastPlayerY = lastPlayerZ = Double.NaN;
        cachedPlayerSpeed = 0;
        preparedHudGaussianRegionCount = 0;
        java.util.Arrays.fill(hudStateInitialized, false);
        java.util.Arrays.fill(hudStateKeys, 0L);
        RuntimeException failure = null;
        for (PhazeOffscreen target : targets) {
            if (target == null) continue;
            try { target.close(); } catch (RuntimeException e) {
                if (failure == null) failure = e; else failure.addSuppressed(e);
            }
        }
        for (MenuBlurSlot[] slots : new MenuBlurSlot[][]{menuBlurSlots, hudBlurSlots}) {
            for (int i = 0; i < slots.length; i++) {
                MenuBlurSlot slot = slots[i];
                slots[i] = null;
                if (slot == null) continue;
                try { slot.framebuffer.close(); } catch (RuntimeException e) {
                    if (failure == null) failure = e; else failure.addSuppressed(e);
                }
            }
        }
        if (failure != null) throw failure;
    }

    public void beginCachedFrame() {
        Minecraft client = Minecraft.getInstance();
        Object currentScreen = client == null ? null : client.gui.screen();
        if (currentScreen != lastObservedScreen) {
            lastObservedScreen = currentScreen;
            hudInputValid = false;
            forceHudRefresh = true;
            menuInputLastCaptureNs = 0L;
            menuOverlayValid = false;
            BatchedHudBuffer.INSTANCE.invalidate();
            invalidateHudKawaseCache();
            hudBlurPlanner.reset();
            invalidateMenuBlurCache();
        }
        cachedFramePrepared = false;
        hudBatchMode = true;
        preparedHudGaussianRegionCount = 0;
        hudGroupsPrepared = false;
        hudBlurPlanner.beginFrame();
    }

    public void captureBaseFrameForBlur() {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null || client.gameRenderer.mainRenderTarget() == null) {
            return;
        }
        stableHudCapturePoint = true;
        try {
            prepare2DFramebuffers(client, true, false);
        } finally {
            stableHudCapturePoint = false;
        }
    }

    public void endCachedFrame() {
        hudBlurPlanner.endFrame();
        hudBatchMode = false;
    }

    public void registerHudBlurState(int slot, long stateKey) {
        if (slot < 0 || slot >= hudStateKeys.length) {
            forceHudRefresh = true;
            return;
        }
        if (!hudStateInitialized[slot] || hudStateKeys[slot] != stateKey) {
            hudStateInitialized[slot] = true;
            hudStateKeys[slot] = stateKey;
        }
    }

    @Override
    public void render(ShapeProperties shape) {
        render(shape, false);
    }

    public void renderGaussian(ShapeProperties shape) {
        renderGaussian(shape, false);
    }

    public void renderGaussianOverlay(ShapeProperties shape) {
        renderGaussian(shape, true);
    }

    private void renderGaussian(ShapeProperties shape, boolean overlaySource) {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null || client.gameRenderer.mainRenderTarget() == null) return;
        try (Render2DState state = Render2DState.join()) {
            renderGaussianInternal(shape, overlaySource);
        }
    }

    private void renderGaussianInternal(ShapeProperties shape, boolean overlaySource) {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null || client.gameRenderer.mainRenderTarget() == null) {
            return;
        }
        vorga.phazeclient.api.system.shape.batched.BatchedRectangle.flushIfBatching();
        if (!prepare2DFramebuffers(client, false, false)) {
            return;
        }
        Settings theme = Theme.getInstance();
        float blurRadius = Math.max(0.0F, shape.getQuality()) * theme.getHudBlurRadiusMultiplier();
        BlurRegion blurRegion = computeHudGaussianRegion(client, shape, blurRadius);
        long now = System.nanoTime();

        boolean useOverlay = overlaySource && menuOverlayValid && menuOverlayInput != null;
        if (!useOverlay && now - menuInputLastCaptureNs >= MENU_BLUR_REFRESH_INTERVAL_NS) {
            captureMenuInput(client, menuInput.width(), menuInput.height());
            menuInputLastCaptureNs = now;
            menuInputRevision++;
        }

        PhazeOffscreen source = useOverlay ? menuOverlayInput : menuInput;
        long sourceRevision = useOverlay ? menuOverlayRevision : menuInputRevision;

        long regionKey = blurRegion == null
                ? 0x6A09E667F3BCC909L
                : computeMenuBlurRegionKey(blurRegion);
        if (useOverlay) {
            regionKey ^= 0x9E3779B97F4A7C15L;
        }
        MenuBlurSlot slot = acquireMenuBlurSlot(regionKey, now);
        boolean refresh = !slot.valid
                || Math.abs(slot.blurRadius - blurRadius) >= 0.05F
                || slot.sourceRevision != sourceRevision;
        if (refresh) {
            if (applyDualKawaseBlur(client, source, blurRadius, blurRegion, slot.framebuffer)) {
                slot.valid = true;
                slot.blurRadius = blurRadius;
                slot.lastRefreshNs = now;
                slot.sourceRevision = sourceRevision;
            }
        }
        if (!slot.valid) {
            return;
        }

        float scale = (float) client.getWindow().getGuiScale();
        float alpha = PhazeGfx.getShaderColor()[3];

        Matrix4f matrix4f = shape.getMatrix().last().pose();
        Vector3f size = matrix4f.getScale(scratchScale).mul(scale);
        Vector4f round = scratchRound.set(shape.getRound()).mul(size.y);

        float softness = Math.max(0.001F, shape.getSoftness());
        float width = shape.getWidth() * size.x;
        float height = shape.getHeight() * size.y;
        int color = ColorUtil.multAlpha(shape.getColor().x, alpha);

        GpuTextureView blurred = slot.framebuffer.colorView();
        drawShape(shape, matrix4f, softness, color,
                maskParams(width, height, round, softness, 0.0F, 0, 0, input.width(), input.height()), blurred, blurred);
    }

    public void renderCached(ShapeProperties shape) {
        render(shape, true);
    }

    public void prepareWorldRectInput() {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null || client.gameRenderer.mainRenderTarget() == null) {
            return;
        }
        if (!prepareFramebuffers(client, false, false)) {
            return;
        }
        prepareNametagInput(client);
    }

    public void renderWorldRect(
            Matrix4f matrix,
            float x,
            float y,
            float width,
            float height,
            float quality,
            int tintColor,
            boolean drawFallback,
            float opacity
    ) {
        float clampedOpacity = Mth.clamp(opacity, 0.0F, 1.0F);
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null || client.gameRenderer.mainRenderTarget() == null) {
            if (drawFallback) {
                renderWorldTint(matrix, x, y, width, height, tintColor);
            }
            return;
        }
        if (!prepareFramebuffers(client, false, false)) {
            if (drawFallback) {
                renderWorldTint(matrix, x, y, width, height, tintColor);
            }
            return;
        }

        prepareNametagInput(client);

        if (drawFallback) {
            renderWorldTint(matrix, x, y, width, height, tintColor);
        }

        if (clampedOpacity <= 0.001F) {
            return;
        }

        int blurColor = (Mth.clamp(Math.round(clampedOpacity * 255.0F), 0, 255) << 24) | 0x00FFFFFF;
        Settings theme = Theme.getInstance();
        float[] params = maskParams(Math.max(1.0f, width), Math.max(1.0f, height), ZERO_ROUND, 0.001f,
                Math.max(0.0f, quality) * theme.getHudBlurRadiusMultiplier(), theme.getHudBlurMode(), tintColor,
                nametagInput.width(), nametagInput.height());
        params[22] = Float.intBitsToFloat(1);
        putColor(params, 8, blurColor);
        GpuTextureView frame = nametagInput.colorView();
        PhazeQuad.submit(PhazePipelines.BLUR_MASK_DEPTH_TESTED, matrix, x, y, width, height, params,
                frame, linear(), frame, linear());
    }

    private void prepareNametagInput(Minecraft client) {
        int framebufferWidth = Math.max(1, client.getWindow().getWidth());
        int framebufferHeight = Math.max(1, client.getWindow().getHeight());
        if (!worldSpaceFramePrepared
                || framebufferWidth != lastWorldCaptureWidth
                || framebufferHeight != lastWorldCaptureHeight) {
            long now = System.nanoTime();
            boolean refresh = !nametagBlurWasActive
                    || framebufferWidth != lastWorldCaptureWidth
                    || framebufferHeight != lastWorldCaptureHeight
                    || now - lastNametagBlurRefreshNs >= NAMETAG_BLUR_REFRESH_INTERVAL_NS;
            nametagBlurWasActive = true;
            if (refresh) {
                captureNametagInput(client, framebufferWidth, framebufferHeight);
                lastNametagBlurRefreshNs = now;
                lastWorldCaptureWidth = framebufferWidth;
                lastWorldCaptureHeight = framebufferHeight;
            }
            worldSpaceFramePrepared = true;
        }
    }

    public void renderWorldTint(Matrix4f matrix, float x, float y, float width, float height, int tintColor) {
        if (((tintColor >>> 24) & 0xFF) == 0 || width <= 0.0F || height <= 0.0F) {
            return;
        }
        PhazeMesh.quads()
                .vertex(matrix, x, y, tintColor)
                .vertex(matrix, x, y + height, tintColor)
                .vertex(matrix, x + width, y + height, tintColor)
                .vertex(matrix, x + width, y, tintColor)
                .submit(PhazePipelines.COLORED_UNDEPTHED);
    }

    public void beginWorldSpaceFrame(boolean enabled) {
        worldSpaceFramePrepared = false;
        worldSpaceSpeedPrepared = false;
        if (!enabled) {
            nametagBlurWasActive = false;
        }
    }

    public void renderCachedBatch(List<ShapeProperties> shapes) {
        if (shapes == null || shapes.isEmpty()) return;
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null || client.gameRenderer.mainRenderTarget() == null) return;
        try (Render2DState state = Render2DState.join()) {
            renderCachedBatchInternal(shapes);
        }
    }

    private void renderCachedBatchInternal(List<ShapeProperties> shapes) {
        if (shapes == null || shapes.isEmpty()) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null || client.gameRenderer.mainRenderTarget() == null) {
            return;
        }
        vorga.phazeclient.api.system.shape.batched.BatchedRectangle.flushIfBatching();
        if (!prepare2DFramebuffers(client, true, true)) {
            return;
        }

        PreparedBlurState batchState = resolvePreparedBatchBlurState(client, shapes);

        for (ShapeProperties shape : shapes) {
            if (shape == null) {
                continue;
            }
            if (batchState != null && computeHudGaussianRegion(client, shape, 0.0f) == null) {
                continue;
            }

            PreparedBlurState preparedState = batchState != null
                    ? batchState
                    : resolvePreparedBlurState(client, shape, true);
            if (preparedState == null) {
                continue;
            }
            drawPreparedShape(client, shape, preparedState);
        }
    }

    private void render(ShapeProperties shape, boolean cacheFrame) {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null || client.gameRenderer.mainRenderTarget() == null) return;
        try (Render2DState state = Render2DState.join()) {
            render2DInternal(shape, cacheFrame);
        }
    }

    private void render2DInternal(ShapeProperties shape, boolean cacheFrame) {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null || client.gameRenderer.mainRenderTarget() == null) {
            return;
        }

        vorga.phazeclient.api.system.shape.batched.BatchedRectangle.flushIfBatching();

        if (!prepare2DFramebuffers(client, cacheFrame, true)) {
            return;
        }

        renderPreparedShape(shape, cacheFrame);
    }

    private boolean renderPreparedShape(ShapeProperties shape, boolean useHudCache) {
        Minecraft client = Minecraft.getInstance();
        if (client == null || input == null) {
            return false;
        }

        PreparedBlurState preparedState = resolvePreparedBlurState(client, shape, useHudCache);
        if (preparedState == null) {
            return false;
        }
        drawPreparedShape(client, shape, preparedState);
        return true;
    }

    private void drawPreparedShape(Minecraft client, ShapeProperties shape, PreparedBlurState preparedState) {
        float scale = (float) client.getWindow().getGuiScale();
        float alpha = PhazeGfx.getShaderColor()[3];

        Matrix4f matrix4f = shape.getMatrix().last().pose();
        Vector3f size = matrix4f.getScale(scratchScale).mul(scale);
        Vector4f round = scratchRound.set(shape.getRound()).mul(size.y);

        float softness = Math.max(0.001F, shape.getSoftness());
        float width = shape.getWidth() * size.x;
        float height = shape.getHeight() * size.y;
        int color = ColorUtil.multAlpha(shape.getColor().x, alpha);

        GpuTextureView second = preparedState.blurMode() == 5 ? input.colorView() : preparedState.sourceTexture();
        drawShape(shape, matrix4f, softness, color,
                maskParams(width, height, round, softness, preparedState.blurRadius(), preparedState.blurMode(), 0,
                        input.width(), input.height()),
                preparedState.sourceTexture(), second);
    }

    private static float[] maskParams(float width, float height, Vector4f round, float smoothness, float blurRadius,
                                      int blurMode, int tintColor, float screenWidth, float screenHeight) {
        float[] params = new float[23];
        params[0] = round.x;
        params[1] = round.y;
        params[2] = round.z;
        params[3] = round.w;
        putColor(params, 4, tintColor);
        params[12] = width;
        params[13] = height;
        params[16] = screenWidth;
        params[17] = screenHeight;
        params[18] = smoothness;
        params[19] = blurRadius;
        params[20] = 1.0F;
        params[21] = Float.intBitsToFloat(blurMode);
        params[22] = Float.intBitsToFloat(maxCornerRadius(round) <= 0.001F ? 1 : 0);
        return params;
    }

    private static void putColor(float[] params, int offset, int argb) {
        params[offset] = ((argb >>> 16) & 0xFF) / 255.0f;
        params[offset + 1] = ((argb >>> 8) & 0xFF) / 255.0f;
        params[offset + 2] = (argb & 0xFF) / 255.0f;
        params[offset + 3] = ((argb >>> 24) & 0xFF) / 255.0f;
    }

    private static GpuSampler linear() {
        return RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
    }


    private void drawShape(ShapeProperties shape, Matrix4f matrix, float softness, int color, float[] params,
                           GpuTextureView texture0, GpuTextureView texture1) {
        if (texture0 == null || texture1 == null) return;
        float windowScale = (float) Minecraft.getInstance().getWindow().getGuiScale();
        Vector3f physicalScale = matrix.getScale(scratchScale).mul(windowScale);
        float padX = Math.max(0.5F, softness * physicalScale.x * 0.5F);
        float padY = Math.max(0.5F, softness * physicalScale.y * 0.5F);
        putColor(params, 8, color);
        params[14] = padX;
        params[15] = padY;
        float localPadX = padX / Math.max(0.001F, physicalScale.x);
        float localPadY = padY / Math.max(0.001F, physicalScale.y);
        PhazeQuad.submit(PhazePipelines.BLUR_MASK, matrix, shape.getX() - localPadX, shape.getY() - localPadY,
                shape.getWidth() + 2 * localPadX, shape.getHeight() + 2 * localPadY, params,
                texture0, linear(), texture1, linear());
    }

    private boolean prepare2DFramebuffers(Minecraft client, boolean cache, boolean refresh) {
        if (input == null || input.width() != Math.max(1, client.getWindow().getWidth())
                || input.height() != Math.max(1, client.getWindow().getHeight())) {
            try (Render2DState state = Render2DState.capture()) {
                return prepareFramebuffers(client, cache, refresh);
            } catch (RuntimeException | Error failure) {
                cleanup();
                throw failure;
            }
        }
        return prepareFramebuffers(client, cache, refresh);
    }

    private PreparedBlurState resolvePreparedBlurState(Minecraft client, ShapeProperties shape, boolean useHudCache) {
        if (client == null || shape == null || input == null || hudHalfInput == null) {
            return null;
        }

        Settings theme = Theme.getInstance();
        int blurMode = theme.getHudBlurMode();
        float blurRadius = Math.max(0.0F, shape.getQuality()) * theme.getHudBlurRadiusMultiplier();
        float hudGaussianRadius = blurRadius * HUD_GAUSSIAN_STRENGTH_MULTIPLIER;
        int effectiveBlurMode = blurMode;
        float effectiveBlurRadius = blurRadius;
        PhazeOffscreen sourceInput = useHudCache ? input : immediateInput;
        if (sourceInput == null) return null;
        GpuTextureView sourceTexture = sourceInput.colorView();

        BlurRegion visibleRegion = computeHudGaussianRegion(client, shape, 0.0f);
        if (visibleRegion == null) {
            return null;
        }

        if (useHudCache && blurMode == 2 && blurRadius > 0.0f && cacheFrameReadyForHud()) {
            BlurRegion blurRegion = visibleRegion.expand(hudGaussianRadius,
                    input.width(), input.height());
            hudBlurPlanner.remember(Math.min(hudGaussianRadius, 24.0F), plannerRect(blurRegion));
            if (hudGaussianRadius <= HUD_FINE_KAWASE_THRESHOLD) {
                return new PreparedBlurState(sourceTexture, 4, hudGaussianRadius / HUD_FINE_KAWASE_THRESHOLD);
            }
            prepareHudBlurGroups();
            PhazeOffscreen prepared = applyOptimizedHudKawaseBlur(client, hudGaussianRadius, blurRegion);
            if (prepared != null) {
                sourceTexture = prepared.colorView();
                effectiveBlurMode = hudGaussianRadius < 12.0F ? 5 : 0;
                effectiveBlurRadius = effectiveBlurMode == 5 ? hudGaussianRadius : 0.0F;
            } else {
                effectiveBlurMode = 2;
                effectiveBlurRadius = blurRadius;
            }
        }

        return new PreparedBlurState(sourceTexture, effectiveBlurMode, effectiveBlurRadius);
    }

    private PreparedBlurState resolvePreparedBatchBlurState(Minecraft client, List<ShapeProperties> shapes) {
        if (client == null || shapes == null || shapes.isEmpty() || !cacheFrameReadyForHud()) {
            return null;
        }
        Settings theme = Theme.getInstance();
        if (theme == null || theme.getHudBlurMode() != 2) {
            return null;
        }

        float sharedRadius = -1.0f;
        BlurRegion union = null;
        long regionArea = 0L;
        for (ShapeProperties shape : shapes) {
            if (shape == null) continue;
            float radius = Math.max(0.0F, shape.getQuality()) * theme.getHudBlurRadiusMultiplier();
            if (radius <= 0.0f) return null;
            if (sharedRadius < 0.0f) {
                sharedRadius = radius;
            } else if (Math.abs(sharedRadius - radius) >= 0.01f) {
                return null;
            }
            BlurRegion region = computeHudGaussianRegion(client, shape, radius * HUD_GAUSSIAN_STRENGTH_MULTIPLIER);
            if (region != null) {
                union = union == null ? region : unionBlurRegions(union, region);
                regionArea += (long) region.width * region.height;
            }
        }
        if (sharedRadius <= 0.0f || union == null) {
            return null;
        }
        if ((long) union.width * union.height > regionArea) return null;

        float hudRadius = sharedRadius * HUD_GAUSSIAN_STRENGTH_MULTIPLIER;
        hudBlurPlanner.remember(Math.min(hudRadius, 24.0F), plannerRect(union));
        if (hudRadius <= HUD_FINE_KAWASE_THRESHOLD) {
            return new PreparedBlurState(input.colorView(), 4, hudRadius / HUD_FINE_KAWASE_THRESHOLD);
        }
        prepareHudBlurGroups();
        PhazeOffscreen prepared = applyOptimizedHudKawaseBlur(client, hudRadius, union);
        if (prepared == null) {
            return null;
        }
        return new PreparedBlurState(prepared.colorView(), hudRadius < 12.0F ? 5 : 0,
                hudRadius < 12.0F ? hudRadius : 0.0F);
    }

    private boolean cacheFrameReadyForHud() {
        return hudInputValid && hudHalfInput != null && pong != null;
    }

    private boolean prepareFramebuffers(Minecraft client, boolean cacheFrame, boolean refreshNonCachedInput) {
        int framebufferWidth = Math.max(1, client.getWindow().getWidth());
        int framebufferHeight = Math.max(1, client.getWindow().getHeight());
        boolean resized = false;

        if (input == null) {
            input = newTarget(framebufferWidth, framebufferHeight);
            menuInput = newTarget(framebufferWidth, framebufferHeight);
            hudHalfInput = newTarget(Math.max(1, framebufferWidth / 2), Math.max(1, framebufferHeight / 2));
            nametagInput = newTarget(framebufferWidth, framebufferHeight);
            ping = newTarget(framebufferWidth, framebufferHeight);
            pong = newTarget(framebufferWidth, framebufferHeight);
            halfA = newTarget(Math.max(1, framebufferWidth / 2), Math.max(1, framebufferHeight / 2));
            halfB = newTarget(Math.max(1, framebufferWidth / 2), Math.max(1, framebufferHeight / 2));
            quarterA = newTarget(Math.max(1, framebufferWidth / 4), Math.max(1, framebufferHeight / 4));
            quarterB = newTarget(Math.max(1, framebufferWidth / 4), Math.max(1, framebufferHeight / 4));
            resized = true;
        } else if (input.width() != framebufferWidth || input.height() != framebufferHeight) {
            input.resize(framebufferWidth, framebufferHeight);
            if (immediateInput != null) {
                immediateInput.resize(framebufferWidth, framebufferHeight);
            }
            menuInput.resize(framebufferWidth, framebufferHeight);
            hudHalfInput.resize(Math.max(1, framebufferWidth / 2), Math.max(1, framebufferHeight / 2));
            nametagInput.resize(framebufferWidth, framebufferHeight);
            ping.resize(framebufferWidth, framebufferHeight);
            pong.resize(framebufferWidth, framebufferHeight);
            halfA.resize(Math.max(1, framebufferWidth / 2), Math.max(1, framebufferHeight / 2));
            halfB.resize(Math.max(1, framebufferWidth / 2), Math.max(1, framebufferHeight / 2));
            quarterA.resize(Math.max(1, framebufferWidth / 4), Math.max(1, framebufferHeight / 4));
            quarterB.resize(Math.max(1, framebufferWidth / 4), Math.max(1, framebufferHeight / 4));
            for (MenuBlurSlot slot : menuBlurSlots) {
                if (slot == null) {
                    continue;
                }
                slot.framebuffer.resize(framebufferWidth, framebufferHeight);
                slot.valid = false;
            }
            for (MenuBlurSlot slot : hudBlurSlots) {
                if (slot == null) {
                    continue;
                }
                slot.framebuffer.resize(Math.max(1, framebufferWidth / 2), Math.max(1, framebufferHeight / 2));
                slot.valid = false;
            }
            menuBlurCurrentValid = false;
            menuBlurPreviousValid = false;
            menuBlurRegion = null;
            menuOverlayValid = false;
            hudInputValid = false;
            hudHalfInputRevision = -1L;
            hudBlurPlanner.reset();
            invalidateHudKawaseCache();
            resized = true;
        }

        if (input == null || menuInput == null || hudHalfInput == null || nametagInput == null || ping == null || pong == null) {
            return false;
        }
        if (halfA == null || halfB == null || quarterA == null || quarterB == null) {
            return false;
        }

        if (cacheFrame) {
            if (cachedFramePrepared && !resized) {
                if (forceHudRefresh) {
                    invalidateHudKawaseCache();
                    forceHudRefresh = false;
                }
                return true;
            }
            long now = System.nanoTime();
            boolean guiOpen = client.gui.screen() != null;
            boolean needsCapture = hudRefreshClock.shouldCapture(hudInputValid, resized,
                    guiOpen, stableHudCapturePoint, now);
            if (needsCapture) {
                captureHudInput(client, framebufferWidth, framebufferHeight);
                hudRefreshClock.captured(now);
            }
            if (forceHudRefresh) {
                if (!needsCapture) invalidateHudKawaseCache();
                forceHudRefresh = false;
            }
            cachedFramePrepared = true;
            return true;
        }

        if (refreshNonCachedInput) {
            captureWorldInput(client, framebufferWidth, framebufferHeight);
        }
        return true;
    }

    private void captureWorldInput(Minecraft client, int framebufferWidth, int framebufferHeight) {
        if (immediateInput == null) {
            immediateInput = newTarget(framebufferWidth, framebufferHeight);
        }
        captureFramebufferInput(client, immediateInput, framebufferWidth, framebufferHeight, FilterMode.NEAREST, null);
        dualKawasePrepared = false;
        preparedHudGaussianRegionCount = 0;
    }

    private void captureMenuInput(Minecraft client, int framebufferWidth, int framebufferHeight) {
        captureFramebufferInput(client, menuInput, framebufferWidth, framebufferHeight, FilterMode.NEAREST, null);
    }

    public void captureMenuOverlayFrame() {
        try (Render2DState state = Render2DState.capture()) {
            captureMenuOverlayFrameInternal();
        }
    }

    private void captureMenuOverlayFrameInternal() {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null || client.gameRenderer.mainRenderTarget() == null) {
            return;
        }
        vorga.phazeclient.api.system.shape.batched.BatchedRectangle.flushIfBatching();
        if (!prepare2DFramebuffers(client, false, false)) {
            return;
        }

        int width = Math.max(1, client.getWindow().getWidth());
        int height = Math.max(1, client.getWindow().getHeight());

        if (menuOverlayInput == null) {
            menuOverlayInput = newTarget(width, height);
        } else if (menuOverlayInput.width() != width || menuOverlayInput.height() != height) {
            menuOverlayInput.resize(width, height);
        }

        captureFramebufferInput(client, menuOverlayInput, width, height, FilterMode.NEAREST, null);
        menuOverlayRevision++;
        menuOverlayValid = true;
    }

    private void captureHudInput(Minecraft client, int framebufferWidth, int framebufferHeight) {
        hudInputValid = false;
        cachedFramePrepared = false;
        invalidateHudKawaseCache();
        dualKawasePrepared = false;
        preparedHudGaussianRegionCount = 0;
        captureFramebufferInput(client, input, framebufferWidth, framebufferHeight, FilterMode.NEAREST, null);
        hudInputValid = true;
        hudInputRevision++;
    }

    private void captureNametagInput(Minecraft client, int framebufferWidth, int framebufferHeight) {
        captureFramebufferInput(client, nametagInput, framebufferWidth, framebufferHeight, FilterMode.NEAREST, null);
    }

    private void captureFramebufferInput(
            Minecraft client,
            PhazeOffscreen target,
            int framebufferWidth,
            int framebufferHeight,
            FilterMode filter,
            PhazeOffscreen halfTarget
    ) {
        GpuTextureView frame = client.gameRenderer.mainRenderTarget().getColorTextureView();
        if (frame == null || target.colorView() == null) return;
        PhazePass.copy(frame, RenderSystem.getSamplerCache().getClampToEdge(filter), 0, 0, framebufferWidth, framebufferHeight,
                target.colorView(), 0, 0, target.width(), target.height());
        if (halfTarget != null && halfTarget.colorView() != null) {
            PhazePass.copy(frame, linear(), 0, 0, framebufferWidth, framebufferHeight,
                    halfTarget.colorView(), 0, 0, halfTarget.width(), halfTarget.height());
        }
    }

    private static PhazeOffscreen newTarget(int width, int height) {
        PhazeOffscreen target = new PhazeOffscreen("Phaze blur", false);
        target.resize(width, height);
        return target;
    }

    private boolean applyDualKawaseBlur(
            Minecraft client,
            PhazeOffscreen sourceInput,
            float blurRadius,
            BlurRegion region,
            PhazeOffscreen output
    ) {
        if (sourceInput == null || output == null || halfA == null || halfB == null || quarterA == null || quarterB == null) {
            return false;
        }
        try (Render2DState state = Render2DState.capture()) {
        int w = sourceInput.width();
        int h = sourceInput.height();
        float quantizedRadius = Mth.clamp(blurRadius, 0.0f, 24.0f);

        float normalized = Mth.clamp(quantizedRadius / 8.0f, 0.0f, 1.0f);
        float downOffset1 = quantizedRadius * 0.08f;
        float downOffset2 = quantizedRadius * 0.10f;
        runDualKawasePass(sourceInput, halfA, downOffset1, true, region);
        runDualKawasePass(halfA, quarterA, downOffset2, true, region);

        int passes = 2;
        PhazeOffscreen src = quarterA;
        PhazeOffscreen dst = quarterB;
        for (int i = 0; i < passes; i++) {
            float offset = quantizedRadius * (0.18f + i * (0.02f + normalized * 0.015f));
            runDualKawasePass(src, dst, offset, true, region);
            PhazeOffscreen tmp = src;
            src = dst;
            dst = tmp;
        }

        float upOffset1 = quantizedRadius * 0.09f;
        runDualKawasePass(src, halfB, upOffset1, false, region);
        blitColorRegion(halfB, output, region, FilterMode.LINEAR);

        dualKawasePrepared = true;
        lastDualKawaseRadius = quantizedRadius;
        lastDualKawaseWidth = w;
        lastDualKawaseHeight = h;
        return true;
        }
    }

    private void blitColorRegion(PhazeOffscreen source, PhazeOffscreen target, BlurRegion region, FilterMode filter) {
        if (source.colorView() == null || target.colorView() == null) return;
        BlurRegion sourceRegion = scaleBlurRegion(region, source.width(), source.height());
        BlurRegion targetRegion = scaleBlurRegion(region, target.width(), target.height());
        PhazePass.copy(source.colorView(), RenderSystem.getSamplerCache().getClampToEdge(filter),
                sourceRegion.x, sourceRegion.y, sourceRegion.width, sourceRegion.height,
                target.colorView(), targetRegion.x, targetRegion.y, targetRegion.width, targetRegion.height);
    }

    private BlurRegion scaleBlurRegion(BlurRegion region, int targetWidth, int targetHeight) {
        if (region == null || input == null) {
            return new BlurRegion(0, 0, targetWidth, targetHeight);
        }

        float scaleX = targetWidth / (float) input.width();
        float scaleY = targetHeight / (float) input.height();
        int left = Mth.clamp(Mth.floor(region.x * scaleX) - 2, 0, targetWidth);
        int bottom = Mth.clamp(Mth.floor(region.y * scaleY) - 2, 0, targetHeight);
        int right = Mth.clamp(Mth.ceil((region.x + region.width) * scaleX) + 2, 0, targetWidth);
        int top = Mth.clamp(Mth.ceil((region.y + region.height) * scaleY) + 2, 0, targetHeight);
        return new BlurRegion(left, bottom, Math.max(1, right - left), Math.max(1, top - bottom));
    }

    private PhazeOffscreen applyOptimizedHudKawaseBlur(Minecraft client, float blurRadius, BlurRegion region) {
        if (hudHalfInput == null || quarterA == null || quarterB == null || region == null) {
            return null;
        }

        float radius = Mth.clamp(blurRadius, 0.0f, 24.0f);
        BlurRegion writeRegion = hudWriteRegion(region);
        int slotIndex = hudBlurCache.select(2, radius, region, writeRegion, hudInputRevision);
        MenuBlurSlot slot = acquireHudBlurSlot(slotIndex);
        if (hudBlurCache.selectedPrepared) {
            return slot.framebuffer;
        }
        try (Render2DState state = Render2DState.capture()) {
        ensureHudHalfInput();
        hudBlurCache.discardOverlapping(slotIndex, writeRegion);
        runHudKawasePasses(slot.framebuffer, radius, List.of(region));
        slot.valid = false;
        hudBlurCache.remember(slotIndex, 2, radius, region, writeRegion);
        return slot.framebuffer;
        }
    }

    private void prepareHudBlurGroups() {
        if (hudGroupsPrepared) return;
        hudGroupsPrepared = true;
        List<HudBlurPlanner.Group> groups = hudBlurPlanner.groups();
        if (groups.stream().noneMatch(group -> group.regions().size() > 1)) return;
        try (Render2DState state = Render2DState.capture()) {
            for (HudBlurPlanner.Group group : groups) {
                if (group.regions().size() <= 1) continue;
                List<BlurRegion> regions = new ArrayList<>(group.regions().size());
                BlurRegion union = null;
                BlurRegion writeUnion = null;
                boolean allPrepared = true;
                for (HudBlurPlanner.Rect rect : group.regions()) {
                    BlurRegion region = blurRegion(rect);
                    regions.add(region);
                    union = union == null ? region : unionBlurRegions(union, region);
                    BlurRegion write = hudWriteRegion(region);
                    writeUnion = writeUnion == null ? write : unionBlurRegions(writeUnion, write);
                    allPrepared &= hudBlurCache.hasPrepared(2, group.radius(), region, hudInputRevision);
                }
                if (allPrepared) continue;
                int index = hudBlurCache.select(2, group.radius(), union, writeUnion, hudInputRevision);
                MenuBlurSlot slot = acquireHudBlurSlot(index);
                ensureHudHalfInput();
                hudBlurCache.discardOverlapping(index, writeUnion);
                runHudKawasePasses(slot.framebuffer, group.radius(), regions);
                for (BlurRegion region : regions) {
                    hudBlurCache.remember(index, 2, group.radius(), region, hudWriteRegion(region));
                }
            }
        }
    }

    private void ensureHudHalfInput() {
        if (hudHalfInputRevision == hudInputRevision) return;
        blitColorRegion(input, hudHalfInput, null, FilterMode.LINEAR);
        hudHalfInputRevision = hudInputRevision;
    }

    private BlurRegion hudWriteRegion(BlurRegion region) {
        HudBlurPlanner.Rect half = HudBlurPlanner.scale(plannerRect(region), input.width(),
                input.height(), hudHalfInput.width(), hudHalfInput.height());
        return blurRegion(HudBlurPlanner.scale(half, hudHalfInput.width(), hudHalfInput.height(),
                input.width(), input.height()));
    }

    private static HudBlurPlanner.Rect plannerRect(BlurRegion region) {
        return new HudBlurPlanner.Rect(region.x, region.y, region.width, region.height);
    }

    private static BlurRegion blurRegion(HudBlurPlanner.Rect rect) {
        return new BlurRegion(rect.x(), rect.y(), rect.width(), rect.height());
    }

    private void runHudKawasePasses(PhazeOffscreen output, float radius, List<BlurRegion> regions) {
        int passes = radius > 16.0F ? 2 : 1;
        float normalized = Mth.clamp(radius / 24.0F, 0.0F, 1.0F);
        float[] offsets = new float[passes];
        for (int i = 0; i < passes; i++) {
            offsets[i] = i == 0 ? radius * 0.18F
                    : radius * (0.18F + 0.025F + normalized * 0.015F) * smoothHudRamp(radius, 16.0F, 24.0F);
        }
        List<HudBlurPlanner.Rect> outputRegions = new ArrayList<>(regions.size());
        for (BlurRegion region : regions) {
            outputRegions.add(HudBlurPlanner.scale(plannerRect(region), input.width(), input.height(),
                    output.width(), output.height()));
        }
        List<List<HudBlurPlanner.Rect>> quarterRegions = new ArrayList<>(passes + 1);
        for (int i = 0; i <= passes; i++) quarterRegions.add(null);
        quarterRegions.set(passes, requiredHudSource(outputRegions, output, quarterA, radius * 0.10F, false));
        for (int i = passes - 1; i >= 0; i--) {
            quarterRegions.set(i, requiredHudSource(quarterRegions.get(i + 1), quarterA, quarterA, offsets[i], true));
        }

        runHudKawasePass(hudHalfInput, quarterA, radius * 0.14F, true, quarterRegions.get(0));
        PhazeOffscreen src = quarterA;
        PhazeOffscreen dst = quarterB;
        for (int i = 0; i < passes; i++) {
            runHudKawasePass(src, dst, offsets[i], true, quarterRegions.get(i + 1));
            PhazeOffscreen swap = src;
            src = dst;
            dst = swap;
        }
        runHudKawasePass(src, output, radius * 0.10F, false, outputRegions);
    }

    private static float smoothHudRamp(float radius, float start, float end) {
        float t = Mth.clamp((radius - start) / (end - start), 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    private static List<HudBlurPlanner.Rect> requiredHudSource(List<HudBlurPlanner.Rect> regions,
            PhazeOffscreen target, PhazeOffscreen source, float offset, boolean downsample) {
        List<HudBlurPlanner.Rect> required = new ArrayList<>(regions.size());
        for (HudBlurPlanner.Rect region : regions) {
            required.add(HudBlurPlanner.requiredSource(region, target.width(), target.height(),
                    source.width(), source.height(), offset, downsample));
        }
        return required;
    }

    private void runHudKawasePass(PhazeOffscreen source, PhazeOffscreen target,
            float offset, boolean downsample, List<HudBlurPlanner.Rect> regions) {
        if (source.colorView() == null || target.colorView() == null || regions.isEmpty()) return;
        int[] rectangles = new int[regions.size() * 4];
        int i = 0;
        for (HudBlurPlanner.Rect region : regions) {
            rectangles[i++] = region.x();
            rectangles[i++] = region.y();
            rectangles[i++] = region.width();
            rectangles[i++] = region.height();
        }
        PhazePass.submit(target.colorView(), PhazePipelines.BLUR_DUAL_KAWASE, kawaseParams(source, offset, downsample),
                source.colorView(), linear(), rectangles);
    }

    private static float[] kawaseParams(PhazeOffscreen source, float offset, boolean downsample) {
        return new float[]{1.0F / source.width(), 1.0F / source.height(), offset, Float.intBitsToFloat(downsample ? 1 : 0)};
    }

    private void invalidateHudKawaseCache() {
        hudBlurCache.invalidate();
    }

    private void invalidateMenuBlurCache() {
        for (MenuBlurSlot slot : menuBlurSlots) {
            if (slot != null) {
                slot.valid = false;
                slot.regionKey = Long.MIN_VALUE;
            }
        }
    }

    private void ensureBlurSlots(MenuBlurSlot[] slots) {
        boolean complete = true;
        for (MenuBlurSlot slot : slots) complete &= slot != null;
        if (complete) return;

        int width;
        int height;
        if (input != null) {
            width = Math.max(1, input.width());
            height = Math.max(1, input.height());
        } else {
            Minecraft client = Minecraft.getInstance();
            width = Math.max(1, client.getWindow().getWidth());
            height = Math.max(1, client.getWindow().getHeight());
        }

        try (Render2DState state = Render2DState.capture()) {
        for (int i = 0; i < slots.length; i++) {
            if (slots[i] != null) continue;
            PhazeOffscreen framebufferCache = newTarget(width, height);
            slots[i] = new MenuBlurSlot(framebufferCache);
        }
        }
    }

    private MenuBlurSlot acquireHudBlurSlot(int index) {
        MenuBlurSlot slot = hudBlurSlots[index];
        if (slot != null) return slot;
        try (Render2DState state = Render2DState.capture()) {
            PhazeOffscreen framebufferCache = newTarget(hudHalfInput.width(), hudHalfInput.height());
            slot = new MenuBlurSlot(framebufferCache);
            hudBlurSlots[index] = slot;
        }
        return slot;
    }

    private static BlurRegion unionBlurRegions(BlurRegion a, BlurRegion b) {
        int left = Math.min(a.x, b.x);
        int bottom = Math.min(a.y, b.y);
        int right = Math.max(a.x + a.width, b.x + b.width);
        int top = Math.max(a.y + a.height, b.y + b.height);
        return new BlurRegion(left, bottom, right - left, top - bottom);
    }

    private void runDualKawasePass(
            PhazeOffscreen source,
            PhazeOffscreen target,
            float offset,
            boolean downsample,
            BlurRegion region
    ) {
        if (source.colorView() == null || target.colorView() == null) return;
        BlurRegion targetRegion = scaleBlurRegion(region, target.width(), target.height());
        PhazePass.submit(target.colorView(), PhazePipelines.BLUR_DUAL_KAWASE, kawaseParams(source, offset, downsample),
                source.colorView(), linear(),
                new int[]{targetRegion.x, targetRegion.y, targetRegion.width, targetRegion.height});
    }

    public float getPlayerSpeed(Minecraft client) {
        if (client == null || client.player == null) {
            return 0.0f;
        }
        if (worldSpaceSpeedPrepared) {
            return cachedPlayerSpeed;
        }
        worldSpaceSpeedPrepared = true;

        var playerPos = client.player.position();
        long currentTime = System.currentTimeMillis();

        if (Double.isNaN(lastPlayerX)) {
            lastPlayerX = playerPos.x;
            lastPlayerY = playerPos.y;
            lastPlayerZ = playerPos.z;
            lastSpeedCheckTime = currentTime;
            return 0.0f;
        }

        double deltaTime = (currentTime - lastSpeedCheckTime) / 1000.0;
        if (deltaTime < 0.05) {
            return cachedPlayerSpeed;
        }

        double dx = playerPos.x - lastPlayerX;
        double dy = playerPos.y - lastPlayerY;
        double dz = playerPos.z - lastPlayerZ;
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        cachedPlayerSpeed = (float) (distance / deltaTime);

        lastPlayerX = playerPos.x;
        lastPlayerY = playerPos.y;
        lastPlayerZ = playerPos.z;
        lastSpeedCheckTime = currentTime;

        return cachedPlayerSpeed;
    }

    private boolean applyGaussianBlur(Minecraft client, float blurRadius) {
        if (blurRadius <= 0.0F) {
            if (input.colorView() == null || pong.colorView() == null) return false;
            PhazePass.copy(input.colorView(), linear(), 0, 0, input.width(), input.height(),
                    pong.colorView(), 0, 0, pong.width(), pong.height());
            return true;
        }

        runGaussianPass(input, ping, 1.0F, 0.0F, blurRadius, null);
        runGaussianPass(ping, pong, 0.0F, 1.0F, blurRadius, null);
        return true;
    }

    private void runGaussianPass(PhazeOffscreen source, PhazeOffscreen target, float directionX, float directionY, float blurRadius, BlurRegion region) {
        if (source.colorView() == null || target.colorView() == null) return;
        int support = Mth.clamp(Math.round(blurRadius), 1, 64);
        float sigma = Math.max(1.0F, blurRadius * 0.55F);
        float[] params = {directionX, directionY, 1.0F / source.width(), 1.0F / source.height(), sigma, 1.0F,
                Float.intBitsToFloat(support)};
        PhazePass.submit(target.colorView(), PhazePipelines.BLUR_GAUSSIAN, params, source.colorView(), linear(),
                region != null ? new int[]{region.x, region.y, region.width, region.height} : null);
    }

    private BlurRegion computeHudGaussianRegion(Minecraft client, ShapeProperties shape, float blurRadius) {
        if (client == null || client.getWindow() == null || shape == null || shape.getMatrix() == null) {
            return null;
        }

        float scale = (float) client.getWindow().getGuiScale();
        Matrix4f matrix4f = shape.getMatrix().last().pose();
        float softness = Math.max(0.001F, shape.getSoftness());
        Vector3f pos = matrix4f.transformPosition(
                shape.getX() - softness / 2.0F,
                shape.getY() - softness / 2.0F,
                0.0F,
                scratchPosition
        ).mul(scale);
        Vector3f size = matrix4f.getScale(scratchScale).mul(scale);
        float width = (shape.getWidth() + softness) * size.x;
        float height = (shape.getHeight() + softness) * size.y;
        int margin = Math.max(2, Mth.ceil(blurRadius) + 2);

        int framebufferWidth = Math.max(1, client.getWindow().getWidth());
        int framebufferHeight = Math.max(1, client.getWindow().getHeight());
        int left = Mth.clamp(Mth.floor(pos.x) - margin, 0, framebufferWidth);
        int top = Mth.clamp(Mth.floor(pos.y) - margin, 0, framebufferHeight);
        int right = Mth.clamp(Mth.ceil(pos.x + width) + margin, 0, framebufferWidth);
        int bottom = Mth.clamp(Mth.ceil(pos.y + height) + margin, 0, framebufferHeight);

        if (right <= left || bottom <= top) {
            return null;
        }

        return new BlurRegion(left, framebufferHeight - bottom, right - left, bottom - top);
    }

    private boolean hasPreparedHudGaussianRegion(long key) {
        for (int i = 0; i < preparedHudGaussianRegionCount; i++) {
            if (preparedHudGaussianRegionKeys[i] == key) {
                return true;
            }
        }
        return false;
    }

    private void rememberPreparedHudGaussianRegion(long key) {
        if (preparedHudGaussianRegionCount >= preparedHudGaussianRegionKeys.length) {
            return;
        }
        preparedHudGaussianRegionKeys[preparedHudGaussianRegionCount++] = key;
    }

    private long computeHudGaussianRegionKey(BlurRegion region, float blurRadius) {
        long key = Float.floatToRawIntBits(blurRadius);
        key = key * 31L + region.x;
        key = key * 31L + region.y;
        key = key * 31L + region.width;
        key = key * 31L + region.height;
        return key;
    }

    private long computeMenuBlurRegionKey(BlurRegion region) {
        long key = region.x >> 1;
        key = key * 31L + (region.y >> 1);
        key = key * 31L + (region.width >> 1);
        key = key * 31L + (region.height >> 1);
        return key;
    }

    private MenuBlurSlot acquireMenuBlurSlot(long regionKey, long now) {
        ensureBlurSlots(menuBlurSlots);
        MenuBlurSlot oldest = menuBlurSlots[0];
        for (MenuBlurSlot slot : menuBlurSlots) {
            if (slot.regionKey == regionKey) {
                slot.lastUseNs = now;
                return slot;
            }
            if (!slot.valid || slot.lastUseNs < oldest.lastUseNs) {
                oldest = slot;
            }
        }

        oldest.regionKey = regionKey;
        oldest.lastUseNs = now;
        oldest.valid = false;
        return oldest;
    }
    private record BlurRegion(int x, int y, int width, int height) {
        private boolean contains(BlurRegion other) {
            return other.x >= x && other.y >= y
                    && other.x + other.width <= x + width && other.y + other.height <= y + height;
        }

        private boolean intersects(BlurRegion other) {
            return x < other.x + other.width && other.x < x + width
                    && y < other.y + other.height && other.y < y + height;
        }

        private BlurRegion expand(float radius, int framebufferWidth, int framebufferHeight) {
            int margin = Math.max(0, (int) Math.ceil(radius));
            int left = Math.max(0, x - margin);
            int bottom = Math.max(0, y - margin);
            int right = Math.min(framebufferWidth, x + width + margin);
            int top = Math.min(framebufferHeight, y + height + margin);
            return new BlurRegion(left, bottom, right - left, top - bottom);
        }
    }

    private static final class HudBlurCache {
        private final BlurRegion[][] regions = new BlurRegion[MENU_BLUR_CACHE_SLOTS][MAX_PREPARED_HUD_KAWASE_REGIONS];
        private final BlurRegion[][] writes = new BlurRegion[MENU_BLUR_CACHE_SLOTS][MAX_PREPARED_HUD_KAWASE_REGIONS];
        private final int[][] modes = new int[MENU_BLUR_CACHE_SLOTS][MAX_PREPARED_HUD_KAWASE_REGIONS];
        private final float[][] radii = new float[MENU_BLUR_CACHE_SLOTS][MAX_PREPARED_HUD_KAWASE_REGIONS];
        private final int[] counts = new int[MENU_BLUR_CACHE_SLOTS];
        private final long[] lastUse = new long[MENU_BLUR_CACHE_SLOTS];
        private long revision = Long.MIN_VALUE;
        private long sequence;
        private boolean selectedPrepared;

        private void invalidate() {
            revision = Long.MIN_VALUE;
            selectedPrepared = false;
            java.util.Arrays.fill(counts, 0);
            for (BlurRegion[] slot : regions) java.util.Arrays.fill(slot, null);
            for (BlurRegion[] slot : writes) java.util.Arrays.fill(slot, null);
        }

        private boolean contains(int slot, int mode, float radius, BlurRegion region) {
            for (int i = 0; i < counts[slot]; i++) {
                if (modes[slot][i] == mode && Float.floatToIntBits(radii[slot][i]) == Float.floatToIntBits(radius)
                        && regions[slot][i].contains(region)) return true;
            }
            return false;
        }

        private boolean hasPrepared(int mode, float radius, BlurRegion region, long sourceRevision) {
            if (revision != sourceRevision) return false;
            for (int slot = 0; slot < regions.length; slot++) {
                if (contains(slot, mode, radius, region)) return true;
            }
            return false;
        }

        private int select(int mode, float radius, BlurRegion region, BlurRegion write, long sourceRevision) {
            selectedPrepared = false;
            if (revision != sourceRevision) {
                invalidate();
                revision = sourceRevision;
            }
            int best = 0;
            int bestOverlaps = Integer.MAX_VALUE;
            for (int slot = 0; slot < regions.length; slot++) {
                if (contains(slot, mode, radius, region)) {
                    selectedPrepared = true;
                    lastUse[slot] = ++sequence;
                    return slot;
                }
                int overlaps = 0;
                for (int i = 0; i < counts[slot]; i++) {
                    if (write.intersects(writes[slot][i])) overlaps++;
                }
                if (overlaps == 0 && counts[slot] == regions[slot].length) overlaps = 1;
                if (overlaps < bestOverlaps || (overlaps == bestOverlaps
                        && (overlaps == 0 ? counts[slot] > counts[best] : lastUse[slot] < lastUse[best]))) {
                    best = slot;
                    bestOverlaps = overlaps;
                }
            }
            lastUse[best] = ++sequence;
            return best;
        }

        private void discardOverlapping(int slot, BlurRegion write) {
            int kept = 0;
            for (int i = 0; i < counts[slot]; i++) {
                if (write.intersects(writes[slot][i])) continue;
                regions[slot][kept] = regions[slot][i];
                writes[slot][kept] = writes[slot][i];
                modes[slot][kept] = modes[slot][i];
                radii[slot][kept++] = radii[slot][i];
            }
            if (kept < counts[slot]) {
                java.util.Arrays.fill(regions[slot], kept, counts[slot], null);
                java.util.Arrays.fill(writes[slot], kept, counts[slot], null);
            }
            counts[slot] = kept;
        }

        private void remember(int slot, int mode, float radius, BlurRegion region, BlurRegion write) {
            int kept = counts[slot];
            if (kept == regions[slot].length) {
                System.arraycopy(regions[slot], 1, regions[slot], 0, --kept);
                System.arraycopy(writes[slot], 1, writes[slot], 0, kept);
                System.arraycopy(modes[slot], 1, modes[slot], 0, kept);
                System.arraycopy(radii[slot], 1, radii[slot], 0, kept);
            }
            regions[slot][kept] = region;
            writes[slot][kept] = write;
            modes[slot][kept] = mode;
            radii[slot][kept++] = radius;
            counts[slot] = kept;
        }
    }

    private static final class HudRefreshClock {
        private long interval;
        private long next;
        private boolean initialized;

        private HudRefreshClock(int fps) { setFps(fps); }

        private void setFps(int fps) {
            interval = 1_000_000_000L / Math.max(10, Math.min(360, fps));
            reset();
        }

        private void reset() { initialized = false; }

        private boolean shouldCapture(boolean valid, boolean resized, boolean guiOpen, boolean stable, long now) {
            return !valid || resized || ((!guiOpen || stable) && (!initialized || now - next >= 0L));
        }

        private void captured(long now) {
            if (!initialized || now - next < 0L) next = now + interval;
            else next = now + interval - (now - next) % interval;
            initialized = true;
        }
    }

    private static final class MenuBlurSlot {
        private final PhazeOffscreen framebuffer;
        private long regionKey = Long.MIN_VALUE;
        private long sourceRevision = Long.MIN_VALUE;
        private long lastRefreshNs = 0L;
        private long lastUseNs = 0L;
        private float blurRadius = -1.0f;
        private boolean valid = false;

        private MenuBlurSlot(PhazeOffscreen framebuffer) {
            this.framebuffer = framebuffer;
        }
    }

    private record PreparedBlurState(GpuTextureView sourceTexture, int blurMode, float blurRadius) {
    }

    private static float maxCornerRadius(Vector4f radius) {
        return Math.max(Math.max(radius.x, radius.y), Math.max(radius.z, radius.w));
    }
}
