package vorga.phazeclient.implement.cosmetics;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.feature.CustomFeatureRenderer.Submit;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;
import vorga.phazeclient.api.system.gfx.PhazePipelines;
import vorga.phazeclient.api.system.render.IrisCompat;
import java.nio.ByteBuffer;
import java.util.*;

public final class CosmeticsGpuRenderer {
    private static final int VECTORS = 1024, ROWS = 7;
    private static final boolean DISABLED = Boolean.getBoolean("phaze.cosmetics.disableGpu");
    private static DynamicGpuDataStorageMapped<Palette> storage;
    private static boolean storageUsed;
    static long draws, instances, transparentDraws;

    private static final Map<RenderPipeline, RenderPipeline> PIPELINES = new IdentityHashMap<>();
    private static final VertexFormat FORMAT = VertexFormat.builder(0).addAttribute("Position", GpuFormat.RGB32_FLOAT)
                    .addAttribute("UV0", GpuFormat.RG32_FLOAT).addAttribute("Normal", GpuFormat.RGB32_FLOAT)
                    .addAttribute("BoneIndex", GpuFormat.R32_SINT).build();

    private static RenderPipeline variant(RenderPipeline base) {
        var targets = base.getColorTargetStates().toArray(ColorTargetState[]::new);
        var snippet = new RenderPipeline.Snippet(base.getShaders(), Optional.of(base.getShaderDefines()),
                Optional.of(base.getBindGroupLayouts()), targets, targets.length, Optional.ofNullable(base.getDepthStencilState()),
                Optional.of(base.getPolygonMode()), Optional.of(false), new VertexFormat[]{FORMAT},
                Optional.of(PrimitiveTopology.QUADS), base.pushConstantSize());
        return RenderPipeline.builder(snippet)
                .withLocation(Identifier.fromNamespaceAndPath("phaze", "cosmetics/" + base.getLocation().getPath()))
                .withVertexShader(Identifier.fromNamespaceAndPath("phaze", "core/cosmetics_instanced"))
                .withBindGroupLayout(BindGroupLayout.builder().withUniform("PhazeBones", UniformType.UNIFORM_BUFFER).build())
                .build();
    }

    private static CompiledRenderPipeline compile(RenderPipeline base) {
        return PhazePipelines.compiled(PIPELINES.computeIfAbsent(base, CosmeticsGpuRenderer::variant));
    }

    static boolean eligible(int bones) {
        return !DISABLED && bones * ROWS < VECTORS && CosmeticsRenderer.inWorldPass()
                && !IrisCompat.isShaderPackInUse() && !IrisCompat.isShadowPass();
    }

    private static final java.util.Set<Mesh> SHARED_MESHES=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    static Mesh acquire(List<BlockbenchWingModel.GeometryBatch> batches){
        for(Mesh mesh:SHARED_MESHES)if(BlockbenchGeometry.sameGeometry(mesh.batches,batches)){mesh.references++;return mesh;}
        Mesh mesh=new Mesh(batches);SHARED_MESHES.add(mesh);return mesh;
    }

    static final class Mesh {
        private int references=1;
        private final List<BlockbenchWingModel.GeometryBatch> batches;
        private GpuBuffer vertices;
        private int indices;

        Mesh(List<BlockbenchWingModel.GeometryBatch> batches) { this.batches = batches; }

        private void upload() {
            if (vertices != null) return;
            int quads = 0;
            for (var batch : batches) quads += batch.vertices().length / 23;
            ByteBuffer data = MemoryUtil.memAlloc(quads * 4 * 36);
            try {
                int bone = 0;
                for (var batch : batches) {
                    float[] v = batch.vertices();
                    for (int q = 0; q < v.length; q += 23) {
                        for (int i = q; i < q + 20; i += 5) {
                            data.putFloat(v[i]).putFloat(v[i+1]).putFloat(v[i+2]).putFloat(v[i+3]).putFloat(v[i+4]);
                            data.putFloat(v[q+20]).putFloat(v[q+21]).putFloat(v[q+22]).putInt(bone);
                        }
                    }
                    bone++;
                }
                vertices = RenderSystem.getDevice().createBuffer(() -> "Phaze cosmetic", GpuBuffer.USAGE_VERTEX, data.flip());
                indices = quads * 6;
            } finally { MemoryUtil.memFree(data); }
        }

        void close() {
            if(--references!=0)return;
            SHARED_MESHES.remove(this);
            if (vertices != null) vertices.close();
            vertices = null;
        }
    }

    interface PoseWriter { void write(PoseStack.Pose pose, ByteBuffer data); }

    record Instance(Mesh mesh, PoseWriter writer, SubmitNodeCollector.CustomGeometryRenderer fallback)
            implements SubmitNodeCollector.CustomGeometryRenderer {
        @Override public void render(PoseStack.Pose pose, VertexConsumer out) { fallback.render(pose, out); }
    }

    static void bone(ByteBuffer data, Matrix4f p, Matrix3f n, int light, float brightness, float opacity, boolean hidden, boolean paperDoll) {
        float sign = BlockbenchWingModel.reverseFaces(p, paperDoll) ? -1 : 1;
        data.putFloat(p.m00()).putFloat(p.m10()).putFloat(p.m20()).putFloat(p.m30());
        data.putFloat(p.m01()).putFloat(p.m11()).putFloat(p.m21()).putFloat(p.m31());
        data.putFloat(p.m02()).putFloat(p.m12()).putFloat(p.m22()).putFloat(p.m32());
        data.putFloat(n.m00 * sign).putFloat(n.m10 * sign).putFloat(n.m20 * sign).putFloat(0);
        data.putFloat(n.m01 * sign).putFloat(n.m11 * sign).putFloat(n.m21 * sign).putFloat(0);
        data.putFloat(n.m02 * sign).putFloat(n.m12 * sign).putFloat(n.m22 * sign).putFloat(0);
        data.putFloat(light & 65535).putFloat(light >>> 16).putFloat(brightness).putFloat(hidden ? -1 : opacity);
    }

    private record Palette(List<Submit> nodes, int stride) implements DynamicGpuDataStorage.DynamicGpuData {
        @Override public void write(ByteBuffer data) {
            data.putFloat(stride).putFloat(0).putFloat(0).putFloat(0);
            for (Submit node : nodes) ((Instance) node.customGeometryRenderer()).writer.write(node.pose(), data);
        }
        @Override public boolean equals(Object other) { return this == other; }
        @Override public int hashCode() { return System.identityHashCode(this); }
    }

    public record Draw(CompiledRenderPipeline pipeline, CompiledRenderPipeline[] phases, PreparedRenderType material, Mesh mesh,
                       GpuBufferSlice palette, int count) {
        public void execute(RenderPass pass, OitStage stage) {
            if (mesh.vertices == null) return;
            pass.setPipeline(stage == null ? pipeline : phases[stage.ordinal()]);
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("DynamicTransforms", material.dynamicTransforms());
            pass.setUniform("PhazeBones", palette);
            for (var texture : material.textures()) pass.setUniform(texture.name(), texture.textureView(), texture.sampler());
            pass.setVertexBuffer(0, mesh.vertices.slice());
            var sequential = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
            pass.setIndexBuffer(sequential.getBuffer(mesh.indices), sequential.type());
            pass.drawIndexed(mesh.indices, count, 0, 0, 0);
            draws++;
            if (phases != null) transparentDraws++;
            instances += count;
        }
    }

    public static List<Submit> prepare(List<Submit> nodes, List<Draw> draws) {
        Map<Mesh, List<Submit>> groups = null;
        for (Submit node : nodes) {
            if (!(node.customGeometryRenderer() instanceof Instance instance)) continue;
            if (groups == null) groups = new LinkedHashMap<>();
            groups.computeIfAbsent(instance.mesh, ignored -> new ArrayList<>()).add(node);
        }
        if (groups == null) return nodes;
        if (storage == null) storage = new DynamicGpuDataStorageMapped<>("Phaze bones", VECTORS * 16, GpuBuffer.USAGE_UNIFORM, 16);
        for (var entry : groups.entrySet()) {
            var mesh = entry.getKey();
            var group = entry.getValue();
            var type = group.getFirst().renderType();
            var material = type.prepare();
            var pipeline = compile(material.pipeline());
            if (pipeline == null) { draws.clear(); return nodes; }
            CompiledRenderPipeline[] phases = null;
            if (type.hasBlending() && material.oitPipelineSet() != null) {
                phases = new CompiledRenderPipeline[3];
                for (var stage : OitStage.values()) {
                    var phase = compile(material.oitPipelineSet().getPipeline(stage));
                    if (phase == null) { draws.clear(); return nodes; }
                    phases[stage.ordinal()] = phase;
                }
            }
            mesh.upload();
            RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS).getBuffer(mesh.indices);
            int stride = mesh.batches.size() * ROWS, limit = (VECTORS - 1) / stride;
            for (int start = 0; start < group.size(); start += limit) {
                var chunk = group.subList(start, Math.min(group.size(), start + limit));
                storageUsed = true;
                var slice = storage.writeData(new Palette(chunk, stride));
                draws.add(new Draw(pipeline, phases, material, mesh, slice, chunk.size()));
            }
        }
        return nodes.stream().filter(n -> !(n.customGeometryRenderer() instanceof Instance)).toList();
    }

    public static void endFrame() {
        if (storageUsed && storage != null) {
            storage.endFrame();
            storageUsed = false;
        }
    }
    static void close() {
        if (storage != null) storage.close();
        storage = null;
        storageUsed = false;
    }
}
