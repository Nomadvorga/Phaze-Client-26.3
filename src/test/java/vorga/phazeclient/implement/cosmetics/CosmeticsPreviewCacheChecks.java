package vorga.phazeclient.implement.cosmetics;

import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.pip.GuiEntityRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;

public final class CosmeticsPreviewCacheChecks {
    private static int checks;

    public static void main(String[] args) throws Exception {
        unchangedFramesHaveNoCaptureOrRasterBudget();
        actualContentChangesAreImmediateAndCollisionSafe();
        animationIsVisibleAndRateLimited();
        oneTargetSurvivesRepaintsAndClosesOnEveryOwnershipBoundary();
        allocationFailureDoesNotRetainTheOldOwner();
        previewResolutionIsBoundedAndPreservesFitting();
        nativeRasterKeysExcludeCompositionOnlyChanges();
        appearanceFieldsInvalidateIndependently();
        livePathUsesTheCacheAndSkipsWorldShadowCapture();
        nativeRendererHookMatchesMappedSignatures();
        fadeIsAppliedOnceWithPremultipliedChannels();
        System.out.println("Cosmetics preview cache checks passed: " + checks);
    }

    private static void unchangedFramesHaveNoCaptureOrRasterBudget() {
        CosmeticPreviewFrame frame = new CosmeticPreviewFrame();
        CosmeticPreviewCache<Long, Target> cache = new CosmeticPreviewCache<>();
        int[] allocations = {0};
        Object content = new Object(), animation = new Object();
        long now = 1;
        check(frame.needsCapture(content, animation, now), "first capture is required");
        frame.captured(content, animation, now);
        Target target = cache.acquire(frame, 264, 200, (w, h) -> { allocations[0]++; return new Target(); });
        check(cache.needsRender(frame.revision()), "first raster is required");
        cache.rendered(frame.revision());
        frame.rasterised();
        for (int i = 0; i < 10000; i++) {
            now += 1_000_000_000L;
            if (frame.needsCapture(content, animation, now)) throw new AssertionError("Idle capture at " + i);
            if (cache.acquire(frame, 264, 200, (w, h) -> { throw new AssertionError("Idle allocation"); }) != target
                    || cache.needsRender(frame.revision())) throw new AssertionError("Idle raster at " + i);
            frame.composited();
        }
        check(allocations[0] == 1 && frame.revision() == 1 && frame.rasters() == 1 && frame.composites() == 10000,
                "10000 unchanged frames submit exactly 10000 quads, no additional captures/rasters/allocations");
        cache.close();
        frame.close();
        check(target.closes == 1 && !frame.needsCapture(new Object(), new Object(), now + 1),
                "closed pages release ownership and cannot resume stale work");
    }

    private static void actualContentChangesAreImmediateAndCollisionSafe() {
        CosmeticPreviewFrame frame = new CosmeticPreviewFrame();
        frame.captured("Aa", "idle", 100);
        check("Aa".hashCode() == "BB".hashCode() && frame.needsCapture("BB", "idle", 101),
                "equal integer hashes never alias distinct selections/appearance");
        frame.captured("BB", "idle", 101);
        check(frame.needsCapture("skin changed", "idle", 102), "content changes bypass animation throttling");
        check(!frame.needsCapture("BB", "idle", Long.MAX_VALUE), "elapsed time alone never dirties the preview");
        frame.close();
        frame.close();
        try {
            frame.captured("late", "late", 103);
            throw new AssertionError("Capture accepted after close");
        } catch (IllegalStateException expected) { checks++; }
    }

    private static void animationIsVisibleAndRateLimited() {
        CosmeticPreviewFrame frame = new CosmeticPreviewFrame();
        frame.captured("same", "phase A", 1);
        check(!frame.needsCapture("same", "phase B", 1_000_001), "sub-frame animation work is coalesced");
        check(frame.needsCapture("same", "phase B", 20_000_001), "a visible changed phase eventually captures");
        var first = CosmeticPreviewFrame.motion(80, 0, 40, 5.5F, true, false, 0, null);
        check(first.equals(CosmeticPreviewFrame.motion(80, 0.00001, 40, 5.5F, true, false, 0, null)),
                "advancing time within the same visible phase stays clean");
        check(!first.equals(CosmeticPreviewFrame.motion(80, 0.5, 40, 5.5F, true, false, 0, null)),
                "wing animation continues to change the real preview");
        check(CosmeticPreviewFrame.motion(80, 0, 40, 0, true, false, 0, null)
                        .equals(CosmeticPreviewFrame.motion(80, 1, 40, 0, true, false, 0, null)),
                "zero wing motion has no wall-clock invalidation");
        check(!CosmeticPreviewFrame.motion(80, 0, 40, 0, false, true, 0, null)
                        .equals(CosmeticPreviewFrame.motion(80, 0.6, 40, 0, false, true, 0, null)),
                "companion bobbing remains animated");
        check(!first.equals(CosmeticPreviewFrame.motion(80, 0, 40, 5.5F, true, false, 0, "GIF frame")),
                "animated capes invalidate on the actual frame identity");
        check(!first.equals(CosmeticPreviewFrame.motion(80, 0, 40, 5.5F, true, false, 1, null)),
                "native time-sensitive item/pose animation can request its next frame");
        for (boolean frozenPlayer : new boolean[]{true, false}) {
            CosmeticPreviewFrame session = new CosmeticPreviewFrame();
            int captures = 0;
            for (int i = 0; i < 60000; i++) {
                long now = i * 1_000_000L;
                var motion = CosmeticPreviewFrame.motion(frozenPlayer ? 80 : 80 + i / 50, i * 0.001,
                        70, 5.5F, true, false, 0, null);
                if (session.needsCapture("same", motion, now)) {
                    session.captured("same", motion, now);
                    captures++;
                }
            }
            check(captures > 100 && captures < 3600, "visible animation preserves motion within the 60 Hz ceiling");
            System.out.println("Preview CPU policy, " + (frozenPlayer ? "frozen game ticks" : "20 Hz game ticks")
                    + ": " + captures + " changing captures / 60000 composed frames");
        }
    }

    private static void oneTargetSurvivesRepaintsAndClosesOnEveryOwnershipBoundary() {
        CosmeticPreviewCache<String, Target> cache = new CosmeticPreviewCache<>();
        Object firstOwner = new Object(), secondOwner = new Object();
        Target first = cache.acquire(firstOwner, 264, 200, (w, h) -> new Target());
        check(cache.current(firstOwner, 264, 200) == first && cache.current(secondOwner, 264, 200) == null
                        && cache.current(firstOwner, 265, 200) == null,
                "direct replay cannot use another owner or a mismatched raster size");
        cache.rendered("A");
        check(cache.needsRender("B"), "changed content repaints");
        check(cache.acquire(firstOwner, 264, 200, (w, h) -> { throw new AssertionError(); }) == first,
                "repainting does not recreate native textures");
        Target resized = cache.acquire(firstOwner, 528, 400, (w, h) -> new Target());
        check(first.closes == 1 && cache.needsRender("A"), "GUI/DPI resize releases both old attachments and dirties raster");
        Target nextOwner = cache.acquire(secondOwner, 528, 400, (w, h) -> new Target());
        check(resized.closes == 1 && cache.needsRender("A"), "owner replacement never reuses another session's raster");
        check(!cache.release(firstOwner) && nextOwner.closes == 0, "late close cannot release a newer session");
        check(cache.release(secondOwner) && nextOwner.closes == 1, "closing the active page releases its target");
        cache.close();
        check(nextOwner.closes == 1, "shutdown after page close is idempotent");
    }

    private static void allocationFailureDoesNotRetainTheOldOwner() {
        CosmeticPreviewCache<String, Target> cache = new CosmeticPreviewCache<>();
        Object owner = new Object();
        Target old = cache.acquire(owner, 20, 20, (w, h) -> new Target());
        try {
            cache.acquire(owner, 21, 20, (w, h) -> { throw new IllegalArgumentException("factory failure"); });
            throw new AssertionError("Missing factory failure");
        } catch (IllegalArgumentException expected) { checks++; }
        Target retry = cache.acquire(owner, 21, 20, (w, h) -> new Target());
        check(old.closes == 1 && retry.closes == 0 && cache.needsRender("same"), "failed resize can retry without leaked/stale target");
        cache.close();
        check(retry.closes == 1, "replacement target also closes once");
        try {
            cache.acquire(owner, 21, 20, (w, h) -> null);
            throw new AssertionError("Null target accepted");
        } catch (NullPointerException expected) { checks++; }
        check(cache.current(owner, 21, 20) == null && !cache.release(owner),
                "an unsuccessful allocation never publishes a new owner");
    }

    private static void previewResolutionIsBoundedAndPreservesFitting() {
        for (int factor : new int[]{1, 2, 3, 4, 8}) {
            for (int[] viewport : new int[][]{{132, 100}, {133, 79}, {80, 131}}) {
                int width = viewport[0] * factor, height = viewport[1] * factor;
                var size = CosmeticPlayerPreviewRenderer.RasterSize.of(width, height);
                check(size.width() >= 1 && size.height() >= 1 && size.width() <= 768 && size.height() <= 768,
                        "preview allocation stays bounded across GUI/DPI scales");
                check(Math.max(size.width(), size.height()) >= Math.min(768, Math.max(width, height)),
                        "preview retains at least native display resolution until its high-DPI budget is reached");
                check((long) size.width() * size.height() <= ((3L * width + 1) / 2) * ((3L * height + 1) / 2),
                        "supersampling stays within a 2.25x pixel budget, allowing odd-size rounding");
                float scale = 43 * factor;
                float rasterX = size.width() * .5F + .31F * (scale * size.width() / width);
                float rasterY = size.height() * .5F + .67F * (scale * size.height() / height);
                check(Math.abs(rasterX * width / size.width() - (width * .5F + .31F * scale)) < .0001F
                                && Math.abs(rasterY * height / size.height() - (height * .5F + .67F * scale)) < .0001F,
                        "upscaled geometry retains its original size and placement, including odd target dimensions");
            }
        }
        var tiny = CosmeticPlayerPreviewRenderer.RasterSize.of(1, 1);
        check(tiny.width() > 0 && tiny.height() > 0,
                "small transitioning viewports never allocate empty attachments");
    }

    private static void nativeRasterKeysExcludeCompositionOnlyChanges() {
        EntityRenderState player = new EntityRenderState();
        GuiEntityRenderState original = state(player, 100, 50, null, 40);
        var key = CosmeticPlayerPreviewRenderer.RasterKey.of(4, original, 2);
        GuiEntityRenderState translatedAndClipped = state(player, 400, 200, new ScreenRectangle(405, 205, 100, 90), 40);
        check(key.equals(CosmeticPlayerPreviewRenderer.RasterKey.of(4, translatedAndClipped, 2)),
                "moving the panel and changing parent scissor only recompose the quad");
        check(!key.equals(CosmeticPlayerPreviewRenderer.RasterKey.of(5, original, 2)), "new captured content invalidates native raster");
        check(!key.equals(CosmeticPlayerPreviewRenderer.RasterKey.of(4, original, 3)), "native GUI scale participates in raster key");
        check(!key.equals(CosmeticPlayerPreviewRenderer.RasterKey.of(4, state(player, 100, 50, null, 41), 2)),
                "model scale changes rerasterise without changing fitting rules");
        ((Quaternionf)original.rotation()).rotateY(0.1F);
        check(!key.equals(CosmeticPlayerPreviewRenderer.RasterKey.of(4, original, 2)),
                "keys copy mutable quaternions rather than retaining them");
        GuiEntityRenderState translatedModel = state(player, 100, 50, null, 40);
        ((Vector3f)translatedModel.translation()).add(0.1F, 0, 0);
        check(!key.equals(CosmeticPlayerPreviewRenderer.RasterKey.of(4, translatedModel, 2)),
                "model translation changes the raster independently of screen placement");
        GuiEntityRenderState changedCamera = state(player, 100, 50, null, 40);
        ((Quaternionf)changedCamera.overrideCameraAngle()).rotateX(0.1F);
        check(!key.equals(CosmeticPlayerPreviewRenderer.RasterKey.of(4, changedCamera, 2)),
                "camera orientation participates in the raster key by value");
        GuiEntityRenderState resized = new GuiEntityRenderState(player,
                new Vector3f(0, 0.9F, 0), new Quaternionf().rotateZ((float) Math.PI), new Quaternionf(),
                100, 50, 233, 150, 40, null);
        check(!key.equals(CosmeticPlayerPreviewRenderer.RasterKey.of(4, resized, 2)),
                "viewport changes invalidate even when downsampling rounds to the same texture dimensions");
    }

    private static void nativeRendererHookMatchesMappedSignatures() throws Exception {
        ClassNode nativeRenderer=bytecode("net/minecraft/client/gui/render/pip/PictureInPictureRenderer");
        String signature="(Lnet/minecraft/client/renderer/state/gui/pip/PictureInPictureRenderState;Lnet/minecraft/client/renderer/state/gui/GuiRenderState;Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher;I)V";
        check(nativeRenderer.methods.stream().anyMatch(m->m.name.equals("prepare")&&m.desc.equals(signature)&&(m.access&Opcodes.ACC_PUBLIC)!=0),"native PIP prepare descriptor matches the registered bridge");
        ClassNode renderer=bytecode("vorga/phazeclient/implement/cosmetics/CosmeticPlayerPreviewRenderer");
        check(renderer.superName.equals("net/minecraft/client/gui/render/pip/GuiEntityRenderer"),"player cache preserves native entity PIP registration type");
        check(renderer.methods.stream().anyMatch(m->m.name.equals("prepare")&&m.desc.contains("GuiEntityRenderState")),"native entity preparation uses actual retained state");
        check(calls(renderer,"retire").contains("close")&&calls(renderer,"release").contains("retire"),"page ownership retires the child native renderer exactly at the boundary");
        check(calls(renderer,"prepare").contains("<init>"),"a new native renderer is allocated when ownership changes; terminal close is never reused");
    }

    private static void fadeIsAppliedOnceWithPremultipliedChannels() throws Exception {
        Method color = CosmeticPlayerPreviewRenderer.class.getDeclaredMethod("premultipliedWhite", float.class);
        color.setAccessible(true);
        for (float alpha : new float[]{-1, 0, 0.25F, 0.5F, 0.75F, 1, 2}) {
            int value = (int) color.invoke(null, alpha);
            int channel = Math.round(Math.max(0, Math.min(1, alpha)) * 255);
            check((value >>> 24) == channel && ((value >>> 16) & 255) == channel
                            && ((value >>> 8) & 255) == channel && (value & 255) == channel,
                    "premultiplied replay tint preserves alpha and RGB at " + alpha);
        }
    }

    private static GuiEntityRenderState state(EntityRenderState player, int x, int y, ScreenRectangle scissor, float scale) {
        return new GuiEntityRenderState(player, new Vector3f(0, 0.9F, 0), new Quaternionf().rotateZ((float) Math.PI),
                new Quaternionf(), x, y, x + 132, y + 100, scale, scissor);
    }

    private static void appearanceFieldsInvalidateIndependently() throws Exception {
        Class<?> type = CosmeticPlayerPreviewInputs.Content.class;
        RecordComponent[] fields = type.getRecordComponents();
        Class<?>[] parameterTypes = new Class<?>[fields.length];
        Object[] original = new Object[fields.length];
        for (int i = 0; i < fields.length; i++) {
            parameterTypes[i] = fields[i].getType();
            original[i] = value(parameterTypes[i], false);
        }
        Constructor<?> constructor = type.getDeclaredConstructor(parameterTypes);
        Object baseline = constructor.newInstance(original);
        for (int i = 0; i < fields.length; i++) {
            Object[] changed = original.clone();
            changed[i] = value(parameterTypes[i], true);
            check(!baseline.equals(constructor.newInstance(changed)), "appearance invalidates for " + fields[i].getName());
        }
        long before = CosmeticPreviewResources.revision();
        CosmeticPreviewResources.invalidate();
        check(CosmeticPreviewResources.revision() == before + 1, "resource reload has a monotonic invalidation generation");
    }

    private static Object value(Class<?> type, boolean changed) {
        if (type == boolean.class) return changed;
        if (type == int.class) return changed ? 1 : 0;
        if (type == long.class) return changed ? 1L : 0L;
        if (type == float.class) return changed ? 1.0F : 0.0F;
        if (type == String.class) return changed ? "different" : "same";
        return changed ? new Object() : null;
    }

    private static void livePathUsesTheCacheAndSkipsWorldShadowCapture() throws Exception {
        ClassNode renderer=bytecode("vorga/phazeclient/implement/cosmetics/CosmeticPlayerPreviewRenderer");
        List<String> prepare=calls(renderer,"prepare");
        check(prepare.containsAll(List.of("revision","isOpen","rasteriseUnclipped","rasterised","composited")),"native PIP caches use the session revision and count actual rasters/composites");
        check(renderer.methods.stream().flatMap(m->calls(m).stream()).noneMatch("getAndUpdateRenderState"::equals),"player PIP never computes world shadow capture");
        check(calls(renderer,"replay").contains("submit")&&!calls(renderer,"replay").contains("pictureInPicture"),
                "warm native replay uses the clipped GUI draw stream without repeating generic entity PIP preparation");
        ClassNode replay=bytecode("vorga/phazeclient/implement/cosmetics/CosmeticPlayerPreviewRenderer$ReplayDraw");
        check(replay.interfaces.contains("vorga/phazeclient/api/system/gfx/PhazeDraw"),
                "cached replay uses the existing deferred draw and extraction-time clipping contract");
        check(calls(replay,"prepare").containsAll(List.of("canReplay","prepare","capture","setShaderFog","setShaderLights")),
                "deferred replay rechecks owner/resource lifetime, uses the owned native cache, and restores caller state before drawing");
        ClassNode child=bytecode("vorga/phazeclient/implement/cosmetics/CosmeticPlayerPreviewRenderer$CachedEntityRenderer");
        check(child.methods.stream().anyMatch(m->m.name.equals("textureIsReadyToBlit")),"idle prepared entity targets replay their native texture");
        check(calls(renderer,"retire").contains("close"),"owner/dimension/resource changes close the complete native target and projection buffer");
    }

    private static ClassNode bytecode(String name) throws Exception {
        ClassNode node = new ClassNode();
        try (InputStream input = CosmeticsPreviewCacheChecks.class.getClassLoader().getResourceAsStream(name + ".class")) {
            if (input == null) throw new AssertionError("Missing bytecode: " + name);
            new ClassReader(input).accept(node, 0);
        }
        return node;
    }

    private static List<String> calls(ClassNode type, String name) {
        return calls(type.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow());
    }

    private static List<String> calls(MethodNode method) {
        List<String> calls = new ArrayList<>();
        for (var instruction : method.instructions) if (instruction instanceof MethodInsnNode call) calls.add(call.name);
        return calls;
    }

    private static final class Target implements AutoCloseable {
        int closes;
        @Override public void close() { closes++; }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
