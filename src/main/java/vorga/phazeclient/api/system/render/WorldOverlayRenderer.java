package vorga.phazeclient.api.system.render;

import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.*;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import com.mojang.blaze3d.vertex.*;
import com.mojang.renderpearl.api.pipeline.*;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.fog.FogRenderer;
import vorga.phazeclient.api.system.gfx.*;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import vorga.phazeclient.api.system.nametag.NametagBatchRenderer;
import vorga.phazeclient.implement.features.modules.integration.FTHelperRenderer;
import vorga.phazeclient.implement.features.modules.integration.HolyWorldHelperRenderer;
import vorga.phazeclient.implement.features.modules.overlay.HitRange;
import vorga.phazeclient.implement.features.modules.trajectory.PredictionsRenderer;
import vorga.phazeclient.implement.hitrange.HitRangeCircleRenderer;

import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

public final class WorldOverlayRenderer {
    private static final Map<Key, Batch> BATCHES = new LinkedHashMap<>();
    private static final Map<Key, RenderPipeline> PIPELINES = new LinkedHashMap<>();
    // The cache may contain hundreds of idle atlas pages. Only visit this frame's writers on submission.
    private enum Stage { SURFACES, LINES, BACKDROPS, LABEL_TEXT, GLYPHS }
    private static final List<List<Batch>> ACTIVE = List.of(new ArrayList<>(), new ArrayList<>(),
            new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
    private static final LabelDepth LABEL_DEPTH = new LabelDepth();
    private static final Identifier LABEL_PAGE = Identifier.fromNamespaceAndPath("phaze", "nametag_page");
    private static final Identifier BACKDROP = Identifier.fromNamespaceAndPath("phaze", "nametag_backdrop");
    private static final Identifier TEXTURED = Identifier.fromNamespaceAndPath("phaze", "textured");
    // Line widths and label radii live in vertex attributes, so they never split a stream.
    private static final Key LINE_DEPTH = geometry(PrimitiveTopology.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH, true);
    private static final Key LINE_VISIBLE = geometry(PrimitiveTopology.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH, false);
    private static final Key FACE_DEPTH = geometry(PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_COLOR, true);
    private static final Key FACE_VISIBLE = geometry(PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_COLOR, false);
    private static final Key BACKDROP_DEPTH = backdrop(true);
    private static final Key BACKDROP_VISIBLE = backdrop(false);
    private static final Key PLAIN_DEPTH = plain(true);
    private static final Key PLAIN_VISIBLE = plain(false);
    private static final PoseStack OVERLAY_MATRICES = new PoseStack();
    private static final Matrix4f VIEW = new Matrix4f();
    private static final Matrix4f PROJECTION = new Matrix4f();
    private static boolean recording;
    private static long frame;
    private static Vec3 camera;
    private static DeltaTracker tickCounter;
    private static final AvatarRenderState SELF_STATE = new AvatarRenderState();
    private static final PoseStack PLAYER_MATRICES = new PoseStack();
    private WorldOverlayRenderer() {}

    public static void beginRecording() {
        if (IrisCompat.isShadowPass()) return;
        if (recording) discardActive();
        if ((frame & 63) == 0) retireIdleBatches();
        frame++;
        LABEL_DEPTH.beginFrame();
        recording = true;
    }
    public static void setFrame(Matrix4f view, Matrix4f projection, Camera worldCamera, DeltaTracker counter) {
        VIEW.set(view); PROJECTION.set(projection); camera = worldCamera.position(); tickCounter = counter;
    }
    public static void beginFrame(Matrix4f view, Matrix4f projection, Camera worldCamera, DeltaTracker counter) {
        beginRecording(); setFrame(view, projection, worldCamera, counter);
    }
    public static Matrix4f view() { return VIEW; }
    public static Matrix4f projection() { return PROJECTION; }
    public static BufferBuilder quads(boolean depth) { return buffer(PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_COLOR, 1, depth); }
    public static BufferBuilder triangles(boolean depth) { return buffer(PrimitiveTopology.TRIANGLES, DefaultVertexFormat.POSITION_COLOR, 1, depth); }
    public static BufferBuilder lines(boolean depth) { return buffer(PrimitiveTopology.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH, 1, depth); }
    public static BufferBuilder thinLines(boolean depth) { return buffer(PrimitiveTopology.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR, 1, depth); }

    private static void retireIdleBatches() {
        for (var iterator = BATCHES.entrySet().iterator(); iterator.hasNext();) {
            Batch batch = iterator.next().getValue();
            if (frame - batch.lastUsed > 300) {
                batch.allocator.close();
                iterator.remove();
            }
        }
    }

    public static boolean isRecording() { return recording && !IrisCompat.isShadowPass(); }

    public static Matrix4f projectionMatrix() { return projectionMatrix(new Matrix4f()); }
    public static Matrix4f projectionMatrix(Matrix4f target) { return target.set(PROJECTION); }

    public static BufferBuilder buffer(PrimitiveTopology mode, VertexFormat format, float width, boolean depth) {
        if (mode == PrimitiveTopology.LINES && format == DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH) {
            return buffer(depth ? LINE_DEPTH : LINE_VISIBLE);
        }
        if (mode == PrimitiveTopology.QUADS && format == DefaultVertexFormat.POSITION_COLOR) {
            return buffer(depth ? FACE_DEPTH : FACE_VISIBLE);
        }
        return buffer(geometry(mode, format, depth));
    }

    private static Key geometry(PrimitiveTopology mode, VertexFormat format, boolean depth) {
        return new Key(mode, format, null, 1, depth, null, false, false);
    }

    private static Key backdrop(boolean depth) {
        return new Key(PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR,
                BACKDROP, 1, depth, null, false, false);
    }

    private static Key plain(boolean depth) {
        return new Key(PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_COLOR,
                BACKDROP, 1, depth, null, false, false);
    }

    public static BufferBuilder plainLabelBuffer(boolean depth) {
        return buffer(depth ? PLAIN_DEPTH : PLAIN_VISIBLE);
    }

    public static BufferBuilder nametagBuffer(boolean depth) {
        return buffer(depth ? BACKDROP_DEPTH : BACKDROP_VISIBLE);
    }

    public static BufferBuilder texturedBuffer(Identifier texture, boolean depth) {
        return buffer(new Key(PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR, texture, 1, depth, null, false, false));
    }

    // Iris extends the world glyph format while collecting vertices. These batches are consumed
    // after world rendering, using the original font pipeline and its unextended stride.
    private static final VertexFormat OVERLAY_GLYPH = overlayGlyphFormat();

    private static VertexFormat overlayGlyphFormat() {
        VertexFormat vanilla = DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP;
        var layout = VertexFormat.builder(vanilla.getStepRate());
        for (var element : vanilla.getElements()) layout.addAttribute(element.name(), element.format());
        VertexFormat copy = layout.build();
        if (!copy.equals(vanilla)) throw new IllegalStateException("Unexpected glyph layout");
        return copy;
    }
    private static VertexFormat deferredFormat(RenderType layer) { return layer.format(); }

    private static BufferBuilder buffer(Key key) {
        Batch batch = BATCHES.computeIfAbsent(key, ignored -> new Batch());
        batch.lastUsed = frame;
        if (batch.builder == null) {
            batch.activeKey = key;
            ACTIVE.get(key.stage().ordinal()).add(batch);
            VertexFormat format = key.format == DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP ? OVERLAY_GLYPH : key.format;
            batch.builder = new BufferBuilder(batch.allocator, key.mode, format);
        }
        return batch.builder;
    }

    // The font renderer asks for a buffer per glyph. Reuse the last writer only within its pass.
    private static RenderType lastLayer;
    private static BufferBuilder lastWriter;

    public static final OverlayVertexConsumers CONSUMERS = layer -> {
        if (lastLayer == layer && lastWriter != null) return lastWriter;
        if (layer.format() == DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH && layer == RenderTypes.lines()) {
            return buffer(PrimitiveTopology.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH, 1, true);
        }
        if (layer.format() == DefaultVertexFormat.POSITION_COLOR) {
            return buffer(layer.primitiveTopology(), layer.format(), 1, true);
        }
        BufferBuilder writer = buffer(new Key(layer.primitiveTopology(), deferredFormat(layer), null, 1, true, layer, false, false));
        lastLayer = layer;
        lastWriter = writer;
        return writer;
    };

    private static RenderType lastLabelLayer;
    private static BufferBuilder lastLabelWriter;
    public static final OverlayVertexConsumers LABELS = layer -> {
        if (lastLabelLayer == layer && lastLabelWriter != null) return lastLabelWriter;
        BufferBuilder writer = buffer(new Key(layer.primitiveTopology(), deferredFormat(layer), LABEL_PAGE,
                1, true, layer, false, false));
        lastLabelLayer = layer;
        return lastLabelWriter = writer;
    };

    /** Native26 font extraction, preserving the overlay's shared atlas writers and ordering. */
    public static void text(net.minecraft.client.gui.Font font, net.minecraft.network.chat.Component text,
                            float x, float y, int color, boolean shadow, Matrix4f matrix, int light, boolean depth) {
        font.prepareText(text.getVisualOrderText(), x, y, color, shadow, false, 0).visit(new net.minecraft.client.gui.Font.GlyphVisitor() {
            @Override public void acceptRenderable(net.minecraft.client.gui.font.TextRenderable glyph) {
                RenderType layer = glyph.renderType(net.minecraft.client.gui.Font.DisplayMode.SEE_THROUGH);
                var writer = buffer(new Key(PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR,
                        GLYPHS, 1, depth, layer, false, false));
                glyph.render(matrix, writer, light, false);
            }
        });
    }

    public static void captureLabelDepth() {
        if (!ACTIVE.get(Stage.LABEL_TEXT.ordinal()).isEmpty() && isRecording()) {
            LABEL_DEPTH.capture(Minecraft.getInstance().gameRenderer.mainRenderTarget().getDepthTexture());
        }
    }

    private static final Identifier GLYPHS = Identifier.fromNamespaceAndPath("phaze", "glyphs");

    public static final OverlayVertexConsumers FADING_TEXT = layer -> buffer(new Key(PrimitiveTopology.QUADS,
            DefaultVertexFormat.POSITION_TEX_COLOR, GLYPHS, 1, false, layer, false, false));

    public static OverlayVertexConsumers consumers(OverlayVertexConsumers vanilla) { return isRecording() ? CONSUMERS : vanilla; }

    public static void draw() {
        if (!recording || IrisCompat.isShadowPass()) return;
        Minecraft client = Minecraft.getInstance();
        List<PhazeCommand> commands = new ArrayList<>();
        List<PhazeCommand> outer = PhazeGfx.record(commands);
        float[] color = PhazeGfx.getShaderColor().clone();
        try {
            PhazeGfx.setShaderColor(1, 1, 1, 1);
            PoseStack matrices = OVERLAY_MATRICES;
            FTHelperRenderer.renderHighlight(matrices, camera, tickCounter);
            FTHelperRenderer.renderSnowballs(matrices, camera, tickCounter);
            HolyWorldHelperRenderer.render(matrices, camera, tickCounter);
            PredictionsRenderer.render(matrices, camera, tickCounter);
            vorga.phazeclient.implement.waypoints.WaypointRenderer.render(matrices, camera);
            drawSelf(client, matrices);
            flush();
        } finally {
            recording = false; discardActive(); PhazeGfx.record(outer);
            PhazeGfx.setShaderColor(color[0], color[1], color[2], color[3]);
        }
        if (commands.isEmpty()) return;
        var main = client.gameRenderer.mainRenderTarget();
        PhazeGfx.run(commands, new PhazeTarget(main.getColorTextureView(), main.getDepthTextureView(),
                RenderSystem.getDynamicUniforms().writeTransform(VIEW), PhazeUniforms.write(PROJECTION.get(new float[16]))));
    }

    private static void drawSelf(Minecraft client, PoseStack matrices) {
        HitRange module = HitRange.getInstance();
        if (client.player == null || module == null || !module.isEnabled() || !module.showSelf.isValue()) return;
        var player = client.player;
        float delta = tickCounter.getGameTimeDeltaPartialTick(false);
        SELF_STATE.x = Mth.lerp(delta, player.xo, player.getX());
        SELF_STATE.y = Mth.lerp(delta, player.yo, player.getY());
        SELF_STATE.z = Mth.lerp(delta, player.zo, player.getZ());
        SELF_STATE.id = player.getId();
        SELF_STATE.nameTag = player.getDisplayName();
        SELF_STATE.isCrouching = player.isCrouching();
        matrices.pushPose();
        try {
            matrices.translate(SELF_STATE.x - camera.x, SELF_STATE.y - camera.y, SELF_STATE.z - camera.z);
            HitRangeCircleRenderer.drawCircle(matrices, CONSUMERS, SELF_STATE);
        } finally { matrices.popPose(); }
    }

    public static void queuePlayerCircle(AvatarRenderState state) {
        if (!isRecording() || camera == null) return;
        PLAYER_MATRICES.pushPose();
        try {
            PLAYER_MATRICES.translate(state.x - camera.x, state.y - camera.y, state.z - camera.z);
            HitRangeCircleRenderer.drawCircle(PLAYER_MATRICES, state, 0.0F);
        } finally { PLAYER_MATRICES.popPose(); }
    }

    private static void forgetWriter() {
        lastLayer = null;
        lastWriter = null;
        lastLabelLayer = null;
        lastLabelWriter = null;
    }

    public static void flush() {
        forgetWriter();
        flush(Stage.SURFACES);
        flush(Stage.LINES);
        List<PhazeCommand> labels = new ArrayList<>();
        var outer = PhazeGfx.record(labels);
        try { flush(Stage.BACKDROPS); flush(Stage.LABEL_TEXT); }
        finally { PhazeGfx.record(outer); }
        if (!labels.isEmpty()) PhazeGfx.submit(target -> {
            var depth = LABEL_DEPTH.forPass(target.depth());
            PhazeGfx.run(labels, new PhazeTarget(target.color(), depth, target.dynamicTransforms(), target.projection()));
            LABEL_DEPTH.beginFrame();
        });
        flush(Stage.GLYPHS);
    }

    private static void flush(Stage stage) {
        List<Batch> queue = ACTIVE.get(stage.ordinal());
        for (int i = 0; i < queue.size(); ++i) {
            Batch batch = queue.get(i);
            Key key = batch.activeKey;
            try (MeshData built = batch.end(key)) {
                if (built != null) drawBuffer(key, built);
            }
        }
        queue.clear();
    }

    private static void discardActive() {
        forgetWriter();
        for (int i = 0; i < ACTIVE.size(); i++) {
            List<Batch> queue = ACTIVE.get(i);
            try {
                for (int j = 0; j < queue.size(); j++) queue.get(j).discard();
            } finally { queue.clear(); }
        }
    }

    public static void drawBuffer(MeshData built, float width, boolean depth, Identifier texture) {
        drawBuffer(built, width, depth, texture, false, false);
    }

    public static void drawBuffer(MeshData built, float width, boolean depth, Identifier texture, boolean additive, boolean cull) {
        if (built == null) return;
        var parameters = built.drawState();
        drawBuffer(new Key(parameters.primitiveTopology(), parameters.format(), texture, Math.max(1, width), depth, null, additive, cull), built);
    }

    private static void drawBuffer(Key key, MeshData built) {
        if (key.texture == BACKDROP) { NametagBatchRenderer.submit(built, key.depth); return; }
        RenderPipeline pipeline;
        com.mojang.renderpearl.api.textures.GpuTextureView texture = null;
        com.mojang.renderpearl.api.textures.GpuSampler sampler = null;
        List<PreparedRenderType.Texture> preparedTextures = null;
        if (key.layer != null && !GLYPHS.equals(key.texture)) {
            var prepared = key.layer.prepare();
            pipeline = prepared.pipeline();
            preparedTextures = prepared.textures();
        } else {
            pipeline = PIPELINES.computeIfAbsent(new Key(key.mode, key.format, key.texture == null ? null : TEXTURED,
                    1, key.depth, null, key.additive, key.cull), WorldOverlayRenderer::pipeline);
            if (key.layer != null) {
                for (var binding : key.layer.prepare().textures()) if (binding.name().equals("Sampler0")) {
                    texture = binding.textureView(); sampler = binding.sampler(); break;
                }
            } else if (key.texture != null) {
                texture = Minecraft.getInstance().getTextureManager().getTexture(key.texture).getTextureView();
                sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
            }
        }
        var fog = key.format == DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH
                ? ((vorga.phazeclient.mixins.GameRendererAccessor) Minecraft.getInstance().gameRenderer)
                .phaze$fogRenderer().getBuffer(FogRenderer.FogMode.NONE) : null;
        if (preparedTextures != null) PhazeMeshData.submit(built, pipeline, fog, preparedTextures);
        else PhazeMeshData.submit(built, pipeline, fog, texture, sampler);
    }

    private static RenderPipeline pipeline(Key key) {
        boolean lines = key.format == DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH;
        String shader = key.format == DefaultVertexFormat.POSITION_TEX_COLOR ? "position_tex_color" : lines ? "rendertype_lines" : "position_color";
        var builder = RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("phaze", "pipeline/world_overlay_" + PIPELINES.size()))
                .withBindGroupLayout(BindGroupLayouts.GLOBALS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withVertexShader("core/" + shader).withFragmentShader("core/" + shader)
                .withVertexBinding(0, key.format).withPrimitiveTopology(key.mode)
                .withColorTargetState(new ColorTargetState(key.additive ? PhazePipelines.BLEND_ADDITIVE : PhazePipelines.BLEND_DEFAULT))
                .withCull(key.cull);
        if (key.texture != null) builder.withBindGroupLayout(BindGroupLayouts.SAMPLER0);
        if (lines) builder.withBindGroupLayout(BindGroupLayouts.FOG);
        if (key.depth) builder.withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false,
                !lines && key.format == DefaultVertexFormat.POSITION_COLOR ? 1 : 0,
                !lines && key.format == DefaultVertexFormat.POSITION_COLOR ? 1 : 0));
        return builder.build();
    }

    public static void clear() {
        forgetWriter();
        recording = false;
        camera = null;
        tickCounter = null;
        Throwable failure = null;
        try {
            for (Batch batch : BATCHES.values()) {
                try {
                    try { batch.discard(); } finally { batch.allocator.close(); }
                } catch (RuntimeException | Error problem) {
                    if (failure == null) failure = problem; else failure.addSuppressed(problem);
                }
            }
        } finally {
            for (List<Batch> queue : ACTIVE) queue.clear();
            BATCHES.clear();
            PIPELINES.clear();
            try { LABEL_DEPTH.close(); }
            catch (RuntimeException | Error problem) {
                if (failure == null) failure = problem; else failure.addSuppressed(problem);
            }

        }
        if (failure instanceof Error error) throw error;
        if (failure instanceof RuntimeException exception) throw exception;
    }

    private record Key(PrimitiveTopology mode, VertexFormat format, Identifier texture, float width, boolean depth,
                       RenderType layer, boolean additive, boolean cull) {
        Stage stage() {
            if (texture == BACKDROP) return Stage.BACKDROPS;
            if (texture == LABEL_PAGE) return Stage.LABEL_TEXT;
            if (layer != null) return Stage.GLYPHS;
            return isLines() ? Stage.LINES : Stage.SURFACES;
        }
        boolean isLines() {
            return mode == PrimitiveTopology.LINES
                    || mode == PrimitiveTopology.DEBUG_LINES || mode == PrimitiveTopology.DEBUG_LINE_STRIP;
        }
    }

    private static final class Batch {
        final ByteBufferBuilder allocator = new ByteBufferBuilder(4096);
        Key activeKey;
        BufferBuilder builder;
        long lastUsed;
        MeshData end(Key key) {
            BufferBuilder started = builder;
            builder = null;
            MeshData built = started.build();
            try {
                if (built != null && key.texture != BACKDROP && key.mode == PrimitiveTopology.QUADS && key.format == DefaultVertexFormat.POSITION_COLOR) {
                    built.sortQuads(allocator, VertexSorting.DISTANCE_TO_ORIGIN);
                }
                return built;
            } catch (RuntimeException | Error failure) {
                if (built != null) built.close();
                throw failure;
            }
        }
        void discard() {
            builder = null;
            try (var pending = allocator.build()) {} finally { allocator.clear(); }
        }
    }
}
