package vorga.phazeclient.api.system.shape.implement;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import net.minecraft.client.renderer.CompiledShaderProgram;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.client.renderer.ShaderProgram;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.base.QuickImports;
import vorga.phazeclient.api.system.shape.Shape;
import vorga.phazeclient.api.system.shape.ShapeProperties;
import vorga.phazeclient.api.system.hud.Render2DState;
import vorga.phazeclient.api.system.hud.Render2DBuffers;
import vorga.phazeclient.base.util.color.ColorUtil;

public class Rectangle implements Shape, QuickImports {
    private final ShaderProgram SHADER_KEY = new ShaderProgram(Identifier.fromNamespaceAndPath("phaze", "core/round"), DefaultVertexFormat.POSITION, ShaderDefines.EMPTY);
    private final Vector3f scratchPosition = new Vector3f();
    private final Vector3f scratchSize = new Vector3f();
    private final Vector4f scratchRound = new Vector4f();

    @Override
    public void render(ShapeProperties shape) {
        // Fast batched path: if a BatchedRectangle scope is open
        // (currently entered for menu rendering only), defer this rect
        // into the shared BufferBuilder instead of issuing its own
        // BufferBuilder.begin -> 8 uniform sets -> drawWithGlobalProgram
        // -> disableBlend cycle. Outside of a batching scope (HUD,
        // standalone components, etc.) we keep the original eager path
        // below so unrelated callers see no behavioral change. The
        // batched path produces pixel-identical output - same SDF math,
        // same gradient bilinear, same outline blend - because
        // BatchedRectangle replicates Rectangle's per-rect math and
        // the gui_batched shader's rect branch is a direct port of
        // round.fsh with the uniforms reshaped as per-vertex attributes.
        if (BatchedRectangle.isBatching()) {
            BatchedRectangle.submit(shape);
            return;
        }

        if (window() == null) return;
        try (Render2DState state = Render2DState.join()) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.enableCull();

        float scale = (float) window().getGuiScale();
        float alpha = RenderSystem.getShaderColor()[3];

        Matrix4f matrix4f = shape.getMatrix().last().pose();
        Vector3f pos = matrix4f.transformPosition(shape.getX(), shape.getY(), 0, scratchPosition).mul(scale);
        Vector3f size = matrix4f.getScale(scratchSize).mul(scale);
        Vector4f round = scratchRound.set(shape.getRound()).mul(size.y);

        float softness = Math.max(0.0F, shape.getSoftness());
        float thickness = shape.getThickness();
        float width = shape.getWidth() * size.x;
        float height = shape.getHeight() * size.y;

        CompiledShaderProgram shader = RenderSystem.setShader(SHADER_KEY);

        if (shader == null) return;
        shader.safeGetUniform("size").set(width, height);
        // Use the cross-cutting active render-target FB height instead
        // of the raw main-window value: while CardSnapshotCache has
        // bound a card snapshot FBO, gl_FragCoord ranges over the
        // small card box and the SDF location uniform must match.
        // This eager path normally only runs when BatchedRectangle is
        // disabled (Sodium / Iris claimed all GENERIC vertex slots),
        // but FBO capture still routes through here in that fallback
        // mode and would otherwise punch out every fragment.
        shader.safeGetUniform("location").set(pos.x, BatchedRectangle.getActiveFbHeight() - height - pos.y);
        shader.safeGetUniform("radius").set(round);
        shader.safeGetUniform("softness").set(softness);
        shader.safeGetUniform("thickness").set(thickness);
        shader.safeGetUniform("color1").set(ColorUtil.redf(shape.getColor().x), ColorUtil.greenf(shape.getColor().x), ColorUtil.bluef(shape.getColor().x), ColorUtil.alphaf(ColorUtil.multAlpha(shape.getColor().x, alpha)));
        shader.safeGetUniform("color2").set(ColorUtil.redf(shape.getColor().y), ColorUtil.greenf(shape.getColor().y), ColorUtil.bluef(shape.getColor().y), ColorUtil.alphaf(ColorUtil.multAlpha(shape.getColor().y, alpha)));
        shader.safeGetUniform("color3").set(ColorUtil.redf(shape.getColor().z), ColorUtil.greenf(shape.getColor().z), ColorUtil.bluef(shape.getColor().z), ColorUtil.alphaf(ColorUtil.multAlpha(shape.getColor().z, alpha)));
        shader.safeGetUniform("color4").set(ColorUtil.redf(shape.getColor().w), ColorUtil.greenf(shape.getColor().w), ColorUtil.bluef(shape.getColor().w), ColorUtil.alphaf(ColorUtil.multAlpha(shape.getColor().w, alpha)));
        shader.safeGetUniform("outlineColor").set(ColorUtil.redf(shape.getOutlineColor()), ColorUtil.greenf(shape.getOutlineColor()), ColorUtil.bluef(shape.getOutlineColor()), ColorUtil.alphaf(ColorUtil.multAlpha(shape.getOutlineColor(), alpha)));

        // Resolve shader and all uniforms before reserving tessellator memory.
        BufferBuilder buffer = Render2DBuffers.begin(DefaultVertexFormat.POSITION);
        try {
            // Match the batched SDF quad's framebuffer-space AA padding.
            float pixelScale = Math.max(1.0E-4F, Math.min(Math.abs(size.x), Math.abs(size.y)));
            float geometryPad = Math.max(softness, Math.max(1.0F, softness) / pixelScale);
            drawEngine.quad(matrix4f, buffer, shape.getX() - geometryPad / 2.0F,
                    shape.getY() - geometryPad / 2.0F, shape.getWidth() + geometryPad,
                    shape.getHeight() + geometryPad);
            try (MeshData built = buffer.buildOrThrow()) {
                BufferUploader.drawWithShader(built);
            }
        } catch (RuntimeException | Error failure) {
            Render2DBuffers.discardImmediate();
            throw failure;
        } finally {
            RenderSystem.disableBlend();
        }
        }
    }
}
