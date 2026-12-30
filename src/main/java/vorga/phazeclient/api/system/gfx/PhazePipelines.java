package vorga.phazeclient.api.system.gfx;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import org.jetbrains.annotations.Nullable;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFactor;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import net.minecraft.client.renderer.BindGroupLayouts;
import it.unimi.dsi.fastutil.objects.Reference2LongOpenHashMap;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class PhazePipelines {
    public static final BlendFunction BLEND_DEFAULT = new BlendFunction(
            BlendFactor.SRC_ALPHA, BlendFactor.ONE_MINUS_SRC_ALPHA, BlendFactor.ONE, BlendFactor.ZERO);

    public static final BlendFunction BLEND_ADDITIVE = new BlendFunction(BlendFactor.SRC_ALPHA, BlendFactor.ONE);

    public static final DepthStencilState DEPTH_TEST_ONLY = new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false);

    public static final DepthStencilState DEPTH_LEQUAL = new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true);

    public static final VertexFormat GUI_BATCH_INSTANCE = VertexFormat.builder(1)
            .addAttribute("Geom0", GpuFormat.RGBA32_FLOAT)
            .addAttribute("Geom1", GpuFormat.RGBA32_FLOAT)
            .addAttribute("Uv", GpuFormat.RGBA32_FLOAT)
            .addAttribute("Color0", GpuFormat.RGBA8_UNORM)
            .addAttribute("Color1", GpuFormat.RGBA8_UNORM)
            .addAttribute("Color2", GpuFormat.RGBA8_UNORM)
            .addAttribute("Color3", GpuFormat.RGBA8_UNORM)
            .addAttribute("ShapeA", GpuFormat.RGBA32_FLOAT)
            .addAttribute("ShapeB", GpuFormat.RGBA32_FLOAT)
            .addAttribute("Params", GpuFormat.RG32_FLOAT)
            .addAttribute("OutlineColor", GpuFormat.RGBA8_UNORM)
            .addAttribute("Clip", GpuFormat.RGBA16_SINT)
            .addAttribute("Effects", GpuFormat.RGBA32_FLOAT)
            .build();

    public static final int GUI_BATCH_TEXTURES = 8;

    private static final BlendFunction GUI_BLEND = new BlendFunction(
            BlendFactor.SRC_ALPHA, BlendFactor.ONE_MINUS_SRC_ALPHA, BlendFactor.ONE, BlendFactor.ONE_MINUS_SRC_ALPHA);

    private static final RenderPipeline.Snippet GUI_BATCHED_SNIPPET = RenderPipeline.builder()
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withBindGroupLayout(samplers(GUI_BATCH_TEXTURES))
            .withVertexShader(phaze("core/gui_batched"))
            .withFragmentShader(phaze("core/gui_batched"))
            .withColorTargetState(new ColorTargetState(GUI_BLEND))
            .withCull(false)
            .withVertexBinding(0, GUI_BATCH_INSTANCE)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLE_STRIP)
            .buildSnippet();

    public static final Pair GUI_BATCHED = new Pair(
            RenderPipeline.builder(GUI_BATCHED_SNIPPET).withLocation(phaze("pipeline/gui_batched")).withDepthStencilState(DEPTH_LEQUAL).build(),
            RenderPipeline.builder(GUI_BATCHED_SNIPPET).withLocation(phaze("pipeline/gui_batched_no_depth")).build());

    private static final BindGroupLayout QUAD_BLOCKS = BindGroupLayout.builder()
            .withUniform("PhazeQuad", UniformType.UNIFORM_BUFFER)
            .withUniform("PhazeParams", UniformType.UNIFORM_BUFFER)
            .build();

    private static final BindGroupLayout PASS_PARAMS = BindGroupLayout.builder()
            .withUniform("PhazeParams", UniformType.UNIFORM_BUFFER)
            .build();

    private static final BlendFunction BLEND_INVERT = new BlendFunction(
            BlendFactor.ONE_MINUS_DST_COLOR, BlendFactor.ONE_MINUS_SRC_COLOR, BlendFactor.ONE, BlendFactor.ZERO);

    public static final Pair ROUND = quad("round", GUI_BLEND);
    public static final Pair SOLID_PANEL = undepthed(RenderPipeline.builder(
                    quadSnippet("solid_panel", "solid_panel", new ColorTargetState(GUI_BLEND), 0, false))
            .withLocation(phaze("pipeline/solid_panel")).build());
    public static final Pair ROUND_INVERTED = quad("round_inverted", BLEND_INVERT);
    public static final Pair ARC = quad("arc", GUI_BLEND);
    public static final Pair ARC_INVERTED = quad("arc_inverted", BLEND_INVERT);
    public static final Pair TEXTURED = texturedQuad("textured", new ColorTargetState(GUI_BLEND));
    /** Native vertex mesh path, used for a complete rounded photo in one draw. */
    public static final Pair TEXTURED_MESH = new Pair(
            worldTextured("textured_mesh", GUI_BLEND, DEPTH_LEQUAL),
            worldTextured("textured_mesh_no_depth", GUI_BLEND, null));
    public static final Pair SNAPSHOT_SATURATION = quad("snapshot_saturation", "quad_tex", "snapshot_saturation",
            new ColorTargetState(GUI_BLEND), 1);
    public static final Pair TEXTURED_OPAQUE = texturedQuad("textured_opaque", ColorTargetState.DEFAULT);
    public static final Pair TEXTURED_PREMULTIPLIED_QUAD = texturedQuad("textured_premultiplied_quad",
            new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA));
    public static final Pair TEXTURED_MASKED = texturedQuad("textured_masked",
            new ColorTargetState(new BlendFunction(BlendFactor.DST_ALPHA, BlendFactor.ONE_MINUS_DST_ALPHA)));

    public static final Pair COLORED;
    public static final Pair COLORED_UNDEPTHED;

    static {
        RenderPipeline.Snippet colored = RenderPipeline.builder()
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withVertexShader("core/gui")
                .withFragmentShader("core/gui")
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .buildSnippet();
        COLORED = new Pair(
                RenderPipeline.builder(colored).withLocation(phaze("pipeline/colored")).withDepthStencilState(DEPTH_LEQUAL).build(),
                RenderPipeline.builder(colored).withLocation(phaze("pipeline/colored_no_depth")).build());
        COLORED_UNDEPTHED = new Pair(COLORED.noDepth(), COLORED.noDepth());
    }

    public static final Pair TEXTURED_PREMULTIPLIED = undepthed(RenderPipeline.builder(
                    quadSnippet("quad_tex", "textured", new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA), 1, false))
            .withLocation(phaze("pipeline/textured_premultiplied")).build());

    public static final Pair LOADING_ROUNDED = undepthed(RenderPipeline.builder(
                    quadSnippet("quad_tex", "loading_rounded", new ColorTargetState(BlendFunction.TRANSLUCENT), 0, false))
            .withLocation(phaze("pipeline/loading_rounded")).build());
    public static final Pair LOADING_MSDF = undepthed(RenderPipeline.builder(
                    quadSnippet("quad_tex", "loading_msdf", new ColorTargetState(BlendFunction.TRANSLUCENT), 1, false))
            .withLocation(phaze("pipeline/loading_msdf")).build());

    public static final RenderPipeline BLIT_PREMULTIPLIED = RenderPipeline.builder()
            .withLocation(phaze("pipeline/blit_premultiplied"))
            .withVertexShader("core/screenquad")
            .withFragmentShader("core/blit_screen")
            .withBindGroupLayout(BindGroupLayouts.IN_SAMPLER)
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
            .withCull(false)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .build();

    public static final RenderPipeline BLIT_REGIONS = RenderPipeline.builder()
            .withLocation(phaze("pipeline/blit_regions"))
            .withVertexShader(phaze("core/blit_regions"))
            .withFragmentShader("core/blit_screen")
            .withBindGroupLayout(BindGroupLayouts.IN_SAMPLER)
            .withBindGroupLayout(PASS_PARAMS)
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
            .withCull(false)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLE_STRIP)
            .build();

    public static final RenderPipeline BLUR_GAUSSIAN = pass("blur_gaussian");
    public static final RenderPipeline BLUR_DUAL_KAWASE = pass("blur_dual_kawase");
    public static final RenderPipeline BLIT_REGION = pass("blit_region");
    public static final RenderPipeline MOTION_BLUR = pass("motion_blur", 2);
    public static final RenderPipeline COLOR_CORRECTION = pass("color_correction");

    public static final RenderPipeline SKY_CUSTOM_FOG = RenderPipeline.builder()
            .withLocation(phaze("pipeline/sky_custom_fog"))
            .withBindGroupLayout(BindGroupLayouts.GLOBALS)
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withBindGroupLayout(BindGroupLayouts.FOG)
            .withVertexShader("core/sky")
            .withFragmentShader(phaze("core/sky_custom_fog"))
            .withVertexBinding(0, DefaultVertexFormat.POSITION)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLE_FAN)
            .withColorTargetState(ColorTargetState.DEFAULT)
            .build();

    public static final Pair BLUR_MASK = undepthed(RenderPipeline.builder(
                    quadSnippet("blur", "blur", new ColorTargetState(GUI_BLEND), 2, false))
            .withLocation(phaze("pipeline/blur")).build());

    public static final Pair BLUR_MASK_DEPTH_TESTED = new Pair(
            RenderPipeline.builder(quadSnippet("blur", "blur", new ColorTargetState(GUI_BLEND), 2, false))
                    .withLocation(phaze("pipeline/blur_depth_tested"))
                    .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false)).build(),
            BLUR_MASK.noDepth());

    public static final RenderPipeline WORLD_QUADS = worldColor("world_quads", PrimitiveTopology.QUADS, BLEND_DEFAULT, DEPTH_TEST_ONLY);
    public static final RenderPipeline WORLD_QUADS_BIASED = worldColor("world_quads_biased", PrimitiveTopology.QUADS, BLEND_DEFAULT,
            new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false, 1.0F, 1.0F));
    public static final RenderPipeline WORLD_QUADS_XRAY = worldColor("world_quads_xray", PrimitiveTopology.QUADS, BLEND_DEFAULT, null);
    public static final RenderPipeline WORLD_TRIANGLES_BIASED = worldColor("world_triangles_biased", PrimitiveTopology.TRIANGLES, BLEND_DEFAULT,
            new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false, 1.0F, 1.0F));
    public static final RenderPipeline WORLD_TRIANGLES_XRAY = worldColor("world_triangles_xray", PrimitiveTopology.TRIANGLES, BLEND_DEFAULT, null);
    public static final RenderPipeline WORLD_THIN_LINES = worldColor("world_thin_lines", PrimitiveTopology.DEBUG_LINES, BLEND_DEFAULT, DEPTH_TEST_ONLY);
    public static final RenderPipeline WORLD_THIN_LINES_XRAY = worldColor("world_thin_lines_xray", PrimitiveTopology.DEBUG_LINES, BLEND_DEFAULT, null);
    public static final RenderPipeline WORLD_GLOW = worldColor("world_glow", PrimitiveTopology.TRIANGLES, BLEND_ADDITIVE, DEPTH_TEST_ONLY);
    public static final RenderPipeline WORLD_GLOW_XRAY = worldColor("world_glow_xray", PrimitiveTopology.TRIANGLES, BLEND_ADDITIVE, null);
    public static final RenderPipeline WORLD_QUADS_CULLED = worldColor("world_quads_culled", PrimitiveTopology.QUADS, BLEND_DEFAULT, DEPTH_TEST_ONLY, true);
    public static final RenderPipeline WORLD_TEXTURED_XRAY = worldTextured("world_textured_xray", BLEND_DEFAULT, null);
    public static final RenderPipeline WORLD_TEXTURED_GLOW = worldTextured("world_textured_glow", BLEND_ADDITIVE, DEPTH_TEST_ONLY);
    public static final Pair COSMETIC_MODEL;

    static {
        RenderPipeline.Snippet model = RenderPipeline.builder()
                .withBindGroupLayout(BindGroupLayouts.GLOBALS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withVertexShader("core/position_tex_color")
                .withFragmentShader(phaze("core/cosmetic_model"))
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withCull(false)
                .buildSnippet();
        COSMETIC_MODEL = new Pair(
                RenderPipeline.builder(model).withLocation(phaze("pipeline/cosmetic_model")).withDepthStencilState(DEPTH_LEQUAL).build(),
                RenderPipeline.builder(model).withLocation(phaze("pipeline/cosmetic_model_no_depth")).build());
    }

    public static final RenderPipeline WORLD_LINES = worldLines("world_lines", DEPTH_TEST_ONLY);
    public static final RenderPipeline WORLD_LINES_XRAY = worldLines("world_lines_xray", null);

    private static final Logger LOGGER = LoggerFactory.getLogger("PhazePipelines");
    private static final long FAILED_RETRY_NANOS = 5_000_000_000L;
    private static final Reference2LongOpenHashMap<RenderPipeline> FAILED = new Reference2LongOpenHashMap<>();

    private PhazePipelines() {
    }

    public static @Nullable CompiledRenderPipeline compiled(RenderPipeline pipeline) {
        if (pipeline == LOADING_ROUNDED.depth() || pipeline == LOADING_MSDF.depth()) return PhazeBootstrapShaders.compile(pipeline);
        boolean failedBefore = !FAILED.isEmpty() && FAILED.containsKey(pipeline);
        if (failedBefore && System.nanoTime() - FAILED.getLong(pipeline) < FAILED_RETRY_NANOS) return null;
        CompiledRenderPipeline compiled = RenderSystem.getCompiledPipelineNullable(pipeline);
        if (compiled == null) {
            FAILED.put(pipeline, System.nanoTime());
            if (!failedBefore) LOGGER.error("Pipeline {} did not compile; not retried for 5 s or until resources reload", pipeline.getLocation());
        } else if (failedBefore) {
            FAILED.removeLong(pipeline);
        }
        return compiled;
    }

    public static void onResourcesReloaded() {
        FAILED.clear();
    }

    private static RenderPipeline worldColor(String name, PrimitiveTopology topology, BlendFunction blend, DepthStencilState depth) {
        return worldColor(name, topology, blend, depth, false);
    }

    private static RenderPipeline worldTextured(String name, BlendFunction blend, DepthStencilState depth) {
        RenderPipeline.Builder builder = RenderPipeline.builder()
                .withLocation(phaze("pipeline/" + name))
                .withBindGroupLayout(BindGroupLayouts.GLOBALS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withVertexShader("core/position_tex_color")
                .withFragmentShader("core/position_tex_color")
                .withColorTargetState(new ColorTargetState(blend))
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withCull(false);
        if (depth != null) builder.withDepthStencilState(depth);
        return builder.build();
    }

    private static RenderPipeline worldColor(String name, PrimitiveTopology topology, BlendFunction blend, DepthStencilState depth,
                                             boolean cull) {
        RenderPipeline.Builder builder = RenderPipeline.builder()
                .withLocation(phaze("pipeline/" + name))
                .withBindGroupLayout(BindGroupLayouts.GLOBALS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withVertexShader("core/position_color")
                .withFragmentShader("core/position_color")
                .withColorTargetState(new ColorTargetState(blend))
                .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
                .withPrimitiveTopology(topology)
                .withCull(cull);
        if (depth != null) builder.withDepthStencilState(depth);
        return builder.build();
    }

    private static RenderPipeline worldLines(String name, DepthStencilState depth) {
        RenderPipeline.Builder builder = RenderPipeline.builder()
                .withLocation(phaze("pipeline/" + name))
                .withBindGroupLayout(BindGroupLayouts.GLOBALS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.FOG)
                .withVertexShader("core/rendertype_lines")
                .withFragmentShader("core/rendertype_lines")
                .withColorTargetState(new ColorTargetState(BLEND_DEFAULT))
                .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH)
                .withPrimitiveTopology(PrimitiveTopology.LINES)
                .withCull(false);
        if (depth != null) builder.withDepthStencilState(depth);
        return builder.build();
    }

    private static RenderPipeline pass(String name) {
        return pass(name, 1);
    }

    private static RenderPipeline pass(String name, int textures) {
        return RenderPipeline.builder()
                .withLocation(phaze("pipeline/" + name))
                .withVertexShader("core/screenquad")
                .withFragmentShader(phaze("core/" + name))
                .withBindGroupLayout(PASS_PARAMS)
                .withBindGroupLayout(samplers(textures))
                .withColorTargetState(ColorTargetState.DEFAULT)
                .withCull(false)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .build();
    }

    private static Pair undepthed(RenderPipeline pipeline) {
        return new Pair(pipeline, pipeline);
    }

    public record Pair(RenderPipeline depth, RenderPipeline noDepth) {
        public RenderPipeline forTarget(PhazeTarget target) {
            return target.depth() != null ? depth : noDepth;
        }
    }

    private static Pair quad(String name, BlendFunction blend) {
        return quad(name, "quad", name, new ColorTargetState(blend), 0);
    }

    private static Pair texturedQuad(String name, ColorTargetState color) {
        return quad(name, "quad_tex", "textured", color, 1);
    }

    private static Pair quad(String name, String vertex, String fragment, ColorTargetState color, int textures) {
        RenderPipeline.Snippet snippet = quadSnippet(vertex, fragment, color, textures, true);
        return new Pair(
                RenderPipeline.builder(snippet).withLocation(phaze("pipeline/" + name)).withDepthStencilState(DEPTH_LEQUAL).build(),
                RenderPipeline.builder(snippet).withLocation(phaze("pipeline/" + name + "_no_depth")).build());
    }

    private static RenderPipeline.Snippet quadSnippet(String vertex, String fragment, ColorTargetState color, int textures, boolean cull) {
        RenderPipeline.Builder builder = RenderPipeline.builder()
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(QUAD_BLOCKS)
                .withVertexShader(phaze("core/" + vertex))
                .withFragmentShader(phaze("core/" + fragment))
                .withColorTargetState(color)
                .withCull(cull)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLE_STRIP);
        if (textures > 0) builder.withBindGroupLayout(samplers(textures));
        return builder.buildSnippet();
    }

    public static Identifier phaze(String path) {
        return Identifier.fromNamespaceAndPath("phaze", path);
    }

    public static BindGroupLayout samplers(int count) {
        BindGroupLayout.Builder builder = BindGroupLayout.builder();
        for (int i = 0; i < count; i++) builder.withUniform("Sampler" + i, UniformType.COMBINED_IMAGE_SAMPLER);
        return builder.build();
    }
}
