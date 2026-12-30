package vorga.phazeclient.implement.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.system.hud.BatchedHudBuffer;
import vorga.phazeclient.api.system.hud.HudBlitRegions;
import vorga.phazeclient.api.system.hud.HudBuffer;
import vorga.phazeclient.api.system.hud.HudCachedTransform;
import vorga.phazeclient.api.system.shape.batched.GuiBatch;
import vorga.phazeclient.implement.features.modules.hud.DirectionHud;
import vorga.phazeclient.implement.features.modules.hud.InventoryHud;
import vorga.phazeclient.implement.features.modules.hud.KeystrokesHud;
import vorga.phazeclient.implement.features.modules.hud.PaperDoll;

/** Shared image, live keys and the moving selection. Preserve widget order within each image. */
final class HudLayers {
    private final HudBlitRegions coverage = new HudBlitRegions(0, 0);
    private final HudBuffer selectedBuffer = new HudBuffer(com.mojang.renderpearl.api.textures.FilterMode.LINEAR);
    private HudState selected;
    private HudCachedTransform transform;

    HudState selected() { return selected; }
    HudBuffer selectedBuffer() { return selectedBuffer; }
    HudCachedTransform transform() { return transform; }

    void selectIsolatedHud(HudState state) {
        if (selected == state) return;
        selected = state;
        invalidateSelection();
        BatchedHudBuffer.INSTANCE.invalidate();
    }

    void invalidateSelection() {
        transform = null;
        selectedBuffer.invalidate();
    }

    // Vanilla consumes the main GUI state after InGameHud, including when no screen is open.
    // Foreign screens and offscreen targets can change that lifetime and need an explicit flush.
    static boolean canShareGuiPass(PhazeGraphics context) {
        var client = Minecraft.getInstance();
        return client != null && client.level != null && !client.gui.hud.isHidden()
                && (client.gui.screen() == null || client.gui.screen().getClass() == ChatScreen.class)
                && vorga.phazeclient.api.system.gfx.PhazeGui.isExtracting()
                && vorga.phazeclient.api.system.gfx.PhazeOffscreen.capturing() == null
                && PhazeGraphics.clipArea() == null;
    }

    void openCapture(PhazeGraphics context, Minecraft client, HudFrame frame, HudState state) {
        transform = null;
        if (selectedBuffer.openCapture() == null) return;
        boolean successful = false;
        try {
            try {
                state.renderer.draw(context, client, frame);
            } finally {
                CustomHudRenderer.draw(context);
            }
            successful = true;
        } finally {
            selectedBuffer.endCapture(successful);
        }
        if (state.valid && state == selected && selectedBuffer.hasContent()) {
            transform = captureEditedHudTransform(client, state);
        }
    }

    void replay(PhazeGraphics context, Minecraft client, HudFrame frame, boolean shared, KeystrokesRenderer keys) {
        PhazeGraphics queue = shared && canShareGuiPass(context) ? context : null;
        BatchedHudBuffer.INSTANCE.blit(queue);
        // Keys overlay their own blur. Any other dragged panel must cover the live keys.
        boolean selectedKeys = selected != null && selected.owner instanceof KeystrokesHud;
        if (selectedKeys) drawIsolatedHud(client, queue);
        keys.drawLive(context, client, frame.inverseGuiScale());
        if (selected != null && !selectedKeys) drawIsolatedHud(client, queue);
    }

    private static float capturePadding(Module owner, float scale) {
        if (owner instanceof PaperDoll) return PaperDollRenderer.capturePadding(scale);
        // Bearings and oversized resource-pack models may extend beyond the draggable rectangle.
        int bleed = owner instanceof DirectionHud d ? Math.max(d.topInset(), d.bottomInset())
                : owner instanceof InventoryHud ? InventoryHud.getItemOverflow() : 0;
        return Math.max(4, scale * Math.max(4, bleed + 1));
    }

    private static HudCachedTransform captureEditedHudTransform(Minecraft client, HudState state) {
        float scale = state.pixelScale((float) client.getWindow().getGuiScale());
        int framebufferWidth = client.getWindow().getWidth();
        int framebufferHeight = client.getWindow().getHeight();
        // The native GUI projection already converts the HUD's inverse GUI scale to framebuffer pixels.
        float padding = capturePadding(state.owner, scale);
        if (!Float.isFinite(padding)) padding = Math.max(framebufferWidth, framebufferHeight);
        return HudCachedTransform.captureAnchored(state.anchorX(), state.x, state.y,
                state.width, state.height, scale, padding, framebufferWidth, framebufferHeight);
    }

    void prepareBatchedHudBlit(Minecraft client, HudRegistry registry) {
        var window = client.getWindow();
        int width = window.getWidth(), height = window.getHeight();
        coverage.begin(width, height);
        float guiScale = (float) window.getGuiScale();
        for (HudState state : registry.inputOrder()) {
            if (state == selected || !state.valid || !state.owner.isEnabled()) continue;
            float padding = capturePadding(state.owner, state.pixelScale(guiScale));
            if (!Float.isFinite(padding)) {
                coverage.add(0, 0, width, height, 0);
                break;
            }
            coverage.add(state.x, state.y, state.width, state.height, padding);
        }
        BatchedHudBuffer.INSTANCE.setBlitRegions(coverage.snapshot());
    }

    private void drawIsolatedHud(Minecraft client, PhazeGraphics queue) {
        HudState state = selected;
        if (state == null || !state.valid || transform == null) return;
        var window = client.getWindow();
        float scale = state.pixelScale((float) window.getGuiScale());
        float x = state.anchorX();
        if (queue != null && selectedBuffer.queueCached(queue, transform, x, state.y, scale)) return;
        selectedBuffer.drawCached(transform, x, state.y, scale);
    }
}
