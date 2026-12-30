package vorga.phazeclient.api.system.gfx;

import com.mojang.blaze3d.systems.RenderSystem;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import org.lwjgl.system.MemoryUtil;

public final class PhazeGfxLifecycleChecks {
    private static int checks;
    public static void main(String[] args) throws Exception {
        RenderSystem.initRenderThread();
        int[] released = {0};
        for (int cycle = 0; cycle < 100; cycle++) {
            RuntimeException first = new IllegalStateException("first retirement " + cycle);
            AssertionError second = new AssertionError("second retirement " + cycle);
            PhazeGfx.retire(() -> { throw first; });
            PhazeGfx.retire(() -> released[0]++);
            PhazeGfx.retire(() -> { throw second; });
            PhazeGfx.retire(() -> released[0]++);
            Field data = PhazeMesh.class.getDeclaredField("data"); data.setAccessible(true);
            Field capacity = PhazeMesh.class.getDeclaredField("capacity"); capacity.setAccessible(true);
            data.setLong(null, MemoryUtil.nmemAlloc(64)); capacity.setInt(null, 4);
            try { PhazeGfx.close(); throw new AssertionError("close must preserve retirement failure"); }
            catch (RuntimeException failure) {
                check(failure == first, "preserves first actual retirement exception");
                check(failure.getSuppressed().length == 1 && failure.getSuppressed()[0] == second,
                        "preserves later actual cleanup exception");
            }
            check(released[0] == (cycle + 1) * 2, "later retirements still run");
            check(data.getLong(null) == 0 && capacity.getInt(null) == 0, "later CPU mesh allocation is released");
            PhazeGfx.close();
            check(released[0] == (cycle + 1) * 2, "repeat close does not repeat retired releases");
        }
        List<PhazeCommand> pending = new ArrayList<>();
        pending.add(target -> { throw new AssertionError("queued GUI must not execute during disposal"); });
        PhazeGfx.retire(() -> released[0]++);
        var previous = PhazeGfx.record(pending);
        try {
            try { PhazeGfx.close(); throw new AssertionError("active GUI recording must reject disposal"); }
            catch (IllegalStateException expected) { checks++; }
            check(PhazeGfx.isRecording() && pending.size() == 1, "rejecting disposal preserves actual queued recording");
            check(released[0] == 200, "rejected disposal preserves pending retirement");
        } finally { PhazeGfx.record(previous); }
        PhazeGfx.close();
        check(released[0] == 201 && pending.size() == 1, "quiescent disposal releases without clearing unrelated GUI queue");
        frameBoundary();
        System.out.println("Native GUI disposal lifecycle checks passed: " + checks);
    }

    private static void frameBoundary() {
        List<String> events = new ArrayList<>();
        RuntimeException first = new IllegalStateException("frame retirement");
        AssertionError second = new AssertionError("later retirement");
        PhazeGfx.retire(() -> {
            events.add("first");
            PhazeGfx.retire(() -> events.add("next frame"));
            throw first;
        });
        PhazeGfx.retire(() -> { throw second; });
        PhazeGfx.retire(() -> events.add("last"));
        try { PhazeGfx.beginFrame(); throw new AssertionError("frame retirement failure lost"); }
        catch (RuntimeException problem) {
            check(problem == first && problem.getSuppressed().length == 1 && problem.getSuppressed()[0] == second,
                    "frame releases preserve the first failure and suppress later failures");
        }
        check(events.equals(List.of("first", "last")), "frame drains the original release queue despite errors");
        PhazeGfx.beginFrame();
        PhazeGfx.beginFrame();
        check(events.equals(List.of("first", "last", "next frame")), "frame releases run exactly once, including nested ones");
    }
    private static void check(boolean condition, String message) {
        checks++; if (!condition) throw new AssertionError(message);
    }
}
