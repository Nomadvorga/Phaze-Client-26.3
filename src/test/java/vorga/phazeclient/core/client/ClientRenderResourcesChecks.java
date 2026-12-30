package vorga.phazeclient.core.client;

import vorga.phazeclient.implement.chunkanimator.SodiumSectionAnimBuffer;

import java.util.ArrayList;
import java.util.List;

import static vorga.phazeclient.core.client.ClientRenderResources.*;

public final class ClientRenderResourcesChecks {
    public static void main(String[] args) throws Exception {
        expect(Event.DISCONNECT, "HUD and 2D caches", "HUD panels", "waypoint labels", "prediction geometry",
                "projectile history", "minimap", "cosmetic world state", "Iris section texture", "Sodium section buffer");
        expect(Event.RELOAD, "HUD and 2D caches", "waypoint labels", "prediction geometry", "server icon",
                "minimap", "chat head atlas", "cosmetic world state", "Iris section texture", "Sodium section buffer",
                "cosmetic mesh buffers", "pack previews", "native GUI device resources");
        expect(Event.STOP, "HUD and 2D caches", "HUD panels", "waypoint labels", "prediction geometry",
                "projectile history", "server icon", "minimap", "chat head atlas", "cosmetic world state",
                "Iris section texture", "Sodium section buffer",
                "cosmetic mesh buffers", "pack previews", "pack display icon", "HUD text metrics", "native GUI device resources");
        failures();
        sectionAnimationCleanup();
        nativeBackendRegistration();
        nativeBackendSurvivesPriorFailures();
        System.out.println("Client render resource checks passed");
    }

    // Use the production owner list and dispatch code, substituting recorders for GPU work.
    private static void expect(Event event, String... expected) {
        var seen = new ArrayList<String>();
        var probes = OWNERS.stream().map(owner -> new Owner(owner.name(), owner.lifetime(),
                (client, actual) -> seen.add(actual == event ? owner.name() : "wrong event"))).toList();
        for (int run = 0; run < 2; run++) {
            seen.clear();
            release(null, event, probes);
            check(seen.equals(List.of(expected)), event + " cleanup order: " + seen);
        }
    }

    private static void sectionAnimationCleanup() {
        Owner owner = OWNERS.stream().filter(entry -> entry.name().equals("Sodium section buffer")).findFirst().orElseThrow();
        float[] row = new float[SodiumSectionAnimBuffer.SECTIONS_PER_REGION];
        row[0] = 1.0F;
        for (Event event : Event.values()) {
            SodiumSectionAnimBuffer.setRow(0, row);
            SodiumSectionAnimBuffer.setRow(127, row);
            owner.cleanup().release(null, event);
            owner.cleanup().release(null, event);
            SodiumSectionAnimBuffer.clear();
            SodiumSectionAnimBuffer.flush();
        }
    }

    private static void failures() {
        var seen = new ArrayList<String>();
        Owner later = new Owner("later", Lifetime.CLIENT, (client, event) -> seen.add("later"));
        release(null, Event.STOP, List.of(
                new Owner("injected exception", Lifetime.WORLD, (client, event) -> {
                    seen.add("first");
                    throw new IllegalStateException("expected test failure");
                }),
                new Owner("injected error", Lifetime.RESOURCES, (client, event) -> {
                    seen.add("second");
                    throw new LinkageError("expected test failure");
                }), later));
        check(seen.equals(List.of("first", "second", "later")), "independent owners must still be released");

        var fatal = new VirtualMachineError("injected") {};
        try {
            release(null, Event.STOP, List.of(new Owner("fatal", Lifetime.CLIENT, (client, event) -> {
                throw fatal;
            }), later));
            throw new AssertionError("fatal error swallowed");
        } catch (VirtualMachineError failure) {
            check(failure == fatal && seen.size() == 3, "fatal VM failure must escape immediately");
        }
    }


    // Verify the actual final owner lambda calls the supported backend teardown, without allocating a device.
    private static void nativeBackendRegistration() throws Exception {
        Owner terminal = OWNERS.getLast();
        check(terminal.name().equals("native GUI device resources") && terminal.lifetime() == Lifetime.RESOURCES,
                "shared native device storage is last and survives disconnect");
        var node = new org.objectweb.asm.tree.ClassNode();
        try (var stream = ClientRenderResources.class.getResourceAsStream("ClientRenderResources.class")) {
            new org.objectweb.asm.ClassReader(stream).accept(node, org.objectweb.asm.ClassReader.SKIP_DEBUG);
        }
        var initializer = node.methods.stream().filter(m -> m.name.equals("<clinit>")).findFirst().orElseThrow();
        org.objectweb.asm.Handle callback = null;
        boolean owner = false;
        for (var instruction : initializer.instructions) {
            if (instruction instanceof org.objectweb.asm.tree.LdcInsnNode literal
                    && "native GUI device resources".equals(literal.cst)) owner = true;
            if (owner && instruction instanceof org.objectweb.asm.tree.InvokeDynamicInsnNode dynamic) {
                callback = (org.objectweb.asm.Handle) dynamic.bsmArgs[1];
                break;
            }
        }
        check(callback != null && callback.getOwner().equals(node.name), "production owner has a local cleanup callback");
        String methodName = callback.getName(), descriptor = callback.getDesc();
        var body = node.methods.stream().filter(m -> m.name.equals(methodName) && m.desc.equals(descriptor))
                .findFirst().orElseThrow();
        long calls = 0;
        for (var instruction : body.instructions) {
            if (instruction instanceof org.objectweb.asm.tree.MethodInsnNode call
                    && call.getOpcode() == org.objectweb.asm.Opcodes.INVOKESTATIC
                    && call.owner.equals("vorga/phazeclient/api/system/gfx/PhazeGfx")
                    && call.name.equals("close") && call.desc.equals("()V")) calls++;
        }
        check(calls == 1, "terminal resource callback invokes PhazeGfx.close exactly once");
    }

    private static void nativeBackendSurvivesPriorFailures() {
        for (Event event : List.of(Event.RELOAD, Event.STOP)) {
            var seen = new ArrayList<String>();
            var probes = OWNERS.stream().map(owner -> new Owner(owner.name(), owner.lifetime(), (client, actual) -> {
                seen.add(owner.name());
                if (owner.name().equals("HUD and 2D caches")) throw new IllegalStateException("injected HUD teardown failure");
                if (owner.name().equals("cosmetic mesh buffers")) throw new LinkageError("injected resource teardown failure");
            })).toList();
            release(null, event, probes);
            check(seen.getLast().equals("native GUI device resources")
                    && seen.stream().filter("native GUI device resources"::equals).count() == 1,
                    "prior owner failures cannot skip or duplicate shared native teardown on " + event);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
