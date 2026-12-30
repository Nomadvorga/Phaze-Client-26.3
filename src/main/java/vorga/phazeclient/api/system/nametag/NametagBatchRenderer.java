package vorga.phazeclient.api.system.nametag;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.renderer.BindGroupLayouts;
import com.mojang.blaze3d.vertex.*;
import vorga.phazeclient.api.system.gfx.*;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.client.renderer.rendertype.RenderType;
import com.mojang.blaze3d.vertex.VertexConsumer;
import vorga.phazeclient.api.system.render.OverlayVertexConsumers;

import vorga.phazeclient.api.system.render.WorldOverlayRenderer;
import vorga.phazeclient.api.system.shape.implement.Blur;

/** One late quad stream per vanilla visibility mode. Never retain a LabelCommand or its matrix. */
public final class NametagBatchRenderer {
    private static final Identifier SHADER = Identifier.fromNamespaceAndPath("phaze", "core/nametag_blur");
    private static final RenderPipeline NORMAL = pipeline(true);
    private static final RenderPipeline SEE_THROUGH = pipeline(false);

    private static final RenderPipeline PLAIN_NORMAL = plain(true);
    private static final RenderPipeline PLAIN_SEE_THROUGH = plain(false);

    private NametagBatchRenderer() {}

    private static RenderPipeline plain(boolean depth) { return pipeline(depth, false); }
    private static RenderPipeline pipeline(boolean depth) { return pipeline(depth, true); }
    private static RenderPipeline pipeline(boolean depth, boolean blur) {
        var builder = RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("phaze", "pipeline/nametag_" + depth + "_" + blur))
                .withBindGroupLayout(BindGroupLayouts.GLOBALS)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withVertexShader(blur ? SHADER : Identifier.withDefaultNamespace("core/position_color"))
                .withFragmentShader(blur ? SHADER : Identifier.withDefaultNamespace("core/position_color"))
                .withVertexBinding(0, blur ? DefaultVertexFormat.POSITION_TEX_COLOR : DefaultVertexFormat.POSITION_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withColorTargetState(new ColorTargetState(PhazePipelines.BLEND_DEFAULT)).withCull(false);
        if (blur) builder.withBindGroupLayout(BindGroupLayouts.SAMPLER0);
        if (depth) builder.withDepthStencilState(PhazePipelines.DEPTH_TEST_ONLY);
        return builder.build();
    }

    public static float fade(double distanceSquared) {
        if (distanceSquared <= 24 * 24) return 1;
        if (!(distanceSquared < 30 * 30)) return 0;
        float t = ((float) Math.sqrt(distanceSquared) - 24) / 6;
        return 1 - t * t * (3 - 2 * t);
    }

    /** The second pass of a vanilla pair has opaque white text and no background. */
    public static boolean ownsBackground(boolean through, int commandColor, int commandBackground) {
        return through || commandColor != 0xFFFFFFFF || commandBackground != 0;
    }

    public static OverlayVertexConsumers capture(int tint, float setting, float fade, boolean depth) {
        if (!(setting > 0 && fade > 0)) {
            return new Background(WorldOverlayRenderer.plainLabelBuffer(depth), tint, 0, 0);
        }
        float speed = Blur.INSTANCE.getPlayerSpeed(Minecraft.getInstance());
        float radius = 4 * Mth.clamp(0.35F + setting * 0.1F, 0.35F, 4.2F) * fade;
        if (speed > 20) radius *= Math.max(0.3F, 20 / speed);
        return new Background(WorldOverlayRenderer.nametagBuffer(depth), tint, Blur.INSTANCE.labelKernelStep(radius), fade);
    }

    /** Records native prepared text without rebuilding or rounding its background rectangle.
     * The caller supplies a nontransparent prepared background when ownsBackground is true.
     * Vanilla visits that effect before glyphs and later decorations; the capture owns four vertices only.
     */
    public static void renderPreparedLabel(net.minecraft.client.gui.Font.PreparedText prepared,
                                           org.joml.Matrix4f pose, net.minecraft.client.gui.Font.DisplayMode mode,
                                           int light, int tint, float setting, float fade, boolean ownsBackground) {
        OverlayVertexConsumers output = ownsBackground
                ? capture(tint, setting, fade, mode != net.minecraft.client.gui.Font.DisplayMode.SEE_THROUGH)
                : WorldOverlayRenderer.LABELS;
        prepared.visit(new net.minecraft.client.gui.Font.GlyphVisitor() {
            @Override public void acceptRenderable(net.minecraft.client.gui.font.TextRenderable glyph) {
                var layer = glyph.renderType(mode);
                glyph.render(pose, output.getBuffer(layer), light, false);
            }
        });
    }

    /**
     * Drawer.draw starts with one background quad. A font renderer may keep the same atlas
     * writer for glyphs and decorations. Limit capture by vertex count, not buffer requests,
     * and keep the native fractional bounds and depth bias. Each draw owns a fresh adapter.
     */
    private static final class Background implements OverlayVertexConsumers, VertexConsumer {
        private final BufferBuilder target;
        private final int tint;
        private final float radius, fade;
        private RenderType firstLayer;
        private int remaining = 4;
        private VertexConsumer glyphs;

        Background(BufferBuilder target, int tint, float radius, float fade) {
            this.target = target;
            this.tint = tint;
            this.radius = radius;
            this.fade = fade;
        }

        @Override public VertexConsumer getBuffer(RenderType layer) {
            if (firstLayer != null) return WorldOverlayRenderer.LABELS.getBuffer(layer);
            firstLayer = layer;
            return this;
        }

        @Override public VertexConsumer addVertex(float x, float y, float z) {
            if (remaining == 0) {
                // Switch at the fifth position, after all attributes of the fourth vertex.
                if (glyphs == null) glyphs = WorldOverlayRenderer.LABELS.getBuffer(firstLayer);
                return glyphs.addVertex(x, y, z);
            }
            remaining--;
            if (radius > 0) target.addVertex(x, y, z).setUv(radius, fade).setColor(tint);
            else target.addVertex(x, y, z).setColor(tint);
            return this;
        }

        // The blur material replaces the font atlas, vertex tint and lightmap on this quad only.
        @Override public VertexConsumer setUv(float u, float v) {
            return glyphs == null ? this : glyphs.setUv(u, v);
        }
        @Override public VertexConsumer setColor(int color) {
            return glyphs == null ? this : glyphs.setColor(color);
        }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) {
            return glyphs == null ? this : glyphs.setColor(r, g, b, a);
        }
        @Override public VertexConsumer setUv1(int u, int v) {
            return glyphs == null ? this : glyphs.setUv1(u, v);
        }
        @Override public VertexConsumer setUv2(int u, int v) {
            return glyphs == null ? this : glyphs.setUv2(u, v);
        }
        @Override public VertexConsumer setNormal(float x, float y, float z) {
            return glyphs == null ? this : glyphs.setNormal(x, y, z);
        }
        @Override public VertexConsumer setUv3(float u, float v) { return glyphs == null ? this : glyphs.setUv3(u, v); }
        @Override public VertexConsumer setLineWidth(float width) {
            return glyphs == null ? this : glyphs.setLineWidth(width);
        }
    }

    /** The overlay owns and closes built. Both depth variants use the same pre-label snapshot. */
    public static void submit(MeshData built, boolean depth) {
        if (built.drawState().format() == DefaultVertexFormat.POSITION_COLOR) {
            PhazeMeshData.submit(built, depth ? PLAIN_NORMAL : PLAIN_SEE_THROUGH, null); return;
        }
        var source = Blur.INSTANCE.nametagInput(Minecraft.getInstance());
        PhazeMeshData.submit(built, depth ? NORMAL : SEE_THROUGH, null, source,
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
    }
}
