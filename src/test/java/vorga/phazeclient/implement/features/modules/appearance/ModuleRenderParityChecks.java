package vorga.phazeclient.implement.features.modules.appearance;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;

import java.io.InputStream;

public final class ModuleRenderParityChecks {
    private static final String ROOT = "vorga/phazeclient/implement/features/modules/";
    private static int checks;

    public static void main(String[] args) throws Exception {
        ClassNode preview = read("inventory/ShulkerPreview");
        check(preview.fields.stream().anyMatch(field -> field.name.equals("CACHED_MODEL_SLOTS") && field.desc.equals("[I")),
                "Shulker preview indexes equal stacks");
        check(preview.fields.stream().noneMatch(field -> field.desc.contains("ItemRenderState")),
                "No mutable keyed item state survives a preview submission");
        MethodNode resolver = method(preview, "resolveItemModels");
        check(calls(resolver,"net/minecraft/client/renderer/item/ItemModelResolver","updateForTopItem")==1,
                "Each distinct stack is resolved once through the live native model resolver");
        check(calls(resolver,"net/minecraft/client/renderer/item/TrackingItemStackRenderState","<init>")==1,
                "Each distinct model receives fresh native identity state");
        MethodNode render=preview.methods.stream().filter(m->m.name.equals("renderPreview")&&m.desc.contains("Lnet/minecraft/world/item/ItemStack;")).findFirst().orElseThrow();
        check(calls(render,ROOT+"inventory/ShulkerPreview","resolveItemModels")==1,"Each invocation resolves live item states");
        check(calls(render,"net/minecraft/client/renderer/state/gui/GuiRenderState","addItem")==1,"Native GUI compositor retains item bounds, clipping and identities");
        check(calls(render,"vorga/phazeclient/api/system/gfx/PhazeGraphics","renderItem")==0,"Equal slots do not resolve their model again");
        ClassNode skins=read("appearance/ThreeDSkinsHelper");
        MethodNode pre=method(skins,"preRender"),post=method(skins,"postRender"),submit=method(skins,"submit");
        check(fieldReads(pre,"isSpectator")>=3,"Spectators suppress jacket, arm and leg replacements");
        check(calls(pre,"net/minecraft/client/renderer/entity/state/AvatarRenderState","appearsGlowing")==1,"Invisible glowing players pass eligibility");
        check(calls(post,"net/minecraft/client/renderer/rendertype/RenderTypes","entityTranslucent")==1,"Ordinary skins retain reference alpha blending");
        check(calls(post,"net/minecraft/client/renderer/rendertype/RenderTypes","entityTranslucentCull")==1,"Ghost layers retain native culling");
        check(calls(post,"net/minecraft/client/renderer/rendertype/RenderTypes","outline")==1
                && calls(submit,"net/minecraft/client/renderer/rendertype/RenderType","outline")==1,
                "Primary and affected-outline passes retain native render types");
        check(fieldReads(post,"outlineColor")>=1,"Outline submissions retain entity team tint");
        check(calls(submit,"net/minecraft/client/renderer/SubmitNodeCollector","submitCustomGeometry")==1
                && skins.methods.stream().filter(m->m.name.startsWith("lambda$submit$")).anyMatch(m->calls(m,"net/minecraft/client/renderer/SubmitNodeCollector","submitCustomGeometry")==1),
                "Native custom geometry explicitly submits its affected outline");
        ClassNode mixin=readResource("vorga/phazeclient/mixins/LivingEntityRendererMixin");
        MethodNode hook=method(mixin,"phaze$restoreThreeDSkins");
        check(calls(hook,ROOT+"appearance/ThreeDSkinsHelper","postRender")==1,"Production directly submits native immutable geometry");
        check(calls(hook,"vorga/phazeclient/api/system/render/QueuedVertexConsumers","borrow")==0,"No per-player staging copy in native submit path");
        for (ClassNode node : new ClassNode[]{preview, skins}) {
            for (MethodNode value : node.methods) {
                check(calls(value, "com/mojang/blaze3d/systems/RenderSystem", "enableBlend") == 0
                                && calls(value, "com/mojang/blaze3d/systems/RenderSystem", "setShaderColor") == 0,
                        "No removed immediate GL API in " + node.name + "." + value.name);
            }
        }
        System.out.println("Module render parity contract checks passed: " + checks);
    }

    private static int fieldReads(MethodNode method, String name) {
        int count = 0;
        for (AbstractInsnNode instruction : method.instructions)
            if (instruction instanceof FieldInsnNode field && field.name.equals(name)) count++;
        return count;
    }

    private static int calls(MethodNode method, String owner, String name) {
        int count = 0;
        for (AbstractInsnNode instruction : method.instructions)
            if (instruction instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)) count++;
        return count;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(value -> value.name.equals(name)).findFirst().orElseThrow();
    }

    private static ClassNode read(String name) throws Exception {
        return readResource(ROOT + name);
    }

    private static ClassNode readResource(String name) throws Exception {
        try (InputStream input = ModuleRenderParityChecks.class.getClassLoader().getResourceAsStream(name + ".class")) {
            if (input == null) throw new AssertionError("Missing " + name);
            ClassNode node = new ClassNode();
            new ClassReader(input).accept(node, 0);
            return node;
        }
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
