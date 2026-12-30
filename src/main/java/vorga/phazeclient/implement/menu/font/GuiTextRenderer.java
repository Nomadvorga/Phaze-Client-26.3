package vorga.phazeclient.implement.menu.font;

import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Matrix3x2fc;
import vorga.phazeclient.base.util.render.GuiMatrix;

public interface GuiTextRenderer {
    record Metrics(float width, float height) { }
    Metrics measure(String text);
    void draw(PoseStack matrices, String text, double x, double top, int color);
    default void draw(Matrix3x2fc matrices, String text, double x, double top, int color) {
        PoseStack pose = new PoseStack();
        pose.last().pose().set(GuiMatrix.mat4(matrices));
        draw(pose, text, x, top, color);
    }
}
