package vorga.phazeclient.implement.hud.vanilla;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.world.item.ItemCooldowns;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.resources.Identifier;
import vorga.phazeclient.api.system.hud.ExordiumAnimationBridge;
import vorga.phazeclient.api.system.hud.HotbarSelectionRenderer;
import vorga.phazeclient.api.system.hud.HotbarSlideAnimation;
import vorga.phazeclient.implement.features.modules.hud.Cooldowns;
import vorga.phazeclient.implement.features.modules.graphics.Animations;
import vorga.phazeclient.implement.features.modules.feedback.HealingHelper;
import vorga.phazeclient.implement.features.modules.overlay.ItemHighlighter;
import vorga.phazeclient.implement.features.modules.overlay.MaceIndicator;
import java.util.function.DoubleUnaryOperator;

public final class HotbarTweaks {
    private static final int SLOT_PX = 20, BG_W = 182, BG_H = 22;
    private static final HotbarSlideAnimation SLIDE = new HotbarSlideAnimation();
    private static final DoubleUnaryOperator SMOOTHNESS = speed -> Animations.getInstance().smoothnessForSpeed((float) speed);
    @FunctionalInterface public interface SelectionDraw { void drawAt(int x); }
    private HotbarTweaks() { }
    public static void drawCooldownNumber(PhazeGraphics context, int x, int y, float tickDelta, Player player, ItemStack stack) {
        Cooldowns module = Cooldowns.getInstance();
        if (module == null || !module.isEnabled() || !module.hotbar.isValue() || stack == null || stack.isEmpty() || player == null) return;
        ItemCooldowns manager = player.getCooldowns();
        float progress = manager.getCooldownPercent(stack, tickDelta);
        if (progress <= 0) return;
        ItemCooldowns.CooldownInstance entry = manager.cooldowns.get(manager.getCooldownGroup(stack));
        if (entry == null) return;
        float ticks = entry.endTime - (manager.tickCount + tickDelta);
        if (ticks <= 0) return;
        Minecraft client = Minecraft.getInstance();
        String text = module.formatSeconds(ticks / 20);
        context.drawString(client.font, text, x + 8 - client.font.width(text) / 2, y + 1,
                module.colorForProgress(progress), module.textShadow.isValue());
    }
    public static void advanceSlide() {
        Animations module = Animations.getInstance();
        Minecraft client = Minecraft.getInstance();
        if (module == null || !module.isHotbarSlideEnabled() || client == null || client.player == null) {
            SLIDE.resetTracking(); ExordiumAnimationBridge.updateHotbarAnimation(0, 0, false, 0); return;
        }
        int selected = client.player.getInventory().getSelectedSlot();
        SLIDE.advance(selected, module.isHotbarRolloverEnabled(), module.hotbarSpeed.getValue(), System.nanoTime(), SMOOTHNESS);
        ExordiumAnimationBridge.updateHotbarAnimation(SLIDE.currentX(), selected * SLOT_PX,
                SLIDE.mirrorOffset() != 0, SLIDE.mirrorOffset());
    }
    public static void renderSelection(PhazeGraphics context, PhazeGraphics.Layer pipeline, Identifier texture,
                                       int x, int y, int width, int height, SelectionDraw original) {
        Animations module = Animations.getInstance();
        Minecraft client = Minecraft.getInstance();
        if (module == null || !module.isHotbarSlideEnabled() || client == null || client.player == null) {
            original.drawAt(x); return;
        }
        if (ExordiumAnimationBridge.isCapturingHotbar()) {
            ExordiumAnimationBridge.recordHotbarSelection(pipeline, texture, x, y, width, height); return;
        }
        int newX = x - client.player.getInventory().getSelectedSlot() * SLOT_PX + Math.round(SLIDE.currentX());
        int mirror = SLIDE.mirrorOffset();
        if (mirror == 0) { original.drawAt(newX); return; }
        int left = context.guiWidth() / 2 - BG_W / 2, top = context.guiHeight() - BG_H;
        int right = left + BG_W, bottom = top + BG_H;
        HotbarSelectionRenderer.drawClipped(context, pipeline, texture, newX, y, width, height, left, top, right, bottom);
        HotbarSelectionRenderer.drawClipped(context, pipeline, texture, newX + mirror, y, width, height, left, top, right, bottom);
    }
    public static void drawUtilityHighlights(PhazeGraphics context) {
        MaceIndicator mace = MaceIndicator.getInstance();
        ItemHighlighter highlighter = ItemHighlighter.getInstance();
        HealingHelper healing = HealingHelper.getInstance();
        boolean useMace = mace != null && mace.isEnabled(), useHighlighter = highlighter != null && highlighter.isEnabled();
        boolean useHealing = healing != null && healing.isEnabled();
        if (!useMace && !useHighlighter && !useHealing) return;
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) return;
        if (useHighlighter) highlighter.beginRenderPass();
        if (useHealing) healing.beginRenderPass();
        int center = context.guiWidth() / 2, y = context.guiHeight() - 19;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = client.player.getInventory().getNonEquipmentItems().get(slot);
            int x = center - 90 + slot * SLOT_PX + 2;
            if (useMace) fillSlot(context, x, y, mace.colorForStack(stack));
            if (useHighlighter) fillSlot(context, x, y, highlighter.colorForPreparedStack(stack));
            if (useHealing) fillSlot(context, x, y, healing.colorForPreparedStack(stack));
        }
    }
    public static void flush(PhazeGraphics context) { }
    private static void fillSlot(PhazeGraphics context, int x, int y, int color) {
        if ((color >>> 24) != 0) context.fill(x, y, x + 16, y + 16, color);
    }
}
