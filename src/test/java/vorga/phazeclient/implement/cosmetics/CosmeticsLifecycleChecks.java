package vorga.phazeclient.implement.cosmetics;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRendererType;
import net.minecraft.client.renderer.feature.phase.FeatureRenderPhase;
import net.minecraft.client.renderer.feature.submit.TranslucentSubmit;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

public final class CosmeticsLifecycleChecks {
    private static final String ROOT = "vorga/phazeclient/implement/";
    private static int checks;

    public static void main(String[] args) throws Exception {
        wiringAndRetirement();
        decodedOwnership();
        physicalTrailAtlas();
        companionClock();
        emptyPasses();
        nativeTransparency();
        System.out.println("Cosmetics lifecycle checks passed: " + checks);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void emptyPasses() {
        var type = new FeatureRendererType<TranslucentSubmit>(0, "empty-pass-test");
        var submit = new TranslucentSubmit() {
            @Override public float distanceToCameraSq() { return 0; }
            @Override public FeatureRendererType<TranslucentSubmit> featureType() { return type; }
        };
        for (boolean improved : new boolean[]{false, true}) {
            var storage = new SubmitNodeStorage();
            storage.setUseImprovedTransparency(improved);
            check(!CosmeticWorldPass.hasWork(storage), "new storage needs no GPU pass");
            storage.order(-1);
            var phases = storage.order(4).allPhases();
            check(!CosmeticWorldPass.hasWork(storage), "retained empty orders need no GPU pass");
            for (int i = 0; i < phases.size(); i++) {
                var single = new SubmitNodeStorage();
                single.setUseImprovedTransparency(improved);
                FeatureRenderPhase phase = single.order(4).allPhases().get(i);
                phase.submit(submit);
                check(CosmeticWorldPass.hasWork(single) && !phase.isEmpty()
                                && CosmeticWorldPass.hasWork(single),
                        "every native phase keeps its pending draw, without consuming it: " + improved + "/" + i);
            }
            storage.seeThrough().submit(submit);
            check(CosmeticWorldPass.hasWork(storage), "global see-through work is retained");
        }
    }

    private static void companionClock() {
        CompanionClock clock = new CompanionClock();
        check(clock.advance(0, false) == 0 && clock.advance(250_000_000L, false) == .1,
                "first frame snaps, interpolation is bounded even from a zero epoch");
        check(clock.seconds() == .25, "trails age by the real running interval");
        check(clock.advance(300_000_000L, true) == 0 && clock.advance(10_000_000_000L, false) == 0
                && clock.seconds() == .25, "paused time cannot age companions on resume");
        check(clock.advance(10_050_000_000L, false) == .05, "resume starts a new interval");
        clock.reset();
        check(clock.advance(20_000_000_000L, false) == 0 && clock.seconds() == 0,
                "world or owner changes reset age and previous timestamp");
    }

    private static void physicalTrailAtlas() {
        try (var first = new NativeImage(2, 1, false); var last = new NativeImage(1, 2, false)) {
            first.fillRect(0, 0, 2, 1, 0xff123456);
            last.fillRect(0, 0, 1, 2, 0xffabcdef);
            var textures = List.of(new BlockbenchWingModel.Texture(0, "first", 16, 16, first, false, true),
                    new BlockbenchWingModel.Texture(1, "last", 8, 8, last, true, true));
            float[] quad = new float[BlockbenchGeometry.BAKED_QUAD_STRIDE];
            quad[3] = quad[4] = 1.0F;
            var batch = new BlockbenchWingModel.GeometryBatch(List.of(), 0, quad);
            var atlas = BlockbenchGeometry.trailAtlas(textures, List.of(List.of(batch), List.of(batch)));
            try (var image = atlas.texture().image) {
                check(image.getWidth() == 3 && image.getHeight() == 2, "trail atlas uses physical PNG dimensions");
                check(image.getPixel(1, 0) == 0xff123456 && image.getPixel(2, 1) == 0xffabcdef
                        && image.getPixel(1, 1) == 0, "physical texture endpoints and transparent padding");
                float[] left = atlas.batches().getFirst().vertices();
                float[] right = atlas.batches().getLast().vertices();
                check(left[3] == 2f / 3f && left[4] == 0.5f && right[3] == 1 && right[4] == 1
                        && right[8] == 2f / 3f, "normalized UVs mapped to physical atlas rectangles");
                check(quad[3] == 1 && quad[4] == 1 && quad[8] == 0 && atlas.batches().getLast().emissive(),
                        "atlas leaves input untouched and retains emissive layers");
            }
        }
        check(new BlockbenchGeometry.Transform("id", "Head_ATTACHMENT", 0, 0, 0, 0, 0, 0, 0).attachment(),
                "mixed-case mount names match the lowercase marker lookup");
    }

    private static void wiringAndRetirement() throws Exception {
        ClassNode renderer = readClass(ROOT + "cosmetics/CosmeticsRenderer");
        MethodNode disconnect = method(renderer, "releaseWorld");
        for (String name : List.of("contextWorld", "companionWorld", "companionOwner")) {
            check(clearsReference(disconnect, name), "disconnect releases " + name);
        }
        check(calls(disconnect).contains("endWorldFrame") && !calls(disconnect).contains("shutdownNow"),
                "world switches end active draws and keep workers available for the next world");
        check(calls(renderer.methods.stream().filter(m -> m.name.equals("releaseRenderBuffers") && m.desc.equals("(Z)V")).findFirst().orElseThrow()).containsAll(List.of("discard", "shutdownNow", "close", "clear")),
                "resource owner can retire decoded data, GPU caches and prewarm workers");
        check(!calls(method(renderer, "<clinit>")).contains("register"),
                "cosmetic renderer has no independent shutdown registration");
        for (String name : List.of("thumbnailModel", "capePreviewTextureIfReady")) {
            List<String> calls = calls(method(renderer, name));
            check(!calls.contains("registerTextures") && !calls.contains("registerCapeFrames")
                            && !calls.contains("takeReady"),
                    "preview lookups cannot bypass the shared upload budget: " + name);
        }
        check(calls(method(renderer, "uploadPrewarmed")).contains("takeReady"), "one shared model/cape handoff");
        check(calls(method(renderer, "discardPrewarmed")).contains("discard"), "page cleanup owns late results");
        List<String> worldModel = calls(method(renderer, "model"));
        check(worldModel.contains("requestModel") && worldModel.stream().noneMatch(name ->
                        name.equals("load") || name.equals("registerTextures") || name.equals("isRegularFile")
                                || name.equals("readAttributes") || name.equals("getLastModifiedTime")),
                "world render only requests missing models, without synchronous model IO or upload");
        check(calls(method(renderer, "beginWorldFrame")).contains("uploadPrewarmed"),
                "world can upload ready models without opening the catalog");
        List<String> prepare = calls(method(renderer, "prepareModel"));
        var callers = renderer.methods.stream().filter(candidate -> calls(candidate).contains("prepareModel")).toList();
        check(prepare.contains("load") && !prepare.contains("registerTextures")
                        && callers.size() == 1 && callers.getFirst().name.startsWith("lambda$requestModel$"),
                "only the prewarm worker decodes world models");
        ClassNode model = readClass(ROOT + "cosmetics/BlockbenchWingModel");
        check(calls(method(model, "close")).contains("release")
                        && !calls(method(model, "discardDecoded")).contains("release"),
                "only render-side close can retire resident meshes");
        for (MethodNode method : renderer.methods) {
            if (!method.name.startsWith("lambda$request")) continue;
            check(calls(method).stream().noneMatch(name -> name.equals("registerTextures")
                            || name.equals("registerTexture") || name.equals("getTextureManager")),
                    "background preparation has no GPU registration: " + method.name);
        }
        ClassNode view = readClass(ROOT + "menu/components/implement/other/CosmeticsViewComponent");
        ClassNode preview = readClass(ROOT + "menu/components/implement/other/CosmeticPlayerPreview");
        List<MethodNode> uploadSites = java.util.stream.Stream.concat(view.methods.stream(), preview.methods.stream())
                .filter(candidate -> calls(candidate).contains("uploadPrewarmed")).toList();
        check(uploadSites.size() == 1
                        && calls(uploadSites.getFirst()).stream().filter("uploadPrewarmed"::equals).count() == 1
                        && calls(method(preview, "renderPreview")).contains("island")
                        && !calls(method(view, "render")).contains("uploadPrewarmed"),
                "only the live preview island advances the shared upload budget, including cached-menu frames");
        AbstractInsnNode budget = uploadSites.getFirst().instructions.getFirst();
        while (budget != null && !(budget instanceof MethodInsnNode call && call.name.equals("uploadPrewarmed"))) {
            budget = budget.getNext();
        }
        AbstractInsnNode argument = budget == null ? null : budget.getPrevious();
        while (argument != null && argument.getOpcode() < 0) argument = argument.getPrevious();
        check(argument != null && argument.getOpcode() == Opcodes.ICONST_2,
                "the one live upload site retains the exact two-upload budget");
        check(calls(method(view, "open")).contains("prewarmCatalog")
                        && calls(method(view, "close")).contains("discardPrewarmed"),
                "opening and closing own the prewarm lifecycle");
        ClassNode state = readClass(ROOT + "cosmetics/CosmeticsState");
        check(state.fields.stream().noneMatch(field -> field.name.equals("crownAutoEquipped")
                        || field.name.equals("PHAZE_CROWN_HAT")), "the crown cannot auto-equip again");
        MethodNode constructor = method(state, "<init>");
        check(constructor.instructions.iterator().hasNext() && writesString(constructor, "selectedHat", "None"),
                "new installations start without an equipped crown");
        List<String> loadCalls = calls(method(state, "load"));
        check(loadCalls.stream().filter("validSelection"::equals).count() >= 3,
                "loading validates saved wing and hat selections");
        check(writesString(method(state, "load"), "selectedHat", "None")
                        && writesString(method(state, "load"), "selectedCape", "None"),
                "unavailable legacy selections migrate to None");
        check(calls(method(state, "resolveEntry")).contains("fileExists"),
                "catalog entries require an existing file");
        ClassNode nativeGui = readClass(ROOT + "cosmetics/CosmeticGuiElementRenderer");
        check(nativeGui.superName.equals("net/minecraft/client/gui/render/pip/PictureInPictureRenderer"),
                "native renderpearl PIP rendering remains in place");
    }

    private static void decodedOwnership() throws Exception {
        Class<?> frameType = Class.forName("vorga.phazeclient.implement.cosmetics.CosmeticCape$DecodedCapeFrame");
        Constructor<?> frame = frameType.getDeclaredConstructor(NativeImage.class, long.class);
        frame.setAccessible(true);
        Method takeImage = frameType.getDeclaredMethod("takeImage");
        takeImage.setAccessible(true);
        Method discard = CosmeticCape.class.getDeclaredMethod("closeDecoded", List.class);
        discard.setAccessible(true);
        NativeImage transferred = new NativeImage(1, 1, false);
        NativeImage unused = new NativeImage(1, 1, false);
        Object first = frame.newInstance(transferred, 0L);
        Object second = frame.newInstance(unused, 0L);
        AutoCloseable cpuOwner = () -> discard.invoke(null, List.of(first, second));
        try {
            check(takeImage.invoke(first) == transferred && takeImage.invoke(first) == null,
                    "each decoded image transfers ownership only once");
            cpuOwner.close();
            check(transferred.getPointer() != 0L && unused.getPointer() == 0L,
                    "discard closes unused CPU images while preserving transferred texture data");
            cpuOwner.close();
            check(unused.getPointer() == 0L, "cleanup after a partial upload is idempotent");
        } finally {
            transferred.close();
            unused.close();
        }
    }

    private static boolean clearsReference(MethodNode method, String fieldName) {
        for (AbstractInsnNode instruction : method.instructions) {
            if (instruction instanceof FieldInsnNode field && field.getOpcode() == Opcodes.PUTSTATIC
                    && field.name.equals(fieldName)) {
                AbstractInsnNode previous = instruction.getPrevious();
                while (previous != null && previous.getOpcode() < 0) previous = previous.getPrevious();
                if (previous != null && previous.getOpcode() == Opcodes.ACONST_NULL) return true;
            }
        }
        return false;
    }

    private static boolean writesString(MethodNode method, String fieldName, String value) {
        for (AbstractInsnNode instruction : method.instructions) {
            if (instruction instanceof FieldInsnNode field && field.getOpcode() == Opcodes.PUTFIELD
                    && field.name.equals(fieldName)) {
                AbstractInsnNode previous = instruction.getPrevious();
                while (previous != null && previous.getOpcode() < 0) previous = previous.getPrevious();
                if (previous instanceof LdcInsnNode constant && value.equals(constant.cst)) return true;
            }
        }
        return false;
    }

    private static ClassNode readClass(String name) throws Exception {
        try (InputStream input = CosmeticsLifecycleChecks.class.getClassLoader().getResourceAsStream(name + ".class")) {
            if (input == null) throw new AssertionError("Missing bytecode: " + name);
            ClassNode node = new ClassNode();
            new ClassReader(input).accept(node, 0);
            return node;
        }
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(method -> method.name.equals(name)).findFirst().orElseThrow();
    }

    private static List<String> calls(MethodNode method) {
        List<String> names = new ArrayList<>();
        for (AbstractInsnNode instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call) names.add(call.name);
        }
        return names;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
    /** Native constructor topology and executable compiled clear expressions need no client or GPU. */
    public static void nativeTransparency() throws Exception {
        String nativeGetter = "net/minecraft/client/renderer/GameRenderer";
        ClassNode world = readClass(ROOT + "cosmetics/CosmeticWorldPass");
        MethodNode draw = world.methods.stream().filter(m -> m.name.equals("draw") && m.desc.endsWith(";Z)V")).findFirst().orElseGet(() -> method(world, "draw"));
        check(countCall(draw, nativeGetter, "useImprovedTransparency") == 1,
                "late executor reads the native captured transparency mode");
        MethodNode begin = method(readClass(ROOT + "cosmetics/CosmeticsRenderer"), "beginWorldFrame");
        check(countCall(begin, nativeGetter, "useImprovedTransparency") == 1
                        && countCall(begin, "net/minecraft/client/Options", "improvedTransparency") == 0,
                "late storage uses the same captured mode as the native frame");
        ClassNode model = readClass(ROOT + "cosmetics/BlockbenchWingModel");
        var eligible = model.methods.stream().filter(m -> calls(m).contains("eligible")).toList();
        check(eligible.size() == 2 && eligible.stream().allMatch(m ->
                        countCall(m, nativeGetter, "useImprovedTransparency") == 1
                                && countCall(m, "net/minecraft/client/Options", "improvedTransparency") == 0),
                "model and trail eligibility agree with captured native sorting");
        check(creates(method(world, "<init>"), "net/minecraft/client/renderer/feature/FeatureRenderDispatcher")
                        && creates(method(world, "<init>"), "net/minecraft/client/renderer/RenderBuffers")
                        && world.fields.stream().anyMatch(f -> f.name.equals("features") && f.desc.endsWith("FeatureRenderDispatcher;"))
                        && world.methods.stream().flatMap(m -> calls(m).stream()).noneMatch("featureRenderDispatcher"::equals),
                "late pass owns independent prepared buffers instead of borrowing the active dispatcher");
        MethodNode oit = method(world, "drawOit");
        check(countCall(oit, "net/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame", "executeOit") == 1
                        && countCall(oit, "net/minecraft/client/renderer/oit/OitStage", "values") == 1
                        && countCall(oit, "net/minecraft/client/renderer/feature/FeatureRenderDispatcher", "renderAllFeatures") == 0,
                "improved work iterates native OIT stages instead of ordinary caller blending");
        check(world.methods.stream().allMatch(m -> calls(m).stream().noneMatch(n ->
                        n.equals("clearDepthTexture") || n.equals("getDepthTexture"))),
                "the executor never clears or takes ownership of caller depth storage");
        var vectors = compiledClearVectors(oit);
        check(vectors.size() == 2 && vectors.get(0).equals(new org.joml.Vector4f(-Float.MAX_VALUE, 0, 0, 0))
                        && vectors.get(1).equals(new org.joml.Vector4f(0, 0, 0, 0)),
                "actual compiled OIT clear expressions use native bounds sentinel and zero alpha coefficients");
        // Native26 aliases all legacy translucency queues in improved mode. The ordinary traversal
        // consequently revisits the selected phase ten times; native OIT visits it once per stage.
        for (boolean improved : new boolean[]{false, true}) {
            var storage = new net.minecraft.client.renderer.SubmitNodeStorage();
            storage.setUseImprovedTransparency(improved);
            var collection = storage.order(0);
            check((collection.translucentCustomGeometry == collection.oitTranslucent) == improved,
                    "authentic native storage constructor selects the transparency topology");
            routeSelected = collection.translucentCustomGeometry;
            Class<?> routes = nativeRoutes();
            Object instance = routes.getConstructor().newInstance();
            routes.getField("context").set(instance, new net.minecraft.client.renderer.feature.FeatureFrameContext(null, null, null, null, null, null, null, null));
            routes.getField("submitNodeStorage").set(instance, storage);
            routeVisits.clear();
            for (String name : List.of("executeSolid", "executeTranslucent", "executeTranslucentAfterTerrain", "executeSeeThrough", "executeAlwaysOnTop"))
                routes.getMethod(name, com.mojang.renderpearl.api.commands.RenderPass.class).invoke(instance, new Object[]{null});
            check(routeVisits.size() == (improved ? 10 : 1) && routeVisits.stream().allMatch("null"::equals),
                    "actual native legacy traversal aliases selected improved work ten times");
            routeVisits.clear();
            if (improved) {
                for (String name : List.of("executeSolid", "executeOutline", "executeSeeThrough", "executeAlwaysOnTop"))
                    routes.getMethod(name, com.mojang.renderpearl.api.commands.RenderPass.class).invoke(instance, new Object[]{null});
                check(routeVisits.isEmpty(), "surrounding native solid/outline/see-through/top phases never replay OIT work");
            }
            if (improved) for (var stage : net.minecraft.client.renderer.oit.OitStage.values())
                routes.getMethod("executeOit", net.minecraft.client.renderer.oit.OitStage.class, com.mojang.renderpearl.api.commands.RenderPass.class).invoke(instance, stage, null);
            else routes.getMethod("executeTranslucent", com.mojang.renderpearl.api.commands.RenderPass.class).invoke(instance, new Object[]{null});
            check(routeVisits.equals(improved ? List.of("DEPTH_BOUNDS", "TRANSMITTANCE", "ACCUMULATE") : List.of("null")),
                    "actual native intended routing visits each selected stage exactly once");
        }
    }

    private static Object routeSelected;
    private static final List<String> routeVisits = new ArrayList<>();
    public static void recordPhase(Object phase, net.minecraft.client.renderer.oit.OitStage stage) {
        if (phase == routeSelected) routeVisits.add(String.valueOf(stage));
    }

    private static boolean creates(MethodNode method, String type) {
        return java.util.stream.StreamSupport.stream(method.instructions.spliterator(), false)
                .anyMatch(i -> i instanceof org.objectweb.asm.tree.TypeInsnNode t && i.getOpcode() == Opcodes.NEW && t.desc.equals(type));
    }

    private static long countCall(MethodNode method, String owner, String name) {
        return java.util.stream.StreamSupport.stream(method.instructions.spliterator(), false)
                .filter(i -> i instanceof MethodInsnNode c && c.owner.equals(owner) && c.name.equals(name)).count();
    }

    private static List<org.joml.Vector4f> compiledClearVectors(MethodNode source) throws Exception {
        ClassNode node = new ClassNode();
        node.version = Opcodes.V25; node.access = Opcodes.ACC_PUBLIC;
        node.name = "CosmeticClearExpressions"; node.superName = "java/lang/Object";
        for (AbstractInsnNode i : source.instructions) {
            if (!(i instanceof org.objectweb.asm.tree.TypeInsnNode t) || i.getOpcode() != Opcodes.NEW || !t.desc.equals("org/joml/Vector4f")) continue;
            MethodNode expression = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "value" + node.methods.size(), "()Lorg/joml/Vector4f;", null, null);
            for (AbstractInsnNode part = i; part != null; part = part.getNext()) {
                if (part.getOpcode() >= 0) expression.instructions.add(part.clone(new java.util.HashMap<>()));
                if (part instanceof MethodInsnNode call && call.owner.equals("org/joml/Vector4f") && call.name.equals("<init>")) break;
            }
            expression.instructions.add(new org.objectweb.asm.tree.InsnNode(Opcodes.ARETURN));
            node.methods.add(expression);
        }
        var writer = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        Class<?> type = new ProbeLoader().define(writer.toByteArray());
        List<org.joml.Vector4f> result = new ArrayList<>();
        for (int i = 0; i < node.methods.size(); i++) result.add((org.joml.Vector4f) type.getMethod("value" + i).invoke(null));
        return result;
    }

    private static Class<?> nativeRoutes() throws Exception {
        String old = "net/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame";
        ClassNode original = readClass(old), node = new ClassNode();
        node.version = Opcodes.V25; node.access = Opcodes.ACC_PUBLIC;
        node.name = "CosmeticNativeRoutes"; node.superName = "java/lang/Object";
        for (var field : original.fields) if (field.name.equals("context") || field.name.equals("submitNodeStorage"))
            node.fields.add(new org.objectweb.asm.tree.FieldNode(Opcodes.ACC_PUBLIC, field.name, field.desc, null, null));
        MethodNode constructor = new MethodNode(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.visitVarInsn(Opcodes.ALOAD, 0); constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false); constructor.visitInsn(Opcodes.RETURN); node.methods.add(constructor);
        var remapper = new org.objectweb.asm.commons.SimpleRemapper(old, node.name);
        for (MethodNode method : original.methods) if (List.of("executeSolid", "executeTranslucent", "executeTranslucentAfterTerrain", "executeSeeThrough", "executeAlwaysOnTop", "executeOutline", "executeOit").contains(method.name)) {
            MethodNode copy = new MethodNode(Opcodes.ACC_PUBLIC, method.name, remapper.mapMethodDesc(method.desc), null, null);
            method.accept(new org.objectweb.asm.commons.MethodRemapper(copy, remapper)); node.methods.add(copy);
        }
        for (boolean stage : new boolean[]{false, true}) {
            String desc = "(Lnet/minecraft/client/renderer/feature/phase/FeatureRenderPhase;Lnet/minecraft/client/renderer/feature/FeatureFrameContext;"
                    + (stage ? "Lnet/minecraft/client/renderer/oit/OitStage;" : "") + "Lcom/mojang/renderpearl/api/commands/RenderPass;)V";
            MethodNode terminal = new MethodNode(Opcodes.ACC_PRIVATE, "executePhase", desc, null, null);
            terminal.visitVarInsn(Opcodes.ALOAD, 1);
            if (stage) terminal.visitVarInsn(Opcodes.ALOAD, 3); else terminal.visitInsn(Opcodes.ACONST_NULL);
            terminal.visitMethodInsn(Opcodes.INVOKESTATIC, CosmeticsLifecycleChecks.class.getName().replace('.', '/'), "recordPhase", "(Ljava/lang/Object;Lnet/minecraft/client/renderer/oit/OitStage;)V", false);
            terminal.visitInsn(Opcodes.RETURN); node.methods.add(terminal);
        }
        var writer = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        node.accept(writer); return new ProbeLoader().define(writer.toByteArray());
    }

    private static final class ProbeLoader extends ClassLoader {
        Class<?> define(byte[] bytes) { return defineClass(null, bytes, 0, bytes.length); }
    }

}
