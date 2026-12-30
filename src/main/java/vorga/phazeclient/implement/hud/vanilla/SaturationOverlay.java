package vorga.phazeclient.implement.hud.vanilla;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.world.entity.player.Player;
import net.minecraft.resources.Identifier;
import vorga.phazeclient.helpers.ColorHelper;
import vorga.phazeclient.helpers.TextureHelper;
import vorga.phazeclient.implement.features.modules.hud.Saturation;

public final class SaturationOverlay {
    private static final int BUBBLE_LIFT_PX = 10, ICON_SIZE = 9;
    private static boolean bubblesLifted;
    private SaturationOverlay() { }
    public static void renderStatusBars(PhazeGraphics context) {
        Saturation module = Saturation.getInstance();
        if (module == null || !module.isEnabled()) return;
        Player player = Minecraft.getInstance().player;
        if (player == null) return;
        float saturation = player.getFoodData().getSaturationLevel();
        if (saturation <= 0) return;
        drawSaturation(context, saturation, 0, 1, context.guiWidth() / 2 + 91,
                context.guiHeight() - 39);
    }
    public static void beforeAirBubbles(PhazeGraphics context) {
        if (!bubblesLifted && shouldLiftBubbles()) {
            context.pose().pushPose();
            context.pose().translate(0, -BUBBLE_LIFT_PX, 0);
            bubblesLifted = true;
        }
    }
    public static void afterAirBubbles(PhazeGraphics context) {
        if (bubblesLifted) { context.pose().popPose(); bubblesLifted = false; }
    }
    private static boolean shouldLiftBubbles() {
        Saturation module = Saturation.getInstance();
        return module != null && module.isEnabled() && "Second Hunger Bar".equals(module.style.getSelected());
    }
    private static void drawSaturation(PhazeGraphics context, float level, float gained, float alpha, int right, int top) {
        if (level + gained < 0) return;
        int color = ColorHelper.argbFromRGBA(1, 1, 1, alpha);
        float modified = Math.max(0, Math.min(level + gained, 20));
        int start = gained == 0 ? 0 : (int) Math.max(level / 2, 0);
        int end = (int) Math.ceil(modified / 2);
        boolean yellow = "Yellow Bar".equals(Saturation.getInstance().style.getSelected());
        for (int i = start; i < end; i++) {
            int x = right - i * 8 - 9;
            float fill = modified / 2 - i;
            if (yellow) {
                int u = fill >= 1 ? 3 * ICON_SIZE : fill > 0.5F ? 2 * ICON_SIZE : fill > 0.25F ? ICON_SIZE : 0;
                context.blit(PhazeGraphics.Layer.TEXTURED, TextureHelper.MOD_ICONS, x, top, u, 0,
                        ICON_SIZE, ICON_SIZE, 256, 256, color);
            } else {
                Identifier texture = fill >= 1 ? TextureHelper.FOOD_FULL_TEXTURE : fill >= 0.5F ? TextureHelper.FOOD_HALF_TEXTURE : null;
                if (texture == null) continue;
                context.blitSprite(PhazeGraphics.Layer.TEXTURED, TextureHelper.FOOD_EMPTY_TEXTURE, x, top - 10, ICON_SIZE, ICON_SIZE);
                context.blitSprite(PhazeGraphics.Layer.TEXTURED, texture, x, top - 10, ICON_SIZE, ICON_SIZE);
            }
        }
    }
}
