package vorga.phazeclient.implement.hud.vanilla;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import vorga.phazeclient.api.system.hud.ExordiumAnimationBridge;
import vorga.phazeclient.api.system.hud.HotbarSelectionRenderer;
import vorga.phazeclient.api.system.hud.HotbarSlideAnimation;
import vorga.phazeclient.implement.features.modules.hud.Cooldowns;
import vorga.phazeclient.implement.features.modules.other.Animations;
import vorga.phazeclient.implement.features.modules.other.HealingHelper;
import vorga.phazeclient.implement.features.modules.other.ItemHighlighter;
import vorga.phazeclient.implement.features.modules.other.MaceIndicator;
import vorga.phazeclient.implement.hud.CustomHudRenderer;

import java.util.function.DoubleUnaryOperator;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemCooldowns;
import net.minecraft.world.item.ItemStack;

/** Hotbar additions: cooldown numbers, the sliding selector and per-slot utility highlights. */
public final class HotbarTweaks {
    private static final int SLOT_PX = 20;
    private static final int BG_W = 182;
    private static final int BG_H = 22;
    private static final HotbarSlideAnimation SLIDE = new HotbarSlideAnimation();
    private static final DoubleUnaryOperator SMOOTHNESS =
            speed -> Animations.getInstance().smoothnessForSpeed((float) speed);

    /** Draws the vanilla selector sprite at the given x; supplied by the caller's original draw call. */
    @FunctionalInterface
    public interface SelectionDraw {
        void drawAt(int x);
    }

    private HotbarTweaks() {}

    public static void drawCooldownNumber(GuiGraphics context, int x, int y, float tickDelta, Player player, ItemStack stack) {
        Cooldowns module = Cooldowns.getInstance();
        if (module == null || !module.isEnabled()) return;
        if (stack == null || stack.isEmpty() || player == null) return;
        ItemCooldowns manager = player.getCooldowns();
        if (manager == null) return;
        float progress = manager.getCooldownPercent(stack, tickDelta);
        if (progress <= 0.0F) return;

        Identifier groupId = manager.getCooldownGroup(stack);
        ItemCooldowns.CooldownInstance entry = manager.cooldowns.get(groupId);
        if (entry == null) return;
        float remainingTicks = entry.endTime - (manager.tickCount + tickDelta);
        if (remainingTicks <= 0.0F) return;
        float remainingSeconds = remainingTicks / 20.0F;

        String text = module.formatSeconds(remainingSeconds);
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.font == null) return;
        int color = module.colorForProgress(progress);
        int textWidth = mc.font.width(text);
        int drawX = x + 8 - textWidth / 2;
        int drawY = y + 1;
        // +200 Z keeps the digits above the 3D item glyph, the same trick vanilla uses for stack counts.
        PoseStack matrices = context.pose();
        matrices.pushPose();
        matrices.translate(0.0F, 0.0F, 200.0F);
        context.drawString(mc.font, text, drawX, drawY, color, module.textShadow.isValue());
        // Flush under this Z so the pop doesn't leave the digits behind later hotbar overlays.
        context.flush();
        matrices.popPose();
    }

    public static void advanceSlide() {
        Animations module = Animations.getInstance();
        if (module == null || !module.isHotbarSlideEnabled()) {
            SLIDE.resetTracking();
            ExordiumAnimationBridge.updateHotbarAnimation(0.0F, 0.0F, false, 0);
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) {
            SLIDE.resetTracking();
            ExordiumAnimationBridge.updateHotbarAnimation(0.0F, 0.0F, false, 0);
            return;
        }

        int selected = mc.player.getInventory().selected;
        float target = selected * SLOT_PX;

        SLIDE.advance(selected, module.isHotbarRolloverEnabled(), module.hotbarSpeed.getValue(),
                System.nanoTime(), SMOOTHNESS);
        ExordiumAnimationBridge.updateHotbarAnimation(
                SLIDE.currentX(),
                target,
                SLIDE.mirrorOffset() != 0,
                SLIDE.mirrorOffset()
        );
    }

    public static void renderSelection(GuiGraphics context, Function<Identifier, RenderType> layerFactory,
                                       Identifier texture, int x, int y, int width, int height, SelectionDraw original) {
        Animations module = Animations.getInstance();
        Minecraft mc = Minecraft.getInstance();
        if (module == null || !module.isHotbarSlideEnabled() || mc == null || mc.player == null) {
            original.drawAt(x);
            return;
        }

        if (ExordiumAnimationBridge.isCapturingHotbar()) {
            ExordiumAnimationBridge.recordHotbarSelection(layerFactory, texture, x, y, width, height);
            // The cached layer deliberately contains the expensive hotbar
            // background/items but not the selection frame. The frame is one
            // cheap live sprite, so it can move at display FPS over the cache.
            return;
        }

        int selectedSlot = mc.player.getInventory().selected;
        int newX = x - selectedSlot * SLOT_PX + Math.round(SLIDE.currentX());
        int mirrorOffset = SLIDE.mirrorOffset();
        if (mirrorOffset == 0) {
            original.drawAt(newX);
            return;
        }
        int left = context.guiWidth() / 2 - BG_W / 2;
        int top = context.guiHeight() - BG_H;
        HotbarSelectionRenderer.drawClipped(context, layerFactory, texture, newX, y, width, height,
                left, top, left + BG_W, top + BG_H);
        HotbarSelectionRenderer.drawClipped(context, layerFactory, texture, newX + mirrorOffset, y, width, height,
                left, top, left + BG_W, top + BG_H);
    }

    public static void drawUtilityHighlights(GuiGraphics context) {
        MaceIndicator mace = MaceIndicator.getInstance();
        ItemHighlighter highlighter = ItemHighlighter.getInstance();
        HealingHelper healing = HealingHelper.getInstance();
        boolean maceEnabled = mace != null && mace.isEnabled();
        boolean highlighterEnabled = highlighter != null && highlighter.isEnabled();
        boolean healingEnabled = healing != null && healing.isEnabled();
        if (!maceEnabled && !highlighterEnabled && !healingEnabled) return;
        if (highlighterEnabled) highlighter.beginRenderPass();
        if (healingEnabled) healing.beginRenderPass();
        paintUtilityFills(
                context,
                maceEnabled ? mace : null,
                highlighterEnabled ? highlighter : null,
                healingEnabled ? healing : null
        );
    }

    public static void flush(GuiGraphics context) {
        context.flush();
        CustomHudRenderer.resetGuiRenderState();
    }

    private static void paintUtilityFills(GuiGraphics context, MaceIndicator mace, ItemHighlighter highlighter, HealingHelper healing) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) return;
        Player player = mc.player;

        int centerX = context.guiWidth() / 2;
        int itemY = context.guiHeight() - 16 - 3;

        context.flush();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);

        for (int n = 0; n < 9; n++) {
            ItemStack stack = player.getInventory().items.get(n);
            int itemX = centerX - 90 + n * 20 + 2;
            if (mace != null) {
                fillSlot(context, itemX, itemY, mace.colorForStack(stack));
            }
            if (highlighter != null) {
                fillSlot(context, itemX, itemY, highlighter.colorForPreparedStack(stack));
            }
            if (healing != null) {
                fillSlot(context, itemX, itemY, healing.colorForPreparedStack(stack));
            }
        }
        context.flush();
        RenderSystem.depthMask(true);
        CustomHudRenderer.resetGuiRenderState();
    }

    private static void fillSlot(GuiGraphics context, int x, int y, int color) {
        if ((color & 0xFF000000) != 0) {
            context.fill(x, y, x + 16, y + 16, color);
        }
    }
}
