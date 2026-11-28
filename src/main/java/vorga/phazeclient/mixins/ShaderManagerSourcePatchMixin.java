package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.ShaderManager;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.base.util.shader.SodiumChunkAnimShaderPatcher;
import vorga.phazeclient.base.util.shader.WorldColorChunkShaderPatcher;

import java.io.IOException;
import java.util.Optional;

/**
 * Sodium 0.9 loads its terrain shader through vanilla's shader manager, so its source is patched here, as the
 * text is read: the World Animator in both stages, the world colour correction in the fragment stage.
 */
@Mixin(ShaderManager.class)
public abstract class ShaderManagerSourcePatchMixin {
    @Inject(method = "loadConfigs", at = @At("HEAD"))
    private static void phaze$inspectSodiumTerrainShader(ResourceManager manager, CallbackInfoReturnable<?> cir) {
        SodiumChunkAnimShaderPatcher.inspect(
                phaze$read(manager, SodiumChunkAnimShaderPatcher.VERTEX_FILE),
                phaze$read(manager, SodiumChunkAnimShaderPatcher.FRAGMENT_FILE));
    }

    @ModifyExpressionValue(
            method = "loadShader",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/resources/Resource;readAllAsString()Ljava/lang/String;")
    )
    private static String phaze$patchShaderSource(String source, @Local(argsOnly = true) Identifier location) {
        if (SodiumChunkAnimShaderPatcher.isSodiumTerrainVertex(location.getNamespace(), location.getPath())) {
            return SodiumChunkAnimShaderPatcher.patchVertex(source);
        }
        if (WorldColorChunkShaderPatcher.isSodiumTerrainFragment(location.getNamespace(), location.getPath())) {
            return WorldColorChunkShaderPatcher.patchFragment(SodiumChunkAnimShaderPatcher.patchFragment(source));
        }
        return source;
    }

    @Unique
    private static String phaze$read(ResourceManager manager, String path) {
        Optional<Resource> resource = manager.getResource(
                Identifier.fromNamespaceAndPath(WorldColorChunkShaderPatcher.SODIUM_NAMESPACE, path));
        if (resource.isEmpty()) {
            return null;
        }
        try {
            return resource.get().readAllAsString();
        } catch (IOException e) {
            return null;
        }
    }
}
