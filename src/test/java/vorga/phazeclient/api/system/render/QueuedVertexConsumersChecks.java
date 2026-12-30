package vorga.phazeclient.api.system.render;

import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;

import com.mojang.renderpearl.api.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.resources.Identifier;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

public final class QueuedVertexConsumersChecks {
    private static int checks;

    public static void main(String[] args) {
        List<RenderType> layers = List.of(RenderTypes.debugQuads(),
                RenderTypes.textSeeThrough(Identifier.fromNamespaceAndPath("phaze", "tests/countdown")));
        for (int vertexCount : new int[]{4, 260}) {
            QueuedVertexConsumers staging = QueuedVertexConsumers.borrow();
            PoseStack matrices = new PoseStack();
            matrices.translate(1.25, -2.5, 3.75);
            matrices.scale(0.025F, -0.025F, 0.025F);
            for (RenderType layer : layers) emit(staging.getBuffer(layer), matrices, vertexCount);

            List<Command> commands = new ArrayList<>();
            SubmitNodeCollector queue = (SubmitNodeCollector) Proxy.newProxyInstance(
                    SubmitNodeCollector.class.getClassLoader(), new Class<?>[]{SubmitNodeCollector.class},
                    (proxy, method, values) -> {
                        if (!method.getName().equals("submitCustomGeometry") || values.length != 3) {
                            throw new AssertionError("Unexpected queue operation: " + method);
                        }
                        commands.add(new Command((RenderType) values[1],
                                ((PoseStack) values[0]).last().copy(), (SubmitNodeCollector.CustomGeometryRenderer) values[2]));
                        return null;
                    });
            staging.flush(queue);
            check(commands.size() == layers.size(), "background and glyph batches are both queued");
            for (int index = 0; index < layers.size(); index++) {
                Command command = commands.get(index);
                RenderType layer = layers.get(index);
                check(command.layer == layer, "background remains before glyphs in submission order");
                try (ByteBufferBuilder a = new ByteBufferBuilder(32768); ByteBufferBuilder b = new ByteBufferBuilder(32768)) {
                    BufferBuilder expected = new BufferBuilder(a, PrimitiveTopology.QUADS, layer.format());
                    BufferBuilder replayed = new BufferBuilder(b, PrimitiveTopology.QUADS, layer.format());
                    emit(expected, matrices, vertexCount);
                    command.draw.render(command.entry, replayed);
                    try (MeshData direct = expected.buildOrThrow(); MeshData queued = replayed.buildOrThrow()) {
                        check(queued.drawState().vertexCount() == vertexCount,
                                "queued text retains its final vertex without a normal attribute");
                        check(direct.vertexBuffer().equals(queued.vertexBuffer()),
                                "queued text positions, UVs, colors and light match the direct native stream");
                    }
                }
            }
        }
        extendedAttributes();
        System.out.println("Queued vertex consumer checks passed: " + checks);
    }

    private static void extendedAttributes() {
        for (int count : new int[]{4, 260}) {
            var layer = RenderTypes.lines();
            var queue = QueuedVertexConsumers.borrow();
            var expected = new Attributes();
            emitExtended(expected, count);
            emitExtended(queue.getBuffer(layer), count);
            var actual = new Attributes();
            SubmitNodeCollector collector = (SubmitNodeCollector) Proxy.newProxyInstance(SubmitNodeCollector.class.getClassLoader(), new Class<?>[]{SubmitNodeCollector.class}, (proxy, method, values) -> {
                check(method.getName().equals("submitCustomGeometry") && values[1] == layer, "extended attributes retain the original native render layer");
                ((SubmitNodeCollector.CustomGeometryRenderer) values[2]).render(((PoseStack) values[0]).last(), actual);
                return null;
            });
            queue.flush(collector);
            expected.finish(); actual.finish();
            check(expected.vertices.equals(actual.vertices), "queued normals, line width and UV3 survive setters after normal, including final vertex and page growth");
            check(actual.vertices.size() == count, "every extended native vertex is replayed exactly once");
        }
    }
    private static void emitExtended(VertexConsumer output, int count) {
        for (int i = 0; i < count; i++) output.addVertex(i + .125f, -i * .5f, i % 3)
                .setNormal(.25f, -.75f, 1).setLineWidth(1 + i * .125f).setUv3(i * .25f, -i * .125f)
                .setUv(i * .5f, .75f).setUv1(i, i + 1).setUv2(i + 2, i + 3).setColor(128, 64, 32, 144);
    }
    private static final class Attributes implements VertexConsumer {
        private final List<List<Float>> vertices = new ArrayList<>();
        private final float[] values = new float[19];
        private boolean open;
        void finish() { if (open) { vertices.add(java.util.stream.IntStream.range(0, values.length).mapToObj(i -> values[i]).toList()); open = false; } }
        @Override public VertexConsumer addVertex(float x, float y, float z) { finish(); values[0]=x; values[1]=y; values[2]=z; open=true; return this; }
        @Override public VertexConsumer setColor(int argb) { return setColor((argb >>> 16)&255, (argb >>> 8)&255, argb&255, argb >>> 24); }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { values[3]=r/255f; values[4]=g/255f; values[5]=b/255f; values[6]=a/255f; return this; }
        @Override public VertexConsumer setColor(float r, float g, float b, float a) { values[3]=r; values[4]=g; values[5]=b; values[6]=a; return this; }
        @Override public VertexConsumer setUv(float u,float v) { values[7]=u; values[8]=v; return this; }
        @Override public VertexConsumer setUv1(int u,int v) { values[9]=u; values[10]=v; return this; }
        @Override public VertexConsumer setUv2(int u,int v) { values[11]=u; values[12]=v; return this; }
        @Override public VertexConsumer setNormal(float x,float y,float z) { values[13]=x; values[14]=y; values[15]=z; return this; }
        @Override public VertexConsumer setLineWidth(float width) { values[16]=width; return this; }
        @Override public VertexConsumer setUv3(float u,float v) { values[17]=u; values[18]=v; return this; }
    }

    private static void emit(VertexConsumer consumer, PoseStack matrices, int count) {
        for (int index = 0; index < count; index++) {
            consumer.addVertex(matrices.last().pose(), index * 0.5F, index % 4, -0.01F)
                    .setColor(0x9012AB34).setUv(index % 2, (index >> 1) % 2).setLight(0x00F000F0);
        }
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private record Command(RenderType layer, PoseStack.Pose entry, SubmitNodeCollector.CustomGeometryRenderer draw) {}
}
