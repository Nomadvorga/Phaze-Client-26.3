package vorga.phazeclient.implement.hud.vanilla;

import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import vorga.phazeclient.helpers.ColorHelper;
import vorga.phazeclient.helpers.TextureHelper;
import vorga.phazeclient.implement.features.modules.other.Saturation;

/** Saturation pips over the vanilla hunger bar, plus the air-bubble lift for the "Second Hunger Bar" style. */
public final class SaturationOverlay {
    private static final int BUBBLE_LIFT_PX = 10;
    private static final int ICON_SIZE = 9;

    private static boolean bubblesLifted = false;

    private SaturationOverlay() {}

    public static void renderStatusBars(PhazeGraphics context) {
        if (!Saturation.getInstance().isEnabled()) return;
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null) return;

        float saturationLevel = player.getFoodData().getSaturationLevel();
        if (saturationLevel <= 0) return;

        int right = context.guiWidth() / 2 + 91;
        int top = context.guiHeight() - 39;
        drawSaturation(context, saturationLevel, 0, 1.0F, right, top);
    }

    public static void beforeAirBubbles(PhazeGraphics context) {
        if (shouldLiftBubbles()) {
            context.pose().pushPose();
            context.pose().translate(0.0F, -BUBBLE_LIFT_PX, 0.0F);
            bubblesLifted = true;
        }
    }

    public static void afterAirBubbles(PhazeGraphics context) {
        if (bubblesLifted) {
            context.pose().popPose();
            bubblesLifted = false;
        }
    }

    private static boolean shouldLiftBubbles() {
        Saturation sat = Saturation.getInstance();
        if (sat == null || !sat.isEnabled()) return false;
        return "Second Hunger Bar".equals(sat.style.getSelected());
    }

    private static void drawSaturation(PhazeGraphics context, float saturationLevel, float saturationGained, float alpha, int right, int top) {
        if (saturationLevel + saturationGained < 0) return;
        int alphaColor = ColorHelper.argbFromRGBA(1.0F, 1.0F, 1.0F, alpha);
        float modifiedSaturation = Math.max(0, Math.min(saturationLevel + saturationGained, 20));
        int startSaturationBar = 0;
        int endSaturationBar = (int) Math.ceil(modifiedSaturation / 2.0F);
        if (saturationGained != 0) startSaturationBar = (int) Math.max(saturationLevel / 2.0F, 0);

        int saturationTop = top - 10;
        boolean isYellowBar = Saturation.getInstance().style.getSelected().equals("Yellow Bar");

        for (int i = startSaturationBar; i < endSaturationBar; ++i) {
            int x = right - i * 8 - 9;
            float effectiveSaturationOfBar = (modifiedSaturation / 2.0F) - i;

            if (!isYellowBar) {
                if (effectiveSaturationOfBar <= 0) continue;
                Identifier foodTexture = null;
                if (effectiveSaturationOfBar >= 1) {
                    foodTexture = TextureHelper.FOOD_FULL_TEXTURE;
                } else if (effectiveSaturationOfBar >= .5) {
                    foodTexture = TextureHelper.FOOD_HALF_TEXTURE;
                }
                if (foodTexture == null) continue;
                context.blitSprite(PhazeGraphics.Layer.TEXTURED, TextureHelper.FOOD_EMPTY_TEXTURE, x, saturationTop, ICON_SIZE, ICON_SIZE);
                context.blitSprite(PhazeGraphics.Layer.TEXTURED, foodTexture, x, saturationTop, ICON_SIZE, ICON_SIZE);
            } else {
                int u = 0;
                if (effectiveSaturationOfBar >= 1) u = 3 * ICON_SIZE;
                else if (effectiveSaturationOfBar > .5) u = 2 * ICON_SIZE;
                else if (effectiveSaturationOfBar > .25) u = ICON_SIZE;
                context.blit(PhazeGraphics.Layer.TEXTURED, TextureHelper.MOD_ICONS, x, top, u, 0, ICON_SIZE, ICON_SIZE, 256, 256, alphaColor);
            }
        }
    }
}
