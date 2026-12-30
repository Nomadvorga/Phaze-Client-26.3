package vorga.phazeclient.test;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.*;

import java.util.*;

/** Exact Iris 1.12 OpenGL compilation/bind ABI, plus execution of the submitted source-map adapter. */
final class IrisNativeChecks {
    @FunctionalInterface interface Lookup { ClassNode read(String name) throws Exception; }
    private static final String BINDINGS = "net/irisshaders/iris/opengl/GlShaderBindings";
    private static final String CTOR = "(Ljava/lang/String;Lnet/irisshaders/iris/pipeline/transform/PatchedShader;)V";
    private static final String BIND = "(Lnet/irisshaders/iris/samplers/ProgramSamplers;Lnet/irisshaders/iris/uniforms/buffer/DrawUniforms;)V";
    private static int checks;

    static void run(String root, Lookup lookup) throws Exception {
        checks = 0;
        ClassNode nativeClass = lookup.read(BINDINGS);
        if (nativeClass == null) return; // Ordinary base profiles do not ship Iris.
        require(nativeClass.fields.stream().anyMatch(f -> f.name.equals("program") && f.desc.equals("I")
                && (f.access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL)) == (Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL)), "actual linked program field");
        MethodNode ctor = method(nativeClass, "<init>", CTOR), bind = method(nativeClass, "bind", BIND);
        require(calls(ctor, "net/irisshaders/iris/pipeline/transform/PatchedShader", "sources") == 1
                && calls(ctor, "com/mojang/renderpearl/backend/opengl/GlStateManager", "glShaderSource") == 1
                && calls(ctor, "com/mojang/renderpearl/backend/opengl/GlStateManager", "glCompileShader") == 1,
                "one real source-map read feeds per-stage native shader compilation");
        int nameWrite = -1, sourcesRead = -1, nativeCompile = -1, index = 0;
        for (AbstractInsnNode insn : ctor.instructions) {
            if (insn instanceof FieldInsnNode field && field.getOpcode() == Opcodes.PUTFIELD && field.owner.equals(BINDINGS) && field.name.equals("name")) nameWrite = index;
            if (insn instanceof MethodInsnNode call && call.name.equals("sources")) sourcesRead = index;
            if (insn instanceof MethodInsnNode call && call.name.equals("glShaderSource")) nativeCompile = index;
            index++;
        }
        require(nameWrite >= 0 && nameWrite < sourcesRead && sourcesRead < nativeCompile, "real program name available before source patch and compilation");
        require(calls(bind, BINDINGS, "finishCompilation") == 1
                && calls(bind, "com/mojang/renderpearl/backend/opengl/GlStateManager", "_glUseProgram") == 1
                && Arrays.stream(bind.instructions.toArray()).filter(i -> i.getOpcode() == Opcodes.RETURN).count() == 1,
                "native bind completes compilation/selects same program before unique TAIL");
        ClassNode source = lookup.read(root + "iris/IrisGlShaderChunkAnimatorMixin");
        hook(source, "phaze$injectIrisShaderPatches", "Lcom/llamalad7/mixinextras/injector/ModifyExpressionValue;", "<init>" + CTOR);
        for (MethodNode method : source.methods) for (AbstractInsnNode insn : method.instructions)
            if (insn instanceof MethodInsnNode call) require(!call.owner.equals("vorga/phazeclient/base/util/shader/ChunkAnimatorShaderPatcher"), "native region-buffer animation never also installs generic ABI");
        require(source.methods.stream().mapToInt(m -> calls(m, "vorga/phazeclient/base/util/shader/IrisWorldColorShaderPatcher", "patchProgram")).sum() == 1,
                "one orchestrator composes section animation/world/sky/entity/fluid patchers per stage");
        ClassNode color = lookup.read(root + "iris/IrisProgramWorldColorMixin");
        hook(color, "phaze$uploadWorldColorUniforms", "Lorg/spongepowered/asm/mixin/injection/Inject;", "bind" + BIND);
        require(calls(method(color, "phaze$uploadWorldColorUniforms", null), "vorga/phazeclient/api/system/colorcorrection/WorldColorShaderHelper", "registerProgramInstance") == 1
                && calls(method(color, "phaze$uploadWorldColorUniforms", null), "vorga/phazeclient/api/system/colorcorrection/WorldColorShaderHelper", "uploadTerrainUniforms") == 1, "actual linked-program registration and color upload retained");
        ClassNode animation = lookup.read(root + "iris/IrisExtendedShaderChunkAnimatorMixin");
        hook(animation, "phaze$bindSectionAnimation", "Lorg/spongepowered/asm/mixin/injection/Inject;", "bind" + BIND);
        MethodNode apply = method(animation, "phaze$bindSectionAnimation", null);
        require(calls(apply, "org/lwjgl/opengl/GL20", "glGetUniformLocation") == 2
                && calls(apply, "vorga/phazeclient/implement/chunkanimator/IrisSectionAnimBinding", "apply") == 1,
                "per-linked-program section buffer/params locations and real upload retained");
        ClassNode uploader = lookup.read("vorga/phazeclient/implement/chunkanimator/IrisSectionAnimBinding");
        require(calls(method(uploader, "apply", null), "vorga/phazeclient/implement/features/modules/world/ChunkAnimator", "nativeAnimationModeIndex") == 1,
                "native mode3 Scale ABI is uploaded rather than generic mode2");
        sourceProperties(source);
        System.out.println("Iris 1.12 native compilation/binding/source properties: " + checks + " checks PASSED");
    }

    private static void hook(ClassNode node, String name, String annotation, String host) {
        require(node != null, "compiled native Iris adapter");
        AnnotationNode target = annotation(node.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Mixin;");
        require(List.of(BINDINGS.replace('/', '.')).equals(MixinTargetChecks.value(target, "targets")), "actual native backend target");
        AnnotationNode hook = annotation(method(node, name, null).visibleAnnotations, annotation);
        require(hook != null && List.of(host).equals(MixinTargetChecks.value(hook, "method"))
                && Integer.valueOf(1).equals(MixinTargetChecks.value(hook, "require"))
                && Integer.valueOf(1).equals(MixinTargetChecks.value(hook, "allow")), "exact required single native hook");
    }

    private static void sourceProperties(ClassNode source) throws Exception {
        // Copy actual submitted class/lambda instructions into an ordinary verifier-only class.
        ClassNode probe = new ClassNode();
        source.accept(new ClassRemapper(probe, new SimpleRemapper(Map.of(source.name, "phaze/verification/IrisSourceProbe"))));
        probe.access &= ~Opcodes.ACC_ABSTRACT; probe.visibleAnnotations = null; probe.invisibleAnnotations = null;
        for (FieldNode field : probe.fields) { field.access &= ~Opcodes.ACC_FINAL; field.visibleAnnotations = null; field.invisibleAnnotations = null; }
        for (MethodNode method : probe.methods) { method.visibleAnnotations = null; method.invisibleAnnotations = null; }
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS); probe.accept(writer);
        class ProbeLoader extends ClassLoader { Class<?> define(byte[] bytes) { return defineClass(null, bytes, 0, bytes.length); } }
        Class<?> type = new ProbeLoader().define(writer.toByteArray()); Object instance = type.getConstructor().newInstance();
        var name = type.getDeclaredField("name"); name.setAccessible(true); name.set(instance, "gbuffers_terrain");
        var patch = type.getDeclaredMethod("phaze$injectIrisShaderPatches", Map.class); patch.setAccessible(true);
        Class<?> stages = Class.forName("net.irisshaders.iris.pipeline.transform.PatchShaderType");
        Object vertex = stages.getField("VERTEX").get(null), fragment = stages.getField("FRAGMENT").get(null);
        String raw = "#version 330 core\nuint iris_RegionID;\nuint _draw_id;\nvec3 _vert_position;\nvec4 _vert_color;\nfloat mc_chunkFade;\nvoid main(){ _draw_id=0u; _vert_init(); mc_chunkFade=1.0; vec3 position=_vert_position; }\n";
        String frag = "#version 330 core\nuniform sampler2D u_BlockTex;\nout vec4 fragColor;\nvoid main(){fragColor = vec4(1.0);}\n";
        Map<Object, String> inputs = new LinkedHashMap<>(); inputs.put(vertex, raw); inputs.put(fragment, frag);
        Map<?, ?> result = (Map<?, ?>) patch.invoke(instance, inputs);
        require(inputs.get(vertex).equals(raw) && inputs.get(fragment).equals(frag), "immutable native input remains untouched");
        require(new ArrayList<>(result.keySet()).equals(new ArrayList<>(inputs.keySet())), "all stage keys/order retained");
        String output = (String) result.get(vertex);
        require(output.contains("uniform samplerBuffer u_PhazeChunkAnim;") && !output.contains("u_PhazeChunkAnimMode"), "only one native animation ABI");
        require(output.indexOf("int phazeAnimIndex") > output.indexOf("_vert_init();")
                && output.indexOf("int phazeAnimIndex") < output.indexOf("vec3 position=_vert_position"), "animate after decode and before pack transform");
        require(output.contains("iris_RegionID * 256u + _draw_id") && output.contains("u_PhazeChunkAnimParams.w == 3.0")
                && output.contains("1.0 - phazeAnim"), "native row and inverse Scale payload retained");
        require(((String) result.get(fragment)).contains("phazeApplyWorldColorCorrection"), "fragment world color composition retained");
        require(result.equals(patch.invoke(instance, result)), "submitted pipeline is idempotent");
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        List<MethodNode> methods = node.methods.stream().filter(m -> m.name.equals(name) && (desc == null || m.desc.equals(desc))).toList();
        require(methods.size() == 1, "unique native method " + node.name + "." + name); return methods.getFirst();
    }
    private static int calls(MethodNode method, String owner, String name) {
        int result = 0; for (AbstractInsnNode insn : method.instructions)
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)) result++;
        return result;
    }
    private static AnnotationNode annotation(List<AnnotationNode> annotations, String desc) {
        if (annotations != null) for (AnnotationNode annotation : annotations) if (annotation.desc.equals(desc)) return annotation;
        return null;
    }
    private static void require(boolean value, String message) { checks++; if (!value) throw new AssertionError("Iris native ABI: " + message); }
}
