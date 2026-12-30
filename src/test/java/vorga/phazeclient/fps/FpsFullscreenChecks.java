package vorga.phazeclient.fps;

import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.util.stream.Stream;

/** Executes the real native predicate's branches with sampled window state, without SDL or a display. */
public final class FpsFullscreenChecks {
    public static void main(String[] args) throws Exception { verify(); }

    static void verify() throws Exception {
        ClassNode window = read("com/mojang/blaze3d/platform/Window");
        MethodNode predicate = window.methods.stream().filter(m -> m.name.equals("isWindowFullscreen")
                && m.desc.equals("()Z")).findFirst().orElseThrow();
        check(Modifier.isPrivate(predicate.access), "invoker targets actual private native predicate");
        ClassNode invoker = read("vorga/phazeclient/fps/mixin/WindowMixin");
        AnnotationNode mixin = Stream.concat(invoker.visibleAnnotations == null ? Stream.empty() : invoker.visibleAnnotations.stream(),
                invoker.invisibleAnnotations == null ? Stream.empty() : invoker.invisibleAnnotations.stream())
                .filter(a -> a.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;")).findFirst().orElseThrow();
        check(mixin.values.stream().anyMatch(value -> value instanceof java.util.List<?> targets
                && targets.contains(Type.getObjectType(window.name))), "invoker targets the actual native window class");
        MethodNode bridge = invoker.methods.stream().filter(m -> m.name.equals("phazeFps$isFullscreen")
                && m.desc.equals("()Z")).findFirst().orElseThrow();
        AnnotationNode annotation = Stream.concat(bridge.visibleAnnotations == null ? Stream.empty() : bridge.visibleAnnotations.stream(),
                bridge.invisibleAnnotations == null ? Stream.empty() : bridge.invisibleAnnotations.stream())
                .filter(a -> a.desc.equals("Lorg/spongepowered/asm/mixin/gen/Invoker;")).findFirst().orElseThrow();
        check(annotation.values.contains("isWindowFullscreen"), "bridge selects applied state, not requested/options state");
        MethodNode helper = read("vorga/phazeclient/fps/FpsTestClient").methods.stream()
                .filter(m -> m.name.equals("fullscreen")).findFirst().orElseThrow();
        check(Stream.of(helper.instructions.toArray()).anyMatch(i -> i instanceof MethodInsnNode call
                        && call.owner.equals(invoker.name) && call.name.equals(bridge.name)),
                "FPS uses authoritative native predicate instead of raw SDL flag");
        check(Stream.of(helper.instructions.toArray()).noneMatch(i -> i instanceof MethodInsnNode call
                        && call.owner.equals("org/lwjgl/sdl/SDLVideo")), "raw SDL flag alone cannot classify borderless fullscreen");

        // Copy the native predicate verbatim, replacing only field/native samples with arguments.
        ClassWriter output = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        String name = "vorga/phazeclient/fps/NativeFullscreenPredicate";
        output.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        MethodVisitor method = output.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "applied", "(ZJ)Z", null, null);
        method.visitCode();
        predicate.instructions.accept(new MethodVisitor(Opcodes.ASM9, method) {
            @Override public void visitVarInsn(int opcode, int slot) {
                check(opcode == Opcodes.ALOAD && slot == 0, "review native state receiver");
            }
            @Override public void visitFieldInsn(int opcode, String owner, String field, String descriptor) {
                check(opcode == Opcodes.GETFIELD && owner.equals(window.name), "read-only native state samples");
                if (field.equals("borderlessFullscreen") && descriptor.equals("Z")) super.visitVarInsn(Opcodes.ILOAD, 0);
                else if (field.equals("handle") && descriptor.equals("J")) super.visitVarInsn(Opcodes.LLOAD, 1);
                else throw new AssertionError("Review new native fullscreen field " + field);
            }
            @Override public void visitMethodInsn(int opcode, String owner, String target, String descriptor, boolean itf) {
                check(opcode == Opcodes.INVOKESTATIC && owner.equals("org/lwjgl/sdl/SDLVideo")
                        && target.equals("SDL_GetWindowFlags") && descriptor.equals("(J)J"), "review native window sampling");
                // The sampled flags argument is already on the stack in place of the native handle.
            }
        });
        method.visitMaxs(0, 0);
        method.visitEnd();
        output.visitEnd();
        byte[] bytes = output.toByteArray();
        Class<?> sampled = new ClassLoader(FpsFullscreenChecks.class.getClassLoader()) {
            Class<?> loadSample() { return defineClass(null, bytes, 0, bytes.length); }
        }.loadSample();
        var applied = sampled.getMethod("applied", boolean.class, long.class);
        check(!(boolean) applied.invoke(null, false, 0L), "ordinary window is rejected");
        check((boolean) applied.invoke(null, true, 0L), "Windows native borderless fullscreen with SDL fullscreen flag unset is accepted");
        check((boolean) applied.invoke(null, false, 1L), "SDL fullscreen is accepted");
        check((boolean) applied.invoke(null, true, 1L), "both native indicators remain fullscreen");
        check(!(boolean) applied.invoke(null, false, 2L), "unrelated SDL flags cannot bypass fullscreen requirement");
        System.out.println("FPS native applied fullscreen predicate: windowed rejected, borderless-without-SDL-flag and SDL fullscreen passed");
    }

    private static ClassNode read(String name) throws IOException {
        try (var input = FpsFullscreenChecks.class.getClassLoader().getResourceAsStream(name + ".class")) {
            check(input != null, "native class " + name);
            ClassNode result = new ClassNode();
            new ClassReader(input).accept(result, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return result;
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
