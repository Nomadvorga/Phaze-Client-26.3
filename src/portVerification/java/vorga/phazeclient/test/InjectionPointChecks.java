package vorga.phazeclient.test;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import vorga.phazeclient.mixins.PhazeMixinPlugin.ExordiumLayout;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class InjectionPointChecks {
    private static void reservedMixinPackage() {
        var helper = new ClassNode(); helper.name = "sample/mixins/WorldNametagText";
        var actual = new ClassNode(); actual.name = "sample/mixins/ActualMixin";
        Set<String> mixins = Set.of(actual.name, "sample/mixins/Container$Accessor");
        check(!MixinTargetChecks.reservedPackageClassAllowed(helper, "sample/mixins/Plugin", mixins),
                "ordinary helper cannot be directly loaded from a reserved mixin package");
        check(MixinTargetChecks.reservedPackageClassAllowed(actual, null, mixins), "actual mixins remain valid");
        var plugin = new ClassNode(); plugin.name = "sample/mixins/Plugin";
        check(MixinTargetChecks.reservedPackageClassAllowed(plugin, plugin.name, mixins), "configured plugin is loaded before package registration");
        var container = new ClassNode(); container.name = "sample/mixins/Container";
        check(MixinTargetChecks.reservedPackageClassAllowed(container, null, mixins), "empty nested-mixin namespace is valid");
        container.fields.add(new FieldNode(Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, "PINNED_DESCRIPTOR", "Ljava/lang/String;", null, "()V"));
        check(MixinTargetChecks.reservedPackageClassAllowed(container, null, mixins), "inlined namespace constants do not load their container");
        container.methods.add(new MethodNode(Opcodes.ACC_STATIC, "helper", "()V", null, null));
        check(!MixinTargetChecks.reservedPackageClassAllowed(container, null, mixins), "namespace cannot disguise an ordinary callable helper");
    }

    public static void main(String[] args) {
        layouts();
        captures();
        superCallReceiver();
        accessorInterface();
        reservedMixinPackage();
        var method = new MethodNode(0, "probe", "(JI)I", null, null);
        method.visitInsn(Opcodes.ICONST_M1);
        method.visitIntInsn(Opcodes.BIPUSH, 13);
        method.visitIntInsn(Opcodes.SIPUSH, 13);
        method.visitLdcInsn(13);
        method.visitVarInsn(Opcodes.ISTORE, 3);
        method.visitVarInsn(Opcodes.ISTORE, 4);
        method.visitInsn(Opcodes.IRETURN);
        method.visitInsn(Opcodes.IRETURN);
        method.visitInsn(Opcodes.RETURN);
        method.visitVarInsn(Opcodes.ASTORE, 3);
        var constant = at("CONSTANT");
        constant.visit("args", List.of("intValue=13"));
        check(InjectionPoints.candidates(method, constant, 0, 8, -1, -1).equals(List.of(1, 2, 3)), "int encodings");
        check(InjectionPoints.candidates(method, constant, 2, 2, -1, -1).equals(List.of(2)), "inclusive slice");
        check(InjectionPoints.candidates(method, at("RETURN"), 0, 8, -1, -1).equals(List.of(6, 7)), "typed returns");
        check(InjectionPoints.candidates(method, at("TAIL"), 0, 8, -1, -1).equals(List.of(7)), "tail");
        check(InjectionPoints.candidates(method, at("STORE"), 0, 9, 3, Opcodes.ISTORE).equals(List.of(4)), "argument stores");
        check(InjectionPoints.withinBounds(2, 2, 2) && !InjectionPoints.withinBounds(1, 2, 2)
                && !InjectionPoints.withinBounds(3, 2, 2) && !InjectionPoints.withinBounds(0, 0, -1)
                && !InjectionPoints.withinBounds(2, 0, 0) && InjectionPoints.withinBounds(2, 2, 0), "total bounds");

        var host = new MethodNode(0, "drawHitbox", "()V", null, null);
        var target = new ClassNode();
        target.name = "Example";
        target.methods.add(host);
        check(MixinTargetChecks.declared(target, "LOther;drawHitbox()V").isEmpty()
                && MixinTargetChecks.declared(target, "LExample;drawHitbox()V").equals(List.of(host)), "target owner");
        var handler = new MethodNode(0, "ordinalProbe", "()V", null, null);
        var redirect = new AnnotationNode("Lorg/spongepowered/asm/mixin/injection/Redirect;");
        var point = at("INVOKE");
        point.visit("target", "LExample;draw()V");
        point.visit("ordinal", 2);
        for (int i = 0; i < 4; i++) host.visitMethodInsn(Opcodes.INVOKESTATIC, "Example", "draw", "()V", false);
        var audit = new InjectionPoints();
        var mixin = "InjectionPointFixture";
        check(audit.select(mixin, handler, redirect, host, point, "Example").equals(List.of(2)), "ordinal");
        check(MixinTargetChecks.signatureMatches(handler, host, host.instructions.getFirst(), redirect), "redirect");
        handler.desc = "(I)V";
        check(!MixinTargetChecks.signatureMatches(handler, host, host.instructions.getFirst(), redirect), "bad redirect");
        point.values.set(point.values.size() - 1, 1);
        reject(() -> audit.select(mixin, handler, redirect, host, point, "Example"), "before ordinal");
        point.values.set(point.values.size() - 1, 2);
        host.visitMethodInsn(Opcodes.INVOKESTATIC, "Example", "draw", "()V", false);
        reject(() -> audit.select(mixin, handler, redirect, host, point, "Example"), "before ordinal");
        reject(() -> InjectionPoints.candidates(host, at("UNKNOWN"), 0, 2, -1, -1), "unsupported");
    }

    private static void accessorInterface() {
        var mixin = new ClassNode();
        mixin.access = Opcodes.ACC_INTERFACE;
        var target = new ClassNode();
        var accessor = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "getRenderer", "()Ljava/lang/Object;", null, null);
        accessor.visitAnnotation("Lorg/spongepowered/asm/mixin/gen/Accessor;", true);
        mixin.methods.add(accessor);
        check(MixinTargetChecks.interfaceTargetMatches(mixin, target), "pure accessor interface targets class");
        mixin.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, "getState", "()Ljava/lang/Object;", null, null));
        check(!MixinTargetChecks.interfaceTargetMatches(mixin, target), "default helper changes accessor interface into incompatible interface mixin");
        mixin.methods.getLast().access |= Opcodes.ACC_SYNTHETIC;
        check(MixinTargetChecks.interfaceTargetMatches(mixin, target), "synthetic bridge does not force ordinary interface classification");
        mixin.methods.getLast().access &= ~Opcodes.ACC_SYNTHETIC;
        target.access = Opcodes.ACC_INTERFACE;
        check(MixinTargetChecks.interfaceTargetMatches(mixin, target), "ordinary interface mixin can target interface");
    }

    private static void superCallReceiver() {
        var host = new MethodNode(0, "render", "()V", null, null);
        var call = new MethodInsnNode(Opcodes.INVOKESPECIAL, "Superclass", "render", "()V", false);
        var wrap = new AnnotationNode("Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;");
        var handler = new MethodNode(0, "wrap", "(LSuperclass;Lcom/llamalad7/mixinextras/injector/wrapoperation/Operation;)V", null, null);
        check(!MixinTargetChecks.signatureMatches(handler, host, call, wrap, "Subclass"),
                "super wrapper rejects superclass receiver despite INVOKESPECIAL owner");
        handler.desc = "(LSubclass;Lcom/llamalad7/mixinextras/injector/wrapoperation/Operation;)V";
        check(MixinTargetChecks.signatureMatches(handler, host, call, wrap, "Subclass"),
                "super wrapper uses actual enclosing receiver");
        call.setOpcode(Opcodes.INVOKEVIRTUAL);
        check(!MixinTargetChecks.signatureMatches(handler, host, call, wrap, "Subclass"),
                "ordinary virtual wrapper retains called owner");
        handler.desc = "(LSuperclass;Lcom/llamalad7/mixinextras/injector/wrapoperation/Operation;)V";
        check(MixinTargetChecks.signatureMatches(handler, host, call, wrap, "Subclass"),
                "ordinary virtual wrapper accepts called owner");
    }

    private static void captures() {
        var host = new MethodNode(0, "render", "(J)V", null, null);
        var start = new LabelNode();
        var end = new LabelNode();
        host.instructions.add(start);
        host.visitInsn(Opcodes.NOP);
        host.instructions.add(end);
        host.visitInsn(Opcodes.RETURN);
        host.localVariables.add(new LocalVariableNode("item", "I", null, start, end, 3));
        var injector = new AnnotationNode("Lorg/spongepowered/asm/mixin/injection/Inject;");
        var callback = "(JLorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;I)V";
        var handler = new MethodNode(0, "before", callback, null, null);
        handler.visitParameterAnnotation(2, "Lcom/llamalad7/mixinextras/sugar/Local;", false);
        var selectors = new ArgumentSelectors();
        var errors = new ArrayList<String>();
        selectors.auditCaptures("live", handler, injector, host, 1, errors);
        check(errors.isEmpty(), "unique live local");
        selectors.auditCaptures("expired", handler, injector, host, 2, errors);
        host.localVariables.add(new LocalVariableNode("other", "I", null, start, end, 4));
        selectors.auditCaptures("ambiguous", handler, injector, host, 1, errors);
        check(errors.size() == 2, "expired and ambiguous locals");
        errors.clear();
        handler = new MethodNode(0, "before", callback, null, null);
        injector.visitEnum("locals", "Lorg/spongepowered/asm/mixin/injection/callback/LocalCapture;", "CAPTURE_FAILHARD");
        selectors.auditCaptures("tail", handler, injector, host, 1, errors);
        check(errors.isEmpty(), "capture after a wide parameter");
        host.localVariables.getFirst().desc = "F";
        selectors.auditCaptures("tail", handler, injector, host, 1, errors);
        check(errors.size() == 1, "mismatched capture");
    }

    private static void layouts() {
        String root = "dev/tr7zw/exordium/";
        var legacy = new HashSet<>(Set.of(root + "components/BufferInstance", root + "render/BufferedComponent",
                root + "components/HudBuffer", root + "util/DelayedRenderCallManager"));
        var modern = Set.of(root + "components/BufferInstance", root + "components/BufferedComponent",
                root + "compat/CustomRenderHook");
        check(ExordiumLayout.detect(name -> false) == ExordiumLayout.ABSENT, "no Exordium");
        check(ExordiumLayout.detect(legacy::contains) == ExordiumLayout.COMPONENTS, "component layout");
        check(ExordiumLayout.detect(modern::contains) == ExordiumLayout.MAIN_BUFFER, "main buffer layout");
        for (String mixin : List.of("ExordiumBufferInstanceMixin", "ExordiumHudBufferMixin",
                "ExordiumBufferedComponentMixin", "ExordiumDelayedRenderCallManagerMixin", "ExordiumMainBufferMixin")) {
            for (var layout : ExordiumLayout.values()) {
                var active = mixin.equals("ExordiumMainBufferMixin") ? ExordiumLayout.MAIN_BUFFER : ExordiumLayout.COMPONENTS;
                check(layout.applies(mixin) == (layout == active), layout + " " + mixin);
            }
        }
        legacy.addAll(modern);
        check(ExordiumLayout.detect(legacy::contains) == ExordiumLayout.UNSUPPORTED, "mixed Exordium jars");
        check(ExordiumLayout.detect(name -> name.endsWith("/BufferInstance")) == ExordiumLayout.UNSUPPORTED, "partial jar");
    }

    private static AnnotationNode at(String kind) {
        var at = new AnnotationNode("Lorg/spongepowered/asm/mixin/injection/At;");
        at.visit("value", kind);
        return at;
    }

    private static void reject(Runnable check, String expected) {
        try {
            check.run();
        } catch (IllegalArgumentException error) {
            if (error.getMessage().contains(expected)) return;
            throw error;
        }
        throw new AssertionError("Expected rejection for " + expected);
    }

    private static void check(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }
}
