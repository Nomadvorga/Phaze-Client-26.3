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
import vorga.phazeclient.base.util.color.ColorUtil;

public class Rectangle implements Shape, QuickImports {
    private final Vector3f scratchPosition = new Vector3f();
    private final Vector3f scratchSize = new Vector3f();
    private final Vector4f scratchRound = new Vector4f();

    @Override
    public void render(ShapeProperties shape) {
        // Inside a BatchedRectangle scope the rect joins the shared instanced batch; the
        // gui_batched rect branch is round.fsh with its uniforms as per-instance attributes,
        // so both paths produce the same pixels. Outside a scope (HUD, standalone components)
        // the rect is drawn on its own.
        if (BatchedRectangle.isBatching()) {
            BatchedRectangle.submit(shape);
            return;
        }

        if (window() == null) return;

        float scale = (float) window().getGuiScale();
        float alpha = PhazeGfx.getShaderColor()[3];

        Matrix4f matrix4f = shape.getMatrix().last().pose();
        Vector3f pos = matrix4f.transformPosition(shape.getX(), shape.getY(), 0, scratchPosition).mul(scale);
        Vector3f size = matrix4f.getScale(scratchSize).mul(scale);
        Vector4f round = scratchRound.set(shape.getRound()).mul(size.y);

        float softness = Math.max(0.0F, shape.getSoftness());
        float thickness = shape.getThickness();
        float width = shape.getWidth() * size.x;
        float height = shape.getHeight() * size.y;

        float[] params = new float[30];
        putColor(params, 0, shape.getColor().x, alpha);
        putColor(params, 4, shape.getColor().y, alpha);
        putColor(params, 8, shape.getColor().z, alpha);
        putColor(params, 12, shape.getColor().w, alpha);
        putColor(params, 16, shape.getOutlineColor(), alpha);
        params[20] = round.x;
        params[21] = round.y;
        params[22] = round.z;
        params[23] = round.w;
        params[24] = width;
        params[25] = height;
        // gl_FragCoord is relative to the render target being drawn into: while CardSnapshotCache
        // captures into a card-sized target, the SDF location has to use that target's height.
        params[26] = pos.x;
        params[27] = BatchedRectangle.getActiveFbHeight() - height - pos.y;
        params[28] = thickness;
        params[29] = softness;

        // Match the batched SDF quad's framebuffer-space AA padding.
        float pixelScale = Math.max(1.0E-4F, Math.min(Math.abs(size.x), Math.abs(size.y)));
        float geometryPad = Math.max(softness, Math.max(1.0F, softness) / pixelScale);
        PhazeQuad.submit(PhazePipelines.ROUND, matrix4f, shape.getX() - geometryPad / 2.0F,
                shape.getY() - geometryPad / 2.0F, shape.getWidth() + geometryPad,
                shape.getHeight() + geometryPad, params);
    }

    static void putColor(float[] params, int offset, int color, float alpha) {
        params[offset] = ColorUtil.redf(color);
        params[offset + 1] = ColorUtil.greenf(color);
        params[offset + 2] = ColorUtil.bluef(color);
        params[offset + 3] = ColorUtil.alphaf(ColorUtil.multAlpha(color, alpha));
    }
}
