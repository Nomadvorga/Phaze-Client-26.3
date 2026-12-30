package vorga.phazeclient.test;

import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

/** Reads the final Mixin exports after audit. Loading a mixin or merging an unused handler is insufficient. */
final class RuntimeMixinChecks {
    private static final String SOURCE = "Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;";
    private static final String WORLD = "net.minecraft.client.renderer.LevelRenderer";
    private static final String SODIUM = "net.caffeinemc.mods.sodium.client.";
    private static final Instant START = ProcessHandle.current().info().startInstant().orElseThrow();

    private RuntimeMixinChecks() {}

    static void verify() {
        boolean sodium = FabricLoader.getInstance().isModLoaded("sodium");
        boolean iris = FabricLoader.getInstance().isModLoaded("iris");
        check("net.minecraft.client.Minecraft", "MinecraftClientMixin", "phaze$updateHitRangeNearest");
        check("net.minecraft.client.gui.Hud", "InGameHudMixin", "beginHudFrame", "renderCustomHudFallback");
        check("net.minecraft.client.renderer.GameRenderer", "GameRendererMixin", "phaze$beginWorldOverlays", "phaze$beginWorldFrame", "phaze$drawWorldOverlays");
        check(WORLD, "WorldRendererMixin", "phaze$worldCosmetics");
        check(WORLD, "TntCountdownWorldRendererMixin", "phaze$recordTntCountdownLabels");
        check("net.minecraft.client.renderer.SubmitNodeCollection", "SubmitNodeCollectionNametagMixin", "phaze$drawNametagOverBackdrop");
        if (sodium) {
            check(SODIUM + "render.chunk.DefaultChunkRenderer", "sodium.DefaultChunkRendererChunkAnimatorMixin",
                    "phaze$updateSectionAnimation");
            check("net.minecraft.client.renderer.ShaderManager", "ShaderManagerSourcePatchMixin", "phaze$patchShaderSource");
            if (read(WORLD).methods.stream().anyMatch(method -> method.name.endsWith("phaze$chunkAnimatorSlide"))) {
                throw new AssertionError("Vanilla chunk animator installed alongside Sodium");
            }
        } else {
            check(WORLD, "WorldRendererChunkAnimatorMixin", "phaze$chunkAnimatorSlide");
        }
        if (FabricLoader.getInstance().isModLoaded("sodium-extra")) {
            check("me.flashyreese.mods.sodiumextra.client.FrameCounter", "sodiumextra.SodiumExtraFrameCounterMixin",
                    "phaze$fakeSmoothFps", "phaze$fakeAverageFps", "phaze$fakeOnePercentLow", "phaze$fakePointOnePercentLow");
        }
        if (FabricLoader.getInstance().isModLoaded("reeses-sodium-options")) {
            check("me.flashyreese.mods.reeses_sodium_options.client.gui.widget.TextFieldWidget", "sodium.ReesesSearchFieldCursorMixin", "phaze$cursorRequestBeam");
            check("me.flashyreese.mods.reeses_sodium_options.client.gui.widget.FlatButtonWidget", "sodium.ReesesWidgetCursorMixin", "phaze$cursorRequestHand");
            check("me.flashyreese.mods.reeses_sodium_options.client.gui.frame.tab.TabButtonWidget", "sodium.ReesesWidgetCursorMixin", "phaze$cursorRequestHand");
            check("me.flashyreese.mods.reeses_sodium_options.client.gui.frame.option.AbstractOptionRow", "sodium.ReesesWidgetCursorMixin", "phaze$cursorRequestHand");
            check("me.flashyreese.mods.reeses_sodium_options.client.gui.frame.option.IntegerSliderOptionRow", "sodium.ReesesSliderDragCursorMixin", "phaze$cursorOnDrag");
        }
        if (iris) {
            check("net.irisshaders.iris.opengl.GlShaderBindings", "iris.IrisGlShaderChunkAnimatorMixin", "phaze$injectIrisShaderPatches");
            check("net.irisshaders.iris.opengl.GlShaderBindings", "iris.IrisProgramWorldColorMixin", "phaze$uploadWorldColorUniforms");
            check("net.irisshaders.iris.opengl.GlShaderBindings", "iris.IrisExtendedShaderChunkAnimatorMixin", "phaze$bindSectionAnimation");
            check("net.irisshaders.iris.uniforms.CommonUniforms", "iris.IrisSkyColorUniformMixin", "phaze$tintIrisSkyColor");
        }
        FabricLoader.getInstance().getModContainer("exordium").ifPresent(mod -> {
            String buffer = "dev.tr7zw.exordium.components.BufferInstance";
            if (mod.findPath("dev/tr7zw/exordium/compat/CustomRenderHook.class").isPresent()) {
                check(buffer, "exordium.ExordiumMainBufferMixin", "phaze$prepareFreshHud", "phaze$captureFreshHud");
                System.out.println("Verified Exordium main buffer call sites");
            } else {
                check(buffer, "exordium.ExordiumBufferInstanceMixin", "phaze$beforeRenderBuffer",
                        "phaze$afterRenderBuffer", "phaze$afterPostRender");
                System.out.println("Verified Exordium component buffer call sites");
            }
        });
        System.out.println("Port runtime mixin call sites verified, sodium=" + sodium + ", iris=" + iris);
    }

    private static ClassNode read(String name) {
        Path path = Path.of(".mixin.out", "class", name.replace('.', '/') + ".class");
        try {
            if (Files.getLastModifiedTime(path).toInstant().isBefore(START)) {
                throw new AssertionError("Stale Mixin export: " + path);
            }
            ClassNode node = new ClassNode();
            new ClassReader(Files.readAllBytes(path)).accept(node, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
            if (!node.name.replace('/', '.').equals(name)) throw new AssertionError("Wrong Mixin target " + path);
            return node;
        } catch (IOException failure) {
            throw new AssertionError("Missing transformed class after Mixin audit: " + path, failure);
        }
    }

    private static void check(String name, String mixin, String... handlers) {
        ClassNode target = read(name);
        Set<String> called = new HashSet<>();
        for (var method : target.methods) {
            for (var insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && target.name.equals(call.owner)
                        && !(method.name.equals(call.name) && method.desc.equals(call.desc))) {
                    called.add(call.name + call.desc);
                }
            }
        }
        String source = "vorga.phazeclient.mixins." + mixin;
        for (String handler : handlers) {
            boolean used = target.methods.stream().anyMatch(method -> method.name.endsWith(handler)
                    && called.contains(method.name + method.desc) && method.visibleAnnotations != null
                    && method.visibleAnnotations.stream().anyMatch(a -> SOURCE.equals(a.desc) && a.values != null
                    && a.values.contains(source)));
            if (!used) throw new AssertionError("No transformed call to " + source + "#" + handler + " in " + name);
        }
    }
}
