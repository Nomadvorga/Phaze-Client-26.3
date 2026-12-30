package vorga.phazeclient.implement.menu;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import org.joml.Matrix4f;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import vorga.phazeclient.core.ReloadSteps;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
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

public final class MenuFrameCacheChecks {
    private static int checks;

    public static void main(String[] args) throws Exception {
        dragCoordinates();
        refreshPolicy();
        invalidationsAreNeverAcknowledgedByFailedOrStaleCaptures();
        liveIslandRestoresAllClipSpaces(false);
        liveIslandRestoresAllClipSpaces(true);
        cleanupFailuresPreserveDrawAndRestoreState();
        nativeIntegrationContracts();
        messengerChangesOnlyInvalidateVisiblePixels();
        System.out.println("Menu frame cache checks passed: " + checks);
    }

    private static void dragCoordinates() {
        MenuDrag drag = new MenuDrag();
        for (float zoom : new float[]{0.9f, 1f, 1.5f}) {
            for (float scale : new float[]{.75f, 1f, 1.25f, 2f}) {
                double startX = 223.125 * scale, startY = 201.75 * scale;
                drag.begin(150, 160, startX, startY, scale);
                check(drag.x(startX, scale, 400, 1000, zoom) == 150, "no initial rounding jump");
                int single = drag.x(startX + 41 * scale, scale, 400, 1000, zoom);
                check(single == 191, "cursor keeps up with zoomed header");
                for (int i = 1; i <= 41; i++) {
                    check(drag.x(startX + i * scale, scale, 400, 1000, zoom) == 150 + i, "independent of event count");
                    check(drag.y(startY - i * scale, scale, 200, 800, zoom) == 160 - i, "independent Y axis");
                }
                check(drag.x(startX + 147 * scale, scale, 400, 1000, zoom) == 300, "snap at radius");
                check(drag.x(startX + 146 * scale, scale, 400, 1000, zoom) == 296, "outside radius");
                int inset = zoom > 1 ? 100 : 0;
                check(drag.x(-10000, scale, 400, 1000, zoom) == inset, "clamp left");
                check(drag.x(10000, scale, 400, 1000, zoom) == 600 - inset, "clamp right");
            }
        }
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

    private static void invalidationsAreNeverAcknowledgedByFailedOrStaleCaptures() throws Exception {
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
        var blink = FrameRepaint.class.getDeclaredMethod("blinkDeadline", long.class, long.class, long.class);
        blink.setAccessible(true);
        check((long) blink.invoke(null, 500L, 1000L, 44L) == 500_000_044L, "caret wakes at the next edge");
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

    private static void cleanupFailuresPreserveDrawAndRestoreState() throws Exception {
        IllegalStateException draw = new IllegalStateException("draw"), discard = new IllegalStateException("discard"),
                restore = new IllegalStateException("restore clip");
        PhazeGraphics context = context();
        Matrix4f original = new Matrix4f(context.pose().last().pose());
        MenuFrameCache.Clip clip = MenuFrameCache.Clip.current(context);
        MenuFrameCache.Island island = new MenuFrameCache.Island(live -> { FrameRepaint.now(); throw draw; }, new Matrix4f(), clip);
        FrameRepaint.reset(); FrameRepaint.at(9876);
        int[] applied = {0};
        try {
            island.run(context, value -> { if (++applied[0] == 2) throw restore; value.apply(context); }, () -> {}, () -> { throw discard; });
            throw new AssertionError("draw failure was swallowed");
        } catch (IllegalStateException failure) {
            check(failure == draw && java.util.Arrays.equals(failure.getSuppressed(), new Throwable[]{discard, restore}),
                    "draw failure remains primary while discard and restoration failures are suppressed");
        }
        check(context.pose().last().pose().equals(original), "pose is balanced despite cleanup failures");
        check(FrameRepaint.deadline() == 9876, "repaint deadline restores even when clip restoration fails");
        FrameRepaint.reset();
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
        registeredResourceReloadInvalidatesCapturedPixels();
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
        check(calls(method(read(Class.forName("vorga.phazeclient.implement.menu.components.implement.other.CosmeticPlayerPreview", false, MenuFrameCacheChecks.class.getClassLoader())), "renderPreview")).contains("island"),
                "the actual cosmetics preview is live");
        ClassNode menu = read(MenuScreen.class);
        for (String input : new String[]{"openGui", "mouseClicked", "mouseReleased", "mouseDragged", "mouseScrolled", "keyPressed", "keyReleased", "charTyped"}) {
            check(calls(method(menu, input)).getFirst().equals("invalidateFrame"), "every input invalidates before early returns: " + input);
        }
        List<String> cacheable = calls(method(menu, "isFrameCacheable"));
        check(cacheable.contains("hasVisibleWindows") && cacheable.stream().filter("shouldRender"::equals).count() == 2,
                "windows, config sharing and waypoint editor fades bypass caching");
        check(calls(method(menu, "prewarmCategory")).containsAll(List.of("render", "nextStratum")),
                "category warmup still extracts a separate stratum");
        List<String> removed = calls(method(menu, "removed"));
        check(removed.contains("closeCosmeticsView") && removed.contains("release"), "screen removal preserves cosmetics cleanup and releases cache layers");
        var messengerKeyCalls = new ArrayList<>(calls(method(menu, "frameCacheKey")));
        messengerKeyCalls.addAll(calls(method(menu, "messengerFrameCacheKey")));
        check(messengerKeyCalls.containsAll(List.of("messagesVersion", "getStatusChangedAt", "getConversations")),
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

    private static void registeredResourceReloadInvalidatesCapturedPixels() throws Exception {
        ClassLoader loader = MenuFrameCacheChecks.class.getClassLoader();
        ClassNode client = read(Class.forName("vorga.phazeclient.core.client.ClientMain", false, loader));
        ClassNode listener = null;
        String constructedListener = null;
        for (AbstractInsnNode instruction : method(client, "initialize").instructions) {
            if (!(instruction instanceof MethodInsnNode call)) continue;
            if (call.name.equals("<init>") && call.owner.startsWith(client.name + "$")) {
                ClassNode candidate = read(Class.forName(call.owner.replace('/', '.'), false, loader));
                if (candidate.interfaces.contains("net/fabricmc/fabric/api/resource/SimpleSynchronousResourceReloadListener")) {
                    listener = candidate;
                    constructedListener = call.owner;
                }
            }
            if (call.name.equals("registerReloadListener") && listener != null) break;
            if (call.name.equals("registerReloadListener")) constructedListener = null;
        }
        check(listener != null && constructedListener != null,
                "ClientMain constructs the actual resource reload listener");
        boolean registered = false;
        boolean constructed = false;
        for (AbstractInsnNode instruction : method(client, "initialize").instructions) {
            if (!(instruction instanceof MethodInsnNode call)) continue;
            if (call.name.equals("<init>") && call.owner.equals(constructedListener)) constructed = true;
            if (constructed && call.owner.equals("net/fabricmc/fabric/api/resource/ResourceManagerHelper")
                    && call.name.equals("registerReloadListener")) registered = true;
        }
        check(registered, "the cache reload callback belongs to the listener registered with Fabric");
        MethodNode reload = method(listener, "onResourceManagerReload");
        List<Handle> steps = new ArrayList<>();
        boolean dispatched = false;
        for (AbstractInsnNode instruction : reload.instructions) {
            if (instruction instanceof InvokeDynamicInsnNode dynamic && dynamic.desc.endsWith("Ljava/lang/Runnable;")) {
                for (Object argument : dynamic.bsmArgs) {
                    if (argument instanceof Handle handle) steps.add(handle);
                }
            }
            if (instruction instanceof MethodInsnNode call
                    && call.owner.equals("vorga/phazeclient/core/ReloadSteps") && call.name.equals("run")) {
                dispatched = true;
                break;
            }
        }
        List<Handle> menuSteps = steps.stream().filter(step -> step.getOwner().equals(
                "vorga/phazeclient/implement/menu/MenuFrameCache")).toList();
        check(dispatched && menuSteps.size() == 1,
                "the registered reload listener dispatches exactly one menu invalidation through ReloadSteps");
        Handle callback = menuSteps.getFirst();
        check(callback.getTag() == Opcodes.H_INVOKESTATIC && callback.getName().equals("onResourcesReloaded")
                        && callback.getDesc().equals("()V"),
                "the registered menu reload step is the actual no-argument invalidation callback");
        int menuIndex = steps.indexOf(callback);
        check(menuIndex > 0 && steps.get(menuIndex - 1).getOwner().equals(
                        "vorga/phazeclient/api/system/font/msdf/MsdfFonts")
                        && steps.get(menuIndex - 1).getName().equals("onResourcesReloaded"),
                "menu pixels invalidate after font resources reload at the client boundary");
        var handle = java.lang.invoke.MethodHandles.publicLookup().findStatic(
                Class.forName(callback.getOwner().replace('/', '.'), false, loader), callback.getName(),
                java.lang.invoke.MethodType.methodType(void.class));
        Runnable registeredCallback = java.lang.invoke.MethodHandleProxies.asInterfaceInstance(Runnable.class, handle);
        MenuFrameCache.State snapshot = new MenuFrameCache.State();
        long now = 1_000_000_000L, before = FrameRepaint.version();
        snapshot.complete(snapshot.begin(), 91, now, Long.MAX_VALUE, before, before, true);
        check(snapshot.mayReplay(now + 1, 91, before), "captured pixels replay before the registered resource reload");
        Field resourceEpoch = MenuFrameCache.class.getDeclaredField("resources");
        resourceEpoch.setAccessible(true);
        var epochs = (java.util.concurrent.atomic.AtomicLong) resourceEpoch.get(null);
        long previousEpoch = epochs.get();
        ReloadSteps.run(registeredCallback);
        check(epochs.get() == previousEpoch + 1 && FrameRepaint.version() == before + 1,
                "the actual registered callback advances resource and repaint versions exactly once");
        check(!snapshot.mayReplay(now + 1, 91, FrameRepaint.version()),
                "the registered resource reload path invalidates previously captured pixels");
        long after = FrameRepaint.version();
        snapshot.complete(snapshot.begin(), 91, now, Long.MAX_VALUE, after, after, true);
        check(snapshot.mayReplay(now + 1, 91, after), "freshly captured resource pixels can replay after reload");
        IllegalStateException fontFailure = new IllegalStateException("preceding font reload failed");
        try {
            ReloadSteps.run(() -> { throw fontFailure; }, registeredCallback);
            throw new AssertionError("reload failure was swallowed");
        } catch (IllegalStateException expected) {
            check(expected == fontFailure, "the original preceding reload failure remains visible");
        }
        check(!snapshot.mayReplay(now + 1, 91, FrameRepaint.version()) && epochs.get() == previousEpoch + 2,
                "a preceding reload failure cannot leave stale menu pixels eligible for replay");
    }


    private static void messengerChangesOnlyInvalidateVisiblePixels() throws Exception {
        ClassNode menu = read(MenuScreen.class);
        MethodNode key = method(menu, "frameCacheKey");
        var instructions = new ArrayList<AbstractInsnNode>();
        for (var instruction : key.instructions) if (instruction.getOpcode() >= 0) instructions.add(instruction);
        int index = -1;
        for (int i = 0; i < instructions.size(); i++)
            if (instructions.get(i) instanceof MethodInsnNode call && call.name.equals("messengerFrameCacheKey")) index = i;
        check(index >= 4, "the actual menu key uses the visibility-scoped messenger contribution");
        check(instructions.get(index - 1) instanceof MethodInsnNode service && service.name.equals("getInstance")
                        && service.owner.equals("vorga/phazeclient/base/util/MessengerService")
                        && instructions.get(index - 2) instanceof MethodInsnNode visible && visible.name.equals("shouldRender")
                        && visible.owner.endsWith("/MessengerViewComponent")
                        && instructions.get(index - 3) instanceof org.objectweb.asm.tree.FieldInsnNode view
                        && view.name.equals("messengerView") && view.owner.equals(menu.name),
                "the real key uses messenger render visibility, including its exit animation, rather than the selected tab");
        check(calls(key).stream().noneMatch(List.of("messagesVersion", "getStatusChangedAt", "getConversations",
                        "getGroups", "getRequests", "getOutgoingRequests", "getGroupInvites")::contains),
                "no unconditional messenger data reads bypass the visibility-scoped contribution");
        boolean renderedWithSamePredicate = false;
        var layers = new ArrayList<AbstractInsnNode>();
        for (var instruction : method(menu, "renderLayers").instructions)
            if (instruction.getOpcode() >= 0) layers.add(instruction);
        for (int i = 1; i < layers.size(); i++)
            if (layers.get(i) instanceof MethodInsnNode call && call.name.equals("shouldRender")
                    && call.owner.endsWith("/MessengerViewComponent")
                    && layers.get(i - 1) instanceof org.objectweb.asm.tree.FieldInsnNode view
                    && view.name.equals("messengerView") && view.owner.equals(menu.name)) renderedWithSamePredicate = true;
        check(renderedWithSamePredicate, "the actual messenger layer uses the same messengerView.shouldRender predicate");
        ClassNode messengerView = read(Class.forName("vorga.phazeclient.implement.menu.components.implement.other.MessengerViewComponent",
                false, MenuFrameCacheChecks.class.getClassLoader()));
        check(calls(method(messengerView, "shouldRender")).equals(List.of("isOpen"))
                        && calls(method(messengerView, "isOpen")).containsAll(List.of("isOpen", "getOutputFloat")),
                "messenger visibility includes its paint-open state and unfinished exit-animation output");

        // Execute the exact compiled production helper, without initializing MenuScreen's native GUI singleton.
        var writer = new org.objectweb.asm.ClassWriter(0);
        String probe = MenuFrameCacheChecks.class.getName().replace('.', '/') + "$MessengerKeyProbe";
        writer.visit(org.objectweb.asm.Opcodes.V21, org.objectweb.asm.Opcodes.ACC_FINAL, probe, null, "java/lang/Object", null);
        method(menu, "messengerFrameCacheKey").accept(writer);
        writer.visitEnd();
        var lookup = java.lang.invoke.MethodHandles.lookup().defineHiddenClass(writer.toByteArray(), true);
        var hash = lookup.findStatic(lookup.lookupClass(), "messengerFrameCacheKey", java.lang.invoke.MethodType.methodType(
                long.class, long.class, boolean.class, vorga.phazeclient.base.util.MessengerService.class));
        var transportType = vorga.phazeclient.implement.messenger.MessengerSession.Transport.class;
        Object transport = java.lang.reflect.Proxy.newProxyInstance(transportType.getClassLoader(), new Class<?>[]{transportType},
                (proxy, method, args) -> { throw new AssertionError("Cache regression attempted network IO: " + method); });
        var constructor = vorga.phazeclient.base.util.MessengerService.class.getDeclaredConstructor(transportType,
                java.util.function.Supplier.class, java.util.function.Consumer.class,
                vorga.phazeclient.implement.messenger.MessengerStream.Timing.class);
        constructor.setAccessible(true);
        var service = constructor.newInstance(transport, (java.util.function.Supplier<Object>) () -> null,
                (java.util.function.Consumer<Iterable<String>>) names -> {},
                vorga.phazeclient.implement.messenger.MessengerStream.Timing.DEFAULT);
        Object coordinator = cacheField(service, "messenger").get(service);
        Object messages = cacheField(coordinator, "messages").get(coordinator);
        Object roster = cacheField(service, "roster").get(service);
        Object rows = cacheField(roster, "visible").get(roster);
        Object[] owners = {coordinator, messages, rows, rows, rows, rows, rows};
        String[] fields = {"statusChangedAt", "version", "conversations", "groups", "incoming", "outgoing", "invites"};
        long now = 1_000_000_000L, seed = -7373294210397322264L;
        try {
            for (int i = 0; i < fields.length; i++) {
                var field = cacheField(owners[i], fields[i]);
                Object saved = field.get(owners[i]);
                long hidden = cacheHash(hash, seed, false, service), visible = cacheHash(hash, seed, true, service);
                MenuFrameCache.State hiddenPixels = new MenuFrameCache.State(), visiblePixels = new MenuFrameCache.State();
                hiddenPixels.complete(hiddenPixels.begin(), hidden, now, Long.MAX_VALUE, 0, 0, true);
                visiblePixels.complete(visiblePixels.begin(), visible, now, Long.MAX_VALUE, 0, 0, true);
                try {
                    if (saved instanceof Long value) field.setLong(owners[i], value + 767L);
                    else if (saved instanceof Integer value) field.setInt(owners[i], value + 1);
                    else field.set(owners[i], java.util.Collections.unmodifiableList(new ArrayList<>((List<?>) saved)));
                    long nextHidden = cacheHash(hash, seed, false, service), nextVisible = cacheHash(hash, seed, true, service);
                    check(hidden == seed && nextHidden == hidden && hiddenPixels.mayReplay(now + 1, nextHidden, 0),
                            "hidden messenger " + fields[i] + " must not repaint COSMETICS before the idle deadline");
                    check(nextVisible != visible && !visiblePixels.mayReplay(now + 1, nextVisible, 0),
                            "visible or exiting messenger " + fields[i] + " must invalidate its captured pixels");
                    if (i == 0) check(nextVisible - visible == 767L * 31 * 31 * 31 * 31 * 31,
                            "the captured frame125 timestamp delta accounts for the exact observed production-key drift");
                } finally { field.set(owners[i], saved); }
                check(cacheHash(hash, seed, true, service) == visible, "the isolated messenger input is restored: " + fields[i]);
            }
            check(cacheHash(hash, seed, false, null) == seed, "a hidden messenger has no service dependency at all");
        } finally { service.stop(); }
    }

    private static java.lang.reflect.Field cacheField(Object owner, String name) throws Exception {
        var field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static long cacheHash(java.lang.invoke.MethodHandle hash, long seed, boolean visible,
                                  vorga.phazeclient.base.util.MessengerService service) {
        try { return (long) hash.invokeExact(seed, visible, service); }
        catch (Throwable failure) { throw new AssertionError("Actual messenger cache-key contribution failed", failure); }
    }

    private static Class<?> nested(String simpleName) {
        for (Class<?> type : MenuFrameCache.class.getDeclaredClasses()) {
            if (type.getSimpleName().equals(simpleName)) return type;
        }
        throw new AssertionError("Missing menu cache helper: " + simpleName);
    }

    private static PhazeGraphics context() throws Exception {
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
