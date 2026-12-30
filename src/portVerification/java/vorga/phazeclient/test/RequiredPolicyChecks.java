package vorga.phazeclient.test;

import com.google.gson.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Positive source contracts are checked against real native handler bytecode, never source aliases. */
final class RequiredPolicyChecks {
    @FunctionalInterface interface Lookup { ClassNode read(String owner) throws Exception; }
    private static int checked;
    private static final String SOURCE = "7e5609e79632455ff28482aaf3fcffd54837251b2ba1ac7d88469c94b54914cd";

    static void run(String root, Set<String> registered, int defaultRequire, Lookup lookup) throws Exception {
        selfTest();
        JsonObject inventory = JsonParser.parseString(Files.readString(Path.of("src/portVerification/resources/required-positive.json"))).getAsJsonObject();
        check(inventory.get("referenceHead").getAsString().equals("97df6be74e646f582c2d292fd200026d902a71c9"), "pinned source revision");
        Set<String> ids = new TreeSet<>();
        for (JsonElement element : inventory.getAsJsonArray("rows")) {
            JsonObject row = element.getAsJsonObject(); String id = row.get("source").getAsString();
            check(ids.add(id) && row.get("sourceRequire").getAsInt() > 0, id + " unique positive source contract");
            String status = row.get("status").getAsString();
            check(Set.of("PRESERVED_REQUIRED", "COMPOSED_REQUIRED", "GATED_OPTIONAL", "UNSUPPORTED_WITH_REASON").contains(status), id + " reviewed status");
            check(!row.get("reason").getAsString().isBlank(), id + " semantic rationale");
            check(!status.equals("UNSUPPORTED_WITH_REASON"), id + " unsupported: " + row.get("reason"));
            Map<String, MethodNode> hooks = new HashMap<>();
            for (JsonElement hookElement : row.getAsJsonArray("hooks")) {
                JsonObject hook = hookElement.getAsJsonObject(); String mixin = hook.get("mixin").getAsString();
                String owner = root + mixin.replace('.', '/'), key = mixin + "." + hook.get("handler").getAsString();
                check(registered.contains(owner), id + " actual registered native mixin " + owner);
                MethodNode handler = method(lookup.read(owner), hook.get("handler").getAsString(), hook.get("descriptor").getAsString());
                check(handler != null, id + " actual native handler " + key);
                check(policyMatches(handler, hook, defaultRequire), id + " positive require/allow policy " + key);
                if (hook.has("phazeCalls")) for (JsonElement recorded : hook.getAsJsonArray("phazeCalls")) {
                    String call = recorded.getAsString(); int open = call.indexOf('('); int dot = call.lastIndexOf('.', open);
                    check(hasCall(handler, call.substring(0, dot), call.substring(dot + 1, open), call.substring(open)), id + " audited native functional edge " + call);
                }
                hooks.put(key, handler);
            }
            for (JsonElement directElement : row.getAsJsonArray("direct")) {
                JsonObject direct = directElement.getAsJsonObject();
                MethodNode nativeMethod = method(lookup.read(direct.get("owner").getAsString()), direct.get("name").getAsString(), direct.get("descriptor").getAsString());
                check(nativeMethod != null, id + " actual native direct equivalent " + direct);
                if (direct.has("calls")) for (JsonElement call : direct.getAsJsonArray("calls")) {
                    String full = call.getAsString(); int dot = full.lastIndexOf('.');
                    check(hasCall(nativeMethod, full.substring(0, dot), full.substring(dot + 1), null), id + " direct equivalent invokes " + full);
                }
            }
            check(!hooks.isEmpty() || !row.getAsJsonArray("direct").isEmpty(), id + " real implementation");
            if (row.has("requiredCalls")) for (JsonElement callElement : row.getAsJsonArray("requiredCalls")) {
                JsonObject call = callElement.getAsJsonObject();
                check(hasCall(hooks.get(call.get("hook").getAsString()), call.get("owner").getAsString(), call.get("name").getAsString(), call.has("descriptor") ? call.get("descriptor").getAsString() : null), id + " functional native call " + call);
            }
            if (id.equals("LivingEntityRendererMixin.phaze$reachTint")) {
                MethodNode tint = hooks.get("LivingEntityRendererMixin.phaze$reachTint");
                check(hasCall(tint, "vorga/phazeclient/implement/cosmetics/CosmeticsRenderer", "isRenderingPreview", "()Z"), id + " preview render guard");
                check(hasCall(tint, "vorga/phazeclient/implement/cosmetics/PreviewMarker", "phaze$previewSelection", null), id + " preview state guard");
                check(hasField(tint, "invisibleToPlayer") || hasField(tint, "isInvisibleToPlayer"), id + " native invisible guard");
            }
            if (id.equals("HeldItemRendererMixin.phaze$oldDefaultPose")) {
                MethodNode pose = hooks.get("HeldItemRendererMixin.phaze$oldDefaultPose");
                check(hasField(pose, "preferredHand") || hasCall(pose, "net/minecraft/world/entity/LivingEntity$SwingDescription", "hand", null), id + " actual swinging hand guard");
                check(hasCall(pose, "com/llamalad7/mixinextras/injector/wrapoperation/Operation", "call", null), id + " original native fallback");
            }
        }
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(String.join("\n", ids).getBytes(StandardCharsets.UTF_8)));
        check(ids.size() == 121 && digest.equals(SOURCE), "exact121 source-positive inventory; no omissions/substitutions");
        System.out.println("Required policy semantic inventory: " + ids.size() + " source contracts, " + checked + " native checks PASSED");
    }
    private static MethodNode method(ClassNode node, String name, String descriptor) {
        if (node == null) return null;
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(descriptor)).findFirst().orElse(null);
    }
    private static boolean hasField(MethodNode method, String name) {
        if (method != null) for (AbstractInsnNode ins : method.instructions) if (ins instanceof FieldInsnNode f && f.name.equals(name)) return true;
        return false;
    }
    private static boolean hasCall(MethodNode method, String owner, String name, String descriptor) {
        if (method != null) for (AbstractInsnNode ins : method.instructions) if (ins instanceof MethodInsnNode m && m.owner.equals(owner) && m.name.equals(name) && (descriptor == null || m.desc.equals(descriptor))) return true;
        return false;
    }
    private static boolean policyMatches(MethodNode method, JsonObject hook, int defaultRequire) {
        if (method == null || hook.get("minimumRequire").getAsInt() <= 0) return false;
        List<AnnotationNode> annotations = new ArrayList<>();
        if (method.visibleAnnotations != null) annotations.addAll(method.visibleAnnotations);
        if (method.invisibleAnnotations != null) annotations.addAll(method.invisibleAnnotations);
        for (AnnotationNode annotation : annotations) if (annotation.desc.endsWith("/" + hook.get("kind").getAsString() + ";")) {
            Object configured = MixinTargetChecks.value(annotation, "require");
            int require = configured instanceof Integer n && n >= 0 ? n : defaultRequire;
            Object maximum = MixinTargetChecks.value(annotation, "allow");
            int allow = maximum instanceof Integer n && n >= 0 ? n : Integer.MAX_VALUE;
            return require >= hook.get("minimumRequire").getAsInt() && (!hook.has("maximumAllow") || allow <= hook.get("maximumAllow").getAsInt());
        }
        return false;
    }
    private static void selfTest() {
        MethodNode missingCaller = new MethodNode(Opcodes.ACC_PRIVATE, "tint", "(I)I", null, null);
        check(!hasCall(missingCaller, "vorga/phazeclient/implement/features/modules/hud/ReachHud", "playerTint", null), "regression: method existence without functional call rejected");
        missingCaller.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "vorga/phazeclient/implement/features/modules/hud/ReachHud", "playerTint", "(I)I", false));
        check(hasCall(missingCaller, "vorga/phazeclient/implement/features/modules/hud/ReachHud", "playerTint", "(I)I"), "regression: actual functional call accepted");
        AnnotationNode inject = new AnnotationNode("Lorg/spongepowered/asm/mixin/injection/Inject;"); inject.values = new ArrayList<>(List.of("require", 0));
        missingCaller.visibleAnnotations = new ArrayList<>(List.of(inject));
        JsonObject hook = JsonParser.parseString("{\"kind\":\"Inject\",\"minimumRequire\":1}").getAsJsonObject();
        check(!policyMatches(missingCaller, hook, 0), "regression: default/explicit require0 cannot satisfy source positive");
        inject.values.set(1, 1); check(policyMatches(missingCaller, hook, 0), "regression: real required injection accepted");
    }
    private static void check(boolean valid, String label) { checked++; if (!valid) throw new AssertionError("Required contract: " + label); }
}
