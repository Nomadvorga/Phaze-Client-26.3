package vorga.phazeclient.api.system.gfx;

import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** CPU checks against the native types and actual deferred draw; no device or game startup. */
public final class PhazeMeshTextureBindingChecks {
    private static int checks;
    private static final MeshData.DrawState STATE = new MeshData.DrawState(null, 4, 6,
            PrimitiveTopology.QUADS, IndexType.SHORT);

    public static void main(String[] args) throws Exception {
        List<PreparedRenderType.Texture> source = new ArrayList<>();
        var atlas = binding("Sampler0");
        var lightmap = binding("Sampler2");
        var additional = binding("NativeExtra");
        source.add(atlas);
        source.add(lightmap);
        source.add(additional);
        GpuBufferSlice fog = new GpuBufferSlice(resource(GpuBuffer.class), 16, 32);
        PhazeMeshData draw = draw(fog, null, null, source);
        source.clear();
        source.add(binding("ChangedAfterSubmit"));
        List<Call> actual = render(draw);
        check(names(actual).equals(List.of("setPipeline", "Fog", "Sampler0", "Sampler2", "NativeExtra",
                "setVertexBuffer", "setIndexBuffer", "drawIndexed")), "all native bindings and original draw order survive list mutation");
        check(actual.get(1).args()[1] == fog, "explicit Fog object is unchanged");
        bindingCall(actual.get(2), atlas);
        bindingCall(actual.get(3), lightmap);
        bindingCall(actual.get(4), additional);
        check(Arrays.equals(actual.getLast().args(), new Object[]{6, 1, 7, 0, 0}), "indexed draw arguments remain exact");
        List<Call> repeated = render(draw);
        check(names(repeated).equals(names(actual)), "repeated deferred draw retains the complete captured bindings");
        bindingCall(repeated.get(3), lightmap);

        var view = resource(GpuTextureView.class);
        var sampler = resource(GpuSampler.class);
        List<Call> legacy = render(draw(null, view, sampler, List.of()));
        check(names(legacy).equals(List.of("setPipeline", "Sampler0", "setVertexBuffer", "setIndexBuffer", "drawIndexed")),
                "legacy texture draw has exactly its original Sampler0 and ordering");
        check(legacy.get(1).args()[1] == view && legacy.get(1).args()[2] == sampler,
                "legacy view and sampler are not substituted");
        List<Call> untextured = render(draw(null, null, null, List.of()));
        check(names(untextured).equals(List.of("setPipeline", "setVertexBuffer", "setIndexBuffer", "drawIndexed")),
                "untextured path introduces neither texture nor Fog override");

        for (int vertices : new int[]{0, 4}) {
            int indices = vertices == 0 ? 6 : 0;
            for (int api = 0; api < 4; api++) {
                EmptyMesh mesh = new EmptyMesh(vertices, indices);
                switch (api) {
                    case 0 -> PhazeMeshData.submit(mesh, (RenderPipeline) null, null);
                    case 1 -> PhazeMeshData.submit(mesh, (RenderPipeline) null, fog, view, sampler);
                    case 2 -> PhazeMeshData.submit(mesh, (PhazePipelines.Pair) null, view, sampler);
                    case 3 -> PhazeMeshData.submit(mesh, (RenderPipeline) null, fog, List.of(atlas, lightmap));
                }
                check(mesh.closes == 1, "every public submit API still closes each empty mesh exactly once");
            }
        }
        System.out.println("Native mesh texture binding checks passed: " + checks);
    }

    private static PreparedRenderType.Texture binding(String name) {
        return new PreparedRenderType.Texture(name, resource(GpuTextureView.class), resource(GpuSampler.class));
    }

    private static void bindingCall(Call call, PreparedRenderType.Texture binding) {
        check(call.method().equals("setUniform") && call.args().length == 3, "binding uses the native texture overload");
        check(call.args()[0] == binding.name(), "native binding name is preserved");
        check(call.args()[1] == binding.textureView(), "native texture view identity is preserved");
        check(call.args()[2] == binding.sampler(), "native sampler identity is preserved");
    }

    private static PhazeMeshData draw(GpuBufferSlice fog, GpuTextureView texture, GpuSampler sampler,
                                      List<PreparedRenderType.Texture> bindings) throws Exception {
        Constructor<PhazeMeshData> constructor = PhazeMeshData.class.getDeclaredConstructor(RenderPipeline.class,
                PhazePipelines.Pair.class, GpuBufferSlice.class, GpuBufferSlice.class, MeshData.DrawState.class,
                GpuBufferSlice.class, GpuTextureView.class, GpuSampler.class, List.class);
        constructor.setAccessible(true);
        GpuBufferSlice vertices = new GpuBufferSlice(resource(GpuBuffer.class), 64, 128);
        PhazeMeshData draw = constructor.newInstance(null, null, vertices, null, STATE, fog, texture, sampler, bindings);
        set(draw, "indexBuffer", resource(GpuBuffer.class));
        set(draw, "indexType", IndexType.SHORT);
        set(draw, "firstIndex", 7);
        return draw;
    }

    private static void set(Object owner, String name, Object value) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(owner, value);
    }

    private static List<Call> render(PhazeMeshData draw) {
        List<Call> calls = new ArrayList<>();
        RenderPass pass = (RenderPass) Proxy.newProxyInstance(RenderPass.class.getClassLoader(),
                new Class<?>[]{RenderPass.class}, (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) return objectMethod(proxy, method.getName(), args);
                    calls.add(new Call(method.getName(), args == null ? new Object[0] : args.clone()));
                    return null;
                });
        draw.draw(pass, null);
        return calls;
    }

    private static List<String> names(List<Call> calls) {
        return calls.stream().map(call -> call.method().equals("setUniform") ? (String) call.args()[0] : call.method()).toList();
    }

    private static <T> T resource(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) return objectMethod(proxy, method.getName(), args);
            throw new AssertionError("borrowed native resource must not be queried, closed or replaced: " + method);
        }));
    }

    private static Object objectMethod(Object proxy, String method, Object[] args) {
        return switch (method) {
            case "equals" -> proxy == args[0];
            case "hashCode" -> System.identityHashCode(proxy);
            case "toString" -> "native resource sentinel";
            default -> throw new AssertionError(method);
        };
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private record Call(String method, Object[] args) {}

    private static final class EmptyMesh extends MeshData {
        int closes;
        EmptyMesh(int vertices, int indices) {
            super(null, new DrawState(null, vertices, indices, PrimitiveTopology.QUADS, IndexType.SHORT));
        }
        @Override public ByteBuffer vertexBuffer() { throw new AssertionError("empty mesh must not allocate/upload vertices"); }
        @Override public ByteBuffer indexBuffer() { throw new AssertionError("empty mesh must not allocate/upload indices"); }
        @Override public void close() { closes++; }
    }
}
