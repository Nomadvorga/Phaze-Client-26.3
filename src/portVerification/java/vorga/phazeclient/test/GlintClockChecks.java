package vorga.phazeclient.test;

import org.objectweb.asm.tree.*;
import java.util.*;

/** A texture-time source must be integrated exactly once across the complete registered mixin set. */
final class GlintClockChecks {
    private static final String CLOCK = "vorga/phazeclient/base/util/render/GlintTextureClock";
    private static final String OWNER = "net/minecraft/client/renderer/rendertype/TextureTransform";
    private static final String HOST = "setupGlintTexturing(F)Lorg/joml/Matrix4f;";

    @FunctionalInterface interface Reader { ClassNode apply(String name) throws Exception; }

    static void run(String root, Set<String> registered, Reader read) throws Exception {
        List<String> integrations = new ArrayList<>();
        for (String name : registered) {
            ClassNode type = Objects.requireNonNull(read.apply(name), name);
            for (MethodNode method : type.methods) {
                for (AbstractInsnNode instruction : method.instructions) {
                    if (!(instruction instanceof MethodInsnNode call) || !call.owner.equals(CLOCK)
                            || !call.name.equals("sample")) continue;
                    check(call.desc.equals("(JZD)J"), "real glint clock ABI");
                    integrations.add(name + "." + method.name + method.desc);
                    AnnotationNode injector = find(method, "Lcom/llamalad7/mixinextras/injector/ModifyExpressionValue;");
                    check(injector != null && Objects.equals(value(injector, "require"), 1)
                            && Objects.equals(value(injector, "allow"), 1), "one required bounded time modifier");
                    check(Objects.equals(value(injector, "method"), List.of(HOST)), "native texture transform host");
                    @SuppressWarnings("unchecked") List<AnnotationNode> points = (List<AnnotationNode>) value(injector, "at");
                    check(points != null && points.size() == 1
                            && Objects.equals(value(points.getFirst(), "value"), "INVOKE")
                            && Objects.equals(value(points.getFirst(), "target"), "Lnet/minecraft/util/Util;getMillis()J"),
                            "actual native elapsed-time callsite");
                }
            }
        }
        check(integrations.equals(List.of(root + "GlintTextureTransformMixin.phaze$integrateGlintTime(J)J")),
                "exactly one integration across ALL registered mixins; duplicate integration squares configured speed: " + integrations);
        ClassNode nativeType = Objects.requireNonNull(read.apply(OWNER), OWNER);
        List<MethodNode> hosts = nativeType.methods.stream().filter(m -> (m.name + m.desc).equals(HOST)).toList();
        check(hosts.size() == 1, "native transform exists once");
        int nativeCalls = 0;
        for (AbstractInsnNode instruction : hosts.getFirst().instructions)
            if (instruction instanceof MethodInsnNode call && call.owner.equals("net/minecraft/util/Util")
                    && call.name.equals("getMillis") && call.desc.equals("()J")) nativeCalls++;
        check(nativeCalls == 1, "one native time source");
        System.out.println("Glint clock composition: sole required native integration PASSED");
    }

    private static AnnotationNode find(MethodNode method, String descriptor) {
        for (List<AnnotationNode> list : Arrays.asList(method.visibleAnnotations, method.invisibleAnnotations))
            if (list != null) for (AnnotationNode annotation : list) if (annotation.desc.equals(descriptor)) return annotation;
        return null;
    }
    private static Object value(AnnotationNode node, String key) {
        if (node.values != null) for (int i = 0; i < node.values.size(); i += 2)
            if (node.values.get(i).equals(key)) return node.values.get(i + 1);
        return null;
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError("Glint clock composition: " + message);
    }
}
