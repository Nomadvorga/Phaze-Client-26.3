package vorga.phazeclient.api.system.hud;

import net.minecraft.server.Bootstrap;
import net.minecraft.SharedConstants;

import java.lang.reflect.Field;
import vorga.phazeclient.api.system.draw.GuiProjection;

/** Exercise the real cleanup sequence with no window, native framebuffer or GL context. */
public final class HudRenderLifecycleChecks {
    private static final class Probe extends HudBuffer {
        int releases;
        RuntimeException failOnce;

        @Override public void cleanup() {
            releases++;
            if (failOnce != null) {
                RuntimeException failure = failOnce;
                failOnce = null;
                throw failure;
            }
            super.cleanup();
        }
    }

    public static void main(String[] args) throws ReflectiveOperationException {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        if (!com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) com.mojang.blaze3d.systems.RenderSystem.initRenderThread();
        var outerTarget = GuiProjection.targetSize(320, 180);
        var innerTarget = GuiProjection.targetSize(96, 64);
        check(GuiProjection.width(1) == 96 && GuiProjection.height(1) == 64,
                "nested GUI target starts with its own dimensions");
        var probe = new Probe();
        var batch = BatchedHudBuffer.INSTANCE;
        Field content = BatchedHudBuffer.class.getDeclaredField("hasContent");
        content.setAccessible(true);
        content.setBoolean(batch, true);
        setCaptureSentinel();
        HudRenderLifecycle.releaseWorld();
        HudRenderLifecycle.releaseWorld();
        check(!batch.hasContent() && vorga.phazeclient.api.system.gfx.PhazeOffscreen.capturing() == null, "disconnect discards stale world pixels and redirects");
        check(probe.releases == 0, "world switch retains reusable buffers");
        check(GuiProjection.hasTargetSize() && GuiProjection.width(1) == 96 && GuiProjection.height(1) == 64,
                "world switch retains reusable GUI projection scopes until full cleanup");

        RuntimeException injected = new IllegalStateException("failed attachment release");
        probe.failOnce = injected;
        content.setBoolean(batch, true);
        setCaptureSentinel();
        try {
            HudRenderLifecycle.cleanup();
            throw new AssertionError("cleanup failure swallowed");
        } catch (RuntimeException failure) {
            check(failure == injected && failure.getSuppressed().length == 0, "first cleanup failure is preserved");
        }
        check(!batch.hasContent() && vorga.phazeclient.api.system.gfx.PhazeOffscreen.capturing() == null, "later owners and target reset run after failure");
        check(!GuiProjection.hasTargetSize() && GuiProjection.width(77) == 77 && GuiProjection.height(33) == 33,
                "full cleanup retires nested GUI target scopes despite an earlier owner failure");
        innerTarget.close();
        outerTarget.close(); // Unwound handles remain idempotent after lifecycle interruption.
        var replacementTarget = GuiProjection.targetSize(640, 360);
        HudRenderLifecycle.cleanup();
        check(!GuiProjection.hasTargetSize(), "reload retires the next generation of projection dimensions");
        replacementTarget.close();
        HudRenderLifecycle.cleanup();
        check(probe.releases == 3 && !probe.hasContent(), "each reload or stop visits a reusable buffer exactly once");
        System.out.println("HUD render lifecycle checks passed");
    }

    private static void setCaptureSentinel() throws ReflectiveOperationException {
        Field capturing = vorga.phazeclient.api.system.gfx.PhazeOffscreen.class.getDeclaredField("capturing");
        capturing.setAccessible(true);
        var sentinel = new vorga.phazeclient.api.system.gfx.PhazeOffscreen("CPU lifecycle sentinel");
        Field commands = sentinel.getClass().getDeclaredField("captured");
        commands.setAccessible(true);
        commands.set(sentinel, new java.util.ArrayList<>());
        capturing.set(null, sentinel);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
