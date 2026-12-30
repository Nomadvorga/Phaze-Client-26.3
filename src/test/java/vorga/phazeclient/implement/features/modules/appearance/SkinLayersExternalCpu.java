package vorga.phazeclient.implement.features.modules.appearance;

import com.mojang.renderpearl.api.vertex.VertexFormat;
import com.sun.management.ThreadMXBean;
import net.minecraft.client.model.geom.ModelPart;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Locale;

final class SkinLayersExternalCpu {
    private static volatile long consumed;

    static void compare(String name, Class<?> meshType, Object[] reference, PoseStack[] matrices,
                        ThreeDSkinsMesh[] production, int vertices) throws ReflectiveOperationException {
        MethodHandle render = MethodHandles.publicLookup().unreflect(meshType.getMethod("render", ModelPart.class,
                PoseStack.class, VertexConsumer.class, int.class, int.class, int.class)).asType(MethodType.methodType(
                void.class, Object.class, ModelPart.class, PoseStack.class, VertexConsumer.class, int.class, int.class, int.class));
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        bean.setThreadAllocatedMemoryEnabled(true);
        for (int players : new int[]{1, 32, 128}) {
            try (ByteBufferBuilder allocator = new ByteBufferBuilder(vertices * players * 36)) {
                double[][] times = new double[2][7];
                long[][] allocations = new long[2][7];
                for (int round = -5; round < 7; round++) for (int order = 0; order < 2; order++) {
                    int path = (round + order) & 1;
                    long bytes = bean.getCurrentThreadAllocatedBytes(), start = System.nanoTime();
                    BufferBuilder buffer = new BufferBuilder(allocator, com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS,
                            DefaultVertexFormat.ENTITY);
                    for (int player = 0; player < players; player++) for (int part = 0; part < 6; part++) {
                        if (path == 1) production[part].render(matrices[6 + part].last(), buffer, 15728880, 655360, -1);
                        else {
                            try { render.invokeExact(reference[part], (ModelPart)null, matrices[part], (VertexConsumer)buffer, 15728880, 655360, -1); }
                            catch (Throwable failure) { throw new AssertionError("Public reference Mesh.render failed", failure); }
                        }
                    }
                    try (var built = buffer.buildOrThrow()) { consumed += built.vertexBuffer().remaining(); }
                    long elapsed = System.nanoTime() - start, allocated = bean.getCurrentThreadAllocatedBytes() - bytes;
                    if (round >= 0) { times[path][round] = elapsed / 1e6; allocations[path][round] = allocated; }
                    allocator.clear();
                }
                for (int path = 0; path < 2; path++) { Arrays.sort(times[path]); Arrays.sort(allocations[path]); }
                System.out.printf(Locale.ROOT, "EXTERNAL_CPU,%s,%d,%d,%.4f,%.4f,%d,%d%n", name, players,
                        vertices * players, times[0][3], times[1][3], allocations[0][3], allocations[1][3]);
            }
        }
    }
}
