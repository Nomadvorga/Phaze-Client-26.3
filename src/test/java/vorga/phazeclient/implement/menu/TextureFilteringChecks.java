package vorga.phazeclient.implement.menu;

import com.google.gson.JsonParser;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class TextureFilteringChecks {
    private static final String MENU = "vorga/phazeclient/implement/menu/";
    private static final String GL_STATE = "com/mojang/blaze3d/opengl/GlStateManager";
    private static int checks;

    public static void main(String[] args) throws Exception {
        for (String name : List.of(
                "vorga/phazeclient/api/system/shape/implement/Image",
                MENU + "components/implement/other/BackgroundComponent",
                MENU + "components/implement/window/implement/settings/color/component/AlphaComponent",
                MENU + "components/implement/window/implement/settings/color/component/SaturationComponent",
                MENU + "components/implement/window/implement/settings/color/SettingColorPickerWindow",
                MENU + "components/implement/window/implement/settings/itempicker/ItemPickerColorWindow")) {
            for (MethodNode method : read(name).methods) {
                List<MethodInsnNode> calls = calls(method);
                check(calls.stream().noneMatch(call -> call.name.toLowerCase().contains("texparameter")
                                || call.name.equals("setFilter")),
                        name + "." + method.name + " never mutates ambient texture filtering during drawing");
                check(calls.stream().noneMatch(call -> call.name.startsWith("glGet")),
                        name + "." + method.name + " adds no per-draw GL queries");
            }
        }
        ClassNode font = read(MENU + "loading/LoadingFont");
        MethodNode load = font.methods.stream().filter(method -> method.name.equals("load")).findFirst().orElseThrow();
        MethodNode close = font.methods.stream().filter(method -> method.name.equals("close")).findFirst().orElseThrow();
        check(calls(load).stream().anyMatch(call -> call.owner.endsWith("/PhazeTextures") && call.name.equals("dynamic")),
                "bootstrap allocates through the managed texture lifecycle");
        check(calls(close).stream().anyMatch(call -> call.owner.endsWith("/DynamicTexture") && call.name.equals("close")),
                "bootstrap releases its owned atlas");
        check(calls(close).stream().noneMatch(call -> call.name.equals("glDeleteTextures")), "no raw bootstrap texture disposal");
        ClassNode bootstrap = read(MENU + "loading/BootstrapLoadingRenderer");
        for (String accessor : List.of("getTextureView", "getSampler")) {
            check(bootstrap.methods.stream().flatMap(method -> calls(method).stream()).anyMatch(call -> call.name.equals(accessor)),
                    "bootstrap explicitly supplies " + accessor);
        }
        for (String name : List.of("LoadingFont", "BootstrapLoadingRenderer")) {
            check(read(MENU + "loading/" + name).methods.stream().flatMap(method -> calls(method).stream())
                            .noneMatch(call -> call.name.equals("glBindTexture") || call.name.equals("glActiveTexture")),
                    "bootstrap texture units/bindings always go through the Minecraft cache: " + name);
        }
        for (String file : List.of("back_arrow", "settings", "trash", "reset", "file", "file_import", "edit", "share")) {
            linear("assets/minecraft/textures/" + file + ".png");
        }
        for (String file : List.of("hue", "alpha", "triangle")) linear("assets/minecraft/textures/color_picker/" + file + ".png");
        linear("assets/phaze/textures/menu/cross.png");
        msdfIconSmoothing();
        roundedOutlineCoverage();
        nativeMixedStream();
        try (var files = Files.list(Path.of("src/main/resources/assets/phaze/textures/modules"))) {
            for (Path png : files.filter(file -> file.toString().endsWith(".png")).toList()) {
                linear("assets/phaze/textures/modules/" + png.getFileName());
            }
        }
        check(TextureFilteringChecks.class.getClassLoader().getResource("assets/minecraft/textures/atlas/blocks.png.mcmeta") == null,
                "does not override vanilla atlas filtering or mipmap policy");
        System.out.println("Texture filtering checks passed: " + checks + " (no GL context)");
    }

    private static void msdfIconSmoothing() throws Exception {
        String atlas = Files.readString(Path.of("src/main/java/vorga/phazeclient/implement/menu/UiMsdfIconAtlas.java"));
        check(atlas.contains("private static final float ICON_SMOOTHNESS = 0.30F;"), "icon-only ramp is capped at .30");
        check(atlas.contains("float iconSmoothness = Math.min(smoothness, ICON_SMOOTHNESS);"), "caller values cannot soften icon ramp");
        check(atlas.contains("MsdfBatch.beginIcon(texture.getTextureView(), sampler, distanceRange, thickness, iconSmoothness)"), "deferred icon ramp is bounded");
        check(atlas.contains("if (!deferred) BatchedRectangle.flush();"), "eager native icon ramp drains the same bounded stream");
        try (var input = TextureFilteringChecks.class.getClassLoader().getResourceAsStream("assets/phaze/msdf/ui_icons.json")) {
            check(input != null, "icon atlas metadata is packaged");
            var root = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
            boolean cross = false;
            for (var entry : root.getAsJsonArray("icons")) {
                var icon = entry.getAsJsonObject();
                if ("minecraft:textures/cross.png".equals(icon.get("id").getAsString())) {
                    check(icon.has("atlasBounds") && icon.has("inkBounds"), "config cross has final source cell and ink bounds");
                    cross = true;
                }
            }
            check(cross, "final source cross is addressable in the MSDF atlas");
        }
    }

    private static void roundedOutlineCoverage() throws Exception {
        String eager = Files.readString(Path.of("src/main/resources/assets/phaze/shaders/core/round.fsh"));
        String batched = Files.readString(Path.of("src/main/resources/assets/phaze/shaders/core/gui_batched.fsh"));
        for (String fragment : List.of("length(vec2(dFdx(distance), dFdy(distance)))",
                "float shapeCoverage = 1.0 - smoothstep(-halfAa, halfAa, distance);",
                "float strokeWidth = max(thickness - aa, 0.0);",
                "float fillCoverage = 1.0 - smoothstep(-strokeWidth - halfAa, -strokeWidth + halfAa, distance);",
                "float borderCoverage = max(shapeCoverage - fillCoverage, 0.0);")) {
            check(eager.contains(fragment) && batched.contains(fragment.replace("distance", "sdf")), "both shaders preserve final SDF stroke step: " + fragment);
        }
        check(!eager.contains("smoothstep(thickness - 2.0, thickness, abs(distance))")
                && !batched.contains("smoothstep(thickness - 2.0, thickness, abs(distance))"), "old thin-stroke fade band is gone");
        String rectangle = Files.readString(Path.of("src/main/java/vorga/phazeclient/api/system/shape/batched/BatchedRectangle.java"));
        check(rectangle.contains("Math.max(1.0F, softness) / pixelScale"), "zero-softness/downscaled geometry keeps physical AA padding");
        String bounds = Files.readString(Path.of("src/main/java/vorga/phazeclient/base/util/render/ScissorBounds.java"));
        check(bounds.contains("Math.floor(y * scale)") && bounds.contains("Math.ceil((y + height) * scale)"),
                "fractional clip boundaries round outward after physical scaling");
    }

    private static void nativeMixedStream() throws Exception {
        for (String name : List.of("vorga/phazeclient/api/system/gfx/PhazeGfx",
                "vorga/phazeclient/api/system/shape/batched/GuiBatch", "vorga/phazeclient/api/system/gfx/PhazeMeshData")) {
            for (MethodNode method : read(name).methods) {
                check(calls(method).stream().noneMatch(call -> call.owner.startsWith("org/lwjgl/opengl/")
                                || call.name.startsWith("glGet") || call.name.equals("mapBuffer") || call.name.equals("awaitCompletion")),
                        name + "." + method.name + " has no raw GL path or blocking GPU readback");
            }
        }
        String pipeline = Files.readString(Path.of("src/main/java/vorga/phazeclient/api/system/gfx/PhazePipelines.java"));
        check(pipeline.contains("GUI_BATCH_TEXTURES = 8"), "eight explicit texture slots are declared");
        check(pipeline.contains("GUI_BATCH_INSTANCE = VertexFormat.builder(1)")
                        && pipeline.contains("withVertexBinding(0, GUI_BATCH_INSTANCE)"),
                "native mixed stream declares its instance vertex binding");
        check(read("vorga/phazeclient/api/system/shape/batched/GuiBatch").fields.stream()
                        .anyMatch(field -> field.name.equals("STRIDE") && Integer.valueOf(132).equals(field.value)),
                "native pipeline retains its 132-byte per-primitive transform/clip/effects layout");
        String shader = Files.readString(Path.of("src/main/resources/assets/phaze/shaders/core/gui_batched.fsh"));
        check(shader.contains("flat in vec4 vClip;") && shader.contains("flat in vec4 vEffects;"), "clip/effects belong to each primitive");
        check(shader.indexOf("fwidth(vTexCoord)") < shader.lastIndexOf("discard;"), "derivatives precede pixel-dependent clipping");
    }

    private static void linear(String png) throws Exception {
        try (InputStream image = TextureFilteringChecks.class.getClassLoader().getResourceAsStream(png);
             InputStream metadata = TextureFilteringChecks.class.getClassLoader().getResourceAsStream(png + ".mcmeta")) {
            check(image != null && metadata != null, "bundled UI image and filter metadata are packaged: " + png);
            var texture = JsonParser.parseReader(new InputStreamReader(metadata, StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonObject("texture");
            check(texture != null && texture.get("blur").getAsBoolean(), "UI-only linear filter is defined at load time: " + png);
        }
    }

    private static ClassNode read(String name) throws Exception {
        try (InputStream input = TextureFilteringChecks.class.getClassLoader().getResourceAsStream(name + ".class")) {
            if (input == null) throw new AssertionError("Missing class " + name);
            ClassNode node = new ClassNode();
            new ClassReader(input).accept(node, 0);
            return node;
        }
    }

    private static List<MethodInsnNode> calls(MethodNode method) {
        List<MethodInsnNode> calls = new ArrayList<>();
        for (AbstractInsnNode instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call) calls.add(call);
        }
        return calls;
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
