package vorga.phazeclient.fps;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

import java.io.IOException;

/** Reads actual tester/native bytecode without initializing Minecraft or opening a window. */
public final class FpsCompletionChecks {
    public static void main(String[] args) throws Exception {
        verify();
    }

    static void verify() throws Exception {
        ClassNode fps = read("vorga/phazeclient/fps/FpsTestClient");
        boolean nativeNames = method(fps, "finish").desc.contains("/Minecraft;");
        verifyCompletion(fps, nativeNames);
        String queueOwner = nativeNames ? "net/minecraft/util/thread/BlockableEventLoop" : "net/minecraft/util/thread/ThreadExecutor";
        MethodNode queue = method(read(queueOwner), nativeNames ? "schedule" : "send");
        check(call(queue, "java/util/Queue", "add") >= 0 && call(queue, "java/lang/Runnable", "run") < 0,
                "native queue always enqueues rather than running inline on the render thread");
        String world = nativeNames ? "net/minecraft/client/multiplayer/ClientLevel" : "net/minecraft/client/world/ClientWorld";
        MethodNode logout = method(read(world), "disconnect");
        check(call(logout, nativeNames ? "net/minecraft/network/Connection" : "net/minecraft/network/ClientConnection", "disconnect") >= 0,
                "world logout closes the native connection before client server-wait");
        rejectsMutation(fps, nativeNames, true);
        rejectsMutation(fps, nativeNames, false);
        System.out.println("FPS completion native queue, ownership guards, logout-before-save/exit and regression mutations passed");
    }

    private static void verifyCompletion(ClassNode fps, boolean nativeNames) {
        MethodNode finish = method(fps, "finish");
        String client = nativeNames ? "net/minecraft/client/Minecraft" : "net/minecraft/client/MinecraftClient";
        String world = nativeNames ? "net/minecraft/client/multiplayer/ClientLevel" : "net/minecraft/client/world/ClientWorld";
        String queue = nativeNames ? "schedule" : "send";
        String disconnect = nativeNames ? "disconnectWithSavingScreen" : "disconnect";
        String stop = nativeNames ? "stop" : "scheduleStop";
        int queued = call(finish, client, queue);
        check(queued > call(finish, fps.name, "restore") && call(finish, fps.name, "restore") >= 0,
                "restore precedes forced queue");
        check(queued > call(finish, "vorga/phazeclient/fps/BenchmarkReport", "save")
                        && call(finish, "vorga/phazeclient/fps/BenchmarkReport", "save") >= 0,
                "report is saved before forced queue");
        check(call(finish, client, disconnect) < 0 && call(finish, client, stop) < 0
                        && call(finish, world, "disconnect") < 0 && call(finish, client, "execute") < 0,
                "tick completion never disconnects, stops or dispatches inline");
        MethodNode completion = null;
        for (var instruction : finish.instructions) {
            if (!(instruction instanceof InvokeDynamicInsnNode dynamic)) continue;
            for (Object argument : dynamic.bsmArgs) {
                if (argument instanceof Handle handle && handle.getOwner().equals(fps.name)
                        && handle.getName().startsWith("lambda$finish$")) {
                    check(completion == null, "single deferred completion");
                    completion = fps.methods.stream().filter(m -> m.name.equals(handle.getName())
                            && m.desc.equals(handle.getDesc())).findFirst().orElseThrow();
                }
            }
        }
        check(completion != null, "actual queued continuation exists");
        int logout = call(completion, world, "disconnect");
        int saved = call(completion, client, disconnect);
        int stopped = call(completion, client, stop);
        check(logout >= 0 && saved > logout && stopped > saved,
                "native world logout precedes saving disconnect, which precedes graceful exit");
        int identities = 0;
        boolean earlyReturn = false;
        int index = 0;
        for (var instruction : completion.instructions) {
            if (index++ >= logout) break;
            if (instruction.getOpcode() == Opcodes.IF_ACMPEQ || instruction.getOpcode() == Opcodes.IF_ACMPNE) identities++;
            if (instruction.getOpcode() == Opcodes.RETURN) earlyReturn = true;
        }
        check(identities >= 2 && earlyReturn, "world and owned-server identities are rechecked before logout");
        check(call(completion, client, nativeNames ? "getSingleplayerServer" : "getServer") >= 0,
                "queued ownership check reads current native server");
    }

    private static void rejectsMutation(ClassNode original, boolean nativeNames, boolean inlineQueue) {
        ClassNode changed = new ClassNode();
        original.accept(changed);
        boolean mutated = false;
        for (MethodNode method : changed.methods) {
            for (var instruction : method.instructions.toArray()) {
                if (!(instruction instanceof MethodInsnNode invocation)) continue;
                if (inlineQueue && method.name.equals("finish") && invocation.name.equals(nativeNames ? "schedule" : "send")) {
                    invocation.name = "execute";
                    mutated = true;
                } else if (!inlineQueue && invocation.owner.equals(nativeNames
                        ? "net/minecraft/client/multiplayer/ClientLevel" : "net/minecraft/client/world/ClientWorld")
                        && invocation.name.equals("disconnect")) {
                    method.instructions.remove(invocation);
                    mutated = true;
                }
            }
        }
        check(mutated, "regression mutation reached actual bytecode");
        boolean rejected = false;
        try { verifyCompletion(changed, nativeNames); } catch (AssertionError expected) { rejected = true; }
        check(rejected, inlineQueue ? "inline dispatch regression rejected" : "missing world logout regression rejected");
    }

    private static int call(MethodNode method, String owner, String name) {
        int index = 0;
        for (var instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode invocation && invocation.owner.equals(owner) && invocation.name.equals(name)) return index;
            index++;
        }
        return -1;
    }

    private static MethodNode method(ClassNode owner, String name) {
        return owner.methods.stream().filter(method -> method.name.equals(name)).findFirst().orElseThrow();
    }

    private static ClassNode read(String name) throws IOException {
        try (var input = FpsCompletionChecks.class.getClassLoader().getResourceAsStream(name + ".class")) {
            check(input != null, "compiled native resource " + name);
            ClassNode result = new ClassNode();
            new ClassReader(input).accept(result, 0);
            return result;
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
