package vorga.phazeclient.api.system.shape.implement;

import vorga.phazeclient.base.util.render.GuiMatrix;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import vorga.phazeclient.api.system.gfx.*;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import vorga.phazeclient.api.system.shape.implement.BlurFramebuffers.MenuBlurSlot;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import vorga.phazeclient.api.system.shape.Shape;
import vorga.phazeclient.api.system.shape.ShapeProperties;
import vorga.phazeclient.base.util.color.ColorUtil;
import vorga.phazeclient.api.system.hud.BatchedHudBuffer;
import vorga.phazeclient.api.system.hud.HudBlurPlanner;
import vorga.phazeclient.api.system.hud.HudBlurResolveKey;
import vorga.phazeclient.api.system.hud.Render2DState;
import vorga.phazeclient.api.system.hud.HudCapture;
import vorga.phazeclient.api.system.hud.MenuBlurCache;
import vorga.phazeclient.api.system.shape.batched.GuiBatch;
import vorga.phazeclient.implement.features.modules.client.Theme;


import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;


public class Blur implements Shape {
    public static final Blur INSTANCE = new Blur();

    public static boolean hudImmediateDrawsSuppressed = false;
    private static final float HUD_GAUSSIAN_STRENGTH_MULTIPLIER = 2.5F;
    private static final float HUD_FINE_KAWASE_THRESHOLD = 8.0F;

    private final BlurFramebuffers targets = new BlurFramebuffers();
    private final MenuBlurCache<BlurRegion> menuBlurCache = new MenuBlurCache<>();

    private boolean hudBatchMode = false;
    private final NametagBlurState nametags = new NametagBlurState();
    private int labelDivisor = 2;
    private boolean hudInputValid = false;
    private boolean useLiveHudSource;
    private final HudBlurSchedule schedule = new HudBlurSchedule();
    private final HudKawasePasses hudPasses = new HudKawasePasses(targets);
    private Object lastObservedScreen = null;
    private final Vector3f scratchScale = new Vector3f();
    private final Vector4f scratchRound = new Vector4f();
    private static final Vector4f ZERO_ROUND = new Vector4f();

    public void beginCachedFrame() {
        releaseLiveHudSource();
        Minecraft client = Minecraft.getInstance();
        observeScreen(client == null ? null : client.gui.screen());
        hudInputValid = false;
        hudBatchMode = true;
        schedule.beginFrame();
    }

    private void observeScreen(Object screen) {
        if (screen == lastObservedScreen) return;
        // Only share region hints. Every transition still requires fresh world input and fresh resolves.
        boolean keepRegions = isWorldOrChat(lastObservedScreen) && isWorldOrChat(screen);
        lastObservedScreen = screen;
        BatchedHudBuffer.INSTANCE.invalidate();
        invalidatePixels();
        schedule.selectLayout(screen != null && screen.getClass() == ChatScreen.class, keepRegions);
    }

    private static boolean isWorldOrChat(Object screen) {
        return screen == null || screen.getClass() == ChatScreen.class;
    }

    private void invalidatePixels() {
        hudInputValid = false;
        useLiveHudSource = false;
        schedule.invalidatePixels();
        invalidateMenuBlurCache();
    }

    private void invalidateSnapshots() {
        invalidatePixels();
        schedule.clearGeometry();
    }

    public void captureBaseFrameForBlur(boolean allowReuse) {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null || BlurFramebuffer.main() == null) {
            return;
        }

        ensureTargets(client);
        if (!hudInputValid) captureHudInput(client, allowReuse);
    }

    public void endCachedFrame() {
        releaseLiveHudSource();
        hudBatchMode = false;
        schedule.endFrame();
    }

    private void releaseLiveHudSource() {
        if (useLiveHudSource) useLiveHudSource = hudInputValid = false;
    }

    public void cleanup() {
        RenderSystem.assertOnRenderThread();
        Throwable failure = null;
        try { GuiBatch.flush(); } catch (RuntimeException | Error problem) { failure = problem; }
        var released = targets.detach();
        hudPasses.clear();
        hudBatchMode = false;
        nametags.reset();
        hudInputValid = useLiveHudSource = false;
        schedule.reset();
        invalidateMenuBlurCache();
        lastObservedScreen = null;
        failure = BlurFramebuffers.delete(released, failure);
        if (failure instanceof Error error) throw error;
        if (failure instanceof RuntimeException exception) throw exception;
    }

    @Override
    public void render(ShapeProperties shape) {
        render(shape, false, false, 0, 0, 0);
    }

    public void renderGaussian(ShapeProperties shape) {
        renderGaussian(shape, false);
    }

    public void renderGaussianOverlay(ShapeProperties shape) {
        renderGaussian(shape, true);
    }

    private void renderGaussian(ShapeProperties shape, boolean overlaySource) {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null || BlurFramebuffer.main() == null) {
            return;
        }
        vorga.phazeclient.api.system.shape.batched.BatchedRectangle.flushIfBatching();
        observeScreen(client.gui.screen());
        if (!prepareBlurFramebuffers(client, false, false)) {
            return;
        }
        Theme theme = Theme.getInstance();
        float blurRadius = Math.max(0.0F, shape.getQuality()) * theme.getHudBlurRadiusMultiplier();
        BlurRegion blurRegion = computeHudGaussianRegion(client, shape, blurRadius);
        long now = System.nanoTime();

        boolean useOverlay = overlaySource && menuBlurCache.hasOverlay() && targets.menuOverlayInput != null;
        if (!useOverlay && menuBlurCache.needsCapture(now)) {
            captureBlurFramebufferInput(client, targets.menuInput);
            menuBlurCache.captured(now);
        }

        MenuBlurCache.Entry<BlurRegion> entry = menuBlurCache.select(blurRegion, useOverlay, blurRadius);
        MenuBlurSlot slot = targets.acquireMenuBlurSlot(entry);
        if (!entry.valid()) {
            slot.resolvedKey = null;
            BlurFramebuffer source = useOverlay ? targets.menuOverlayInput : targets.menuInput;
            if (!applyDualKawaseBlur(source, blurRadius, blurRegion, slot.framebuffer)) return;
            entry.prepared(now);
        }
        float scale = (float) client.getWindow().getGuiScale();
        float alpha = vorga.phazeclient.api.system.draw.PhazeAlpha.get();
        Matrix4f matrix4f = shape.getMatrix().last().pose();
        Vector3f size = matrix4f.getScale(scratchScale).mul(scale);
        Vector4f round = scratchRound.set(shape.getRound()).mul(size.y);
        float softness = Math.max(0.001F, shape.getSoftness());
        float width = shape.getWidth() * size.x;
        float height = shape.getHeight() * size.y;
        float padX = Math.max(0.5F, softness * size.x * 0.5F);
        float padY = Math.max(0.5F, softness * size.y * 0.5F);
        float localPadX = padX / Math.max(0.001F, size.x);
        float localPadY = padY / Math.max(0.001F, size.y);
        int color = ColorUtil.multAlpha(shape.getColor().x, alpha);
        int blurMode = theme.getHudBlurMode();
        GpuTextureView compositeSource = slot.framebuffer.getColorAttachmentView();
        float compositeRadius = blurRadius;
        if (blurMode != 5) {
            GpuTextureView resolved = resolveMenuBlur(slot, shape, matrix4f, localPadX, localPadY,
                    width, height, blurRadius, blurMode);
            if (resolved != null) {
                compositeSource = resolved;
                compositeRadius = 0;
                blurMode = 0;
            }
        }

        drawComposite(
                gaussianQuad(shape, matrix4f, localPadX, localPadY, color),
                compositeSource,
                null,
                width, height,
                round,
                softness,
                compositeRadius,
                blurMode,
                noTint(),
                1.0F,
                false,
                padX,
                padY);
    }

    private record BlurQuad(Matrix4f matrix,float x,float y,float width,float height,int color) {}
    private BlurQuad gaussianQuad(ShapeProperties shape,Matrix4f matrix,float padX,float padY,int color) {
        return new BlurQuad(new Matrix4f(matrix),shape.getX()-padX,shape.getY()-padY,shape.getWidth()+padX*2,shape.getHeight()+padY*2,color);
    }

    private GpuTextureView resolveMenuBlur(MenuBlurSlot slot,ShapeProperties shape,Matrix4f matrix,
                                         float padX,float padY,float width,float height,float radius,int mode) {
        if (mode == 5) return null;
        var main=BlurFramebuffer.main();
        var source=slot.framebuffer.getColorAttachmentView();
        var target=main.getColorAttachmentView();
        var window=Minecraft.getInstance().getWindow();
        float guiWidth=window.getGuiScaledWidth(),guiHeight=window.getGuiScaledHeight();
        float x=shape.getX()-padX,y=shape.getY()-padY,w=shape.getWidth()+padX*2,h=shape.getHeight()+padY*2;
        if(slot.resolvedKey!=null && slot.resolvedKey.matches(source,target,slot.entry.sourceRevision(),slot.entry.lastRefreshNs(),radius,mode,x,y,w,h,
                main.textureWidth,main.textureHeight,guiWidth,guiHeight,matrix)) return slot.resolved.getColorAttachmentView();
        slot.ensureResolve(); slot.resolvedKey=null;
        try (Render2DState ignored = Render2DState.capture()) {
            vorga.phazeclient.api.system.shape.batched.GuiClipState.onDisable();
            slot.resolved.offscreen.beginWindowCapture();
            boolean success=false;
            try { drawComposite(gaussianQuad(shape,matrix,padX,padY,0xFFFFFFFF),source,null,width,height,ZERO_ROUND,1,radius,mode,noTint(),1,true,0,0);success=true; }
            finally { slot.resolved.offscreen.endCapture(success); }
        }
        slot.resolvedKey=new HudBlurResolveKey(source,target,slot.entry.sourceRevision(),slot.entry.lastRefreshNs(),radius,mode,x,y,w,h,
                main.textureWidth,main.textureHeight,guiWidth,guiHeight,matrix);
        return slot.resolved.getColorAttachmentView();
    }

    public void renderCached(ShapeProperties shape) {
        if (hudImmediateDrawsSuppressed) {
            return;
        }
        render(shape, true, false, 0, 0, 0);
    }

    /** Returns true when the queued blur also owns the fill and border. Otherwise the caller draws both. */
    public boolean renderCachedPanel(ShapeProperties shape, int fillColor, int borderColor, float borderThickness) {
        return !hudImmediateDrawsSuppressed && render(shape, true, true, fillColor, borderColor, borderThickness);
    }

    /** Called at late world submission, when all opaque player models are in the main target. */
    public GpuTextureView nametagInput(Minecraft client) {
        ensureTargets(client);
        BlurFramebuffer target = targets.labelSource(labelDivisor);
        int width = target.textureWidth, height = target.textureHeight;
        if (!nametags.prepared(width, height)) {
            long now = System.nanoTime();
            if (nametags.needsCapture(width, height, now)) {
                // Read the finished scene directly. No full-size copy and no read/write feedback.
                BlurFramebuffer source = BlurFramebuffer.main();
                if (labelDivisor == 4) {
                    runDualKawasePass(source, targets.halfA, 0.75F, true, null);
                    source = targets.halfA;
                }
                runDualKawasePass(source, target, 0.75F, true, null);
                nametags.captured(width, height, now);
            }
        }
        return target.getColorAttachmentView();
    }

    public float labelKernelStep(float radiusPixels) {
        return Math.min(1.15F, radiusPixels / (3.111111F * labelDivisor));
    }

    public void beginWorldSpaceFrame(float radius) {
        Minecraft client = radius > 0 ? Minecraft.getInstance() : null;
        int divisor = radius > 14 ? 4 : 2;
        if (labelDivisor != divisor) nametags.invalidateCapture();
        labelDivisor = divisor;
        nametags.begin(client == null ? null : client.player);
    }

    /** Compatibility entry for native late nametag submission. The source is copied before any backdrop writes. */
    public void prepareWorldRectInput() {
        Minecraft client = Minecraft.getInstance();
        if (client != null && client.getWindow() != null && client.gameRenderer.mainRenderTarget() != null) nametagInput(client);
    }

    public void renderWorldRect(Matrix4f matrix, float x, float y, float width, float height,
                                float quality, int tintColor, boolean drawFallback, float opacity) {
        if (width <= 0 || height <= 0) return;
        Minecraft client = Minecraft.getInstance();
        float alpha = Mth.clamp(opacity, 0, 1);
        GpuTextureView frame = client != null && client.getWindow() != null && client.gameRenderer.mainRenderTarget() != null
                ? nametagInput(client) : null;
        if (drawFallback) renderWorldTint(matrix, x, y, width, height, tintColor);
        if (alpha <= 0.001F || frame == null || frame.isClosed()) return;
        Theme theme = Theme.getInstance();
        float[] params = new float[34];
        params[4] = ((tintColor >>> 16) & 255) / 255F;
        params[5] = ((tintColor >>> 8) & 255) / 255F;
        params[6] = (tintColor & 255) / 255F;
        params[7] = (tintColor >>> 24) / 255F;
        params[8] = params[9] = params[10] = 1;
        params[11] = alpha;
        params[12] = width; params[13] = height;
        params[16] = client.getWindow().getWidth(); params[17] = client.getWindow().getHeight();
        params[18] = 0.001F;
        params[19] = Math.max(0, quality) * theme.getHudBlurRadiusMultiplier() / labelDivisor;
        params[20] = 1;
        params[21] = Float.intBitsToFloat(theme.getHudBlurMode());
        params[22] = Float.intBitsToFloat(1);
        var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        PhazeQuad.submit(PhazePipelines.BLUR_MASK_DEPTH_TESTED, matrix, x, y, width, height, params,
                frame, sampler, frame, sampler);
    }

    public void renderWorldTint(Matrix4f matrix, float x, float y, float width, float height, int tintColor) {
        if ((tintColor >>> 24) == 0 || width <= 0 || height <= 0) return;
        vorga.phazeclient.api.system.gfx.PhazeMesh.quads()
                .vertex(matrix, x, y, tintColor).vertex(matrix, x, y + height, tintColor)
                .vertex(matrix, x + width, y + height, tintColor).vertex(matrix, x + width, y, tintColor)
                .submit(PhazePipelines.COLORED_UNDEPTHED);
    }

    public void renderCachedBatch(List<ShapeProperties> shapes) {
        if (hudImmediateDrawsSuppressed || shapes == null || shapes.isEmpty()) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null || BlurFramebuffer.main() == null) {
            return;
        }
        vorga.phazeclient.api.system.shape.batched.BatchedRectangle.flushIfBatching();
        if (!prepareBlurFramebuffers(client, true, true)) {
            return;
        }

        PreparedBlurState batchState = resolvePreparedBatchBlurState(client, shapes);
        for (ShapeProperties shape : shapes) {
            if (shape == null) continue;
            if (batchState != null && computeHudGaussianRegion(client, shape, 0.0F) == null) continue;
            renderPreparedShape(client, shape, true, batchState, false, 0, 0, 0);
        }
    }

    private boolean render(ShapeProperties shape, boolean cacheFrame, boolean panel,
                           int fillColor, int borderColor, float borderThickness) {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null || BlurFramebuffer.main() == null) {
            return false;
        }

        vorga.phazeclient.api.system.shape.batched.BatchedRectangle.flushIfBatching();

        if (!prepareBlurFramebuffers(client, cacheFrame, true)) {
            return false;
        }

        return renderPreparedShape(client, shape, cacheFrame, null, panel, fillColor, borderColor, borderThickness);
    }

    private boolean renderPreparedShape(Minecraft client, ShapeProperties shape, boolean useHudCache,
                                        PreparedBlurState batchState, boolean panel,
                                        int fillColor, int borderColor, float borderThickness) {
        PreparedBlurState preparedState = batchState != null ? batchState : resolvePreparedBlurState(client, shape, useHudCache);
        if (preparedState == null) return false;

        float scale = (float) client.getWindow().getGuiScale();
        float alpha = vorga.phazeclient.api.system.draw.PhazeAlpha.get();
        Vector3f size = shape.getMatrix().last().pose().getScale(scratchScale).mul(scale);
        Vector4f round = scratchRound.set(shape.getRound()).mul(size.y);
        float softness = Math.max(0.001F, shape.getSoftness());
        float width = shape.getWidth() * size.x;
        float height = shape.getHeight() * size.y;
        float padX = Math.max(0.5F, softness * size.x * 0.5F);
        float padY = Math.max(0.5F, softness * size.y * 0.5F);
        float localPadX = padX / Math.max(0.001F, size.x);
        float localPadY = padY / Math.max(0.001F, size.y);
        int color = ColorUtil.multAlpha(shape.getColor().x, alpha);

        Matrix4f matrix4f = shape.getMatrix().last().pose();
        drawComposite(
                gaussianQuad(shape,matrix4f,localPadX,localPadY,color),
                preparedState.sourceTexture(),
                null,
                width, height,
                round,
                softness,
                preparedState.blurRadius(),
                preparedState.blurMode(),
                noTint(),
                1.0F,
                false,
                padX,
                padY, panel, fillColor, borderColor, borderThickness * size.y);
        return panel;
    }

    private PreparedBlurState resolvePreparedBlurState(Minecraft client, ShapeProperties shape, boolean useHudCache) {
        BlurRegion visible = computeHudGaussianRegion(client, shape, 0.0F);
        if (visible == null) return null;
        Theme theme = Theme.getInstance();
        int mode = theme.getHudBlurMode();
        float radius = Math.max(0.0F, shape.getQuality()) * theme.getHudBlurRadiusMultiplier();
        if (useHudCache && mode == 2 && radius > 0 && hudInputValid) {
            PreparedBlurState prepared = resolveHudFilter(radius, visible);
            if (prepared != null) return prepared;
        }
        BlurFramebuffer source = useHudCache ? hudSource() : targets.immediateInput;
        return source == null ? null : new PreparedBlurState(source.getColorAttachmentView(), mode, radius);
    }

    private PreparedBlurState resolveHudFilter(float radius, BlurRegion visible) {
        // The pass plan already expands each source footprint for every tap, including bilinear reads.
        float requested = radius * HUD_GAUSSIAN_STRENGTH_MULTIPLIER;
        float strength = schedule.request(requested, visible);
        if (strength <= HUD_FINE_KAWASE_THRESHOLD) {
            return new PreparedBlurState(hudSource().getColorAttachmentView(), 4, strength);
        }
        prepareHudBlurGroups();
        BlurFramebuffer prepared = applyOptimizedHudKawaseBlur(strength, visible);
        if (prepared == null) return null;
        return new PreparedBlurState(prepared.getColorAttachmentView(), strength < 12.0F ? 5 : 0,
                strength < 12.0F ? strength : 0.0F);
    }

    private PreparedBlurState resolvePreparedBatchBlurState(Minecraft client, List<ShapeProperties> shapes) {
        if (client == null || shapes == null || shapes.isEmpty() || !hudInputValid) {
            return null;
        }
        Theme theme = Theme.getInstance();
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
            } else if (sharedRadius != radius) {
                return null;
            }
            BlurRegion region = computeHudGaussianRegion(client, shape, 0.0F);
            if (region != null) {
                union = union == null ? region : union.union(region);
                regionArea += (long) region.width * region.height;
            }
        }
        if (sharedRadius <= 0.0f || union == null) {
            return null;
        }
        if ((long) union.width * union.height > regionArea) return null;

        return resolveHudFilter(sharedRadius, union);
    }

    private boolean prepareBlurFramebuffers(Minecraft client, boolean cacheFrame, boolean refreshNonCachedInput) {
        ensureTargets(client);
        if (cacheFrame) {
            if (useLiveHudSource) releaseLiveHudSource();
            if (!hudInputValid) captureHudInput(client, false);
        } else if (refreshNonCachedInput) {
            captureBlurFramebufferInput(client, targets.immediateInput);
        }
        return true;
    }

    private void ensureTargets(Minecraft client) {
        int framebufferWidth = Math.max(1, client.getWindow().getWidth());
        int framebufferHeight = Math.max(1, client.getWindow().getHeight());
        boolean resized = targets.needsResize(framebufferWidth, framebufferHeight);
        if (resized) {
            if (targets.input != null) {
                vorga.phazeclient.api.system.shape.batched.GuiBatch.flush();
                hudPasses.clear();
            }
            // Revoke all previous captures even when a driver fails halfway through resizing.
            invalidateSnapshots();
            nametags.invalidateCapture();
            targets.resize(framebufferWidth, framebufferHeight);
        }

    }

    public void captureMenuOverlayFrame() {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null || BlurFramebuffer.main() == null) {
            return;
        }

        vorga.phazeclient.api.system.shape.batched.BatchedRectangle.flushIfBatching();
        observeScreen(client.gui.screen());
        if (!prepareBlurFramebuffers(client, false, false)) {
            return;
        }

        captureBlurFramebufferInput(client, targets.overlay());
        menuBlurCache.capturedOverlay();
    }

    private void captureHudInput(Minecraft client, boolean allowReuse) {
        GuiBatch.flush();
        hudInputValid = false;
        useLiveHudSource = false;
        captureBlurFramebufferInput(client, targets.input);
        hudInputValid = true;
        if (allowReuse && isWorldOrChat(client.gui.screen()) && client.level != null) {
            var camera = client.gameRenderer.mainCamera();
            var pos = camera.position();
            schedule.captureLive(System.nanoTime(), camera.yRot(), camera.xRot(), pos.x, pos.y, pos.z);
        } else schedule.captureFresh();
    }

    private BlurFramebuffer hudSource() { return targets.input; }

    private void captureBlurFramebufferInput(Minecraft client, BlurFramebuffer target) {
        blitBlurFramebuffer(BlurFramebuffer.main(), target, FilterMode.NEAREST, null);
    }

    private static void blitBlurFramebuffer(BlurFramebuffer source,BlurFramebuffer target,FilterMode filter,BlurRegion clip) {
        if(clip==null) clip=new BlurRegion(0,0,target.textureWidth,target.textureHeight);
        PhazePass.submit(target.getColorAttachmentView(),PhazePipelines.BLIT_REGION,new float[]{0,0,source.textureWidth,source.textureHeight,0,0,target.textureWidth,target.textureHeight},source.getColorAttachmentView(),
                RenderSystem.getSamplerCache().getClampToEdge(filter),new int[]{clip.x,clip.y,clip.width,clip.height});
    }

    private boolean applyDualKawaseBlur(
            BlurFramebuffer sourceInput,
            float blurRadius,
            BlurRegion region,
            BlurFramebuffer output
    ) {
        if (sourceInput == null || output == null || targets.halfA == null || targets.halfB == null || targets.quarterA == null || targets.quarterB == null) {
            return false;
        }

        float quantizedRadius = Mth.clamp(blurRadius, 0.0f, 24.0f);

        float normalized = Mth.clamp(quantizedRadius / 8.0f, 0.0f, 1.0f);
        float downOffset1 = quantizedRadius * 0.08f;
        float downOffset2 = quantizedRadius * 0.10f;
        runDualKawasePass(sourceInput, targets.halfA, downOffset1, true, region);
        runDualKawasePass(targets.halfA, targets.quarterA, downOffset2, true, region);

        int passes = 2;
        BlurFramebuffer src = targets.quarterA;
        BlurFramebuffer dst = targets.quarterB;
        for (int i = 0; i < passes; i++) {
            float offset = quantizedRadius * (0.18f + i * (0.02f + normalized * 0.015f));
            runDualKawasePass(src, dst, offset, true, region);
            BlurFramebuffer tmp = src;
            src = dst;
            dst = tmp;
        }

        float upOffset1 = quantizedRadius * 0.09f;
        runDualKawasePass(src, targets.halfB, upOffset1, false, region);
        blitColorRegion(targets.halfB, output, region, FilterMode.LINEAR);

        return true;
    }

    private void blitColorRegion(BlurFramebuffer source, BlurFramebuffer target, BlurRegion region, FilterMode filter) {

        BlurRegion targetRegion = scaleBlurRegion(region, target.textureWidth, target.textureHeight);
        blitBlurFramebuffer(source, target, filter, targetRegion);
    }

    private BlurRegion scaleBlurRegion(BlurRegion region, int targetWidth, int targetHeight) {
        if (region == null || targets.input == null) {
            return new BlurRegion(0, 0, targetWidth, targetHeight);
        }

        float scaleX = targetWidth / (float) targets.input.textureWidth;
        float scaleY = targetHeight / (float) targets.input.textureHeight;
        int left = Mth.clamp(Mth.floor(region.x * scaleX) - 2, 0, targetWidth);
        int bottom = Mth.clamp(Mth.floor(region.y * scaleY) - 2, 0, targetHeight);
        int right = Mth.clamp(Mth.ceil((region.x + region.width) * scaleX) + 2, 0, targetWidth);
        int top = Mth.clamp(Mth.ceil((region.y + region.height) * scaleY) + 2, 0, targetHeight);
        return new BlurRegion(left, bottom, Math.max(1, right - left), Math.max(1, top - bottom));
    }

    private BlurFramebuffer applyOptimizedHudKawaseBlur(float blurRadius, BlurRegion region) {
        if (targets.hudHalfInput == null || targets.quarterA == null || targets.quarterB == null || region == null) {
            return null;
        }
        float radius = Mth.clamp(blurRadius, 0.0f, 24.0f);
        int ready = schedule.find(radius, region);
        if (ready >= 0) return targets.acquireHudBlurSlot(ready);
        var rect = new HudBlurPlanner.Rect(region.x, region.y, region.width, region.height);
        BlurRegion write = HudBlurSchedule.writeRegion(rect, targets.input.textureWidth, targets.input.textureHeight,
                targets.hudHalfInput.textureWidth, targets.hudHalfInput.textureHeight);
        int index = schedule.select(write);
        BlurFramebuffer target = targets.acquireHudBlurSlot(index);
        if (schedule.discardOverlaps(index, write, 1)) GuiBatch.flush();
        hudPasses.run(hudSource(), target, radius, List.of(rect));
        schedule.publish(index, radius, region, write);
        return target;
    }

    private void prepareHudBlurGroups() {
        if (targets.hudHalfInput == null || targets.input == null) return;
        var groups = schedule.groups(targets.input.textureWidth, targets.input.textureHeight,
                targets.hudHalfInput.textureWidth, targets.hudHalfInput.textureHeight);
        for (int i = 0; i < groups.size(); i++) {
            var group = groups.get(i);
            if (schedule.retained(group)) continue;
            int index = schedule.select(group.union());
            BlurFramebuffer target = targets.acquireHudBlurSlot(index);
            if (schedule.discardOverlaps(index, group.union(), group.regions().size())) GuiBatch.flush();
            hudPasses.run(hudSource(), target, group.plan().radius(), group.plan().regions());
            schedule.publish(index, group);
        }
    }

    public void invalidateHudKawaseCachePublic() {
        schedule.invalidatePixels();
    }

    private void invalidateMenuBlurCache() {
        menuBlurCache.invalidate();
        targets.invalidateMenuResolves();
    }

    private void runDualKawasePass(BlurFramebuffer source,BlurFramebuffer target,float offset,boolean downsample,BlurRegion region) {
        BlurRegion clip=scaleBlurRegion(region,target.textureWidth,target.textureHeight);
        HudKawasePasses.draw(source,target,offset,downsample,List.of(new HudBlurPlanner.Rect(clip.x,clip.y,clip.width,clip.height)));
    }





    private void drawComposite(BlurQuad quad,GpuTextureView blurred,GpuTextureView previous,float width,float height,Vector4f round,
                               float smoothness,float blurRadius,int mode,Vector4f tint,float mix,boolean rectMask,float padX,float padY) {
        drawComposite(quad,blurred,previous,width,height,round,smoothness,blurRadius,mode,tint,mix,rectMask,padX,padY,false,0,0,0);
    }
    private void drawComposite(BlurQuad quad,GpuTextureView blurred,GpuTextureView previous,float width,float height,Vector4f round,
                               float smoothness,float blurRadius,int mode,Vector4f tint,float mix,boolean rectMask,float padX,float padY,boolean panel,int fillColor,int borderColor,float borderThickness) {
        float[] params=new float[34];
        params[0]=round.x;params[1]=round.y;params[2]=round.z;params[3]=round.w;
        params[4]=tint.x;params[5]=tint.y;params[6]=tint.z;params[7]=tint.w;
        int color=quad.color;
        params[8]=((color>>>16)&255)/255F;params[9]=((color>>>8)&255)/255F;params[10]=(color&255)/255F;params[11]=(color>>>24)/255F;
        params[12]=width;params[13]=height;params[14]=padX;params[15]=padY;
        params[16]=targets.input.textureWidth;params[17]=targets.input.textureHeight;
        params[18]=smoothness;params[19]=blurRadius;params[20]=previous==null?1:mix;
        params[21]=Float.intBitsToFloat(mode);params[22]=Float.intBitsToFloat(rectMask?1:0);
        int fill=vorga.phazeclient.api.system.draw.PhazeAlpha.tint(fillColor),border=vorga.phazeclient.api.system.draw.PhazeAlpha.tint(borderColor);
        params[24]=((fill>>>16)&255)/255F;params[25]=((fill>>>8)&255)/255F;params[26]=(fill&255)/255F;params[27]=(fill>>>24)/255F;
        params[28]=((border>>>16)&255)/255F;params[29]=((border>>>8)&255)/255F;params[30]=(border&255)/255F;params[31]=(border>>>24)/255F;
        params[32]=borderThickness;params[33]=Float.intBitsToFloat(panel?1:0);

        var sampler=RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        PhazeQuad.submit(PhazePipelines.BLUR_MASK,quad.matrix,quad.x,quad.y,quad.width,quad.height,params,blurred,sampler,
                mode==5?hudSource().getColorAttachmentView():previous==null?blurred:previous,sampler);
    }




    public float getPlayerSpeed(Minecraft client) {
        if (client == null || client.player == null) {
            return 0.0f;
        }
        if (nametags.speedPrepared()) return nametags.speed();
        var pos = client.player.position();
        return nametags.sample(pos.x, pos.y, pos.z, System.nanoTime());
    }

    private BlurRegion computeHudGaussianRegion(Minecraft client, ShapeProperties shape, float blurRadius) {
        if (client == null || client.getWindow() == null || shape == null || shape.getMatrix() == null) {
            return null;
        }

        float scale = (float) client.getWindow().getGuiScale();
        var matrix = shape.getMatrix().last().pose();
        float softness = Math.max(0.001F, shape.getSoftness());
        float cx = shape.getX() + shape.getWidth() * 0.5F;
        float cy = shape.getY() + shape.getHeight() * 0.5F;
        float x = (matrix.m00() * cx + matrix.m10() * cy + matrix.m30()) * scale;
        float y = (matrix.m01() * cx + matrix.m11() * cy + matrix.m31()) * scale;
        float w = (shape.getWidth() + softness) * scale * 0.5F;
        float h = (shape.getHeight() + softness) * scale * 0.5F;
        float extentX = Math.abs(matrix.m00()) * w + Math.abs(matrix.m10()) * h;
        float extentY = Math.abs(matrix.m01()) * w + Math.abs(matrix.m11()) * h;
        int margin = Math.max(2, Mth.ceil(blurRadius) + 2);

        int framebufferWidth = Math.max(1, client.getWindow().getWidth());
        int framebufferHeight = Math.max(1, client.getWindow().getHeight());
        int left = Mth.clamp(Mth.floor(x - extentX) - margin, 0, framebufferWidth);
        int top = Mth.clamp(Mth.floor(y - extentY) - margin, 0, framebufferHeight);
        int right = Mth.clamp(Mth.ceil(x + extentX) + margin, 0, framebufferWidth);
        int bottom = Mth.clamp(Mth.ceil(y + extentY) + margin, 0, framebufferHeight);

        if (right <= left || bottom <= top) {
            return null;
        }

        return new BlurRegion(left, framebufferHeight - bottom, right - left, bottom - top);
    }

    record BlurRegion(int x, int y, int width, int height) {
        BlurRegion union(BlurRegion other) {
            int left = Math.min(x, other.x), bottom = Math.min(y, other.y);
            int right = Math.max(x + width, other.x + other.width), top = Math.max(y + height, other.y + other.height);
            return new BlurRegion(left, bottom, right - left, top - bottom);
        }
        boolean contains(BlurRegion other) {
            return other.x >= x && other.y >= y
                    && other.x + other.width <= x + width && other.y + other.height <= y + height;
        }
        boolean intersects(BlurRegion other) {
            return x < other.x + other.width && other.x < x + width
                    && y < other.y + other.height && other.y < y + height;
        }
    }

    private record PreparedBlurState(GpuTextureView sourceTexture, int blurMode, float blurRadius) {}

    private final Vector4f scratchTint = new Vector4f();

    private Vector4f noTint() {
        return scratchTint.set(0.0F, 0.0F, 0.0F, 0.0F);
    }

}
