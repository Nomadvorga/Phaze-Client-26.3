package vorga.phazeclient.test;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import java.util.*;

/** The registered native Tab name hook must compose the source pop count once, before its badge. */
final class TabTotemHookChecks {
    private static final String MODULE = "vorga/phazeclient/implement/features/modules/hud/TotemCounterHud";
    private static final String TEXT = "net/minecraft/network/chat/Component";
    private static final String ENTRY = "net/minecraft/client/multiplayer/PlayerInfo";
    private static final String HOST = "net/minecraft/client/gui/components/PlayerTabOverlay";
    private static final String NAME = "getNameForDisplay";
    private static final String UUID_GETTER = "id";
    @FunctionalInterface interface Reader { ClassNode apply(String name) throws Exception; }

    static void run(String root, Set<String> registered, Reader read) throws Exception {
        String owner = root + "PlayerListHudMixin";
        require(registered.contains(owner), "native Tab mixin registered");
        ClassNode mixin = Objects.requireNonNull(read.apply(owner), owner);
        MethodNode handler = exact(mixin, "phaze$editTabName", "(L" + TEXT + ";L" + ENTRY + ";)L" + TEXT + ";");
        AnnotationNode hook = annotation(handler, "Lcom/llamalad7/mixinextras/injector/ModifyReturnValue;");
        require(hook != null && Objects.equals(value(hook, "method"), List.of(NAME)), "real native name RETURN host");
        Object point = value(hook, "at");
        AnnotationNode at = point instanceof List<?> list && list.size() == 1 ? (AnnotationNode) list.getFirst()
                : point instanceof AnnotationNode node ? node : null;
        require(at != null && Objects.equals(value(at, "value"), "RETURN"), "decorate actual native name result");
        exact(Objects.requireNonNull(read.apply(HOST), HOST), NAME, "(L" + ENTRY + ";)L" + TEXT + ";");
        exact(Objects.requireNonNull(read.apply(ENTRY), ENTRY), "getProfile", "()Lcom/mojang/authlib/GameProfile;");
        exact(Objects.requireNonNull(read.apply("com/mojang/authlib/GameProfile")), UUID_GETTER, "()Ljava/util/UUID;");
        exact(Objects.requireNonNull(read.apply(MODULE)), "decorateTab", "(L" + TEXT + ";Ljava/util/UUID;)L" + TEXT + ";");
        List<MethodInsnNode> decorators = new ArrayList<>();
        for (String name : registered) for (MethodNode method : Objects.requireNonNull(read.apply(name), name).methods)
            for (AbstractInsnNode instruction : method.instructions)
                if (instruction instanceof MethodInsnNode call && call.owner.equals(MODULE) && call.name.equals("decorateTab")) {
                    require(name.equals(owner) && method == handler, "no competing pop-count decorator in another registered hook");
                    decorators.add(call);
                }
        require(decorators.size() == 1, "exactly one pop-count invocation across all registered mixins, found " + decorators.size());
        checkWiring(handler, decorators.getFirst());
        System.out.println("Tab totem native wiring/order: sole decorator with profile UUID PASSED");
    }

    private static void checkWiring(MethodNode handler, MethodInsnNode decorate) {
        require(decorate.getOpcode() == Opcodes.INVOKEVIRTUAL
                && decorate.desc.equals("(L" + TEXT + ";Ljava/util/UUID;)L" + TEXT + ";"), "real pop-count ABI");
        List<AbstractInsnNode> real = new ArrayList<>();
        for (AbstractInsnNode instruction : handler.instructions) if (instruction.getOpcode() >= 0) real.add(instruction);
        int i = real.indexOf(decorate);
        require(i >= 5 && i + 1 < real.size(), "complete native decorator arguments/result");
        require(call(real.get(i - 5), MODULE, "getInstance", "()L" + MODULE + ";"), "actual singleton receiver");
        require(local(real.get(i - 4), Opcodes.ALOAD, 1), "decorate the already rewritten name");
        require(local(real.get(i - 3), Opcodes.ALOAD, 2), "use the current Tab row entry");
        require(call(real.get(i - 2), ENTRY, "getProfile", "()Lcom/mojang/authlib/GameProfile;"), "actual row profile");
        require(call(real.get(i - 1), "com/mojang/authlib/GameProfile", UUID_GETTER, "()Ljava/util/UUID;"), "actual row UUID, never display-name identity");
        require(local(real.get(i + 1), Opcodes.ASTORE, 1), "retain the decorated result for badge and return");
        int style = index(real, "vorga/phazeclient/implement/features/modules/hud/TabEditor", "styleOwnName");
        int team = index(real, "vorga/phazeclient/mixins/PlayerListHudMixin", "phaze$colorTeammate");
        int hidden = index(real, "vorga/phazeclient/implement/features/modules/chat/NickHider", "rewrite");
        int badge = index(real, "vorga/phazeclient/base/util/PhazeBadgeUtil", "withBadge");
        require(style < team && team < hidden && hidden < i - 5 && i + 1 < badge,
                "source composition order: own-name, team, NickHider, pop count, badge");
        // A jump around the decorator would retain the missing-call bug on a runtime branch.
        int start = handler.instructions.indexOf(real.get(i - 5)), end = handler.instructions.indexOf(decorate);
        for (AbstractInsnNode instruction : handler.instructions) if (instruction instanceof JumpInsnNode jump) {
            int from = handler.instructions.indexOf(jump), to = handler.instructions.indexOf(jump.label);
            require(!(from < start && to > end), "no runtime branch bypasses pop-count composition");
        }
    }

    private static int index(List<AbstractInsnNode> instructions, String owner, String name) {
        int result = -1;
        for (int i = 0; i < instructions.size(); i++) if (instructions.get(i) instanceof MethodInsnNode call
                && call.owner.equals(owner) && call.name.equals(name)) {
            require(result == -1, "unambiguous composition stage " + name); result = i;
        }
        require(result >= 0, "composition stage exists: " + name); return result;
    }
    private static boolean call(AbstractInsnNode instruction, String owner, String name, String descriptor) {
        return instruction instanceof MethodInsnNode method && method.owner.equals(owner)
                && method.name.equals(name) && method.desc.equals(descriptor);
    }
    private static boolean local(AbstractInsnNode instruction, int opcode, int slot) {
        return instruction instanceof VarInsnNode variable && variable.getOpcode() == opcode && variable.var == slot;
    }
    private static MethodNode exact(ClassNode owner, String name, String descriptor) {
        return owner.methods.stream().filter(method -> method.name.equals(name) && method.desc.equals(descriptor))
                .reduce((a, b) -> { throw new AssertionError("Ambiguous " + owner.name + "." + name + descriptor); })
                .orElseThrow(() -> new AssertionError("Missing " + owner.name + "." + name + descriptor));
    }
    private static AnnotationNode annotation(MethodNode method, String descriptor) {
        for (List<AnnotationNode> list : Arrays.asList(method.visibleAnnotations, method.invisibleAnnotations))
            if (list != null) for (AnnotationNode node : list) if (node.desc.equals(descriptor)) return node;
        return null;
    }
    private static Object value(AnnotationNode annotation, String key) {
        if (annotation.values != null) for (int i = 0; i < annotation.values.size(); i += 2)
            if (annotation.values.get(i).equals(key)) return annotation.values.get(i + 1);
        return null;
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError("Tab totem native wiring/order: " + message);
    }
}
