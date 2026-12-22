package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.rendertype.TextureTransform;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import vorga.phazeclient.base.util.render.GlintTextureClock;
import vorga.phazeclient.implement.features.modules.other.GlintColorizer;

@Mixin(TextureTransform.class)
public abstract class GlintColorizerMixin {

    @Unique
    private static final GlintTextureClock phaze$glintTextureClock = new GlintTextureClock();

    @ModifyExpressionValue(
            method = "setupGlintTexturing(F)Lorg/joml/Matrix4f;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Util;getMillis()J"),
            require = 1,
            allow = 1
    )
    private static long phaze$scaleGlintTextureTime(long original) {
        RenderSystem.assertOnRenderThread();
        GlintColorizer module = GlintColorizer.getInstance();
        boolean enabled = module != null && module.isEnabled();
        return phaze$glintTextureClock.sample(original, enabled, enabled ? module.speed.getValue() : 1.0);
    }
}
