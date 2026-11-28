package vorga.phazeclient.api.system.shape.implement;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import vorga.phazeclient.api.system.gfx.PhazePipelines;
import vorga.phazeclient.api.system.gfx.PhazeQuad;
import vorga.phazeclient.api.system.shape.Shape;
import vorga.phazeclient.api.system.shape.ShapeProperties;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.base.QuickImports;

public class InvertedArc implements Shape, QuickImports {
    private final Vector3f scratchPosition = new Vector3f();
    private final Vector3f scratchSize = new Vector3f();
    private final Vector4f scratchRound = new Vector4f();

    @Override
    public void render(ShapeProperties shape) {
        BatchedRectangle.flushIfBatching();

        if (window() == null) return;
        float scale = (float) window().getGuiScale();

        Matrix4f matrix4f = shape.getMatrix().last().pose();
        Vector3f pos = matrix4f.transformPosition(shape.getX(), shape.getY(), 0, scratchPosition).mul(scale);
        Vector3f size = matrix4f.getScale(scratchSize).mul(scale);
        Vector4f round = scratchRound.set(shape.getRound()).mul(size.y);

        float width = shape.getWidth() * size.x;
        float height = shape.getHeight() * size.y;

        float[] params = {
                width, height,
                pos.x, window().getScreenHeight() - height - pos.y,
                round.x, shape.getThickness(), shape.getStart(), shape.getEnd()
        };
        PhazeQuad.submit(PhazePipelines.ARC_INVERTED, matrix4f, shape.getX(), shape.getY(), shape.getWidth(), shape.getHeight(), params);
    }
}
