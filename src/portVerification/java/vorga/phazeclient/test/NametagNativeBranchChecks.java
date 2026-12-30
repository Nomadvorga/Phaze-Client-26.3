package vorga.phazeclient.test;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import java.util.*;

/** Native normal/paired name-tag branch coverage, including the direct translucent phase. */
final class NametagNativeBranchChecks implements Opcodes {
    @FunctionalInterface interface Lookup { ClassNode read(String name) throws Exception; }
    private static final String HOST = "net/minecraft/client/renderer/SubmitNodeCollection";
    private static final String PHASE = "net/minecraft/client/renderer/feature/phase/TranslucentFeatureRenderPhase";
    private static final String SUBMIT = "net/minecraft/client/renderer/feature/TextFeatureRenderer$Submit";
    private static final String NODE = "net/minecraft/client/renderer/feature/submit/TranslucentSubmit";
    private static final String PART = "L" + HOST + ";submitNameTagPart(L" + SUBMIT + ";)V";
    private static final String THROUGH = "L" + PHASE + ";submit(L" + NODE + ";)V";
    private static int checks;
    private static void require(boolean ok, String message) { checks++; if (!ok) throw new AssertionError("Nametag native branch: " + message); }
    private static MethodNode method(ClassNode n, String name) {
        return n.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }
    private static Object value(AnnotationNode n, String key) {
        if (n != null && n.values != null) for (int i = 0; i < n.values.size(); i += 2)
            if (key.equals(n.values.get(i))) return n.values.get(i + 1);
        return null;
    }
    private static AnnotationNode wrap(MethodNode m) {
        List<AnnotationNode> all = new ArrayList<>();
        if (m.visibleAnnotations != null) all.addAll(m.visibleAnnotations);
        if (m.invisibleAnnotations != null) all.addAll(m.invisibleAnnotations);
        return all.stream().filter(a -> a.desc.equals("Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;")).findFirst().orElse(null);
    }
    private static String selected(MethodNode wrapper) {
        AnnotationNode annotation = wrap(wrapper);
        if (annotation == null) return "";
        Object raw = value(annotation, "at");
        AnnotationNode at = raw instanceof AnnotationNode a ? a : (AnnotationNode) ((List<?>) raw).getFirst();
        return (String) value(at, "target");
    }
    /** Interpret only the two native control decisions: nonnull name position and boolean local5. */
    private static List<String> nativePath(MethodNode nativeMethod, boolean paired) {
        List<String> calls = new ArrayList<>(); int steps = 0;
        for (AbstractInsnNode i = nativeMethod.instructions.getFirst(); i != null;) {
            require(++steps < nativeMethod.instructions.size() * 2, "finite actual native CFG");
            if (i instanceof MethodInsnNode c && (c.owner.equals(HOST) && c.name.equals("submitNameTagPart")
                    || c.owner.equals(PHASE) && c.name.equals("submit"))) calls.add("L" + c.owner + ";" + c.name + c.desc);
            if (i instanceof JumpInsnNode jump) {
                if (jump.getOpcode() == GOTO) { i = jump.label; continue; }
                AbstractInsnNode previous = i.getPrevious();
                while (previous != null && previous.getOpcode() < 0) previous = previous.getPrevious();
                require(previous instanceof VarInsnNode, "known native conditional input");
                VarInsnNode variable = (VarInsnNode) previous;
                if (jump.getOpcode() == IFNONNULL && variable.getOpcode() == ALOAD && variable.var == 2) {
                    i = jump.label; continue;
                }
                require(jump.getOpcode() == IFEQ && variable.getOpcode() == ILOAD && variable.var == 5,
                        "actual paired-label boolean branch");
                if (!paired) { i = jump.label; continue; }
            }
            if (i.getOpcode() == RETURN) break;
            i = i.getNext();
        }
        return calls;
    }
    private static boolean covered(ClassNode mixin, List<String> path) {
        Set<String> selections = new HashSet<>();
        for (MethodNode wrapper : mixin.methods) if (wrap(wrapper) != null) selections.add(selected(wrapper));
        return selections.containsAll(path);
    }
    static void run(String root, Lookup lookup) throws Exception {
        checks = 0;
        ClassNode nativeClass = Objects.requireNonNull(lookup.read(HOST), "actual native host");
        ClassNode mixin = Objects.requireNonNull(lookup.read(root + "SubmitNodeCollectionNametagMixin"), "compiled mixin");
        MethodNode host = method(nativeClass, "submitNameTag");
        List<String> paired = nativePath(host, true), single = nativePath(host, false);
        require(paired.equals(List.of(PART, THROUGH)), "flag=true reaches opaque part AND direct see-through phase");
        require(single.equals(List.of(PART)), "flag=false reaches one normal-background part");
        require(covered(mixin, paired) && covered(mixin, single), "both real native branch paths are intercepted");
        MethodNode normal = method(mixin, "phaze$drawNametagOverBackdrop"), through = method(mixin, "phaze$drawSeeThroughNametag");
        require(normal.desc.equals("(L" + HOST + ";L" + SUBMIT + ";Lcom/llamalad7/mixinextras/injector/wrapoperation/Operation;)V"), "normal exact native receiver/argument");
        require(through.desc.equals("(L" + PHASE + ";L" + NODE + ";Lcom/llamalad7/mixinextras/injector/wrapoperation/Operation;)V"), "direct exact native receiver/argument");
        require(Integer.valueOf(1).equals(value(wrap(through), "require")) && Integer.valueOf(1).equals(value(wrap(through), "allow")), "direct hook required at exactly one real site");
        for (MethodNode wrapper : List.of(normal, through)) {
            long common = Arrays.stream(wrapper.instructions.toArray()).filter(i -> i instanceof MethodInsnNode c && c.name.equals("phaze$prepareNametag")).count();
            require(common == 1, "both boundaries share one styling/recording dispatcher");
            require(Arrays.stream(wrapper.instructions.toArray()).anyMatch(i -> i instanceof MethodInsnNode c
                    && c.owner.equals("com/llamalad7/mixinextras/injector/wrapoperation/Operation") && c.name.equals("call")), "native fallback retained");
        }
        MethodNode common = method(mixin, "phaze$prepareNametag");
        require(Arrays.stream(common.instructions.toArray()).filter(i -> i instanceof MethodInsnNode c
                && c.owner.equals("vorga/phazeclient/api/system/nametag/NametagBatchRenderer") && c.name.equals("renderPreparedLabel")).count() == 1,
                "single existing prepared-label renderer, no reconstructed background");
        ClassNode missingDirect = new ClassNode(); missingDirect.methods.add(normal);
        require(!covered(missingDirect, paired) && covered(missingDirect, single), "negative: original two-site part-only hook misses native paired background");
        System.out.println("Native nametag branch checks PASSED: " + checks + "; real flag=true/false paths + missing-direct negative");
    }
}
