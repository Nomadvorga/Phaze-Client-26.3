package vorga.phazeclient.implement.menu.components.implement.other;

import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.pip.GuiEntityRenderState;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import vorga.phazeclient.api.system.animation.FrameRepaint;
import vorga.phazeclient.api.system.font.msdf.MsdfFonts;
import vorga.phazeclient.api.system.font.msdf.MsdfRenderer;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.base.util.Lang;
import vorga.phazeclient.base.util.render.GuiMatrix;
import vorga.phazeclient.core.Main;
import vorga.phazeclient.implement.cosmetics.CosmeticPlayerPreviewInputs;
import vorga.phazeclient.implement.cosmetics.CosmeticPlayerPreviewRenderer;
import vorga.phazeclient.implement.cosmetics.CosmeticPreviewFrame;
import vorga.phazeclient.implement.cosmetics.CosmeticsRenderer;
import vorga.phazeclient.implement.cosmetics.CosmeticsState;
import vorga.phazeclient.implement.cosmetics.PreviewMarker;
import vorga.phazeclient.implement.menu.MenuFrameCache;
import vorga.phazeclient.implement.menu.MenuStyle;
import vorga.phazeclient.implement.menu.components.implement.other.CosmeticLayout.Layout;
import vorga.phazeclient.implement.menu.components.implement.other.CosmeticLayout.Rect;

import static vorga.phazeclient.implement.menu.components.implement.other.CosmeticLayout.GAP;

/** Retains the native entity state and preview frame only for the current open page. */
final class CosmeticPlayerPreview {
    private record PreviewKey(CosmeticPlayerPreviewInputs.Content player, float pitch, boolean hidden, ItemStack heldItem) {}
    private final CosmeticPlayerPreviewInputs previewInputs = new CosmeticPlayerPreviewInputs();
    private CosmeticPreviewFrame previewFrame;
    private AvatarRenderState cachedPreviewRenderState;

    void releasePlayerPreview() {
        previewInputs.clear();
        var frame = previewFrame;
        previewFrame = null;
        cachedPreviewRenderState = null;
        if (frame != null) {
            try {
                CosmeticPlayerPreviewRenderer.release(frame);
            } finally {
                frame.close();
            }
        }
    }

    void renderPreview(PhazeGraphics context, Layout layout, CosmeticViewState ui, float alpha) {
        MenuFrameCache.island(context, live -> {
            if (!ui.open) return;
            if (CosmeticsRenderer.uploadPrewarmed(2) > 0) FrameRepaint.now();
            renderPlayerPreview(live, layout, ui, alpha);
        });
    }

    private void renderPlayerPreview(PhazeGraphics context, Layout layout, CosmeticViewState ui, float alpha) {
        Minecraft client = Minecraft.getInstance();
        LocalPlayer player = client.player;
        Rect viewport = layout.playerViewport();
        if (player == null || (!CosmeticsState.NONE.equals(ui.previewSelection)
                && !CosmeticsState.getInstance().isAvailable(ui.previewSelection))) {
            String unavailable = CosmeticPainter.fitText(MsdfFonts.medium(), Lang.t(player == null
                    ? "cosmetics.enter_world" : "cosmetics.model_missing"), 4.8F, viewport.width() - GAP * 2.0F);
            MsdfRenderer.renderText(
                    MsdfFonts.medium(), unavailable, 4.8F, MenuStyle.withAlpha(MenuStyle.TEXT_MUTED, alpha),
                    GuiMatrix.mat4(context.pose()),
                    MenuStyle.centerMsdfTextX(MsdfFonts.medium(), unavailable, 4.8F,
                            viewport.x(), viewport.width()),
                    MenuStyle.centerMsdfTextY(4.8F, viewport.y(), viewport.height()), 0.0F
            );
            return;
        }

        BatchedRectangle.flushIfBatching();
        Main.getInstance().getScissorManager().push(
                GuiMatrix.mat4(context.pose()),
                viewport.x(), viewport.y(), viewport.width(), viewport.height()
        );
        try {
            renderPlayerPreviewEntity(context, player, viewport, viewport.centerX(), layout.previewBottom(),
                    layout.previewScale(), ui, alpha);
        } finally {
            BatchedRectangle.flushIfBatching();
            Main.getInstance().getScissorManager().pop();
        }
    }

    private void renderPlayerPreviewEntity(
            PhazeGraphics context,
            LocalPlayer player,
            Rect viewport,
            float centerX,
            float bottomY,
            float previewScale,
            CosmeticViewState ui,
            float alpha
    ) {
        if (previewFrame == null) previewFrame = new CosmeticPreviewFrame();
        long now = System.nanoTime();
        var playerKey = previewInputs.content(player, ui.previewSelection, ui.previewYaw, ui.hideEquippedCosmetics);
        var key = new PreviewKey(playerKey, ui.previewPitch, ui.hideEquippedCosmetics, ui.selectedPreviewItem);
        long phase = (long) (CosmeticsRenderer.previewAnimationSeconds() * 60.0);
        if (previewFrame.needsCapture(key, phase, now)) {
            cachedPreviewRenderState = captureEntityRenderState(player, cachedPreviewRenderState);
            CosmeticsRenderer.renderPreview(ui.previewSelection, alpha, ui.previewYaw, ui.hideEquippedCosmetics, false,
                    ui.selectedPreviewItem, () -> CosmeticsRenderer.applyPreviewRenderState(player, cachedPreviewRenderState));
            previewFrame.captured(key, phase, now);
        }
        var state = cachedPreviewRenderState;
        PreviewMarker marker = (PreviewMarker) (Object) state;
        marker.phaze$previewFrame(previewFrame);
        marker.phaze$previewSelection(ui.previewSelection);
        marker.phaze$hideEquipped(ui.hideEquippedCosmetics);
        marker.phaze$previewYaw(ui.previewYaw);
        marker.phaze$previewAlpha(alpha);
        var rotation = new Quaternionf().rotateZ((float) Math.PI)
                .rotateX((float) Math.toRadians(ui.previewPitch)).rotateY((float) Math.toRadians(ui.previewYaw));
        var preview = playerPreviewState(context.vanilla().pose(), PhazeGraphics.clipArea(), state, rotation,
                viewport.x(), viewport.y(), viewport.width(), viewport.height(), centerX, bottomY, previewScale);
        if (preview != null && !CosmeticPlayerPreviewRenderer.replay(preview, context, Minecraft.getInstance().getWindow().getGuiScale())) {
            context.pictureInPicture((pose, clip) -> preview);
        }
    }

    static GuiEntityRenderState playerPreviewState(org.joml.Matrix3x2fc matrix, ScreenRectangle parent,
            EntityRenderState state, Quaternionf rotation, float x, float y, float width, float height,
            float centerX, float bottomY, float previewScale) {
        var area = new ScreenRectangle(Math.round(x), Math.round(y), Math.round(width), Math.round(height)).transformMaxBounds(matrix);
        float scale = previewScale * (float) Math.hypot(matrix.m10(), matrix.m11());
        if (scale <= 0 || area.width() <= 0 || area.height() <= 0) return null;
        var clip = parent == null ? area : parent.intersection(area);
        if (clip == null) return null;
        var bottom = matrix.transformPosition(centerX, bottomY, new org.joml.Vector2f());
        var translation = new Vector3f((bottom.x() - area.left() - area.width() * .5f) / scale,
                (bottom.y() - area.top() - area.height() * .5f) / scale, 0);
        return new GuiEntityRenderState(state, translation, rotation, new Quaternionf(),
                area.left(), area.top(), area.right(), area.bottom(), scale, clip);
    }

    private static AvatarRenderState captureEntityRenderState(LocalPlayer player, AvatarRenderState state) {
        EntityRenderDispatcher dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
        // The dispatcher erases the state type, but this path only renders the client player.
        @SuppressWarnings("unchecked")
        var renderer = (EntityRenderer<? super LocalPlayer, AvatarRenderState>) dispatcher.getRenderer(player);
        if (state == null) state = renderer.createRenderState();
        renderer.extractRenderState(player, state, 1.0F);

        state.lightCoords = 0xF000F0;
        state.shadowPieces.clear();
        state.outlineColor = EntityRenderState.NO_OUTLINE;
        return state;
    }
}
