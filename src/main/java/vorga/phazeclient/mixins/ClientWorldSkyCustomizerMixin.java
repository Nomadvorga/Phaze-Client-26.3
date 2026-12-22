package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeProbe;
import net.minecraft.world.attribute.EnvironmentAttributes;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import vorga.phazeclient.implement.features.modules.other.SkyCustomizer;

@Mixin(value = EnvironmentAttributeProbe.class, priority = 1300)
public abstract class ClientWorldSkyCustomizerMixin {

    @ModifyReturnValue(method = "getValue", at = @At("RETURN"))
    private Object phaze$tintSkyColor(Object original, EnvironmentAttribute<?> attribute, float tickDelta) {
        if (attribute != EnvironmentAttributes.SKY_COLOR || !(original instanceof Vector3fc sky)) {
            return original;
        }
        SkyCustomizer module = SkyCustomizer.getInstance();
        if (module == null || !module.isEnabled()) {
            return original;
        }
        int argb = 0xFF000000
                | (clamp255(Math.round(sky.x() * 255.0F)) << 16)
                | (clamp255(Math.round(sky.y() * 255.0F)) << 8)
                | clamp255(Math.round(sky.z() * 255.0F));
        int tinted = module.applyToSky(argb, SkyCustomizer.skyBrightness(tickDelta));
        return new Vector3f(
                ((tinted >> 16) & 0xFF) / 255.0F,
                ((tinted >> 8) & 0xFF) / 255.0F,
                (tinted & 0xFF) / 255.0F
        );
    }

    private static int clamp255(int v) {
        if (v < 0) return 0;
        if (v > 255) return 255;
        return v;
    }
}
