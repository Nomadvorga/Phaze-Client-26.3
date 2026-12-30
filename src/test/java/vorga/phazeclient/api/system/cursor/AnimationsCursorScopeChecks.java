package vorga.phazeclient.api.system.cursor;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public final class AnimationsCursorScopeChecks {
    private static final String CURSOR = "vorga/phazeclient/api/system/cursor/CursorManager";
    private static final String MENU = "vorga/phazeclient/implement/menu/";
    private static final String ANIMATIONS = "vorga/phazeclient/implement/features/modules/graphics/Animations";
    private static int checks;

    public static void main(String[] args) throws Exception {
        nativeBackendContracts();
        strictScreenOwnership();
        nativeCursorSubmission();
        cachedCursorReplay();
        dragAndScrollLifecycle();
        screenTransitions();
        System.out.println("Animations cursor scope checks passed: " + checks);
    }

    private static void nativeBackendContracts() throws Exception {
        ClassNode manager=readClass(CURSOR);
        check(manager.methods.stream().flatMap(m->calls(m).stream()).noneMatch(c->c.owner.equals(ANIMATIONS)),"cursor lifecycle has no removed Animations gate");
        check(manager.methods.stream().anyMatch(m->m.name.equals("beginFrame") && m.desc.contains("Screen;")),"screen-scoped acquisition contract");
        check(manager.methods.stream().anyMatch(m->m.name.equals("endFrame") && m.desc.contains("PhazeGraphics;")),"native cursor submission contract");
        check(manager.methods.stream().flatMap(m->calls(m).stream()).anyMatch(c->c.name.equals("requestCursor")),"RenderPearl GUI extraction supplies native cursor");
        check(manager.methods.stream().flatMap(m->calls(m).stream()).noneMatch(c->c.owner.equals("org/lwjgl/glfw/GLFW")),"SDL backend contains no GLFW calls");
    }

    private static void strictScreenOwnership() throws Exception {
        Harness cursor = new Harness();
        for (TestScreen screen : new TestScreen[]{new TestMenu(), new TestMainMenu(), new TestItemPicker()}) {
            check(cursor.owns(screen), "custom root is whitelisted: " + screen.getClass().getSimpleName());
        }
        for (TestScreen screen : new TestScreen[]{null, new TestScreen(), new TestChat(), new TestInventory(),
                new TestOtherMod(), new TestOtherPhazeScreen(), new TestDerivedMenu()}) {
            check(!cursor.owns(screen), "unlisted/derived screen is native-owned: " + screen);
            TestClient.INSTANCE.currentScreen = screen;
            TestContext context = new TestContext(TestCursor.CROSSHAIR);
            cursor.call("beginFrame", screen);
            cursor.call("requestBeam");
            cursor.call("beginDrag", cursor.shape("MOVE"));
            cursor.call("notifyScroll", 1.0, 1.0);
            cursor.call("endFrame", screen, context);
            check(context.submissions == 0 && context.cursor == TestCursor.CROSSHAIR,
                    "custom requests never alter native/unlisted screen cursor");
            check(cursor.field("owner").get(null) == null, "excluded screens cannot acquire ownership");
        }
    }

    private static void nativeCursorSubmission() throws Exception {
        Harness cursor = new Harness();
        TestMenu screen = new TestMenu();
        TestClient.INSTANCE.currentScreen = screen;
        TestContext nativeWidget = new TestContext(TestCursor.IBEAM);
        cursor.call("beginFrame", screen);
        cursor.call("endFrame", screen, nativeWidget);
        check(nativeWidget.submissions == 0 && nativeWidget.cursor == TestCursor.IBEAM,
                "no custom hit preserves the native widget's cursor choice");
        for (Map.Entry<String, TestCursor> request : Map.of(
                "requestHand", TestCursor.POINTING_HAND, "requestBeam", TestCursor.IBEAM,
                "requestNotAllowed", TestCursor.NOT_ALLOWED, "requestMove", TestCursor.RESIZE_ALL,
                "requestHorizontalResize", TestCursor.RESIZE_EW, "requestVerticalResize", TestCursor.RESIZE_NS).entrySet()) {
            TestContext context = new TestContext(TestCursor.ARROW);
            cursor.call("beginFrame", screen);
            cursor.call(request.getKey());
            check(context.submissions == 0, "requests do not write the OS cursor during hit testing");
            cursor.call("endFrame", screen, context);
            check(context.cursor == request.getValue() && context.submissions == 1, "native cursor mapping: " + request.getKey());
            cursor.call("endFrame", screen, context);
            check(context.submissions == 1, "a frame submits at most once");
        }
        TestContext context = new TestContext(TestCursor.ARROW);
        cursor.call("beginFrame", screen);
        for (String request : List.of("requestHand", "requestNotAllowed", "requestBeam", "requestHand", "requestMove")) cursor.call(request);
        cursor.call("endFrame", screen, context);
        check(context.cursor == TestCursor.IBEAM, "beam wins overlapping custom hover priorities");
        cursor.call("requestHand");
        check(cursor.field("requestedShape").getInt(null) == cursor.shape("BEAM"), "requests outside render frames are ignored");
    }

    private static void dragAndScrollLifecycle() throws Exception {
        Harness cursor = new Harness();
        TestMenu screen = new TestMenu();
        TestClient.INSTANCE.currentScreen = screen;
        cursor.call("beginFrame", screen);
        cursor.call("beginDrag", cursor.shape("HRESIZE"));
        for (int frame = 0; frame < 20; frame++) {
            TestContext context = new TestContext(TestCursor.ARROW);
            cursor.call("beginFrame", screen);
            cursor.call("requestBeam");
            cursor.call("endFrame", screen, context);
            check(context.cursor == TestCursor.RESIZE_EW, "stationary custom slider drag remains pinned, frame=" + frame);
        }
        cursor.call("endDrag");
        TestContext hover = new TestContext(TestCursor.ARROW);
        cursor.call("beginFrame", screen);
        cursor.call("requestHand");
        cursor.call("endFrame", screen, hover);
        check(hover.cursor == TestCursor.POINTING_HAND, "release restores hover on the next native frame");
        for (double[] delta : new double[][]{{0, 1}, {1, 0}, {1, -2}, {-2, 1}}) {
            cursor.call("notifyScroll", delta[0], delta[1]);
            cursor.field("scrollOverrideUntilNanos").setLong(null, Long.MAX_VALUE);
            TestContext context = new TestContext(TestCursor.ARROW);
            cursor.call("beginFrame", screen);
            cursor.call("requestBeam");
            cursor.call("endFrame", screen, context);
            check(context.cursor == (Math.abs(delta[1]) >= Math.abs(delta[0]) ? TestCursor.RESIZE_NS : TestCursor.RESIZE_EW),
                    "scroll override follows the dominant axis");
        }
        cursor.field("scrollOverrideUntilNanos").setLong(null, 0L);
        TestContext expired = new TestContext(TestCursor.ARROW);
        cursor.call("beginFrame", screen);
        cursor.call("requestBeam");
        cursor.call("endFrame", screen, expired);
        check(expired.cursor == TestCursor.IBEAM && cursor.field("scrollOverrideShape").getInt(null) == 0,
                "expired scroll returns to hover and forgets its shape");
        cursor.call("notifyScroll", 0.0, 0.0);
        check(cursor.field("scrollOverrideShape").getInt(null) == 0, "zero scroll never arms a cursor override");
    }

    private static void cachedCursorReplay() throws Exception {
        Harness cursor = new Harness();
        TestMenu screen = new TestMenu();
        TestClient.INSTANCE.currentScreen = screen;
        cursor.call("beginFrame", screen);
        cursor.call("requestHand");
        int cachedShape = (int) cursor.call("requestedShape");
        int cachedPriority = (int) cursor.call("requestedPriority");
        check(cachedShape == cursor.shape("HAND") && cachedPriority == 1, "cache captures the real hover request and priority");
        cursor.call("endFrame", screen, new TestContext(TestCursor.ARROW));
        for (int frame = 0; frame < 5; frame++) {
            TestContext context = new TestContext(TestCursor.ARROW);
            cursor.call("beginFrame", screen);
            cursor.call("replayRequest", cachedShape, cachedPriority);
            cursor.call("endFrame", screen, context);
            check(context.cursor == TestCursor.POINTING_HAND, "cached drawing preserves its custom hand request, frame=" + frame);
        }
        cursor.call("beginDrag", cursor.shape("HRESIZE"));
        TestContext dragging = new TestContext(TestCursor.ARROW);
        cursor.call("beginFrame", screen);
        cursor.call("replayRequest", cachedShape, cachedPriority);
        cursor.call("endFrame", screen, dragging);
        check(dragging.cursor == TestCursor.RESIZE_EW, "live drag overrides cached hover without freezing the cursor");
        cursor.call("endDrag");
        TestContext released = new TestContext(TestCursor.ARROW);
        cursor.call("beginFrame", screen);
        cursor.call("replayRequest", cachedShape, cachedPriority);
        cursor.call("endFrame", screen, released);
        check(released.cursor == TestCursor.POINTING_HAND, "release restores cached hover without waiting for repaint");
        TestContext empty = new TestContext(TestCursor.CROSSHAIR);
        cursor.call("beginFrame", screen);
        cursor.call("replayRequest", cursor.shape("ARROW"), 0);
        cursor.call("endFrame", screen, empty);
        check(empty.submissions == 0, "a cached empty request cannot overwrite a native widget's cursor");
        TestContext beam = new TestContext(TestCursor.ARROW);
        cursor.call("beginFrame", screen);
        cursor.call("requestBeam");
        cursor.call("replayRequest", cursor.shape("HAND"), 5);
        cursor.call("endFrame", screen, beam);
        check(beam.cursor == TestCursor.IBEAM, "cached equal-priority requests cannot displace a live I-beam");
        cursor.call("beginFrame", screen);
        TestClient.INSTANCE.currentScreen = new TestChat();
        cursor.call("replayRequest", cachedShape, cachedPriority);
        check(cursor.field("owner").get(null) == null && cursor.field("requestedPriority").getInt(null) == 0,
                "cached replay clears stale ownership instead of acquiring a native screen's cursor");
        TestContext chat = new TestContext(TestCursor.IBEAM);
        cursor.call("endFrame", screen, chat);
        check(chat.submissions == 0, "cached custom drawing never submits a cursor after a native screen transition");
    }

    private static void screenTransitions() throws Exception {
        Harness cursor = new Harness();
        TestMenu previous = new TestMenu();
        TestClient.INSTANCE.currentScreen = previous;
        cursor.call("beginFrame", previous);
        cursor.call("beginDrag", cursor.shape("HRESIZE"));
        cursor.call("notifyScroll", 0.0, 1.0);
        TestClient.INSTANCE.currentScreen = new TestChat();
        TestContext context = new TestContext(TestCursor.IBEAM);
        cursor.call("endFrame", previous, context);
        check(context.submissions == 0 && context.cursor == TestCursor.IBEAM, "a screen swap during rendering cannot overwrite chat's native cursor");
        check(cursor.field("dragOverrideShape").getInt(null) == 0 && cursor.field("scrollOverrideShape").getInt(null) == 0,
                "screen swap clears both custom drag and scroll state");
        TestMainMenu next = new TestMainMenu();
        TestClient.INSTANCE.currentScreen = next;
        cursor.call("beginFrame", next);
        cursor.call("requestHand");
        cursor.call("endFrame", next, context);
        check(context.cursor == TestCursor.POINTING_HAND, "a different custom root starts without stale overrides");
        cursor.call("reset");
        int submissions = context.submissions;
        cursor.call("endFrame", next, context);
        check(context.submissions == submissions && cursor.field("owner").get(null) == null,
                "screen removal forgets state without writing to the OS or a later screen");
        cursor.call("beginFrame", previous);
        check(cursor.field("owner").get(null) == null, "offscreen custom-root rendering cannot acquire the active cursor");
    }

    private static ClassNode readClass(String name) throws Exception {
        try (InputStream stream = AnimationsCursorScopeChecks.class.getClassLoader().getResourceAsStream(name + ".class")) {
            if (stream == null) throw new AssertionError("Missing compiled class: " + name);
            ClassNode node = new ClassNode();
            new ClassReader(stream).accept(node, 0);
            return node;
        }
    }

    private static MethodNode method(ClassNode owner, String name) {
        return owner.methods.stream().filter(method -> method.name.equals(name)).findFirst().orElseThrow();
    }

    private static List<MethodInsnNode> calls(MethodNode method) {
        return Arrays.stream(method.instructions.toArray()).filter(item -> item instanceof MethodInsnNode)
                .map(item -> (MethodInsnNode) item).toList();
    }

    private static String name(Class<?> type) { return type.getName().replace('.', '/'); }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private static final class Harness {
        private final Class<?> type;

        Harness() throws Exception {
            Map<String,String> replacements=Map.ofEntries(
                Map.entry("net/minecraft/client/gui/GuiGraphicsExtractor",name(TestContext.class)),
                Map.entry("net/minecraft/client/Minecraft",name(TestClient.class)),Map.entry("vorga/phazeclient/api/system/gfx/PhazeGraphics",name(TestContext.class)),
                Map.entry("net/minecraft/client/gui/screens/Screen",name(TestScreen.class)),Map.entry("com/mojang/blaze3d/platform/cursor/CursorType",name(TestCursor.class)),
                Map.entry("com/mojang/blaze3d/platform/cursor/CursorTypes",name(TestCursors.class)),
                Map.entry(MENU+"MenuScreen",name(TestMenu.class)),Map.entry(MENU+"MainMenuScreen",name(TestMainMenu.class)),
                Map.entry(MENU+"ItemPickerScreen",name(TestItemPicker.class)));
            ClassNode node=readClass(CURSOR);
            // Native accessors require a live client; replace that boundary with the simulated current screen.
            MethodNode current=method(node,"currentScreen");current.instructions.clear();current.tryCatchBlocks.clear();
            current.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC,name(TestClient.class),"INSTANCE","L"+name(TestClient.class)+";");
            current.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD,name(TestClient.class),"currentScreen","L"+name(TestScreen.class)+";");
            current.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
            MethodNode apply=method(node,"applyShape");apply.instructions.clear();apply.tryCatchBlocks.clear();
            apply.visitVarInsn(org.objectweb.asm.Opcodes.ILOAD,0);
            apply.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC,name(TestSink.class),"apply","(I)V",false);
            apply.visitInsn(org.objectweb.asm.Opcodes.RETURN);
            for(MethodNode m:node.methods) if(m.name.equals("endFrame") && m.desc.equals("(Lnet/minecraft/client/gui/screens/Screen;Lvorga/phazeclient/api/system/gfx/PhazeGraphics;)V")) {
                var prefix=new org.objectweb.asm.tree.InsnList();
                prefix.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ALOAD,1));
                prefix.add(new org.objectweb.asm.tree.FieldInsnNode(org.objectweb.asm.Opcodes.PUTSTATIC,name(TestSink.class),"context","L"+name(TestContext.class)+";"));
                m.instructions.insert(prefix);
            }
            node.methods.removeIf(m -> m.name.equals("endFrame") && m.desc.contains("GuiGraphicsExtractor;"));
            ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS|ClassWriter.COMPUTE_FRAMES);
            node.accept(new ClassRemapper(writer,new SimpleRemapper(replacements)));
            type = new OfflineClasses().define(writer.toByteArray());
            call("reset");
        }

        boolean owns(TestScreen screen) throws Exception { return (boolean) call("ownsCursor", screen); }
        int shape(String name) throws Exception { return type.getField("SHAPE_" + name).getInt(null); }
        Object call(String name, Object... args) throws Exception {
            Method method = Arrays.stream(type.getMethods()).filter(item -> item.getName().equals(name) && item.getParameterCount()==args.length).findFirst().orElseThrow();
            return method.invoke(null, args);
        }
        Field field(String name) throws Exception {
            Field field = type.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        }
    }

    private static final class OfflineClasses extends ClassLoader {
        OfflineClasses() { super(AnimationsCursorScopeChecks.class.getClassLoader()); }
        Class<?> define(byte[] bytes) { return defineClass(null, bytes, 0, bytes.length); }
    }

    public static class TestScreen {}
    public static class TestMenu extends TestScreen {}
    public static final class TestMainMenu extends TestScreen {}
    public static final class TestItemPicker extends TestScreen {}
    public static final class TestDerivedMenu extends TestMenu {}
    public static final class TestChat extends TestScreen {}
    public static final class TestInventory extends TestScreen {}
    public static final class TestOtherMod extends TestScreen {}
    public static final class TestOtherPhazeScreen extends TestScreen {}
    public enum TestCursor { ARROW, IBEAM, CROSSHAIR, POINTING_HAND, RESIZE_NS, RESIZE_EW, RESIZE_ALL, NOT_ALLOWED; public static final TestCursor DEFAULT=ARROW; }
    public static final class TestCursors {
        public static final TestCursor ARROW = TestCursor.ARROW, IBEAM = TestCursor.IBEAM,
                POINTING_HAND = TestCursor.POINTING_HAND, RESIZE_NS = TestCursor.RESIZE_NS,
                RESIZE_EW = TestCursor.RESIZE_EW, RESIZE_ALL = TestCursor.RESIZE_ALL, NOT_ALLOWED = TestCursor.NOT_ALLOWED;
    }
    public static final class TestContext {
        TestCursor cursor;
        int submissions;
        TestContext(TestCursor initial) { cursor = initial; }
        public TestContext vanilla() { return this; }
        public void requestCursor(TestCursor cursor) { setCursor(cursor); }
        public void setCursor(TestCursor cursor) { this.cursor = cursor; submissions++; }
    }
    public static final class TestSink {
        public static TestContext context;
        public static void apply(int shape) {
            TestCursor cursor=switch(shape) {
                case 0x36004 -> TestCursor.POINTING_HAND;case 0x36002 -> TestCursor.IBEAM;
                case 0x3600A -> TestCursor.NOT_ALLOWED;case 0x36009 -> TestCursor.RESIZE_ALL;
                case 0x36006 -> TestCursor.RESIZE_NS;case 0x36005 -> TestCursor.RESIZE_EW;
                default -> TestCursor.ARROW;
            };
            if(context!=null) context.setCursor(cursor);
        }
    }
    public static final class TestClient {
        public static final TestClient INSTANCE = new TestClient();
        public TestScreen currentScreen;
        public static TestClient getInstance() { return INSTANCE; }
    }
}
