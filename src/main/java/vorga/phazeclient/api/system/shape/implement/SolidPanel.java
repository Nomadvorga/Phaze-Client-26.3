package vorga.phazeclient.api.system.shape.implement;

import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazePipelines;
import vorga.phazeclient.api.system.gfx.PhazeQuad;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import vorga.phazeclient.api.system.draw.PhazeAlpha;
import vorga.phazeclient.api.system.shape.Shape;
import vorga.phazeclient.api.system.shape.ShapeProperties;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.shape.batched.GuiBatch;

/** Source HUD mask: one-pixel coverage and an inset stroke, shared by fill and border. */
public final class SolidPanel implements Shape {
    @Override public void render(ShapeProperties shape) {
        if (BatchedRectangle.isBatching()) {
            BatchedRectangle.submitPanel(shape);
            return;
        }
        var client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null) return;
        GuiBatch.flush();
        Matrix4f matrix = shape.getMatrix().last().pose();
        float scale = (float) client.getWindow().getGuiScale();
        float sx = scale * (float) Math.hypot(matrix.m00(), matrix.m01());
        float sy = scale * (float) Math.hypot(matrix.m10(), matrix.m11());
        if (!(sx > 0 && sy > 0)) return;
        float width = shape.getWidth() * sx, height = shape.getHeight() * sy;
        float px = 0.5F / sx, py = 0.5F / sy;
        Vector4f radius = new Vector4f(shape.getRound()).mul(sy);
        int fill = PhazeAlpha.tint(shape.getColor().x), border = PhazeAlpha.tint(shape.getOutlineColor());
        float[] params = new float[16];
        Rectangle.putColor(params, 0, fill, 1);
        Rectangle.putColor(params, 4, border, 1);
        params[8] = radius.x; params[9] = radius.y; params[10] = radius.z; params[11] = radius.w;
        params[12] = width; params[13] = height; params[14] = shape.getThickness() * sy;
        PhazeQuad.submit(PhazePipelines.SOLID_PANEL, matrix, shape.getX() - px, shape.getY() - py,
                shape.getWidth() + px * 2, shape.getHeight() + py * 2, params);
    }
}
