package vorga.phazeclient.api.system.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import vorga.phazeclient.api.system.gfx.PhazeCommand;
import vorga.phazeclient.api.system.gfx.PhazeGfx;
import vorga.phazeclient.api.system.gfx.PhazeMeshData;
import vorga.phazeclient.api.system.gfx.PhazePipelines;
import vorga.phazeclient.api.system.gfx.PhazeTarget;
import vorga.phazeclient.api.system.gfx.PhazeUniforms;
import vorga.phazeclient.implement.features.modules.other.FTHelperRenderer;
import vorga.phazeclient.implement.features.modules.other.HolyWorldHelperRenderer;
import vorga.phazeclient.implement.features.modules.other.PredictionsRenderer;
import vorga.phazeclient.mixins.GameRendererAccessor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class WorldOverlayRenderer {
    private static final Map<Key, Batch> BATCHES = new LinkedHashMap<>();
    private static final Key[] KEYS = keys();
    private static final Batch[] SLOTS = new Batch[KEYS.length];
    private static final Matrix4f VIEW = new Matrix4f();
    private static final Matrix4f PROJECTION = new Matrix4f();
    private static boolean recording;
    private static long frame;
    private static Vec3 camera;
    private static DeltaTracker tickCounter;

    private WorldOverlayRenderer() {}

    public static void beginRecording() {
        for (var iterator = BATCHES.entrySet().iterator(); iterator.hasNext();) {
            var entry = iterator.next();
            Batch batch = entry.getValue();
            batch.discard();
            if (frame - batch.lastUsed > 300) {
                batch.allocator.close();
                SLOTS[entry.getKey().slot()] = null;
                iterator.remove();
            }
        }
        frame++;
        recording = true;
    }

    public static void setFrame(Matrix4f view, Matrix4f projection, Camera worldCamera, DeltaTracker counter) {
        VIEW.set(view);
        PROJECTION.set(projection);
        camera = worldCamera.position();
        tickCounter = counter;
    }

    public static Matrix4f view() { return VIEW; }

    public static Matrix4f projection() { return PROJECTION; }

    public static boolean isRecording() { return recording && !IrisCompat.isShadowPass(); }

    public static void clear() {
        recording = false;
        camera = null;
        tickCounter = null;
        Throwable failure = null;
        try {
            for (Batch batch : BATCHES.values()) {
                try {
                    try {
                        batch.discard();
                    } finally {
                        batch.allocator.close();
                    }
                } catch (RuntimeException | Error cleanupFailure) {
                    if (failure == null) failure = cleanupFailure;
                    else failure.addSuppressed(cleanupFailure);
                }
            }
        } finally {
            BATCHES.clear();
            Arrays.fill(SLOTS, null);
        }
        if (failure instanceof RuntimeException exception) throw exception;
        if (failure instanceof Error error) throw error;
    }

    public static BufferBuilder quads(boolean depth) {
        return buffer(Kind.QUADS, depth);
    }

    public static BufferBuilder triangles(boolean depth) {
        return buffer(Kind.TRIANGLES, depth);
    }

    public static BufferBuilder lines(boolean depth) {
        return buffer(Kind.LINES, depth);
    }

    public static BufferBuilder thinLines(boolean depth) {
        return buffer(Kind.THIN_LINES, depth);
    }

    private static BufferBuilder buffer(Kind kind, boolean depth) {
        int slot = slot(kind, depth);
        Batch batch = SLOTS[slot];
        if (batch == null) {
            batch = new Batch();
            BATCHES.put(KEYS[slot], batch);
            SLOTS[slot] = batch;
        }
        batch.lastUsed = frame;
        if (batch.builder == null) batch.builder = new BufferBuilder(batch.allocator, kind.topology, kind.format);
        return batch.builder;
    }

    private static int slot(Kind kind, boolean depth) {
        return kind.ordinal() * 2 + (depth ? 1 : 0);
    }

    private static Key[] keys() {
        Kind[] kinds = Kind.values();
        Key[] keys = new Key[kinds.length * 2];
        for (Kind kind : kinds) {
            keys[slot(kind, false)] = new Key(kind, false);
            keys[slot(kind, true)] = new Key(kind, true);
        }
        return keys;
    }

    public static void draw() {
        if (!recording) return;
        Minecraft client = Minecraft.getInstance();
        List<PhazeCommand> commands = new ArrayList<>();
        List<PhazeCommand> outer = PhazeGfx.record(commands);
        float[] color = PhazeGfx.getShaderColor().clone();
        try {
            PhazeGfx.setShaderColor(1, 1, 1, 1);
            PoseStack matrices = new PoseStack();
            FTHelperRenderer.renderHighlight(matrices, camera, tickCounter);
            FTHelperRenderer.renderSnowballs(matrices, camera, tickCounter);
            HolyWorldHelperRenderer.render(matrices, camera, tickCounter);
            PredictionsRenderer.render(matrices, camera, tickCounter);
            vorga.phazeclient.implement.waypoints.WaypointRenderer.render(matrices, camera);
            flush();
        } finally {
            recording = false;
            for (Batch batch : BATCHES.values()) batch.discard();
            PhazeGfx.record(outer);
            PhazeGfx.setShaderColor(color[0], color[1], color[2], color[3]);
        }
        if (commands.isEmpty()) return;
        RenderTarget main = client.gameRenderer.mainRenderTarget();
        PhazeGfx.run(commands, new PhazeTarget(main.getColorTextureView(), main.getDepthTextureView(),
                RenderSystem.getDynamicUniforms().writeTransform(VIEW), PhazeUniforms.write(PROJECTION.get(new float[16]))));
    }

    public static void flush() {
        flush(false);
        flush(true);
    }

    private static void flush(boolean lines) {
        GpuBufferSlice noFog = null;
        for (var entry : BATCHES.entrySet()) {
            Key key = entry.getKey();
            Batch batch = entry.getValue();
            if (key.kind.lines != lines || batch.builder == null) continue;
            MeshData built = batch.end(key);
            if (built == null) continue;
            boolean fogged = key.kind == Kind.LINES;
            if (fogged && noFog == null) {
                noFog = ((GameRendererAccessor) Minecraft.getInstance().gameRenderer).phaze$fogRenderer()
                        .getBuffer(FogRenderer.FogMode.NONE);
            }
            PhazeMeshData.submit(built, key.pipeline(), fogged ? noFog : null);
        }
    }

    private enum Kind {
        QUADS(PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_COLOR, false),
        TRIANGLES(PrimitiveTopology.TRIANGLES, DefaultVertexFormat.POSITION_COLOR, false),
        LINES(PrimitiveTopology.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH, true),
        THIN_LINES(PrimitiveTopology.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR, true);

        private final PrimitiveTopology topology;
        private final VertexFormat format;
        private final boolean lines;

        Kind(PrimitiveTopology topology, VertexFormat format, boolean lines) {
            this.topology = topology;
            this.format = format;
            this.lines = lines;
        }
    }

    private record Key(Kind kind, boolean depth) {
        private int slot() {
            return WorldOverlayRenderer.slot(kind, depth);
        }

        private RenderPipeline pipeline() {
            return switch (kind) {
                case QUADS -> depth ? PhazePipelines.WORLD_QUADS_BIASED : PhazePipelines.WORLD_QUADS_XRAY;
                case TRIANGLES -> depth ? PhazePipelines.WORLD_TRIANGLES_BIASED : PhazePipelines.WORLD_TRIANGLES_XRAY;
                case LINES -> depth ? PhazePipelines.WORLD_LINES : PhazePipelines.WORLD_LINES_XRAY;
                case THIN_LINES -> depth ? PhazePipelines.WORLD_THIN_LINES : PhazePipelines.WORLD_THIN_LINES_XRAY;
            };
        }
    }

    private static final class Batch {
        private final ByteBufferBuilder allocator = new ByteBufferBuilder(4096);
        private BufferBuilder builder;
        private long lastUsed;

        private MeshData end(Key key) {
            MeshData built = builder.build();
            builder = null;
            try {
                if (built != null && key.kind == Kind.QUADS) {
                    built.sortQuads(allocator, VertexSorting.DISTANCE_TO_ORIGIN);
                }
                return built;
            } catch (RuntimeException | Error failure) {
                if (built != null) built.close();
                throw failure;
            }
        }

        private void discard() {
            if (builder != null) {
                MeshData built = builder.build();
                if (built != null) built.close();
                builder = null;
            }
            allocator.clear();
        }
    }
}
