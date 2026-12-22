package vorga.phazeclient.implement.menu.font;

import com.mojang.blaze3d.vertex.PoseStack;

public interface GuiTextRenderer {
    record Metrics(float width, float height) {
    }

    Metrics measure(String text);

    void draw(PoseStack matrices, String text, double x, double top, int color);
}
