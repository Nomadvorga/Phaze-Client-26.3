package vorga.phazeclient.implement.menu;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import org.joml.Matrix4f;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import vorga.phazeclient.api.system.shape.batched.GuiBatch;
import vorga.phazeclient.implement.menu.components.implement.other.CosmeticsViewComponent;
import org.joml.Matrix3x2fStack;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import vorga.phazeclient.api.system.animation.FrameRepaint;
import vorga.phazeclient.api.system.shape.batched.GuiClipState;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/** Exercises refresh decisions and real CPU-side matrix/scissor ownership, with no GPU device. */
public final class MenuFrameCacheChecks {
    private static int checks;

    public static void main(String[] args) throws Exception {
        refreshPolicy();
        invalidationsAreNeverAcknowledgedByFailedOrStaleCaptures();
        liveIslandRestoresAllClipSpaces(false);
        liveIslandRestoresAllClipSpaces(true);
        nativeIntegrationContracts();
        System.out.println("Menu frame cache checks passed: " + checks);
    }

    private static void refreshPolicy() {
        MenuFrameCache.State state = new MenuFrameCache.State();
        long now = 1_000_000_000L;
        check(!state.mayReplay(now, 5, 0), "a cold cache cannot replay");
        state.complete(state.begin(), 5, now, Long.MAX_VALUE, 0, 0, true);
        check(state.mayReplay(now + 1, 5, 0), "unchanged static content replays");
        check(!state.mayReplay(now + 1, 6, 0), "pointer/layout/category key changes redraw");
        check(!state.mayReplay(now + 1, 5, 1), "new published data invalidates an idle snapshot");
        check(state.mayReplay(now + MenuFrameCache.IDLE_REFRESH_NANOS - 1, 5, 0), "idle replay lasts less than 250 ms");
        check(!state.mayReplay(now + MenuFrameCache.IDLE_REFRESH_NANOS, 5, 0), "the exact idle refresh boundary redraws");
        state.complete(state.begin(), 5, now, now + 30, 0, 0, true);
        check(state.mayReplay(now + 29, 5, 0) && !state.mayReplay(now + 30, 5, 0), "caret/animation deadlines shorten idle refresh");
        state.complete(state.begin(), 5, now, Long.MIN_VALUE, 0, 0, true);
        check(!state.mayReplay(now + 1, 5, 0), "active animations redraw on the next frame");
        state.invalidate(now);
        state.complete(state.begin(), 5, now, Long.MAX_VALUE, 0, 0, true);
        check(!state.mayReplay(now + MenuFrameCache.INPUT_SETTLE_NANOS - 1, 5, 0), "input keeps rendering through the settling interval");
        check(state.mayReplay(now + MenuFrameCache.INPUT_SETTLE_NANOS, 5, 0), "the settled input frame can replay again");
        long wrap = Long.MAX_VALUE - 100;
        state.complete(state.begin(), 5, wrap, Long.MAX_VALUE, 0, 0, true);
        check(state.mayReplay(wrap + 200, 5, 0), "normal nanoTime wrap does not break idle replay");
        check(!state.mayReplay(wrap + MenuFrameCache.IDLE_REFRESH_NANOS, 5, 0), "nanoTime wrap still expires at the deadline");
    }

    private static void invalidationsAreNeverAcknowledgedByFailedOrStaleCaptures() {
        MenuFrameCache.State state = new MenuFrameCache.State();
        long now = 1_000_000_000L, token = state.begin();
        state.complete(token, 1, now, Long.MAX_VALUE, 1, 1, false);
        check(!state.mayReplay(now + 1, 1, 1), "failed/partial layer captures remain invalid");
        token = state.begin();
        state.invalidate(now);
        state.complete(token, 1, now, Long.MAX_VALUE, 1, 1, true);
        check(!state.mayReplay(now + MenuFrameCache.INPUT_SETTLE_NANOS, 1, 1), "input during capture cannot be overwritten by capture completion");
        token = state.begin();
        state.complete(token, 1, now, Long.MAX_VALUE, 1, 2, true);
        check(!state.mayReplay(now + MenuFrameCache.INPUT_SETTLE_NANOS, 1, 2), "data arriving during capture requires another extraction");
        token = state.begin();
        state.release();
        state.complete(token, 1, now, Long.MAX_VALUE, 1, 1, true);
        check(!state.mayReplay(now + 1, 1, 1), "screen removal/reload during capture cannot resurrect released content");
        long version = FrameRepaint.version();
        state.complete(state.begin(), 1, now, Long.MAX_VALUE, version, version, true);
        MenuFrameCache.onResourcesReloaded();
        check(!state.mayReplay(now + 1, 1, FrameRepaint.version()), "resource reload invalidates previously captured pixels");
        state.begin();
        check(!state.mayReplay(now + 1, 1, version), "an exception before completion leaves the old frame invalid");
        long discarded = state.begin();
        check(!state.mayReplay(now + 1, 1, version), "extraction without execution cannot publish a frame");
        state.complete(state.begin(), 2, now, Long.MAX_VALUE, version, version, true);
        state.complete(discarded, 1, now, Long.MAX_VALUE, version, version, true);
        check(state.mayReplay(now + 1, 2, version), "a late deferred command cannot replace a newer capture");
        check(FrameRepaint.blinkDeadline(500, 1000, 44) == 500_000_044L, "caret wakes at the next edge");
    }

    private static void liveIslandRestoresAllClipSpaces(boolean throwing) throws Exception {
        PhazeGraphics context = context();
        context.pose().translate(7, 11, 13);
        context.pose().scale(0.75F, 0.75F, 1);
        Matrix4f original = new Matrix4f(context.pose().last().pose());
        ScreenRectangle outer = new ScreenRectangle(0, 0, 500, 300);
        context.vanilla().scissorStack.push(outer);
        GuiClipState.onBox(1, 2, 490, 280);
        GuiClipState.onEnable();
        MenuFrameCache.Clip originalClip = MenuFrameCache.Clip.current(context);
        ScreenRectangle inner = new ScreenRectangle(20, 30, 100, 80);
        MenuFrameCache.Clip islandClip = new MenuFrameCache.Clip(true, 4, 5, 60, 70, List.of(inner));
        Matrix4f islandMatrix = new Matrix4f().translate(40, 50, 900).scale(1.5F);
        FrameRepaint.reset(); FrameRepaint.at(1234);
        long version = FrameRepaint.version();
        IllegalStateException expected = new IllegalStateException("fixture island failure");
        MenuFrameCache.Island island = new MenuFrameCache.Island(live -> {
            check(live.pose().last().pose().equals(islandMatrix), "island receives the captured transform exactly once");
            check(live.vanilla().pose().m20() == 40 && live.vanilla().pose().m21() == 50, "vanilla sees the same pose");
            check(live.vanilla().scissorStack.peek().equals(inner), "native GUI elements receive the captured parent clip");
            check(GuiClipState.isEnabled() && GuiClipState.boxX() == 4 && GuiClipState.boxY() == 5, "the mod receives the island clip");
            live.vanilla().scissorStack.push(new ScreenRectangle(25, 35, 5, 5));
            GuiClipState.onDisable();
            FrameRepaint.now();
            FrameRepaint.invalidate();
            if (throwing) throw expected;
        }, islandMatrix, islandClip);
        try {
            island.run(context);
            check(!throwing, "normal island completed");
        } catch (IllegalStateException failure) {
            check(throwing && failure == expected, "the original live-island failure propagates");
        }
        check(context.pose().last().pose().equals(original) && originalClip.matches(context),
                "normal and exceptional exits restore the full pose and both scissor spaces");
        check(context.vanilla().scissorStack.peek().equals(outer) && context.vanilla().scissorStack.stack.size() == 1,
                "the island leaves the caller's native clip stack balanced");
        check(FrameRepaint.deadline() == 1234 && FrameRepaint.version() == version + 1,
                "live animation is isolated while external data invalidation survives");
        GuiClipState.onDisable(); FrameRepaint.reset();
    }

    private static void nativeIntegrationContracts() throws Exception {
        ClassNode cache = read(MenuFrameCache.class);
        List<String> render = calls(method(cache, "render"));
        check(render.containsAll(List.of("mayReplay", "matches", "version", "replay")),
                "replay checks deadline, key, target and publication version");
        check(render.contains("drawCached") && render.indexOf("submit") > render.indexOf("drawCached") && !render.contains("complete"),
                "capture acknowledgement is queued after the final blit");
        check(cache.methods.stream().anyMatch(m -> m.name.startsWith("lambda$render$") && calls(m).contains("complete")),
                "execution of the deferred command publishes the frame");
        check(calls(method(read(GuiBatch.class), "onResourcesReloaded")).contains("onResourcesReloaded"),
                "the existing shader reload path invalidates captured pixels");
        check(calls(method(cache, "canCapture")).containsAll(List.of("capturing", "isFlushing", "ownsRecording",
                        "getWidth", "getHeight", "getColorTextureView")), "only the main deferred recording is eligible");
        List<String> target = calls(method(read(nested("FrameTarget")), "matches"));
        check(target.containsAll(List.of("mainRenderTarget", "getColorTextureView", "getDepthTextureView",
                        "getWidth", "getHeight", "getGuiScaledWidth", "getGuiScaledHeight", "getGuiScale", "equals", "matches")),
                "replay checks attachments, physical and GUI sizes, scale, transform and clip");
        List<String> open = calls(method(cache, "openCapture"));
        check(open.contains("flush") && open.indexOf("flush") < open.indexOf("resize")
                        && open.indexOf("resize") < open.indexOf("beginWindowCapture"), "flush before changing targets");
        check(calls(method(cache, "closeCapture")).containsAll(List.of("flush", "discardPending", "endCapture")),
                "partial captures discard pending primitives");
        check(method(cache, "release").tryCatchBlocks.stream().anyMatch(block -> block.type == null),
                "capture-close failure cannot skip layer disposal");
        check(calls(method(cache, "replay")).equals(List.of("drawCached", "run", "drawCached")),
                "warm replay retains under/live-island/over ordering");
        check(calls(method(read(CosmeticsViewComponent.class), "renderPreview")).contains("island"),
                "the actual cosmetics preview is live");
        ClassNode menu = read(MenuScreen.class);
        for (String input : new String[]{"openGui", "mouseClicked", "mouseReleased", "mouseDragged", "mouseScrolled", "keyPressed", "keyReleased", "charTyped"}) {
            check(calls(method(menu, input)).getFirst().equals("invalidateFrame"), "every input invalidates before early returns: " + input);
        }
        List<String> cacheable = calls(method(menu, "isFrameCacheable"));
        check(cacheable.contains("getWindows") && cacheable.stream().filter("isOpen"::equals).count() == 2
                        && cacheable.contains("nanoTime"), "windows and modal fades bypass caching");
        check(calls(method(menu, "prewarmCategory")).containsAll(List.of("extractRenderState", "nextStratum")),
                "category warmup still extracts a separate stratum");
        List<String> removed = calls(method(menu, "removed"));
        check(removed.contains("closeCosmeticsView") && removed.contains("release"), "screen removal preserves cosmetics cleanup and releases cache layers");
        check(calls(method(menu, "frameCacheKey")).containsAll(List.of("messagesVersion", "getStatusChangedAt", "getConversations")),
                "stationary-pointer message updates and action errors enter the frame key");
        List<Class<?>> types = new ArrayList<>(List.of(MenuFrameCache.class));
        types.addAll(List.of(MenuFrameCache.class.getDeclaredClasses()));
        for (Class<?> type : types) {
            boolean nativeSafe = true;
            for (MethodNode method : read(type).methods) {
                for (AbstractInsnNode instruction : method.instructions) {
                    if (instruction instanceof MethodInsnNode call) {
                        nativeSafe &= !call.owner.startsWith("org/lwjgl/opengl/") && !call.owner.startsWith("org/lwjgl/glfw/");
                    }
                }
            }
            check(nativeSafe, "cache does not query raw GL state or bypass cursor ownership: " + type.getSimpleName());
        }
    }

    private static Class<?> nested(String simpleName) {
        for (Class<?> type : MenuFrameCache.class.getDeclaredClasses()) {
            if (type.getSimpleName().equals(simpleName)) return type;
        }
        throw new AssertionError("Missing menu cache helper: " + simpleName);
    }

    private static PhazeGraphics context() throws Exception {
        // Avoid the extractor constructor, which requires a running client and sprite atlas.
        Class<?> unsafeType = Class.forName("sun.misc.Unsafe");
        Field unsafe = unsafeType.getDeclaredField("theUnsafe"); unsafe.setAccessible(true);
        GuiGraphicsExtractor extractor = (GuiGraphicsExtractor) unsafeType.getMethod("allocateInstance", Class.class)
                .invoke(unsafe.get(null), GuiGraphicsExtractor.class);
        for (Field field : GuiGraphicsExtractor.class.getDeclaredFields()) {
            if (field.getType() == Matrix3x2fStack.class) {
                field.setAccessible(true);
                field.set(extractor, new Matrix3x2fStack(16));
            } else if (field.getName().equals("scissorStack")) {
                var constructor = field.getType().getDeclaredConstructor(net.minecraft.client.gui.navigation.ScreenRectangle.class);
                constructor.setAccessible(true);
                field.setAccessible(true);
                field.set(extractor, constructor.newInstance(new net.minecraft.client.gui.navigation.ScreenRectangle(0, 0, 1920, 1080)));
            }
        }
        return PhazeGraphics.of(extractor);
    }

    private static ClassNode read(Class<?> type) throws Exception {
        ClassNode node = new ClassNode();
        try (InputStream input = type.getResourceAsStream("/" + type.getName().replace('.', '/') + ".class")) {
            if (input == null) throw new AssertionError("Missing bytecode for " + type.getName());
            new ClassReader(input).accept(node, 0);
        }
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(value -> value.name.equals(name)).findFirst().orElseThrow();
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
}
