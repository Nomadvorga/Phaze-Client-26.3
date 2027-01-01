package vorga.phazeclient.implement.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.client.resources.language.ClientLanguage;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.locale.Language;
import org.joml.Matrix3x2f;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.implement.features.modules.hud.*;
import vorga.phazeclient.implement.features.modules.hud.HealthIndicator;
import vorga.phazeclient.implement.features.modules.hud.TrapTimer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class HudLayoutChecks {
    public static void main(String[] args) {
        panelRegistration();
        dynamicBounds();
        snapping();
        panelTransitions();
        blitRegions();
        textPanels();
        offscreenScissorRoundTrip();
        orderedLabelHook();
        orderedLabels();
        equipment();
        keys();
        keyAnimations();
        clicks();
        System.out.println("HUD layout checks passed");
    }

    private static final class TestPanel extends RectHudModule implements HudContent {
        boolean visible = true;

        TestPanel(int id) { super("test_panel_" + id, "Test " + id); }
        @Override public boolean isEnabled() { return visible; }
        @Override public Bounds measure(Minecraft client, boolean editing) { return new Bounds(20, 10); }
        @Override public void paint(PhazeGraphics context, Minecraft client, boolean editing) {}
    }

    private static void dynamicBounds() {
        var panel = new TestPanel(1000);
        panel.setHudPosition(500, 300, 1280, 720);
        var state = new HudState(panel, 0);
        state.baseWidth = 100;
        state.baseHeight = 96;
        state.measure(2);
        state.syncPosition(2);
        check(state.x == 500 && state.y == 300, "First measurement preserves saved coordinates");
        float right = state.x + state.width, bottom = state.y + state.height;
        for (float scale : new float[]{0.5f, 1, 3}) {
            panel.setHudScale(scale);
            for (int iteration = 0; iteration < 10; iteration++) {
                state.baseWidth = 40;
                state.baseHeight = 16;
                state.measure(2);
                state.syncPosition(2);
                check(state.x + state.width == right && state.y + state.height == bottom,
                        "Live content keeps the preview's bottom right corner at scale " + scale);
                state.releaseAnchorSpace();
                check(panel.getHudLayoutWidth() == state.width && panel.getHudLayoutHeight() == state.height,
                        "An empty manual panel retains the extent needed to restore its corner");
                state.baseWidth = 100;
                state.baseHeight = 96;
                state.measure(2);
                state.syncPosition(2);
                check(state.x + state.width == right && state.y + state.height == bottom,
                        "Reopening the preview does not drift");
            }
        }
        panel.setHudLayoutSize(0, 0);
        panel.setHudPosition(200, 100, 1280, 720);
        panel.setHudLayoutSize(200, 192);
        panel.setHudScale(1);
        state.baseWidth = 40;
        state.baseHeight = 16;
        state.measure(2);
        state.syncPosition(2);
        check(state.x == 320 && state.y == 260, "Restored layout extents preserve the saved corner");
        panel.resetHudTransform();
        state.measure(2);
        state.syncPosition(2);
        check(state.x == 22 && state.y == 22, "Reset starts a fresh layout without a resize offset");
    }

    private static void panelRegistration() {
        HudRegistry registry = new HudRegistry();
        List<Module> modules = new ArrayList<>();
        for (int i = 0; i < 80; ++i) modules.add(new TestPanel(i));
        TestPanel first = (TestPanel) modules.getFirst();
        TestPanel last = (TestPanel) modules.getLast();
        modules.add(first);
        registry.initialize(modules);
        check(registry.panels().size() == 80 && registry.contentPanels().size() == 80, "No panel limit or duplicate");
        HudState original = registry.state(first);
        check(original.blurSlot == 0 && registry.state(last).blurSlot == 79, "Stable registration order for blur");
        registry.registerInput(last);
        registry.registerInput(first);
        registry.registerInput(last);
        check(registry.inputOrder().equals(List.of(registry.state(last), original)), "Input follows first draw order");
        var panels = registry.panels();
        var input = registry.inputOrder();
        var content = registry.contentPanels();
        for (List<?> view : List.of(panels, input, content)) {
            try {
                view.clear();
                throw new AssertionError("HUD registry leaked a mutable list");
            } catch (UnsupportedOperationException expected) {
                check(!view.isEmpty(), "view still reflects the registry");
            }
        }
        registry.initialize(List.of(first));
        check(panels == registry.panels() && input == registry.inputOrder() && content == registry.contentPanels()
                        && content.equals(List.of(first)), "reinitialization updates retained views in place");
        check(registry.inputOrder().isEmpty() && registry.panels().size() == 1 && registry.state(first) != original,
                "Reinitialization drops removed panels and stale input state");
        PackDisplayHud pack = PackDisplayHud.getInstance();
        BossBarHud boss = BossBarHud.getInstance();
        boolean wasPackEnabled = pack.isEnabled(), wasBossEnabled = boss.isEnabled();
        try {
            registry.initialize(List.of(pack, boss));
            pack.setStateSilent(true);
            boss.setStateSilent(false);
            check(registry.hasEnabledPanel(false), "Standalone Pack Display enables rendering");
            pack.setStateSilent(false);
            check(!registry.hasEnabledPanel(true), "No active HUD panels");
            boss.setStateSilent(true);
            check(!registry.hasEnabledPanel(false) && registry.hasEnabledPanel(true), "Boss bar preview only in editor");
        } finally {
            pack.setStateSilent(wasPackEnabled);
            boss.setStateSilent(wasBossEnabled);
        }
    }

    private static void panelTransitions() {
        int from = 0x0A112233, to = 0xF0FFEECC;
        HudColorTransition slow = new HudColorTransition(), fast = new HudColorTransition();
        check(slow.sample(from, 0) == from && fast.sample(from, 0) == from, "first tint is exact");
        int stepped = from;
        for (int i = 1; i <= 80; ++i) stepped = fast.sample(to, i * 1_250_000L);
        check(stepped == slow.sample(to, 100_000_000L) && fast.active(),
                "800 FPS and a single 100 ms capture agree on all tint channels");
        for (int i = 81; i <= 800; ++i) stepped = fast.sample(to, i * 1_250_000L);
        check(stepped == to && !fast.active(), "sub-byte steps converge completely and stop refreshing");
        check(fast.sample(to - 1, 1_001_250_000L) == to && fast.active(), "one-byte changes retain fractional steps");
        check(fast.sample(to - 1, 1_101_250_000L) == to - 1 && !fast.active(), "one-byte tint reaches target");
        HudState state = new HudState(new TestPanel(0), 0);
        var pose = new com.mojang.blaze3d.vertex.PoseStack();
        pose.translate(17, 21, 0);
        var first = state.shape(pose, 0, 0, 20, 10, 3, 1);
        pose.translate(2, 0, 0);
        check(first.getMatrix().last().pose().m30() == 17, "HUD shape owns its matrix");
        var next = state.shape(pose, 1, 2, 40, 30, 6, 2);
        check(first == next && next.getMatrix().last().pose().m30() == 19 && next.getX() == 1 && next.getY() == 2
                        && next.getWidth() == 40 && next.getHeight() == 30 && next.getQuality() == 2
                        && next.getRound().equals(new org.joml.Vector4f(6)), "tile updates every cached shape attribute");
        long revision = HudTextDraw.widthRevision();
        HudTextDraw.invalidateWidths();
        check(HudTextDraw.widthRevision() != revision && HudTextDraw.HUD_TEXT_WIDTH_CACHE.isEmpty(),
                "font invalidation reaches per-widget label caches");
    }

    /** Exercises the compiled bridge with the real native intersection stack, without a client or GL. */
    private static int offscreenScissorRoundTrip() {
        String graphics = "vorga/phazeclient/api/system/gfx/PhazeGraphics";
        String carrier = "vorga/phazeclient/implement/hud/HudScissorCarrier";
        String nested = "vorga/phazeclient/implement/hud/HudLayoutChecks$";
        var names = Map.of(graphics, carrier,
                "net/minecraft/client/Minecraft", nested + "ClipClient",
                "com/mojang/blaze3d/platform/Window", nested + "ClipWindow",
                "net/minecraft/client/gui/GuiGraphicsExtractor", nested + "ClipExtractor",
                "vorga/phazeclient/api/system/shape/batched/BatchedRectangle", nested + "ClipHeight",
                "vorga/phazeclient/base/util/render/ScissorManager", nested + "ClipSync");
        boolean enabled = vorga.phazeclient.api.system.shape.batched.GuiClipState.isEnabled();
        int[] saved = clipBox();
        try (var in = HudLayoutChecks.class.getResourceAsStream("/" + graphics + ".class")) {
            check(in != null, "compiled graphics scissor bridge exists");
            var node = new ClassNode();
            new ClassReader(in).accept(node, 0);
            var writer = new org.objectweb.asm.ClassWriter(0);
            writer.visit(node.version, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, carrier, null, "java/lang/Object", null);
            writer.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "vanilla", "L" + nested + "ClipExtractor;", null, null).visitEnd();
            var constructor = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(L" + nested + "ClipExtractor;)V", null, null);
            constructor.visitCode();
            constructor.visitVarInsn(Opcodes.ALOAD, 0);
            constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            constructor.visitVarInsn(Opcodes.ALOAD, 0);
            constructor.visitVarInsn(Opcodes.ALOAD, 1);
            constructor.visitFieldInsn(Opcodes.PUTFIELD, carrier, "vanilla", "L" + nested + "ClipExtractor;");
            constructor.visitInsn(Opcodes.RETURN);
            constructor.visitMaxs(2, 2);
            constructor.visitEnd();
            var poseBoundary = writer.visitMethod(Opcodes.ACC_PUBLIC, "syncPose", "()V", null, null);
            poseBoundary.visitCode();
            poseBoundary.visitInsn(Opcodes.RETURN);
            poseBoundary.visitMaxs(0, 1);
            poseBoundary.visitEnd();
            var remapper = new org.objectweb.asm.commons.SimpleRemapper(names);
            for (String name : List.of("applyVanillaScissor", "clipArea", "begin", "end")) {
                var methods = node.methods.stream().filter(m -> m.name.equals(name)).toList();
                check(methods.size() == 1, "one compiled scissor bridge method: " + name);
                var method = methods.getFirst();
                var target = writer.visitMethod(Opcodes.ACC_PUBLIC | (method.access & Opcodes.ACC_STATIC), method.name,
                        remapper.mapMethodDesc(method.desc), null, method.exceptions.toArray(String[]::new));
                method.accept(new org.objectweb.asm.commons.MethodRemapper(target, remapper));
            }
            writer.visitEnd();
            Class<?> type = new ClipLoader().define(writer.toByteArray());
            int cases = 0;
            cases += clipCase(type, 160, 2, new int[][]{{35, 38, 63, 40}},
                    new ScreenRectangle(35, 38, 63, 40), new int[]{70, 4, 126, 80}, "observed offscreen translated clip");
            cases += clipCase(type, 160, 2, new int[][]{{16, 10, 59, 31}},
                    new ScreenRectangle(16, 10, 59, 31), new int[]{32, 78, 118, 62}, "observed offscreen fixed clip");
            cases += clipCase(type, 0, 2, new int[][]{{35, 38, 63, 40}},
                    new ScreenRectangle(35, 38, 63, 40), new int[]{70, 744, 126, 80}, "normal window fallback");
            cases += clipCase(type, 160, 2, new int[][]{{35, 38, 63, 40}, {40, 40, 50, 30}},
                    new ScreenRectangle(40, 40, 50, 30), new int[]{80, 20, 100, 60}, "nested offscreen clip");
            cases += clipCase(type, 160, 2, new int[][]{{35, 70, 63, 30}},
                    new ScreenRectangle(35, 70, 63, 10), new int[]{70, 0, 126, 20}, "offscreen bottom clamp");
            cases += clipCase(type, 161, 3, new int[][]{{2, 10, 58, 80}, {4, 20, 26, 50}},
                    new ScreenRectangle(4, 20, 26, 34), new int[]{12, 0, 78, 101}, "nested nonintegral height-to-scale clamp");
            cases += clipCase(type, 160.75f, 2, new int[][]{{4, 20, 26, 40}},
                    new ScreenRectangle(4, 20, 26, 40), new int[]{8, 40, 52, 80}, "fractional height API preserves native intersection");
            cases += clipCase(type, 107, 1, new int[][]{{7, 9, 20, 30}},
                    new ScreenRectangle(7, 9, 20, 30), new int[]{7, 68, 20, 30}, "unit GUI scale");
            cases += clipCase(type, 160, 2, new int[][]{{30, 30, 0, 0}},
                    ScreenRectangle.empty(), new int[]{0, 160, 0, 0}, "native empty intersection");

            ClipClient.INSTANCE.window.scale = 2;
            ClipHeight.active = 160;
            ClipSync.syncing = false;
            var extractor = clipExtractor();
            Object instance = type.getConstructor(ClipExtractor.class).newInstance(extractor);
            var apply = type.getMethod("applyVanillaScissor");
            var area = type.getMethod("clipArea");
            var begin = type.getMethod("begin");
            apply.invoke(instance);
            check(!vorga.phazeclient.api.system.shape.batched.GuiClipState.isEnabled() && area.invoke(null) == null,
                    "disabled native stack disables cached scissor without a phantom rectangle");
            check(Boolean.FALSE.equals(begin.invoke(instance)) && extractor.scissorStack.stack.isEmpty(),
                    "disabled begin neither pushes nor needs a pop");
            extractor.scissorStack.push(new ScreenRectangle(4, 5, 20, 30));
            var original = extractor.scissorStack.peek();
            vorga.phazeclient.api.system.shape.batched.GuiClipState.onBox(9, 11, 13, 17);
            vorga.phazeclient.api.system.shape.batched.GuiClipState.onEnable();
            ClipSync.syncing = true;
            ClipHeight.reads = 0;
            apply.invoke(instance);
            check(java.util.Arrays.equals(clipBox(), new int[]{9, 11, 13, 17}) && ClipHeight.reads == 0
                            && extractor.scissorStack.peek() == original,
                    "ScissorManager synchronization guard preserves the existing producer and native stack");
            return cases + 2;
        } catch (ReflectiveOperationException | java.io.IOException failure) {
            throw new AssertionError("compiled offscreen scissor bridge", failure);
        } finally {
            ClipSync.syncing = false;
            ClipHeight.active = 0;
            vorga.phazeclient.api.system.shape.batched.GuiClipState.onBox(saved[0], saved[1], saved[2], saved[3]);
            if (enabled) vorga.phazeclient.api.system.shape.batched.GuiClipState.onEnable();
            else vorga.phazeclient.api.system.shape.batched.GuiClipState.onDisable();
        }
    }

    private static int clipCase(Class<?> type, float height, int scale, int[][] boxes, ScreenRectangle expected,
                                int[] expectedBox, String name) throws ReflectiveOperationException {
        ClipClient.INSTANCE.window.scale = scale;
        ClipHeight.active = height;
        ClipSync.syncing = false;
        var extractor = clipExtractor();
        for (int[] box : boxes) extractor.scissorStack.push(new ScreenRectangle(box[0], box[1], box[2], box[3]));
        var before = extractor.scissorStack.peek();
        int depth = extractor.scissorStack.stack.size();
        Object instance = type.getConstructor(ClipExtractor.class).newInstance(extractor);
        ClipHeight.reads = 0;
        type.getMethod("applyVanillaScissor").invoke(instance);
        int producerReads = ClipHeight.reads;
        check(Boolean.TRUE.equals(type.getMethod("begin").invoke(instance)), name + ": begin applies the cached clip");
        check(expected.equals(extractor.scissorStack.peek()), name + ": actual native stack roundtrip preserves the intended clip");
        check(java.util.Arrays.equals(clipBox(), expectedBox), name + ": physical cache uses the active target height and clamp");
        check(producerReads == 1, name + ": producer snapshots active physical height once");
        type.getMethod("end", boolean.class).invoke(instance, true);
        check(extractor.scissorStack.stack.size() == depth && extractor.scissorStack.peek() == before,
                name + ": exact original native stack is restored after the draw scope");
        return 1;
    }

    private static int[] clipBox() {
        return new int[]{vorga.phazeclient.api.system.shape.batched.GuiClipState.boxX(),
                vorga.phazeclient.api.system.shape.batched.GuiClipState.boxY(),
                vorga.phazeclient.api.system.shape.batched.GuiClipState.boxWidth(),
                vorga.phazeclient.api.system.shape.batched.GuiClipState.boxHeight()};
    }

    private static ClipExtractor clipExtractor() throws ReflectiveOperationException {
        var constructor = net.minecraft.client.gui.GuiGraphicsExtractor.ScissorStack.class.getDeclaredConstructor(ScreenRectangle.class);
        constructor.setAccessible(true);
        return new ClipExtractor(constructor.newInstance(new ScreenRectangle(0, 0,
                1600 / ClipClient.INSTANCE.window.scale, 900 / ClipClient.INSTANCE.window.scale)));
    }

    public static final class ClipExtractor {
        public final net.minecraft.client.gui.GuiGraphicsExtractor.ScissorStack scissorStack;
        ClipExtractor(net.minecraft.client.gui.GuiGraphicsExtractor.ScissorStack stack) { scissorStack = stack; }
    }
    public static final class ClipClient {
        static final ClipClient INSTANCE = new ClipClient();
        final ClipWindow window = new ClipWindow();
        public static ClipClient getInstance() { return INSTANCE; }
        public ClipWindow getWindow() { return window; }
    }
    public static final class ClipWindow {
        int scale = 2;
        public int getGuiScale() { return scale; }
        public int getWidth() { return 1600; }
        public int getHeight() { return 900; }
    }
    public static final class ClipHeight {
        static float active;
        static int reads;
        public static float getActiveFbHeight() { reads++; return active > 0 ? active : 900; }
    }
    public static final class ClipSync {
        static boolean syncing;
        public static boolean isSyncingVanilla() { return syncing; }
    }
    private static final class ClipLoader extends ClassLoader {
        ClipLoader() { super(HudLayoutChecks.class.getClassLoader()); }
        Class<?> define(byte[] bytes) { return defineClass(null, bytes, 0, bytes.length); }
    }

    private static void orderedLabelHook() {
        String state = "net/minecraft/client/renderer/state/gui/GuiTextRenderState";
        String sequence = "net/minecraft/util/FormattedCharSequence";
        String label = "vorga/phazeclient/implement/hud/HudLabel";
        String selector = "text(Lnet/minecraft/client/gui/Font;L" + sequence + ";IIIZ)V";
        String target = "Lnet/minecraft/client/renderer/state/gui/GuiRenderState;addText(L" + state + ";)V";
        try (var in = HudLayoutChecks.class.getResourceAsStream("/vorga/phazeclient/mixins/DrawContextBossBarMixin.class")) {
            check(in != null, "HUD layout adapter mixin is compiled");
            var node = new ClassNode();
            new ClassReader(in).accept(node, 0);
            var methods = node.methods.stream().filter(m -> m.name.equals("phaze$reuseHudLabel")).toList();
            check(methods.size() == 1, "one native HUD layout adapter");
            var hook = methods.getFirst();
            check(hook.desc.equals("(L" + state + ";L" + sequence + ";)L" + state + ";"), "native HUD layout adapter ABI");
            AnnotationNode modify = hook.visibleAnnotations.stream()
                    .filter(a -> a.desc.equals("Lorg/spongepowered/asm/mixin/injection/ModifyArg;")).findFirst().orElseThrow();
            check(annotationValue(modify, "method").equals(List.of(selector))
                            && Integer.valueOf(0).equals(annotationValue(modify, "index"))
                            && Integer.valueOf(1).equals(annotationValue(modify, "require"))
                            && Integer.valueOf(1).equals(annotationValue(modify, "allow")), "HUD layout adapter pins the sole native ordered-text call");
            Object sites = annotationValue(modify, "at");
            check(sites instanceof List<?> list && list.size() == 1, "one native HUD enqueue injection site");
            var at = (AnnotationNode) ((List<?>) sites).getFirst();
            check("INVOKE".equals(annotationValue(at, "value")) && target.equals(annotationValue(at, "target")),
                    "HUD layout adapter runs before native text enqueue");
            var locals = hook.invisibleParameterAnnotations != null ? hook.invisibleParameterAnnotations[1] : null;
            if (locals == null && hook.visibleParameterAnnotations != null) locals = hook.visibleParameterAnnotations[1];
            check(locals != null && locals.stream().anyMatch(a -> a.desc.equals("Lcom/llamalad7/mixinextras/sugar/Local;")
                            && Boolean.TRUE.equals(annotationValue(a, "argsOnly"))), "HUD adapter captures the actual ordered-text argument");
            int layouts = 0, labelTests = 0, writes = 0, discards = 0;
            for (var instruction : hook.instructions) {
                if (instruction instanceof MethodInsnNode call && call.owner.equals(label) && call.name.equals("layout")
                        && call.desc.equals("(L" + state + ";)L" + state + ";")) {
                    layouts++;
                    var input = call.getPrevious();
                    check(input instanceof VarInsnNode load && load.getOpcode() == Opcodes.ALOAD && load.var == 1,
                            "HUD layout adapter passes the original native state");
                }
                if (instruction instanceof TypeInsnNode type && type.getOpcode() == Opcodes.INSTANCEOF && type.desc.equals(label)) labelTests++;
                if (instruction.getOpcode() == Opcodes.PUTFIELD || instruction.getOpcode() == Opcodes.PUTSTATIC) writes++;
                if (instruction.getOpcode() == Opcodes.POP || instruction.getOpcode() == Opcodes.POP2) discards++;
            }
            check(layouts == 1 && labelTests == 1 && writes == 0 && discards == 0, "HUD layout adapter delegates only matching labels without global state");
        } catch (java.io.IOException failure) {
            throw new AssertionError("Unable to inspect native HUD layout wiring", failure);
        }
    }

    private static Object annotationValue(AnnotationNode annotation, String key) {
        if (annotation.values != null) for (int i = 0; i < annotation.values.size(); i += 2)
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        return null;
    }

    private static void layoutReuse(Font renderer, HudLabel label) {
        for (int change = 0; change <= 9; change++) {
            var original = new GuiTextRenderState(renderer, label, new Matrix3x2f(), 1, 2, -1, 0,
                    true, false, new ScreenRectangle(0, 0, 10, 10));
            var cached = label.layout(original);
            var next = new GuiTextRenderState(change == 1 ? new Font(null) : renderer, label,
                    change == 2 ? new Matrix3x2f().scale(3) : new Matrix3x2f(), change == 3 ? 2 : 1,
                    change == 4 ? 0 : 2, change == 5 ? 0xFFFF0000 : -1, change == 6 ? -1 : 0,
                    change != 7, change == 9, change == 8 ? null : new ScreenRectangle(0, 0, 10, 10));
            check(label.layout(next) == (change == 0 ? cached : next), "HUD layout change " + change);
            if (change == 5) check(label.layout(original) == cached, "alternating colors reuse the matching glyphs");
        }
    }

    private static void orderedLabels() {
        Language saved = Language.getInstance();
        try {
            var renderer = new Font(null);
            // Bypass the asset loader so the headless test needs no translation packs or rename tables.
            var language = ClientLanguage.class.getDeclaredConstructor(Map.class, boolean.class);
            language.setAccessible(true);
            Language.inject(language.newInstance(Map.of(), false));
            String label = "FPS 120 ↑ Скорость";
            FormattedCharSequence first = HudTextDraw.orderedText(renderer, label);
            check(first != null && first == HudTextDraw.orderedText(renderer, new String(label)),
                    "equal HUD labels reuse vanilla ordering by content");
            layoutReuse(renderer, (HudLabel) first);
            check(first != HudTextDraw.orderedText(renderer, "FPS 121 ↑ Скорость"), "changed value gets new text");
            for (String special : new String[]{null, "", "§kFPS", "§KFPS", "§aFPS", "x\ny", "a\u202Eb", "\uE000", "\uD800",
                    "x".repeat(HudTextDraw.MAX_CACHED_LENGTH + 1)}) {
                check(HudTextDraw.orderedText(renderer, special) == null, "unusual labels use ordinary string draw");
            }
            String mixed = "120 שלום FPS";
            FormattedCharSequence ltr = HudTextDraw.orderedText(renderer, mixed);
            long revision = HudTextDraw.widthRevision();
            Language.inject(language.newInstance(Map.of(), true));
            FormattedCharSequence rtl = HudTextDraw.orderedText(renderer, mixed);
            check(rtl != null && ltr != rtl && HudTextDraw.widthRevision() != revision
                            && characters(rtl).equals(characters(Language.getInstance().getVisualOrder(FormattedText.of(mixed)))),
                    "language changes rebuild widths and use the new right-to-left ordering");
            var replacement = new Font(null);
            FormattedCharSequence replaced = HudTextDraw.orderedText(replacement, mixed);
            check(rtl != replaced && replaced != null, "renderer changes drop old ordering");
            HudTextDraw.invalidateWidths();
            check(replaced != HudTextDraw.orderedText(replacement, mixed), "resource reload drops ordered labels");
            check(HudTextDraw.orderedText(new Font(null) {}, mixed) == null,
                    "third-party renderer keeps the regular string path");
            FormattedCharSequence oldest = HudTextDraw.orderedText(renderer, "old");
            FormattedCharSequence hot = HudTextDraw.orderedText(renderer, "hot");
            for (int i = 0; i < HudTextDraw.ORDERED_TEXT_CACHE_MAX; i++) {
                HudTextDraw.orderedText(renderer, "speed " + i);
                check(hot == HudTextDraw.orderedText(renderer, "hot"), "active labels survive eviction");
            }
            check(oldest != HudTextDraw.orderedText(renderer, "old"), "ordered labels have a bounded LRU");
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("Unable to create headless translation storage", failure);
        } finally {
            Language.inject(saved);
            HudTextDraw.invalidateWidths();
        }
    }

    private static String characters(FormattedCharSequence text) {
        StringBuilder value = new StringBuilder();
        text.accept((index, style, codePoint) -> { value.appendCodePoint(codePoint); return true; });
        return value.toString();
    }

    private static void blitRegions() {
        var bounds = new vorga.phazeclient.api.system.hud.HudBlitRegions(512, 384);
        for (int i = 0; i < 48; ++i) bounds.add(i * 10, 1, 8, 10, 0);
        var first = bounds.snapshot();
        bounds.begin(512, 384);
        for (int i = 0; i < 48; ++i) bounds.add(i * 10, 1, 8, 10, 0);
        check(first.size() == 48 && bounds.snapshot() == first, "stable physical coverage reuses its immutable union");
        bounds.begin(512, 384);
        bounds.add(0, 1, 8, 10, 0);
        check(bounds.snapshot().size() == 1 && first.size() == 48, "removing panels does not change a published snapshot");
        bounds.begin(6, 5);
        bounds.add(0, 1, 8, 10, 0);
        check(bounds.snapshot().getFirst().width() == 6 && bounds.snapshot().getFirst().height() == 4,
                "a resized framebuffer clips previous physical bounds");
        bounds.begin(6, 5);
        check(bounds.snapshot().isEmpty(), "empty frame cannot replay stale panels");
    }

    private static void snapping() {
        HudSnapManager snap = new HudSnapManager();
        HudFrame frame = new HudFrame(true, 0, 0, true, .01f, 2, 1024, 768, 384, 0L);
        TestPanel panel = new TestPanel(1);
        HudState target = new HudState(panel, 0), moving = new HudState(new TestPanel(2), 1);
        target.width = 80;
        target.height = 40;
        target.x = target.y = 100;
        moving.width = 40;
        moving.height = 20;
        moving.x = 142;
        moving.y = 99;
        List<HudState> targets = List.of(moving, target);
        snap.align(moving, targets, frame);
        check(moving.x == 142 && moving.y == 99, "Ignore unmeasured panels");
        target.valid = true;
        panel.visible = false;
        snap.align(moving, targets, frame);
        check(moving.x == 142 && moving.y == 99, "Ignore disabled panels");
        panel.visible = true;
        snap.align(moving, targets, frame);
        check(moving.x == 140 && moving.y == 100, "Align right and top edges independently");
        moving.x = 121;
        moving.y = 108;
        snap.align(moving, targets, frame);
        check(moving.x == 120 && moving.y == 110, "Align widget centers despite unequal sizes");
        moving.x = 495;
        moving.y = 371;
        snap.align(moving, targets, frame);
        check(moving.x == 492 && moving.y == 374, "Align panel center to screen center in pixels");
    }

    private static void textPanels() {
        check(HudStyle.HUD_TEXT_SIZE == 8 && HudStyle.textPanelY(18) == 5, "Vanilla glyph box centered vertically");
        for (RectHudModule hud : List.of(FpsHud.getInstance(), CpsHud.getInstance(), TpsHud.getInstance(),
                TimeHud.getInstance(), MovementSpeedHud.getInstance(), SprintHud.getInstance(),
                HealthIndicator.getInstance(), TrapTimer.getInstance())) {
            check(hud.textPanelWidth(30) == 56 && hud.textPanelHeight(9) == 18, hud.getName());
            check(RectHudModule.textPanelX(hud.textPanelWidth(30), 30) == 13, "Short text centered");
            check(hud.textPanelWidth(125) == 133 && RectHudModule.textPanelX(133, 125) == 4, "Long text insets");
            hud.panelWidth.setValue(60);
            hud.panelHeight.setValue(22);
            check(hud.textPanelWidth(30) == 60 && hud.textPanelHeight(9) == 22, "User dimensions");
            hud.fixedWidth.setValue(false);
            hud.fixedHeight.setValue(false);
            check(hud.textPanelWidth(30) == 38 && hud.textPanelHeight(9) == 17, "Dynamic panel");
            hud.fixedWidth.reset();
            hud.fixedHeight.reset();
            hud.panelWidth.reset();
            hud.panelHeight.reset();
            hud.background.setValue(false);
            check(hud.textPanelWidth(30) == 30 && hud.textPanelHeight(9) == 9, "Bare text");
            hud.background.reset();
        }
        for (RectHudModule hud : List.of(MemoryHud.getInstance(), ServerAddressHud.getInstance(), DayCounterHud.getInstance())) {
            check(hud.textPanelWidth(20) == 28 && hud.textPanelHeight(9) == 18, hud.getName());
        }
        panelRange(ComboCounterHud.getInstance(), 46, 56, 62);
        panelRange(SessionTimeHud.getInstance(), 60, 80, 120);
        panelRange(ReachHud.getInstance(), 40, 65, 72);
        var cps = CpsHud.getInstance();
        check(cps.formatCounts(5, 3).equals("5 CPS") && !cps.lineColor.isVisible(), "Single CPS count");
        cps.rightClickCps.setValue(true);
        check(cps.lineColor.isVisible() && cps.lineColor.getColor() == 0xFF202020, "CPS line default");
        check(cps.formatCounts(12, 3).equals("12  3 CPS"), "Space for a geometric separator");
        cps.reverseText.setValue(true);
        check(cps.formatCounts(12, 3).equals("CPS 12  3"), "CPS prefix");
        cps.showCpsText.setValue(false);
        check(cps.formatCounts(12, 3).equals("12  3"), "CPS counts alone");
        cps.showCpsText.reset();
        cps.rightClickCps.reset();
        cps.reverseText.reset();
        var reach = ReachHud.getInstance();
        check(reach.formatDistance(2.0).equals("2") && reach.formatDistance(2.1).equals("2.1")
                && reach.formatDistance(2.987).equals("2.99"), "Reach rounds to at most two decimal places");
        check(reach.getFormattedReach().equals("0 blocks") && !reach.highlightColor.isVisible(), "Reach defaults");
        reach.reverseOrder.setValue(true);
        reach.highlightAttackablePlayers.setValue(true);
        check(reach.getFormattedReach().equals("Reach: 0") && reach.highlightColor.isVisible(), "Reach options");
        check(ReachHud.tint(0x80FFFFFF, 0xFF00FF00) == 0x8000FF00
                && ReachHud.tint(0x80FFFFFF, 0x0000FF00) == 0x80FFFFFF, "Reach tint preserves model alpha");
        reach.reverseOrder.reset();
        reach.highlightAttackablePlayers.reset();
        var fps = FpsHud.getInstance();
        fps.setHudPosition(25, 11, 1280, 720);
        check(!fps.followsHudAnchor(), "Saved coordinates override anchors");
        fps.resetHudTransform();
        check(fps.followsHudAnchor(), "Reset restores automatic placement");
        var armor = ArmorHud.getInstance();
        armor.setHudPosition(12, 32, 1280, 720);
        check(!armor.followsHudAnchor(), "Manual equipment placement");
        armor.restoreHudAnchor();
        check(armor.followsHudAnchor(), "Restored equipment placement");
    }

    private static void panelRange(RectHudModule hud, int min, int initial, int max) {
        check(hud.panelWidth.getMin() == min && hud.panelWidth.getMax() == max, hud.getName() + " range");
        check(hud.textPanelWidth(20) == initial && hud.panelWidth.isVisible(), hud.getName() + " default width");
        hud.panelWidth.setValue(max);
        check(hud.textPanelWidth(20) == max && hud.textPanelWidth(max) == max + 8, "Long labels still fit");
        hud.fixedWidth.setValue(false);
        check(!hud.panelWidth.isVisible() && hud.textPanelWidth(20) == 28, "Automatic width");
        hud.fixedWidth.reset();
        hud.panelWidth.reset();
        check(hud.textPanelWidth(20) == initial, "Width reset");
    }

    private static void equipment() {
        var armor = ArmorHud.getInstance();
        boolean originalColorByDurability = armor.colorByDurability.isValue();
        try {
            armor.colorByDurability.setValue(true);
            for (String mode : List.of("Units", "Percent", "None")) {
                armor.durabilityMode.setSelected(mode);
                check(armor.colorForDurability(50, 1000) == armor.lowest.getColor(),
                        "Color uses five percent even when fifty durability units remain");
                check(armor.colorForDurability(90, 100) == armor.highest.getColor()
                                && armor.colorForDurability(900, 1000) == armor.highest.getColor(),
                        "Equal remaining percentages use the same color in every label mode");
            }
        } finally {
            armor.colorByDurability.setValue(originalColorByDurability);
            armor.durabilityMode.reset();
        }
        armor.durabilityMode.setSelected("Percent");
        check(armor.formatDurability(809, 1000).equals("80%"), "Percentage matches color threshold");
        armor.durabilityMode.reset();
        var slots = new EquipmentLayout.Slots();
        slots.include(0, 100);
        slots.include(1, 20);
        slots.include(2, 0);
        armor.horizontal.setValue(true);
        slots.measure(null, armor, 3, 100, false);
        check(slots.width() == 176 && slots.iconX(2, false) == 160, "Only the named item needs the extra width");
        armor.horizontal.reset();
        slots.measure(null, armor, 3, 100, false);
        check(slots.width() == 120 && slots.iconX(2, true) == 104, "Vertical equipment shares one edge");
        check(slots.height() == 48 && slots.iconY(0) == 0, "No extra space without a background");
        armor.background.setValue(true);
        try {
            slots.measure(null, armor, 6, 0, false);
            check(slots.height() == 100 && slots.iconY(0) == 2 && slots.height() - slots.iconY(5) - 16 == 2,
                    "Six slots have equal top and bottom insets");
            check(slots.width() == 20 && slots.iconX(0, false) == 2 && slots.iconX(5, true) == 2,
                    "Unlabelled armor has equal side insets");
            slots.measure(null, armor, 2, 24, true);
            check(slots.width() == 46 && slots.iconX(0, false) == 2 && slots.labelX(0, false, 24) == 20,
                    "Left-side armor keeps the icon and label two pixels from the edges");
            check(slots.iconX(0, true) == 28 && slots.labelX(0, true, 24) == 2,
                    "Right-side armor mirrors the icon and label insets");
            check(slots.height() == 40 && slots.labelY(0) == 2 && slots.iconY(1) == 21,
                    "Two-line labels and icons move together");
            armor.horizontal.setValue(true);
            slots.measure(null, armor, 3, 100, false);
            check(slots.height() == 20 && slots.iconY(0) == 2 && slots.iconY(2) == 2,
                    "Horizontal slots share equal top and bottom insets");
            check(slots.width() == 180 && slots.iconX(0, false) == 2 && slots.iconX(1, false) == 122
                            && slots.iconX(2, false) == 162 && slots.iconX(2, true) == 162,
                    "Horizontal armor adds two pixels at each end, not between slots");
        } finally {
            armor.horizontal.reset();
            armor.background.reset();
        }
        for (String side : List.of("Auto", "Left", "Right", "Top", "Bottom")) {
            for (boolean horizontal : List.of(false, true)) {
                for (boolean rightHalf : List.of(false, true)) {
                    for (int width : new int[]{0, 6, 48, 151}) {
                        var layout = EquipmentLayout.measure(horizontal, side, width, width > 48);
                        for (int i = 0; i < 6; i++) {
                            int x = layout.iconX(i, rightHalf), y = layout.iconY(i);
                            int left = horizontal ? i * layout.cellWidth() : 0;
                            int top = horizontal ? 0 : i * layout.cellHeight();
                            int right = left + layout.cellWidth(), bottom = top + layout.cellHeight();
                            check(x >= left && y >= top && x + 16 <= right && y + 16 <= bottom, "Icon inside cell");
                            if (width == 0) continue;
                            float tx = layout.labelX(i, rightHalf, width), ty = layout.labelY(i);
                            check(tx >= left && ty >= top && tx + width <= right && ty + (layout.twoLines() ? 18 : 9) <= bottom, "Label inside cell");
                            check(tx + width <= x || x + 16 <= tx || ty + 9 <= y || y + 16 <= ty, "Label clears item");
                        }
                    }
                }
            }
        }
    }

    private static void keys() {
        check(KeyLayout.of(18).width() == 56 && KeyLayout.of(18).height() == 66, "Default key grid");
        for (int size = 10; size <= 32; size++) {
            var layout = KeyLayout.of(size);
            for (var a : layout.boxes()) {
                check(a.x() >= 0 && a.y() >= 0 && a.x() + a.width() <= layout.width()
                        && a.y() + a.height() <= layout.height(), "Key in grid");
                for (var b : layout.boxes()) {
                    if (a == b) continue;
                    check(a.x() + a.width() + 1 <= b.x() || b.x() + b.width() + 1 <= a.x()
                            || a.y() + a.height() + 1 <= b.y() || b.y() + b.height() + 1 <= a.y(), "Key gap");
                }
            }
        }
    }

    private static void clicks() {
        HudClicks clicks = new HudClicks();
        clicks.update(true, true, false, false, -4L);
        clicks.update(true, true, true, false, -3L);
        check(clicks.left(false) == 0 && clicks.right() == 0, "held GUI buttons cannot synthesize game clicks");
        clicks.update(false, false, true, false, -2L);
        clicks.update(true, true, true, true, -1L);
        clicks.update(true, true, true, false, 0L);
        check(clicks.left(false) == 1 && clicks.left(true) == 0 && clicks.right() == 1,
                "one edge per hold and cancelled attack filtered only on request");
        clicks.update(false, false, true, false, 1L);
        clicks.update(true, false, true, false, 2L);
        check(clicks.left(false) == 2 && clicks.left(true) == 1, "next attack counted normally");
        clicks.update(true, false, true, false, 1_000_000_000L);
        check(clicks.left(false) == 1 && clicks.left(true) == 1 && clicks.right() == 0, "expire only old clicks");
        clicks.reset();
        check(clicks.left(false) == 0 && clicks.left(true) == 0 && clicks.right() == 0, "clear click history");
    }

    private static void keyAnimations() {
        var keys = KeystrokesHud.getInstance();
        var options = keys.animation;
        check(keys.settings().stream().noneMatch(s -> s.getNameKey().equals("Mode") || s.getNameKey().equals("Key Fade Delay")
                || s instanceof vorga.phazeclient.api.feature.module.setting.implement.GroupSetting), "Single shared grid");
        check(!options.animate.isValue() && !options.animateColor.isValue() && options.type.isSelected("Stacked")
                && options.timer.isSelected("Half") && options.shape.isSelected("Ripple") && options.timing.isSelected("Linear")
                && options.duration.getValue() == .5f && options.shape.getList().size() == 19, "Key effect defaults");
        keys.textShadow.reset();
        keys.borderThickness.reset();
        keys.borderColor.reset();
        check(!keys.textShadow.isValue() && keys.borderThickness.getValue() == 1 && keys.borderColor.getColor() == 0xFFFFFFFF,
                "Reset preserves key label and outline defaults");
        check(options.shape.getList().equals(java.util.List.of("Fill", "Smooth Fill", "Ripple", "Collapse", "Zipper", "Triangulate",
                "Spiral", "Sand", "Circular Fill", "Multi Square Fill", "Head Fill", "Cross Collapse", "Cross Grow",
                "Horizontal Collapse", "Horizontal Grow", "Vertical Collapse", "Vertical Grow", "Diagonal Collapse", "Diagonal Grow")),
                "Effect selector matches key_mask shader IDs");
        var key = new KeyPulse();
        int normal = 0x6F000000, red = 0xFFFF0000;
        check(!key.isAnimating(), "Idle keys can share the cached HUD capture");
        key.advance(true, options, 0);
        check(key.isAnimating(), "The first pressed frame must replace cached keys with a live overlay");
        check(key.isDown() && key.background(options, normal, red) == normal, "Text responds before background");
        key.advance(true, options, 37_500_000L);
        check(key.background(options, normal, red) == 0xB7800000, "Linear ARGB halfway");
        key.advance(true, options, 75_000_000L);
        check(!key.isAnimating(), "A held key can return to the cache when the fade completes");
        check(key.background(options, normal, red) == red && key.count() == 0, "Plain fill after 75 ms");
        key.advance(false, options, 80_000_000L);
        check(key.isAnimating(), "Releasing a cached held key resumes live rendering immediately");
        check(!key.isDown() && key.background(options, normal, red) == red, "Instant text release");
        key.advance(false, options, 155_000_000L);
        check(!key.isAnimating(), "The cached pass can take ownership after a release");
        check(key.background(options, normal, red) == normal, "Plain fade ends");

        options.animate.setValue(true);
        check(options.timer.isVisible() && options.timing.isVisible(), "Stacked settings");
        check(KeyPulse.effectColor(options, 0x80FF0000, 1.5f) == 0x80FF0000, "Pressed color and alpha");
        check(!options.start.isVisible() && !options.middle.isVisible() && !options.end.isVisible(), "Solid color hides palette");
        options.animateColor.setValue(true);
        check(!keys.pressedFill.isVisible() && options.start.isVisible() && options.middle.isVisible() && options.end.isVisible(),
                "Half keeps the full palette editable");
        options.start.setColor(0x40FF0080);
        options.middle.setColor(0xC0FF8000);
        options.end.setColor(0xFF0080FF);
        check(KeyPulse.effectColor(options, red, .5f) == 0x80FF0000, "Shortest hue arc across red");
        check(KeyPulse.effectColor(options, red, 1) == options.middle.getColor()
                && KeyPulse.effectColor(options, red, 2) == options.end.getColor(), "Raw phase color stops");
        for (String curve : options.timing.getList()) {
            options.timing.setSelected(curve);
            var tap = new KeyPulse();
            tap.advance(true, options, 0);
            tap.advance(false, options, 125_000_000L);
            float expected = curve.equals("Ease") ? .1984375f : .15625f;
            check(Math.abs(tap.wave(0).progress(false) - expected) < .00001f && tap.wave(0).phase() == .25f,
                    curve + " quarter cycle geometry and color");
        }
        options.timing.setSelected("Ease In");
        key.advance(true, options, 200_000_000L);
        key.advance(false, options, 260_000_000L);
        key.advance(true, options, 450_000_000L);
        check(key.count() == 2 && key.wave(0).phase() == .5f && key.wave(0).progress(false) == .5f
                && key.wave(1).phase() == 0, "Stacked taps keep independent phases and ease only geometry");
        key.advance(true, options, 700_000_000L);
        check(key.count() == 1 && key.wave(0).phase() == .5f, "Half expires on time while held");
        key.advance(true, options, 950_000_000L);
        check(key.count() == 0 && key.isDown() && !key.isAnimating(), "Holding never retriggers Stacked");
        options.start.setColor(red);
        options.middle.setColor(0xFF00FF00);
        options.end.setColor(0xFF0000FF);
        key = new KeyPulse();
        key.advance(true, options, 0);
        key.advance(false, options, 375_000_000L);
        check(key.isAnimating(), "Released Stacked waves keep animating independently of input");
        check(KeyPulse.effectColor(options, red, key.wave(0).phase()) == 0xFF80FF00, "Half at 75% still approaches green");
        options.timer.setSelected("Complete");
        check(options.end.isVisible(), "Complete uses third stop");
        key = new KeyPulse();
        key.advance(true, options, 0);
        key.advance(true, options, 125_000_000L);
        check(KeyPulse.effectColor(options, red, key.wave(0).phase()) == 0xFFFFFF00, "Complete at 25% passes yellow");
        key.advance(false, options, 250_000_000L);
        check(key.wave(0).phase() == 1 && KeyPulse.effectColor(options, red, key.wave(0).phase()) == 0xFF00FF00,
                "Complete at 50% reaches green");
        key.advance(false, options, 375_000_000L);
        check(KeyPulse.effectColor(options, red, key.wave(0).phase()) == 0xFF00FFFF, "Complete at 75% passes cyan");
        check(key.wave(0).phase() == 1.5f && key.wave(0).progress(false) == .5f, "Return after release");
        key.advance(false, options, 500_000_000L);
        check(key.count() == 0, "Complete uses one duration");

        options.type.setSelected("Synced");
        check(!options.timer.isVisible() && !options.timing.isVisible(), "Synced ignores stacked controls");
        for (String timer : options.timer.getList()) {
            options.timer.setSelected(timer);
            for (String shape : options.shape.getList()) {
                options.shape.setSelected(shape);
                key = new KeyPulse();
                key.advance(true, options, 0);
                var wave = key.wave(0);
                key.advance(false, options, 125_000_000L);
                check(wave.progress(true) == .5f && key.background(options, normal, red) == normal, shape + " overlay only");
                key.advance(true, options, 187_500_000L);
                check(key.count() == 1 && key.wave(0) == wave && wave.progress(true) == .25f, shape + " reverse in place");
                key.advance(true, options, 1_000_000_000L);
                check(wave.phase() == 1 && key.isAnimating(), shape + " keeps a live synced effect at the peak");
                key.advance(false, options, 1_000_000_000L);
                key.advance(false, options, 1_125_000_000L);
                check(wave.phase() == 1.5f && wave.progress(true) == .5f, shape + " synced exit");
                key.advance(false, options, 1_250_000_000L);
                check(key.count() == 0 && !key.isAnimating(), shape + " removed");
            }
        }
        var sand = new KeySand(0);
        sand.update(10_000_000L);
        long first = sand.cells();
        check(first == 8 || first == 16, "Sand starts from the centre");
        sand.update(19_000_000L);
        check(sand.cells() == first, "Sand respects step");
        sand.update(20_000_000L);
        check((sand.cells() >>> 8) == first && Long.bitCount(sand.cells()) == 2, "One grain per step");
        sand.update(500_000_000L);
        check(Long.bitCount(sand.cells()) == 50, "Sand uses elapsed time");
        sand.update(700_000_000L);
        check(sand.cells() == -1L, "Sand settles");
        options.shape.reset();
        options.type.reset();
        options.timer.reset();
        options.timing.reset();
        options.start.reset();
        options.middle.reset();
        options.end.reset();
        options.animateColor.reset();
        options.animate.reset();
    }
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
