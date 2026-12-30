package vorga.phazeclient.test.irisprobe;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

/** Examines the actual fresh transformed class, not a hand-written backend fixture. */
public final class ProbeNativeContract {
    public static final String OWNER = "net/irisshaders/iris/opengl/GlShaderBindings";
    public static final String CTOR = "(Ljava/lang/String;Lnet/irisshaders/iris/pipeline/transform/PatchedShader;)V";
    public static final String BIND = "(Lnet/irisshaders/iris/samplers/ProgramSamplers;Lnet/irisshaders/iris/uniforms/buffer/DrawUniforms;)V";
    public static final String GL = "com/mojang/renderpearl/backend/opengl/GlStateManager";

    private ProbeNativeContract() {}

    public static void verifyFreshBindOrder(Path sandbox) {
        Path exported = sandbox.resolve(".mixin.out/class/" + OWNER + ".class");
        try {
            Instant started = ProcessHandle.current().info().startInstant().orElseThrow();
            ProbeSourceChecks.require(!Files.getLastModifiedTime(exported).toInstant().isBefore(started), "Stale Iris Mixin export " + exported);
            ClassNode node = read(Files.readAllBytes(exported));
            MethodNode bind = method(node, "bind", BIND);
            int world = -1, animation = -1, observer = -1, useProgram = -1;
            int worldCount = 0, animationCount = 0, observerCount = 0;
            int index = 0;
            for (var instruction : bind.instructions) {
                if (instruction instanceof MethodInsnNode call) {
                    if (call.owner.equals(GL) && call.name.equals("_glUseProgram") && call.desc.equals("(I)V")) useProgram = index;
                    if (call.owner.equals(OWNER)) {
                        if (call.name.endsWith("phaze$uploadWorldColorUniforms")) { world = index; worldCount++; }
                        if (call.name.endsWith("phaze$bindSectionAnimation")) { animation = index; animationCount++; }
                        if (call.name.endsWith("probe$observeBind")) { observer = index; observerCount++; }
                    }
                }
                index++;
            }
            ProbeSourceChecks.require(worldCount == 1 && animationCount == 1 && observerCount == 1,
                    "Expected exactly one world upload, section upload and observer in native bind");
            ProbeSourceChecks.require(useProgram >= 0 && world > useProgram && animation > useProgram
                    && observer > world && observer > animation,
                    "Observer must follow actual glUseProgram and BOTH product uniform upload callbacks");
            requireMerged(node, "probe$observeBind", "vorga.phazeclient.test.irisprobe.mixin.GlShaderBindingsProbeMixin");
            requireMerged(node, "phaze$uploadWorldColorUniforms", "vorga.phazeclient.mixins.iris.IrisProgramWorldColorMixin");
            requireMerged(node, "phaze$bindSectionAnimation", "vorga.phazeclient.mixins.iris.IrisExtendedShaderChunkAnimatorMixin");
            System.out.println("Iris active probe transformed bind order verified: world=" + world + ", animation=" + animation + ", observer=" + observer);
        } catch (IOException failure) {
            throw new AssertionError("Missing actual Iris Mixin export " + exported, failure);
        }
    }

    public static void verifyUntransformedBackend(byte[] bytes) {
        ClassNode node = read(bytes);
        ProbeSourceChecks.require(OWNER.equals(node.name), "Wrong native backend class");
        MethodNode ctor = method(node, "<init>", CTOR);
        requireCalls(ctor, GL, "glShaderSource", "(ILjava/lang/String;)V", 1);
        requireCalls(ctor, GL, "glCompileShader", "(I)V", 1);
        requireCalls(ctor, GL, "glAttachShader", "(II)V", 1);
        requireCalls(ctor, GL, "glLinkProgram", "(I)V", 1);
        requireCalls(ctor, "net/irisshaders/iris/pipeline/transform/PatchedShader", "sources", "()Ljava/util/Map;", 1);
        MethodNode bind = method(node, "bind", BIND);
        requireCalls(bind, GL, "_glUseProgram", "(I)V", 1);
        requireCalls(bind, OWNER, "finishCompilation", "()V", 1);
        ProbeSourceChecks.require(node.fields.stream().anyMatch(f -> f.name.equals("program") && f.desc.equals("I")
                && (f.access & 0x11) == 0x11), "Missing real public final linked program ID");
    }

    private static void requireMerged(ClassNode node, String suffix, String source) {
        ProbeSourceChecks.require(node.methods.stream().anyMatch(m -> m.name.endsWith(suffix)
                        && m.visibleAnnotations != null && m.visibleAnnotations.stream().anyMatch(a ->
                        a.desc.equals("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;")
                                && a.values != null && a.values.contains(source))),
                "Wrong merged callback origin " + suffix);
    }

    private static void requireCalls(MethodNode method, String owner, String name, String desc, int expected) {
        int found = 0;
        for (var instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name) && call.desc.equals(desc)) found++;
        }
        ProbeSourceChecks.require(found == expected, "Native call count changed: " + method.name + " -> " + owner + "." + name + desc + " = " + found);
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst()
                .orElseThrow(() -> new AssertionError("Missing native method " + name + desc));
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return node;
    }
}
