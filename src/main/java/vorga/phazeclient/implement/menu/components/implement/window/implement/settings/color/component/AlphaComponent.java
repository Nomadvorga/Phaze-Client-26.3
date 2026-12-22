package vorga.phazeclient.implement.menu.components.implement.window.implement.settings.color.component;

import vorga.phazeclient.base.util.render.Render2DUtil;
import com.mojang.blaze3d.vertex.PoseStack;
import lombok.RequiredArgsConstructor;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.resources.Identifier;
import vorga.phazeclient.api.feature.module.setting.implement.ColorSetting;
import vorga.phazeclient.api.system.shape.ShapeProperties;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.base.util.math.MathUtil;
import vorga.phazeclient.implement.menu.components.AbstractComponent;

import static net.minecraft.util.Mth.clamp;

@RequiredArgsConstructor
public class AlphaComponent extends AbstractComponent {
    private static final float[] ROTATED_UV = {0, 0, 1, 0, 1, 1, 0, 1};
    private static final float[] ROTATED_FLIPPED_UV = {0, 1, 1, 1, 1, 0, 0, 0};

    private static final float INDICATOR_SIZE = 6.0F;

    private final ColorSetting setting;
    private boolean alphaDragging;

    private float X, Y, W, H;


    @Override
    public void render(PhazeGraphics context, int mouseX, int mouseY, float delta) {
        PoseStack matrix = context.pose();

        X = x + 162;
        Y = y + 10.5F;
        W = 6;
        H = 50;
        boolean hoveredStrip = MathUtil.isHovered(mouseX, mouseY, X, Y, W, H);
        if (alphaDragging || hoveredStrip) {
            vorga.phazeclient.api.system.cursor.CursorManager.requestVerticalResize();
        }

        renderVerticalGradientStrip(matrix, "textures/color_picker/alpha.png", X, Y, W, H, applyGlobalAlpha(0xFFFFFFFF));

        int gradColorWithAlpha = applyGlobalAlpha(setting.getColorWithAlpha());
        int transparent = applyGlobalAlpha(0x80000000);
        rectangle.render(ShapeProperties.create(matrix, X, Y - 0.2, W, H + 0.5)
                .round(1.5F)
                .color(transparent, gradColorWithAlpha, transparent, gradColorWithAlpha)
                .build());

        float apexY = clamp(Y + H * (1.0F - setting.getAlpha()), Y, Y + H);
        float triX = X + W;
        float triY = apexY - INDICATOR_SIZE / 2.0F;
        renderLeftPointingTriangle(matrix, "textures/color_picker/triangle.png", triX, triY, INDICATOR_SIZE, INDICATOR_SIZE, applyGlobalAlpha(0xFFFFFFFF));

        if (alphaDragging) {
            setting.setAlpha(clamp(1.0F - (float) (mouseY - Y) / H, 0, 1));
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        alphaDragging = button == 0 && MathUtil.isHovered(mouseX, mouseY, X, Y, W, H);
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        alphaDragging = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private static void renderVerticalGradientStrip(PoseStack matrix, String texture, float x, float y, float w, float h, int color) {
        Render2DUtil.drawBlendedQuad(matrix, Identifier.parse(texture), x, y, w, h, ROTATED_UV, color);
    }

    private static void renderLeftPointingTriangle(PoseStack matrix, String texture, float x, float y, float w, float h, int color) {
        Render2DUtil.drawBlendedQuad(matrix, Identifier.parse(texture), x, y, w, h, ROTATED_FLIPPED_UV, color);
    }
}
