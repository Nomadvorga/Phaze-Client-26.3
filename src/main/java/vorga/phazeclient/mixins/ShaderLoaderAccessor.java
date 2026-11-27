package vorga.phazeclient.mixins;

import net.minecraft.client.renderer.ShaderManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ShaderManager.class)
public interface ShaderLoaderAccessor {
    @Accessor
    ShaderManager.CompilationCache getCompilationCache();
}
