package vorga.phazeclient.api.system.render;

import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import vorga.phazeclient.api.system.nametag.NametagBatchRenderer;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.phys.AABB;
import com.mojang.math.Axis;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.SourceInterpreter;
import vorga.phazeclient.implement.features.modules.overlay.HitRange;

import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class WorldOverlayChecks {
    private static final String PIPELINE = "vorga/phazeclient/api/system/render/WorldOverlayRenderer";
    private static final String RENDER_SYSTEM = "com/mojang/blaze3d/systems/RenderSystem";
    private static int checks;

    public static void main(String[] args) throws Exception {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        AssertionError failures = null;
        for (Contract contract : new Contract[]{WorldOverlayChecks::hookOrder, WorldOverlayChecks::matrixContract,
                WorldOverlayChecks::lineTangents, WorldOverlayChecks::boxGeometry, WorldOverlayChecks::isolatedGeometry,
                WorldOverlayChecks::circleGeometry, WorldOverlayChecks::batchOrder, WorldOverlayChecks::sortedFaces,
                WorldOverlayChecks::helperCoordinates, WorldOverlayChecks::independentPipeline, WorldOverlayChecks::originalProviders,
                WorldOverlayChecks::preparedLabelTextures,
                WorldOverlayChecks::predictionDepth, WorldOverlayChecks::predictionMovement, WorldOverlayChecks::vanillaCosmetics}) {
            try { contract.run(); }
            catch (Exception | AssertionError failure) {
                if (failures == null) failures = new AssertionError("World overlay contract failures");
                failures.addSuppressed(failure);
            }
        }
        if (failures != null) throw failures;
        System.out.println("World overlay checks passed: " + checks);
    }

    private static void hookOrder() throws Exception {
        ClassNode renderer = read("net/minecraft/client/renderer/GameRenderer");
        MethodNode hud = method(renderer, "render3dHud");
        int clear = -1, hand = -1;
        for (MethodInsnNode call : calls(hud)) {
            if (call.name.equals("clearDepthTexture")) clear = hud.instructions.indexOf(call);
            if (call.name.equals("renderItemInHand")) hand = hud.instructions.indexOf(call);
        }
        check(clear >= 0 && hand > clear, "native 3D HUD clears world depth before hands");
        ClassNode hooks = read("vorga/phazeclient/mixins/GameRendererMixin");
        MethodNode draw = method(hooks, "phaze$drawWorldOverlays");
        check(calls(draw).stream().anyMatch(c -> c.owner.equals(PIPELINE) && c.name.equals("draw")), "late hook draws the shared world batcher");
        AnnotationNode inject = annotation(draw, "Lorg/spongepowered/asm/mixin/injection/Inject;");
        check(Integer.valueOf(1).equals(annotationValue(inject, "require")), "native world overlay hook is required");
        check(((List<?>)annotationValue(inject, "method")).contains("render3dHud"), "native world overlay runs at the 3D HUD boundary");
        List<?> points = (List<?>) annotationValue(inject, "at");
        check(points.stream().anyMatch(p -> "HEAD".equals(annotationValue((AnnotationNode)p, "value"))), "overlay runs before native hand depth clear");
        ClassNode client = read("vorga/phazeclient/core/client/ClientMain");
        check(client.methods.stream().flatMap(m -> calls(m).stream()).anyMatch(c -> c.owner.equals(PIPELINE) && c.name.equals("captureLabelDepth")), "native label depth snapshot is registered with the world lifecycle");
    }

    private static void matrixContract() throws Exception {
        ClassNode pipeline = read(PIPELINE);
        MethodNode begin = method(pipeline, "setFrame");
        check(calls(begin).stream().filter(c -> c.owner.equals("org/joml/Matrix4f") && c.name.equals("set")).count() == 2,
                "frame owns copies of native view and projection matrices");
        check(calls(method(read("vorga/phazeclient/mixins/GameRendererMixin"), "phaze$beginWorldFrame")).stream()
                .anyMatch(c -> c.owner.equals(PIPELINE) && c.name.equals("setFrame")), "frame hook supplies native camera matrices");
        MethodNode draw = method(pipeline, "draw");
        check(calls(draw).stream().anyMatch(c -> c.name.equals("writeTransform")) && calls(draw).stream().anyMatch(c -> c.name.equals("run")),
                "explicit world target carries its saved view transform");
        check(java.util.Arrays.stream(draw.instructions.toArray()).filter(i -> i instanceof FieldInsnNode f && f.name.equals("PROJECTION")).count() == 1,
                "explicit world target carries the saved projection exactly once");
        check(draw.tryCatchBlocks.stream().anyMatch(t -> t.type == null)
                && calls(draw).stream().filter(c -> c.name.equals("record")).count() >= 2,
                "native command recording always restores its outer scope");
        check(calls(draw).stream().noneMatch(c -> c.name.equals("mulPose") || c.name.equals("rotate")),
                "late helpers cannot bake the camera view twice");
    }

    private static void boxGeometry() {
        for (double[] position : new double[][]{{0, 64, 0}, {20_000_000.375, 71.25, -20_000_000.625},
                {-20_000_000.625, -48.125, 20_000_000.375}}) {
            double x = position[0], y = position[1], z = position[2];
            double cameraX = x + 4.125, cameraY = y + 1.65, cameraZ = z - 6.125;
            AABB box = new AABB(x - 0.3, y, z - 0.3, x + 0.3, y + 1.8, z + 0.3).move(-x, -y, -z);
            PoseStack local = new PoseStack();
            local.translate(x - cameraX, y - cameraY, z - cameraZ);
            Matrix4f viewProjection = new Matrix4f().perspective((float) Math.toRadians(73), 1.7F, 0.05F, 1024)
                    .mul(new Matrix4f().rotateX(-0.35F).rotateY(0.8F));
            try (ByteBufferBuilder allocator = new ByteBufferBuilder(4096)) {
                BufferBuilder fill = new BufferBuilder(allocator, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_COLOR);
                Render3DUtil.vertexBoxFill(local, fill, box, 0xBF3399CC, 0.3F);
                try (MeshData filled = fill.buildOrThrow()) {
                    BufferBuilder lines = new BufferBuilder(allocator, PrimitiveTopology.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH);
                    Render3DUtil.vertexBoxOutline(local.last().pose(), lines, (float)box.minX, (float)box.minY, (float)box.minZ,
                            (float)box.maxX, (float)box.maxY, (float)box.maxZ, 0xBF3399CC, 1.0F);
                    try (MeshData outlined = lines.buildOrThrow()) {
                        check(filled.drawState().vertexCount() == 24, "box fill contains all six independent faces");
                        check(outlined.drawState().vertexCount() == 48, "outline contains twelve shader-expanded edges");
                        ByteBuffer vertices = filled.vertexBuffer();
                        for (int vertex = 0; vertex < 24; vertex++) {
                            Vector3f point = position(vertices, vertex, DefaultVertexFormat.POSITION_COLOR.getVertexSize());
                            check(corner(point.x, box.minX + x - cameraX, box.maxX + x - cameraX)
                                            && corner(point.y, box.minY + y - cameraY, box.maxY + y - cameraY)
                                            && corner(point.z, box.minZ + z - cameraZ, box.maxZ + z - cameraZ),
                                    "local box uses camera subtraction once, including at large coordinates");
                            boolean matchingEdge = false;
                            for (int edgeVertex = 0; edgeVertex < 48; edgeVertex++) {
                                matchingEdge |= point.distanceSquared(position(outlined.vertexBuffer(), edgeVertex,
                                        DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH.getVertexSize())) < 1.0E-8F;
                            }
                            check(matchingEdge, "fill and outline share the same position, with no offset or extra camera rotation");
                            color(vertices, vertex, DefaultVertexFormat.POSITION_COLOR.getVertexSize(), 51, 153, 204, 57);
                            Vector4f clip = viewProjection.transform(new Vector4f(point, 1));
                            Vector4f expected = viewProjection.transform(new Vector4f(
                                    (float) (x - cameraX + (point.x < -4.125F ? box.minX : box.maxX)),
                                    (float) (y - cameraY + (point.y < -0.75F ? box.minY : box.maxY)),
                                    (float) (z - cameraZ + (point.z < 6.125F ? box.minZ : box.maxZ)), 1));
                            check(clip.equals(expected, 0.0001F), "one world GPU view projects local fill/outline to the entity's screen position");
                        }
                        for (int face = 0; face < 6; face++) {
                            Vector3f a = position(vertices, face * 4, 16);
                            Vector3f b = position(vertices, face * 4 + 1, 16).sub(a);
                            Vector3f c = position(vertices, face * 4 + 2, 16).sub(a);
                            check(b.cross(c).lengthSquared() > 0.0001F, "filled face is not degenerate");
                        }
                        for (int vertex = 0; vertex < 48; vertex++) {
                            color(outlined.vertexBuffer(), vertex, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH.getVertexSize(), 51, 153, 204, 191);
                        }
                    }
                }
            }
        }
    }

    private static void lineTangents() {
        try (ByteBufferBuilder allocator = new ByteBufferBuilder(4096)) {
            PoseStack matrices = new PoseStack();
            BufferBuilder builder = new BufferBuilder(allocator, PrimitiveTopology.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH);
            Render3DUtil.vertexLine(matrices, builder, 0, 0, 0, 1, 0, 0, -1, -1);
            try (MeshData built = builder.buildOrThrow()) {
                check(built.vertexBuffer().get(16) == 127 && built.vertexBuffer().get(17) == 0 && built.vertexBuffer().get(18) == 0,
                        "line normal is its tangent, not fixed world-up (prevents degenerate shader quads)");
            }
            allocator.clear();
            matrices.mulPose(new Matrix4f().rotateY((float) Math.PI / 2));
            builder = new BufferBuilder(allocator, PrimitiveTopology.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH);
            Render3DUtil.vertexLine(matrices, builder, 0, 0, 0, 1, 0, 0, -1, -1);
            try (MeshData built = builder.buildOrThrow()) {
                check(Math.abs(built.vertexBuffer().get(16)) <= 1 && built.vertexBuffer().get(18) == -127,
                        "line tangent follows the camera matrix");
            }
            allocator.clear();
            builder = new BufferBuilder(allocator, PrimitiveTopology.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH);
            Render3DUtil.vertexLine(matrices, builder, 1, 1, 1, 1, 1, 1, -1, -1);
            check(builder.build() == null, "zero-length lines never enter the shader pipeline");
        }
    }

    private static void isolatedGeometry() {
        try (ByteBufferBuilder allocator = new ByteBufferBuilder(4096)) {
            for (int frame = 0; frame < 120; frame++) {
                BufferBuilder builder = new BufferBuilder(allocator, PrimitiveTopology.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
                for (int disc = 0; disc < 2; disc++) {
                    float center = disc * 100;
                    for (int segment = 0; segment < 32; segment++) {
                        double angle = segment * Math.PI / 16;
                        double next = (segment + 1) * Math.PI / 16;
                        builder.addVertex(center, 0, 0).setColor(-1);
                        builder.addVertex(center + (float) Math.cos(angle), 0, (float) Math.sin(angle)).setColor(-1);
                        builder.addVertex(center + (float) Math.cos(next), 0, (float) Math.sin(next)).setColor(-1);
                    }
                }
                try (MeshData built = builder.buildOrThrow()) {
                    check(built.drawState().vertexCount() == 192, "each disc has independent triangles");
                    var data = built.vertexBuffer();
                    int stride = DefaultVertexFormat.POSITION_COLOR.getVertexSize();
                    for (int triangle = 0; triangle < 64; triangle++) {
                        float min = Float.POSITIVE_INFINITY, max = Float.NEGATIVE_INFINITY;
                        for (int vertex = 0; vertex < 3; vertex++) {
                            float x = data.getFloat((triangle * 3 + vertex) * stride);
                            min = Math.min(min, x);
                            max = Math.max(max, x);
                        }
                        check(max - min <= 2.01, "no triangle can bridge two distant hit-range circles");
                    }
                }
                allocator.clear();
                check(new BufferBuilder(allocator, PrimitiveTopology.TRIANGLES, DefaultVertexFormat.POSITION_COLOR)
                        .build() == null, "reused allocator does not retain the preceding frame");
            }
        }
    }

    private static void circleGeometry() throws Exception {
        HitRange config = HitRange.getInstance();
        String oldMode = config.renderMode.getSelected();
        float oldSegments = config.circleSegments.getValue(), oldRadius = config.radius.getValue();
        float oldThickness = config.thickness.getValue(), oldOutline = config.outlineOpacity.getValue();
        Class<?> renderer = Class.forName("vorga.phazeclient.implement.hitrange.HitRangeCircleRenderer");
        try (ByteBufferBuilder allocator = new ByteBufferBuilder(8192)) {
            config.circleSegments.setValue(32);
            config.radius.setValue(3);
            config.thickness.setValue(0.2F);
            for (String mode : new String[]{"Line", "Thick", "Filled"}) {
                config.renderMode.setSelected(mode);
                String methodName = switch (mode) {
                    case "Line" -> "drawCircleLines";
                    case "Thick" -> "drawCircleQuad";
                    default -> "drawCircleTriangles";
                };
                PrimitiveTopology drawMode = switch (mode) {
                    case "Line" -> PrimitiveTopology.DEBUG_LINES;
                    case "Thick" -> PrimitiveTopology.QUADS;
                    default -> PrimitiveTopology.TRIANGLES;
                };
                int primitiveSize = mode.equals("Line") ? 2 : mode.equals("Thick") ? 4 : 3;
                Method append = accessibleMethod(renderer, methodName, PoseStack.class, BufferBuilder.class, float.class, int.class);
                BufferBuilder builder = new BufferBuilder(allocator, drawMode, DefaultVertexFormat.POSITION_COLOR);
                for (int entity = 0; entity < 2; entity++) {
                    PoseStack matrices = new PoseStack();
                    matrices.translate(entity * 100.0, -1.625, -8.25);
                    append.invoke(null, matrices, builder, 0.125F, entity == 0 ? 0x604080C0 : 0xAA4080C0);
                }
                try (MeshData built = builder.buildOrThrow()) {
                    check(built.drawState().vertexCount() == 64 * primitiveSize, "actual " + mode + " circles have complete independent primitives");
                    for (int primitive = 0; primitive < 64; primitive++) {
                        float min = Float.POSITIVE_INFINITY, max = Float.NEGATIVE_INFINITY;
                        for (int vertex = 0; vertex < primitiveSize; vertex++) {
                            int index = primitive * primitiveSize + vertex;
                            Vector3f point = position(built.vertexBuffer(), index, 16);
                            min = Math.min(min, point.x);
                            max = Math.max(max, point.x);
                            near(point.y, -1.5F, "circle stays at the camera-relative feet height");
                            color(built.vertexBuffer(), index, 16, 64, 128, 192, primitive < 32 ? 96 : 170);
                        }
                        check(max - min < 6.3F, "actual " + mode + " geometry cannot bridge two different players");
                    }
                }
                allocator.clear();
            }
            config.outlineOpacity.setValue(0.7F);
            int fill = 0x254080C0;
            Method resolve = accessibleMethod(renderer, "outlineColor", int.class, float.class);
            int outline = (int) resolve.invoke(null, fill, config.outlineOpacity.getValue());
            Method draw = accessibleMethod(renderer, "drawFilledCircle", PoseStack.class, BufferBuilder.class,
                    BufferBuilder.class, float.class, int.class, int.class);
            try (ByteBufferBuilder edges = new ByteBufferBuilder(8192)) {
                BufferBuilder triangles = new BufferBuilder(allocator, PrimitiveTopology.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
                BufferBuilder lines = new BufferBuilder(edges, PrimitiveTopology.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
                draw.invoke(null, new PoseStack(), triangles, lines, 0.125F, fill, outline);
                try (MeshData faces = triangles.buildOrThrow(); MeshData border = lines.buildOrThrow()) {
                    check(faces.drawState().vertexCount() == 96, "filled circle emits 32 triangles");
                    check(border.drawState().vertexCount() == 64, "outline emits 32 independent segments");
                    for (int i = 0; i < 96; i++) color(faces.vertexBuffer(), i, 16, 64, 128, 192, 37);
                    for (int i = 0; i < 64; i++) color(border.vertexBuffer(), i, 16, 64, 128, 192, Math.round(0.7F * 255));
                }
            }
        } finally {
            config.renderMode.setSelected(oldMode);
            config.circleSegments.setValue(oldSegments);
            config.radius.setValue(oldRadius);
            config.thickness.setValue(oldThickness);
            config.outlineOpacity.setValue(oldOutline);
        }
    }

    private static void exactBackground() throws Exception {
        var draws = calls(method(read("net/minecraft/client/gui/Font$PreparedTextBuilder"), "visit")).stream()
                .filter(c -> c.owner.equals("net/minecraft/client/gui/Font$GlyphVisitor")).map(c -> c.name).toList();
        check(draws.size() >= 3 && draws.get(0).equals("acceptEffect") && draws.get(1).equals("acceptGlyph")
                && draws.get(2).equals("acceptEffect"), "native background precedes glyphs and decoration effects");
        var adapter = Class.forName("vorga.phazeclient.api.system.nametag.NametagBatchRenderer$Background")
                .getDeclaredConstructor(BufferBuilder.class, int.class, float.class, float.class);
        adapter.setAccessible(true);
        try (ByteBufferBuilder allocator = new ByteBufferBuilder(512)) {
            BufferBuilder target = new BufferBuilder(allocator, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            var provider = (vorga.phazeclient.api.system.render.OverlayVertexConsumers) adapter.newInstance(target, 0x40102030, 8f, .875f);
            var first = provider.getBuffer(net.minecraft.client.renderer.rendertype.RenderTypes.lines());
            check(first == provider && provider.getBuffer(net.minecraft.client.renderer.rendertype.RenderTypes.lines()) != first,
                    "only the first drawable uses blur");
            Matrix4f pose = new Matrix4f().translate(.123f, 4.5f, -9.1f).rotateY(.437f).scale(-.025f, -.025f, .025f);
            float[] x = {-8.5f, -8.5f, 7.3125f, 7.3125f}, y = {-1, 9, 9, -1};
            for (int i = 0; i < 4; i++) first.addVertex(pose, x[i], y[i], -.01f).setColor(-1).setUv(0, 1).setUv2(15, 15);
            try (MeshData built = target.buildOrThrow()) {
                ByteBuffer data = built.vertexBuffer().order(ByteOrder.nativeOrder());
                for (int i = 0; i < 4; i++) {
                    var p = pose.transformPosition(new Vector3f(x[i], y[i], -.01f));
                    int offset = i * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize();
                    check(data.getFloat(offset) == p.x && data.getFloat(offset + 4) == p.y && data.getFloat(offset + 8) == p.z,
                            "no rounding or expansion of the native rectangle at corner " + i);
                    check(data.getFloat(offset + 12) == 8f && data.getFloat(offset + 16) == .875f, "material attributes");
                }
            }
        } finally { WorldOverlayRenderer.clear(); }
    }

    // A font may cache the writer for an atlas and emit multiple glyphs without another getBuffer.
    private static void reusedLabelWriter(float radius) throws Exception {
        var adapter = Class.forName("vorga.phazeclient.api.system.nametag.NametagBatchRenderer$Background")
                .getDeclaredConstructor(BufferBuilder.class, int.class, float.class, float.class);
        adapter.setAccessible(true);
        var layer = net.minecraft.client.renderer.rendertype.RenderTypes.textSeeThrough(net.minecraft.resources.Identifier.withDefaultNamespace("font/test"));
        var format = radius == 0 ? DefaultVertexFormat.POSITION_COLOR : DefaultVertexFormat.POSITION_TEX_COLOR;
        try (ByteBufferBuilder allocator = new ByteBufferBuilder(512)) {
            var target = new BufferBuilder(allocator, PrimitiveTopology.QUADS, format);
            var provider = (vorga.phazeclient.api.system.render.OverlayVertexConsumers) adapter.newInstance(target, 0x40000000, radius, 1f);
            var cached = provider.getBuffer(layer);
            for (int i = 0; i < 12; ++i) {
                cached.addVertex(i, 1, 2);
                cached.setColor(0x80804020);
                cached.setUv(.25f, .75f);
                cached.setUv2(48, 64);
            }
            try (var plate = target.buildOrThrow()) {
                check(plate.drawState().vertexCount() == 4, "one plate even when glyphs reuse the background writer");
            }
            var writer = (BufferBuilder) WorldOverlayRenderer.LABELS.getBuffer(layer);
            try (var glyphs = writer.buildOrThrow()) {
                check(glyphs.drawState().vertexCount() == 8, "two glyphs preserved after the plate");
                var data = glyphs.vertexBuffer().order(ByteOrder.nativeOrder());
                int stride = glyphs.drawState().format().getVertexSize();
                for (int i = 0; i < 8; ++i) {
                    int offset = i * stride;
                    var glyphFormat = glyphs.drawState().format();
                    int rgba = offset + glyphFormat.getElement("Color").offset();
                    check(Byte.toUnsignedInt(data.get(rgba)) == 128 && Byte.toUnsignedInt(data.get(rgba + 1)) == 64
                            && Byte.toUnsignedInt(data.get(rgba + 2)) == 32 && Byte.toUnsignedInt(data.get(rgba + 3)) == 128, "native glyph color survives writer reuse");
                    int uv = offset + glyphFormat.getElement("UV0").offset();
                    check(data.getFloat(offset) == i + 4 && data.getFloat(uv) == .25f && data.getFloat(uv + 4) == .75f, "native glyph position and UV survive writer reuse");
                    if (glyphFormat.getElement("UV2") != null) {
                        int light = offset + glyphFormat.getElement("UV2").offset();
                        check(data.getShort(light) == 48 && data.getShort(light + 2) == 64, "native lightmap survives writer reuse when the layer declares UV2");
                    }
                }
            }
        } finally { WorldOverlayRenderer.clear(); }
    }

    /** Exercise the public native integration boundary, including decoration effects after glyphs. */
    private static void preparedLabelRouting() throws Exception {
        for (var mode : net.minecraft.client.gui.Font.DisplayMode.values()) {
            for (boolean owns : new boolean[]{true, false}) {
                WorldOverlayRenderer.clear();
                var glyphLayer = net.minecraft.client.renderer.rendertype.RenderTypes.textSeeThrough(net.minecraft.resources.Identifier.fromNamespaceAndPath("phaze", "tests/exact_tag"));
                var effectLayer = net.minecraft.client.renderer.rendertype.RenderTypes.debugQuads();
                var modes = new ArrayList<net.minecraft.client.gui.Font.DisplayMode>();
                var order = new ArrayList<Integer>();
                Matrix4f pose = new Matrix4f().translate(.123f, 4.5f, -9.1f).rotateY(.437f).scale(-.025f, -.025f, .025f);
                java.util.function.IntFunction<net.minecraft.client.gui.font.TextRenderable> renderable = index -> {
                    Class<?> type = index == 1 ? net.minecraft.client.gui.font.TextRenderable.Styled.class : net.minecraft.client.gui.font.TextRenderable.class;
                    return (net.minecraft.client.gui.font.TextRenderable) java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, call, args) -> {
                        if (call.getName().equals("renderType")) { modes.add((net.minecraft.client.gui.Font.DisplayMode) args[0]); return index == 1 ? glyphLayer : effectLayer; }
                        if (call.getName().equals("render")) {
                            check(args[0] == pose && (int) args[2] == 0x00F000F0 && !(boolean) args[3], "native prepared label preserves pose, packed light and render flags");
                            order.add(index);
                            var output = (com.mojang.blaze3d.vertex.VertexConsumer) args[1];
                            for (int i = 0; i < 4; i++) output.addVertex(pose, -.8125f + index * 17 + i, .375f + i % 2, -.01f)
                                    .setUv(.25f, .75f).setColor(0x80804020).setLight(0x00F000F0);
                            return null;
                        }
                        throw new AssertionError("geometry must come directly from native effect vertices: " + call.getName());
                    });
                };
                net.minecraft.client.gui.Font.PreparedText prepared = new net.minecraft.client.gui.Font.PreparedText() {
                    @Override public void visit(net.minecraft.client.gui.Font.GlyphVisitor visitor) {
                        if (owns) visitor.acceptEffect(renderable.apply(0));
                        visitor.acceptGlyph((net.minecraft.client.gui.font.TextRenderable.Styled) renderable.apply(1));
                        visitor.acceptEffect(renderable.apply(2));
                    }
                    @Override public net.minecraft.client.gui.navigation.ScreenRectangle bounds() { throw new AssertionError("do not reconstruct a plate from text bounds"); }
                };
                NametagBatchRenderer.renderPreparedLabel(prepared, pose, mode, 0x00F000F0, 0x00102030, 0, 1, owns);
                check(order.equals(owns ? List.of(0, 1, 2) : List.of(1, 2)), "background/glyph/decorations keep native visitor order");
                check(modes.stream().allMatch(mode::equals), "every renderable resolves its original visibility layer");
                if (owns) {
                    var plate = WorldOverlayRenderer.plainLabelBuffer(mode != net.minecraft.client.gui.Font.DisplayMode.SEE_THROUGH);
                    try (MeshData built = plate.buildOrThrow()) {
                        check(built.drawState().vertexCount() == 4, "alpha-zero tint still captures exactly the real native plate");
                        var data = built.vertexBuffer().order(ByteOrder.nativeOrder());
                        for (int i = 0; i < 4; i++) {
                            var expected = pose.transformPosition(new Vector3f(-.8125f + i, .375f + i % 2, -.01f));
                            check(data.getFloat(i * 16) == expected.x && data.getFloat(i * 16 + 4) == expected.y && data.getFloat(i * 16 + 8) == expected.z, "native fractional background vertices are copied without snapping or bounds reconstruction");
                            color(data, i, 16, 16, 32, 48, 0);
                        }
                    }
                }
                for (var layer : List.of(glyphLayer, effectLayer)) {
                    var writer = (BufferBuilder) WorldOverlayRenderer.LABELS.getBuffer(layer);
                    try (MeshData built = writer.buildOrThrow()) {
                        check(built.drawState().vertexCount() == 4, "glyphs and subsequent decorations enter LABELS with no duplicated background");
                        var data = built.vertexBuffer().order(ByteOrder.nativeOrder());
                        var format = built.drawState().format();
                        for (int i = 0; i < 4; i++) {
                            int rgba = i * format.getVertexSize() + format.getElement("Color").offset();
                            check(Byte.toUnsignedInt(data.get(rgba)) == 128 && Byte.toUnsignedInt(data.get(rgba + 1)) == 64 && Byte.toUnsignedInt(data.get(rgba + 2)) == 32 && Byte.toUnsignedInt(data.get(rgba + 3)) == 128, "original glyph/decorative tint survives transparent plate capture");
                        }
                    }
                }
            }
        }
        WorldOverlayRenderer.clear();
    }

    private static void batchOrder() throws Exception {
        exactBackground();
        preparedLabelRouting();
        reusedLabelWriter(0);
        reusedLabelWriter(8);
        ClassNode pipeline = read(PIPELINE);
        MethodNode flush = pipeline.methods.stream().filter(method -> method.name.equals("flush") && method.desc.equals("()V")).findFirst().orElseThrow();
        List<String> passes = new ArrayList<>();
        for (MethodInsnNode call : calls(flush)) {
            if (call.owner.equals(PIPELINE) && call.name.equals("flush") && previousCode(call) instanceof FieldInsnNode stage) {
                passes.add(stage.name);
            }
        }
        check(passes.equals(List.of("SURFACES", "LINES", "BACKDROPS", "LABEL_TEXT", "GLYPHS")),
                "submission order is independent of the order in which caches were populated");
        check(NametagBatchRenderer.ownsBackground(true, 0x80FFFFFF, 0), "first pass can override a transparent vanilla backdrop");
        check(!NametagBatchRenderer.ownsBackground(false, -1, 0), "paired normal glyphs have no second backdrop");
        check(NametagBatchRenderer.ownsBackground(false, 0x80FFFFFF, 0), "unpaired normal label keeps a depth-tested backdrop");
        check(NametagBatchRenderer.fade(576) == 1 && NametagBatchRenderer.fade(729) == .5F
                && NametagBatchRenderer.fade(900) == 0 && NametagBatchRenderer.fade(Double.NaN) == 0, "label distance fade");
        for (String mode : List.of("NORMAL", "SEE_THROUGH", "PLAIN_NORMAL", "PLAIN_SEE_THROUGH")) {
            var backdrop = (com.mojang.renderpearl.api.pipeline.RenderPipeline) field(NametagBatchRenderer.class, mode).get(null);
            check(backdrop.getColorTargetStates().getFirst().blendFunction().isPresent() && (backdrop.getDepthStencilState() == null || !backdrop.getDepthStencilState().writeDepth()) && (mode.endsWith("NORMAL") ? backdrop.getDepthStencilState().depthTest() == com.mojang.renderpearl.api.pipeline.CompareOp.GREATER_THAN_OR_EQUAL
                            : backdrop.getDepthStencilState() == null), "label depth mode " + mode);
        }
        Object fillKey = key(PrimitiveTopology.QUADS);
        var fillPipeline = (com.mojang.renderpearl.api.pipeline.RenderPipeline) accessibleMethod(WorldOverlayRenderer.class,
                "pipeline", fillKey.getClass()).invoke(null, fillKey);
        check(fillPipeline.getColorTargetStates().getFirst().blendFunction().isPresent() && !fillPipeline.getDepthStencilState().writeDepth()
                        && fillPipeline.getDepthStencilState().depthTest() == com.mojang.renderpearl.api.pipeline.CompareOp.GREATER_THAN_OR_EQUAL,
                "translucent overlay pipelines blend and depth-test without depth writes");
        check(fillPipeline.getDepthStencilState().depthBiasScaleFactor() != 0 || fillPipeline.getDepthStencilState().depthBiasConstant() != 0,
                "filled overlay pipeline retains its surface depth bias");

        Class<?> keyType = Class.forName(PIPELINE.replace('/', '.') + "$Key");
        Method isLines = accessibleMethod(keyType, "isLines");
        Set<PrimitiveTopology> lineModes = Set.of(PrimitiveTopology.LINES,
                PrimitiveTopology.DEBUG_LINES, PrimitiveTopology.DEBUG_LINE_STRIP);
        for (PrimitiveTopology mode : PrimitiveTopology.values()) {
            check((boolean) isLines.invoke(key(mode)) == lineModes.contains(mode), "batch classification: " + mode);
        }
        @SuppressWarnings("unchecked") Map<Object, Object> batches = (Map<Object, Object>) field(WorldOverlayRenderer.class, "BATCHES").get(null);
        check(batches.isEmpty(), "batch insertion regression fixture starts isolated");
        try {
            var lines = WorldOverlayRenderer.buffer(PrimitiveTopology.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH, 1, true);
            check(lines == WorldOverlayRenderer.buffer(PrimitiveTopology.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH, 4, true),
                    "per-vertex line widths share a stream");
            WorldOverlayRenderer.buffer(PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_COLOR, 1, true);
            List<Boolean> cachedOrder = new ArrayList<>();
            for (Object key : batches.keySet()) cachedOrder.add((boolean) isLines.invoke(key));
            check(cachedOrder.equals(List.of(true, false)), "enabling Fill after the outline reproduces the reversed cache order");
            check(WorldOverlayRenderer.nametagBuffer(false) != WorldOverlayRenderer.nametagBuffer(true), "depth isolation");
            check(WorldOverlayRenderer.plainLabelBuffer(false) != WorldOverlayRenderer.plainLabelBuffer(true), "plain depth isolation");
            var page = net.minecraft.client.renderer.rendertype.RenderTypes.text(net.minecraft.resources.Identifier.withDefaultNamespace("test"));
            var badge = WorldOverlayRenderer.LABELS.getBuffer(page);
            var glyphFormat = (VertexFormat) field(WorldOverlayRenderer.class, "OVERLAY_GLYPH").get(null);
            check(glyphFormat != DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP
                    && glyphFormat.equals(DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP)
                    && ((VertexFormat) field(BufferBuilder.class, "format").get(badge)).equals(page.format())
                    && ((VertexFormat) field(BufferBuilder.class, "format").get(badge)).getVertexSize() == page.pipeline().getVertexFormatBinding(0).getVertexSize(),
                    "late glyphs retain the pipeline stride without using the world glyph singleton");
            check(badge == WorldOverlayRenderer.LABELS.getBuffer(page), "label writer reused");
            check(badge != WorldOverlayRenderer.CONSUMERS.getBuffer(page), "TNT must not inherit label depth");
            List<?> active = (List<?>) field(WorldOverlayRenderer.class, "ACTIVE").get(null);
            check(active.stream().map(q -> ((List<?>) q).size()).toList().equals(List.of(1, 1, 4, 1, 1)),
                    "the reverse insertion order still routes each stream to the proper pass");
            accessibleMethod(WorldOverlayRenderer.class, "discardActive").invoke(null);
            check(active.stream().allMatch(q -> ((List<?>) q).isEmpty()), "aborted frame does not submit stale streams");
        } finally {
            WorldOverlayRenderer.clear();
        }
    }

    private static void sortedFaces() throws Exception {
        try (TestBatch batch = new TestBatch()) {
            PoseStack matrices = new PoseStack();
            AABB box = new AABB(-1, -1, -1, 1, 1, 1);
            BufferBuilder builder = batch.builder(PrimitiveTopology.QUADS);
            matrices.translate(0, 0, -4);
            Render3DUtil.vertexBoxFill(matrices, builder, box, 0x603399CC, 1);
            matrices.translate(0, 0, -20);
            Render3DUtil.vertexBoxFill(matrices, builder, box, 0xA03399CC, 1);
            try (MeshData built = batch.end(PrimitiveTopology.QUADS)) {
                check(built != null && built.indexBuffer() != null, "actual batch end creates sorted indices for colored quads");
                ByteBuffer indices = built.indexBuffer().order(ByteOrder.nativeOrder());
                int indexSize = built.drawState().indexType() == IndexType.SHORT ? 2 : 4;
                boolean[] seen = new boolean[12];
                double previousDistance = Double.POSITIVE_INFINITY;
                int[] offsets = {0, 1, 2, 2, 3, 0};
                for (int face = 0; face < 12; face++) {
                    int base = index(indices, face * 6, indexSize);
                    int quad = base / 4;
                    check(base % 4 == 0 && quad < 12 && !seen[quad], "sorted indices contain each independent face once");
                    seen[quad] = true;
                    for (int vertex = 0; vertex < 6; vertex++) {
                        check(index(indices, face * 6 + vertex, indexSize) == base + offsets[vertex], "sorting preserves complete quad triangles");
                    }
                    Vector3f center = position(built.vertexBuffer(), base, 16).add(position(built.vertexBuffer(), base + 2, 16)).mul(0.5F);
                    double distance = center.lengthSquared();
                    check(distance <= previousDistance + 0.0001, "translucent box faces are back-to-front across different entities");
                    previousDistance = distance;
                }
                check(index(indices, 0, indexSize) >= 24, "far box is drawn before the earlier-inserted near box");
            }
            check(field(batch.type, "builder").get(batch.instance) == null, "ending a batch detaches its builder");
            batch.builder(PrimitiveTopology.QUADS);
            check(batch.end(PrimitiveTopology.QUADS) == null, "empty/reused batch has no stale vertices or sorted indices");
        }
        MethodNode gpu = read("vorga/phazeclient/api/system/gfx/PhazeMeshData").methods.stream().filter(m -> calls(m).stream().anyMatch(c -> c.name.equals("indexBuffer"))).findFirst().orElseThrow();
        check(calls(gpu).stream().anyMatch(call -> call.name.equals("indexBuffer"))
                        && calls(gpu).stream().anyMatch(call -> call.name.equals("append")),
                "the actual 1.21.11 GPU upload consumes the sorted index buffer");
    }

    private static void helperCoordinates() throws Exception {
        ClassNode ft = read("vorga/phazeclient/implement/features/modules/integration/FTHelperRenderer");
        MethodNode feet = method(ft, "drawCircleAtFeet");
        int subtractions = 0;
        for (AbstractInsnNode instruction : feet.instructions) if (instruction.getOpcode() == Opcodes.DSUB) subtractions++;
        check(subtractions == 3, "FT feet circle subtracts all three camera axes in double precision");
        check(calls(feet).stream().noneMatch(call -> call.owner.equals("com/mojang/blaze3d/vertex/PoseStack") && call.name.equals("translate")),
                "FT feet circle cannot apply an additional negative camera translation");
        Set<String> renderPositions = new java.util.HashSet<>();
        for (AbstractInsnNode instruction : feet.instructions) {
            if (instruction instanceof FieldInsnNode field && Set.of("xo", "yo", "zo").contains(field.name)) renderPositions.add(field.name);
        }
        check(renderPositions.equals(Set.of("xo", "yo", "zo")), "FT helper uses the same tick-interpolated position as entity rendering");

        Class<?> renderer = Class.forName("vorga.phazeclient.implement.features.modules.integration.HolyWorldHelperRenderer");
        Class<?> edgeType = Class.forName(renderer.getName() + "$Edge");
        Object edge = accessibleMethod(edgeType, "of", float.class, float.class, float.class, float.class, float.class, float.class)
                .invoke(null, 0F, 0F, 0F, 1F, 0F, 0F);
        Method append = accessibleMethod(renderer, "addLine", BufferBuilder.class, PoseStack.Pose.class, edgeType,
                float.class, float.class, float.class, int.class);
        try (ByteBufferBuilder allocator = new ByteBufferBuilder(4096)) {
            PoseStack matrices = new PoseStack();
            matrices.rotate(Axis.YP.rotationDegrees(90));
            BufferBuilder builder = new BufferBuilder(allocator, PrimitiveTopology.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH);
            append.invoke(null, builder, matrices.last(), edge, 0F, 0F, 0F, 0x7FFFFFFF);
            try (MeshData built = builder.buildOrThrow()) {
                int nx = built.vertexBuffer().get(16), nz = built.vertexBuffer().get(18);
                check(Math.abs(nx) <= 1 && Math.abs(nz + 127) <= 1,
                        "HolyWorld cached edge tangent follows its local transform: " + nx + ", " + nz);
            }
        }
    }

    private static void originalProviders() throws Exception {
        for (String name : new String[]{"mixins/EntityRendererMixin",
                "mixins/EquipmentRendererMixin", "mixins/ArmorFeatureRendererMixin"}) {
            ClassNode node = read("vorga/phazeclient/" + name);
            for (MethodNode method : node.methods) {
                for (AbstractInsnNode instruction : method.instructions) {
                    check(!(instruction instanceof MethodInsnNode call && call.owner.equals(PIPELINE))
                                    && !(instruction instanceof FieldInsnNode field && field.owner.equals(PIPELINE)),
                            "original debug/text/Hit Color provider is not replaced with overlay consumers: " + name);
                }
            }
        }
        ClassNode borders = read("vorga/phazeclient/implement/features/modules/world/ChunkBorders");
        check(calls(method(borders, "renderCustomChunkBorders")).stream().anyMatch(c -> c.name.equals("writeChunkBorders")), "native border adapter preserves all geometry groups");
        check(borders.methods.stream().flatMap(m -> calls(m).stream()).anyMatch(c -> c.owner.equals(PIPELINE) && c.name.equals("lines")), "native borders use the shared shader-backed line stream");
        check(calls(method(borders, "writeChunkBorders")).stream().filter(c -> c.name.equals("apply")).count() == 3, "native borders retain all three configurable width groups");
        ClassNode range = read("vorga/phazeclient/implement/hitrange/HitRangeCircleRenderer");
        check(!method(range, "drawCircle").desc.contains("VertexConsumerProvider"), "Hit Range entry point cannot substitute a vanilla vertex provider");
        check(calls(method(range, "buffer")).stream().anyMatch(call -> call.owner.equals(PIPELINE) && call.name.equals("buffer")),
                "Hit Range remains on the independent BufferBuilder path");
        ClassNode hitbox = read("vorga/phazeclient/mixins/EntityHitboxDebugRendererMixin");
        MethodNode hitboxHook = method(hitbox, "phaze$customHitbox");
        check(calls(hitboxHook).stream().anyMatch(call -> call.owner.equals("vorga/phazeclient/api/system/render/Render3DUtil")
                        && call.name.equals("drawBox")),
                "custom hitbox fills and outlines use the independent buffered geometry path");
        check(hitbox.methods.stream().flatMap(m -> calls(m).stream()).noneMatch(call -> call.name.equals("getBuffer")),
                "custom hitbox styles do not substitute entity/Iris vertex consumers");
        ClassNode living = read("vorga/phazeclient/mixins/LivingEntityRendererMixin");
        check(living.methods.stream().filter(m -> !m.name.equals("phaze$drawHitRange")).flatMap(m -> calls(m).stream())
                .noneMatch(call -> call.owner.equals(PIPELINE)), "Hit Color features keep their original entity/armor providers");
        MethodNode rangeHook = method(living, "phaze$drawHitRange");
        check(calls(rangeHook).stream().anyMatch(call -> call.owner.equals(PIPELINE) && call.name.equals("queuePlayerCircle"))
                        && calls(rangeHook).stream().noneMatch(call -> call.name.equals("getBuffer") || call.name.equals("getEntityVertexConsumers")),
                "deferred Hit Range records a circle without substituting the original entity provider");
    }

    private static void preparedLabelTextures() throws Exception {
        ClassNode pipeline = read(PIPELINE);
        MethodNode draw = pipeline.methods.stream().filter(m -> m.name.equals("drawBuffer")
                && m.desc.startsWith("(L" + PIPELINE + "$Key;")).findFirst().orElseThrow();
        // Track originating values through local loads and stores for the submission dataflow.
        var interpreter = new SourceInterpreter(Opcodes.ASM9) {
            @Override public org.objectweb.asm.tree.analysis.SourceValue copyOperation(
                    AbstractInsnNode instruction, org.objectweb.asm.tree.analysis.SourceValue value) {
                return value;
            }
        };
        var frames = new Analyzer<>(interpreter).analyze(pipeline.name, draw);
        List<MethodInsnNode> submits = calls(draw).stream().filter(c -> c.owner.equals(
                "vorga/phazeclient/api/system/gfx/PhazeMeshData") && c.name.equals("submit")).toList();
        List<MethodInsnNode> nativeSubmits = submits.stream().filter(c -> c.desc.endsWith("Ljava/util/List;)V")).toList();
        check(nativeSubmits.size() == 1, "native labels submit the complete prepared texture list");
        MethodInsnNode submit = nativeSubmits.getFirst();
        var arguments = org.objectweb.asm.Type.getArgumentTypes(submit.desc);
        check(arguments.length == 4, "native texture submission keeps mesh, pipeline, fog and bindings");
        var submitFrame = frames[draw.instructions.indexOf(submit)];
        int first = submitFrame.getStackSize() - arguments.length;
        var textureSources = submitFrame.getStack(first + 3).insns;
        List<MethodInsnNode> lists = textureSources.stream().filter(i -> i instanceof MethodInsnNode)
                .map(i -> (MethodInsnNode)i).toList();
        String prepared = "net/minecraft/client/renderer/rendertype/PreparedRenderType";
        check(lists.size() == 1 && lists.getFirst().owner.equals(prepared)
                        && lists.getFirst().name.equals("textures")
                        && textureSources.stream().allMatch(i -> i == lists.getFirst() || i.getOpcode() == Opcodes.ACONST_NULL),
                "native bindings originate directly in prepared.textures without element filtering or replacement");
        MethodInsnNode textures = lists.getFirst();
        var textureFrame = frames[draw.instructions.indexOf(textures)];
        var preparedSources = textureFrame.getStack(textureFrame.getStackSize() - 1).insns;
        check(preparedSources.size() == 1 && preparedSources.iterator().next() instanceof MethodInsnNode prepare
                        && prepare.owner.equals("net/minecraft/client/renderer/rendertype/RenderType")
                        && prepare.name.equals("prepare"),
                "native texture bindings come from one actual native layer preparation");
        List<MethodInsnNode> nativePipelines = submitFrame.getStack(first + 1).insns.stream()
                .filter(i -> i instanceof MethodInsnNode c && c.owner.equals(prepared) && c.name.equals("pipeline"))
                .map(i -> (MethodInsnNode)i).toList();
        check(nativePipelines.size() == 1, "native submission retains its prepared pipeline");
        var pipelineFrame = frames[draw.instructions.indexOf(nativePipelines.getFirst())];
        check(pipelineFrame.getStack(pipelineFrame.getStackSize() - 1).insns.equals(preparedSources),
                "native pipeline and every texture binding share the exact same prepared object");
        check(submits.stream().filter(c -> org.objectweb.asm.Type.getArgumentTypes(c.desc).length == 5).count() == 1,
                "custom GLYPHS retain their existing five-argument texture submission");
    }

    private static void independentPipeline() throws Exception {
        ClassNode pipeline = read("vorga/phazeclient/api/system/render/WorldOverlayRenderer");
        for (MethodNode method : pipeline.methods) {
            for (AbstractInsnNode instruction : method.instructions) {
                if (instruction instanceof MethodInsnNode call) {
                    check(!(call.owner.equals("net/minecraft/client/renderer/rendertype/RenderType")
                                    && (call.name.equals("draw") || call.name.equals("startDrawing") || call.name.equals("endDrawing"))),
                            "custom geometry never executes vanilla/Iris RenderLayer phases");
                    check(!call.name.equals("getEntityVertexConsumers"), "pipeline never uses the world entity provider");
                }
            }
        }
    }

    private static void predictionDepth() throws Exception {
        ClassNode renderer = read("vorga/phazeclient/implement/features/modules/trajectory/PredictionsRenderer");
        MethodNode render = renderer.methods.stream().filter(m -> m.name.equals("render")).findFirst().orElseThrow();
        String batchName = "vorga/phazeclient/implement/features/modules/trajectory/PredictionRenderBatch";
        boolean held = false, live = false, batched = false;
        for (AbstractInsnNode instruction : render.instructions) {
            if (!(instruction instanceof MethodInsnNode call)) continue;
            if (call.owner.equals(batchName)) {
                held |= call.name.equals("path");
                live |= call.name.equals("trail");
                batched |= call.name.equals("draw");
            }
            check(!call.owner.equals("com/mojang/blaze3d/vertex/Tesselator")
                            && !call.owner.equals("vorga/phazeclient/api/system/render/Render3DUtil"),
                    "held/live prediction geometry is submitted through one independent batch");
        }
        check(held && live && batched, "depth checks inspect the batch actually used by held and live rendering");
        ClassNode batch = read(batchName);
        MethodNode draw = batch.methods.stream().filter(m -> m.name.equals("draw")).findFirst().orElseThrow();
        var frames = new Analyzer<>(new SourceInterpreter()).analyze(batch.name, draw);
        int draws = 0;
        for (AbstractInsnNode instruction : draw.instructions) {
            if (!(instruction instanceof MethodInsnNode call)) continue;
            if (call.owner.equals(PIPELINE) && call.name.equals("drawBuffer")) {
                var frame = frames[draw.instructions.indexOf(call)];
                int first = frame.getStackSize() - org.objectweb.asm.Type.getArgumentTypes(call.desc).length;
                check(frame.getStack(first + 2).insns.stream().allMatch(source -> source.getOpcode() == Opcodes.ICONST_1),
                        "prediction drawing always requests world depth testing");
                draws++;
            }
        }
        check(draws == 3, "all predictions share at most three GPU draw call sites");
        check(draw.tryCatchBlocks.stream().anyMatch(t -> t.type == null)
                        && calls(draw).stream().anyMatch(call -> call.name.equals("discard")),
                "prediction batch discards partial geometry even on exceptional exit");
        MethodNode pipeline = method(read(PIPELINE), "pipeline");
        var depthPipeline = (com.mojang.renderpearl.api.pipeline.RenderPipeline) accessibleMethod(WorldOverlayRenderer.class, "pipeline", key(PrimitiveTopology.QUADS).getClass()).invoke(null, key(PrimitiveTopology.QUADS));
        check(!depthPipeline.getDepthStencilState().writeDepth(), "prediction pipelines cannot imprint into the depth buffer");
        check(renderer.methods.stream().flatMap(m -> java.util.stream.StreamSupport.stream(m.instructions.spliterator(), false))
                        .anyMatch(i -> i instanceof MethodInsnNode call && call.name.equals("setWorldLaunchOrigin")),
                "third-person renderer uses a real world launch instead of a near-camera HUD origin");
    }

    private static void predictionMovement() throws Exception {
        ClassNode renderer = read("vorga/phazeclient/implement/features/modules/trajectory/PredictionsRenderer");
        MethodNode collection = renderer.methods.stream().filter(m -> m.name.equals("collectHeldView")).findFirst().orElseThrow();
        boolean aimOnly = false, anchored = false;
        int movementLocal = -1;
        for (AbstractInsnNode instruction : collection.instructions) {
            if (!(instruction instanceof MethodInsnNode call)) continue;
            if (call.owner.equals("vorga/phazeclient/implement/features/modules/trajectory/HeldLaunchState")
                    && call.name.equals("movement")) {
                AbstractInsnNode next = call.getNext();
                while (next != null && next.getOpcode() < 0) next = next.getNext();
                if (next instanceof VarInsnNode store && store.getOpcode() == Opcodes.ASTORE) movementLocal = store.var;
            }
            if (call.owner.equals("vorga/phazeclient/implement/features/modules/trajectory/Predictions")
                    && call.name.equals("initialMotionFor")) {
                AbstractInsnNode ground = previousCode(call);
                AbstractInsnNode movement = previousCode(ground);
                if (ground != null && ground.getOpcode() == Opcodes.ICONST_0
                        && movement instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETSTATIC
                        && field.owner.equals("net/minecraft/world/phys/Vec3") && field.name.equals("ZERO")) aimOnly = true;
            }
            if (call.owner.equals("vorga/phazeclient/implement/features/modules/trajectory/HeldLineAnchor")
                    && call.name.equals("updateForLaunch")) {
                long vectors = java.util.Arrays.stream(org.objectweb.asm.Type.getArgumentTypes(call.desc))
                        .filter(type -> type.getDescriptor().equals("Lnet/minecraft/world/phys/Vec3;")).count();
                check(vectors == 4, "renderer supplies separate camera, launch, aim and player-movement vectors");
                AbstractInsnNode profile = previousCode(call);
                AbstractInsnNode type = previousCode(profile);
                AbstractInsnNode movement = previousCode(type);
                check(movementLocal >= 0 && movement instanceof VarInsnNode load
                                && load.getOpcode() == Opcodes.ALOAD && load.var == movementLocal,
                        "visual origin receives tick-interpolated player movement, not the aimed projectile velocity");
                anchored = true;
            }
        }
        check(aimOnly && anchored, "movement-only anchoring is integrated into the actual renderer without changing launch physics");
    }

    private static AbstractInsnNode previousCode(AbstractInsnNode instruction) {
        AbstractInsnNode previous = instruction == null ? null : instruction.getPrevious();
        while (previous != null && previous.getOpcode() < 0) previous = previous.getPrevious();
        return previous;
    }

    private static AnnotationNode annotation(MethodNode method, String descriptor) {
        List<AnnotationNode> values = new ArrayList<>();
        if (method.visibleAnnotations != null) values.addAll(method.visibleAnnotations);
        if (method.invisibleAnnotations != null) values.addAll(method.invisibleAnnotations);
        return values.stream().filter(value -> value.desc.equals(descriptor)).findFirst().orElseThrow();
    }

    private static Object annotationValue(AnnotationNode annotation, String key) {
        if (annotation.values != null) for (int i = 0; i < annotation.values.size(); i += 2)
            if (annotation.values.get(i).equals(key)) return annotation.values.get(i + 1);
        return null;
    }

    private static void vanillaCosmetics() throws Exception {
        for (String name : new String[]{"implement/cosmetics/BlockbenchWingModel",
                "implement/features/modules/appearance/WavyCapeRenderer", "implement/features/modules/appearance/ThreeDSkinsHelper"}) {
            ClassNode model = read("vorga/phazeclient/" + name);
            for (MethodNode method : model.methods) {
                for (AbstractInsnNode instruction : method.instructions) {
                    if (instruction instanceof MethodInsnNode call) {
                        check(!call.owner.equals("vorga/phazeclient/api/system/render/WorldOverlayRenderer"),
                                "cosmetic model rendering uses its original vanilla vertex consumers: " + name);
                    }
                }
            }
        }
    }

    private static ClassNode read(String name) throws Exception {
        try (InputStream input = WorldOverlayChecks.class.getClassLoader().getResourceAsStream(name + ".class")) {
            if (input == null) throw new AssertionError("Missing class " + name);
            ClassNode node = new ClassNode();
            new ClassReader(input).accept(node, 0);
            return node;
        }
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(method -> method.name.equals(name)).findFirst().orElseThrow();
    }

    private static List<MethodInsnNode> calls(MethodNode method) {
        List<MethodInsnNode> calls = new ArrayList<>();
        for (AbstractInsnNode instruction : method.instructions) if (instruction instanceof MethodInsnNode call) calls.add(call);
        return calls;
    }

    private static Method accessibleMethod(Class<?> type, String name, Class<?>... arguments) throws Exception {
        Method method = type.getDeclaredMethod(name, arguments);
        method.setAccessible(true);
        return method;
    }

    private static Field field(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static Object key(PrimitiveTopology mode) throws Exception {
        Class<?> type = Class.forName(PIPELINE.replace('/', '.') + "$Key");
        var components = type.getRecordComponents();
        Class<?>[] types = java.util.Arrays.stream(components).map(java.lang.reflect.RecordComponent::getType).toArray(Class<?>[]::new);
        Object[] values = new Object[components.length];
        for (int i = 0; i < components.length; i++) {
            values[i] = switch (components[i].getName()) {
                case "mode" -> mode;
                case "format" -> DefaultVertexFormat.POSITION_COLOR;
                case "width" -> 1F;
                case "depth" -> true;
                case "additive", "cull" -> false;
                case "texture", "layer" -> null;
                default -> throw new AssertionError("Unhandled pipeline key component " + components[i].getName());
            };
        }
        Constructor<?> constructor = type.getDeclaredConstructor(types);
        constructor.setAccessible(true);
        return constructor.newInstance(values);
    }

    private static final class TestBatch implements AutoCloseable {
        final Class<?> type = Class.forName(PIPELINE.replace('/', '.') + "$Batch");
        final Object instance;
        final ByteBufferBuilder allocator;

        TestBatch() throws Exception {
            Constructor<?> constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            instance = constructor.newInstance();
            allocator = (ByteBufferBuilder) field(type, "allocator").get(instance);
        }

        BufferBuilder builder(PrimitiveTopology mode) throws Exception {
            BufferBuilder builder = new BufferBuilder(allocator, mode, DefaultVertexFormat.POSITION_COLOR);
            field(type, "builder").set(instance, builder);
            return builder;
        }

        MeshData end(PrimitiveTopology mode) throws Exception {
            Object key = key(mode);
            return (MeshData) accessibleMethod(type, "end", key.getClass()).invoke(instance, key);
        }

        @Override public void close() throws Exception {
            try { accessibleMethod(type, "discard").invoke(instance); }
            finally { allocator.close(); }
        }
    }

    private static Vector3f position(ByteBuffer buffer, int vertex, int stride) {
        int offset = vertex * stride;
        return new Vector3f(buffer.getFloat(offset), buffer.getFloat(offset + 4), buffer.getFloat(offset + 8));
    }

    private static int index(ByteBuffer buffer, int index, int size) {
        return size == 2 ? Short.toUnsignedInt(buffer.getShort(index * size)) : buffer.getInt(index * size);
    }

    private static boolean corner(float value, double min, double max) {
        return Math.abs(value - min) <= 0.0001 || Math.abs(value - max) <= 0.0001;
    }

    private static void color(ByteBuffer buffer, int vertex, int stride, int r, int g, int b, int a) {
        int offset = vertex * stride + 12;
        check(Math.abs(Byte.toUnsignedInt(buffer.get(offset)) - r) <= 1
                        && Math.abs(Byte.toUnsignedInt(buffer.get(offset + 1)) - g) <= 1
                        && Math.abs(Byte.toUnsignedInt(buffer.get(offset + 2)) - b) <= 1
                        && Math.abs(Byte.toUnsignedInt(buffer.get(offset + 3)) - a) <= 1,
                "geometry preserves RGB and configured fill/outline alpha");
    }

    private static void near(float actual, float expected, String message) {
        check(Math.abs(actual - expected) <= 0.0001F, message + ": " + actual + " != " + expected);
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    @FunctionalInterface
    private interface Contract { void run() throws Exception; }
}
