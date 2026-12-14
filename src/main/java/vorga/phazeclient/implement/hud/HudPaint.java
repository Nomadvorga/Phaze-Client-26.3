package vorga.phazeclient.implement.hud;

import static vorga.phazeclient.implement.hud.HudInfoText.*;
import static vorga.phazeclient.implement.hud.HudMath.*;
import static vorga.phazeclient.implement.hud.HudTextDraw.*;

import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.util.Mth;

/** Colour math plus background and outline drawing shared by HUD widgets. */
final class HudPaint {
    private HudPaint() {}

    static int withAlpha(int rgb, int alpha) {
        int a = Mth.clamp(alpha, 0, 255);
        return (a << 24) | (rgb & 0x00FFFFFF);
    }

    static float getClampedHudCornerRadius(float requestedRadius, float width, float height) {
        return 0.5F * Mth.clamp(requestedRadius, 0.0F, Math.max(0.0F, Math.min(width, height) * 0.5F));
    }

    static void renderSolidHudBackground(
            PhazeGraphics context,
            float x,
            float y,
            float width,
            float height,
            int color,
            float requestedRadius
    ) {
        float radius = getClampedHudCornerRadius(requestedRadius, width, height);
        if (radius <= 0.01F) {
            context.fill(Math.round(x), Math.round(y), Math.round(x + width), Math.round(y + height), color);
            return;
        }

        vorga.phazeclient.api.system.hud.HudBackgroundGeometryRenderer.solidRounded(context, x, y, width, height, color, radius);
    }

    static void drawOutlineNoOverlap(PhazeGraphics context, int x, int y, int width, int height, int color) {
        if (width <= 2 || height <= 2) {
            return;
        }
        context.fill(x, y, x + width, y + 1, color);
        context.fill(x, y + height - 1, x + width, y + height, color);
        if (height > 2) {
            context.fill(x, y + 1, x + 1, y + height - 1, color);
            context.fill(x + width - 1, y + 1, x + width, y + height - 1, color);
        }
    }

    static void drawOuterOutline(PhazeGraphics context, float x, float y, float width, float height, int thickness, int color) {
        if (thickness <= 0) {
            return;
        }
        // Snap both edges to the nearest pixel, including at fractional HUD scales.
        int innerLeft = Math.round(x);
        int innerTop = Math.round(y);
        int innerRight = Math.round(x + width);
        int innerBottom = Math.round(y + height);

        int outerLeft = innerLeft - thickness;
        int outerTop = innerTop - thickness;
        int outerRight = innerRight + thickness;
        int outerBottom = innerBottom + thickness;

        context.fill(outerLeft, outerTop, outerRight, innerTop, color);
        context.fill(outerLeft, innerBottom, outerRight, outerBottom, color);
        context.fill(outerLeft, innerTop, innerLeft, innerBottom, color);
        context.fill(innerRight, innerTop, outerRight, innerBottom, color);
    }

    static int blendARGB(int base, int over) {
        float oa = ((over >>> 24) & 0xFF) / 255.0f;
        if (oa <= 0.0f) {
            return base;
        }
        float ba = ((base >>> 24) & 0xFF) / 255.0f;
        float outA = oa + ba * (1.0f - oa);
        if (outA <= 0.0f) {
            return 0;
        }

        int br = (base >>> 16) & 0xFF;
        int bg = (base >>> 8) & 0xFF;
        int bb = base & 0xFF;
        int or = (over >>> 16) & 0xFF;
        int og = (over >>> 8) & 0xFF;
        int ob = over & 0xFF;

        int outR = Mth.clamp(Math.round((or * oa + br * ba * (1.0f - oa)) / outA), 0, 255);
        int outG = Mth.clamp(Math.round((og * oa + bg * ba * (1.0f - oa)) / outA), 0, 255);
        int outB = Mth.clamp(Math.round((ob * oa + bb * ba * (1.0f - oa)) / outA), 0, 255);
        int outAlpha = Mth.clamp(Math.round(outA * 255.0f), 0, 255);
        return (outAlpha << 24) | (outR << 16) | (outG << 8) | outB;
    }

    static int approachColorExp(int current, int target, float speed, float dt) {
        float t = 1.0f - (float) Math.exp(-speed * dt);

        int ca = (current >>> 24) & 0xFF;
        int cr = (current >>> 16) & 0xFF;
        int cg = (current >>> 8) & 0xFF;
        int cb = current & 0xFF;

        int ta = (target >>> 24) & 0xFF;
        int tr = (target >>> 16) & 0xFF;
        int tg = (target >>> 8) & 0xFF;
        int tb = target & 0xFF;

        int a = Mth.clamp(Math.round(ca + (ta - ca) * t), 0, 255);
        int r = Mth.clamp(Math.round(cr + (tr - cr) * t), 0, 255);
        int g = Mth.clamp(Math.round(cg + (tg - cg) * t), 0, 255);
        int b = Mth.clamp(Math.round(cb + (tb - cb) * t), 0, 255);

        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
