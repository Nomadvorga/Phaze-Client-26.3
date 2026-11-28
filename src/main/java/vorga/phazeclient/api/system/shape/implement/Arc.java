package vorga.phazeclient.api.system.shape.implement;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import vorga.phazeclient.api.system.gfx.PhazeGfx;
import vorga.phazeclient.api.system.gfx.PhazePipelines;
import vorga.phazeclient.api.system.gfx.PhazeQuad;
import vorga.phazeclient.api.system.shape.Shape;
import vorga.phazeclient.api.system.shape.ShapeProperties;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.base.QuickImports;

public class Arc implements Shape, QuickImports {
    private final Vector3f scratchPosition = new Vector3f();
    private final Vector3f scratchSize = new Vector3f();
    private final Vector4f scratchRound = new Vector4f();

    @Override
    public void render(ShapeProperties shape) {
        // The arc is its own draw, so what the batch holds has to land below it.
        BatchedRectangle.flushIfBatching();

        if (window() == null) return;
        float scale = (float) window().getGuiScale();
        float alpha = PhazeGfx.getShaderColor()[3];

        Matrix4f matrix4f = shape.getMatrix().last().pose();
        Vector3f pos = matrix4f.transformPosition(shape.getX(), shape.getY(), 0, scratchPosition).mul(scale);
        Vector3f size = matrix4f.getScale(scratchSize).mul(scale);
        Vector4f round = scratchRound.set(shape.getRound()).mul(size.y);

        float width = shape.getWidth() * size.x;
        float height = shape.getHeight() * size.y;

        float[] params = new float[16];
        Rectangle.putColor(params, 0, shape.getColor().x, alpha);
        Rectangle.putColor(params, 4, shape.getColor().y, alpha);
        params[8] = width;
        params[9] = height;
        params[10] = pos.x;
        params[11] = window().getScreenHeight() - height - pos.y;
        params[12] = round.x;
        params[13] = shape.getThickness();
        params[14] = shape.getStart();
        params[15] = shape.getEnd();
        PhazeQuad.submit(PhazePipelines.ARC, matrix4f, shape.getX(), shape.getY(), shape.getWidth(), shape.getHeight(), params);
    }
}
