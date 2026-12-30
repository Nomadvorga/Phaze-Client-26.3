package vorga.phazeclient.mixins;

import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.implement.features.modules.graphics.NoRender;

@Mixin(ParticleEngine.class)
public abstract class ParticleManagerNoRenderMixin {

    @Inject(method = "add(Lnet/minecraft/client/particle/Particle;)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void phaze$cancelDirectParticle(Particle particle, CallbackInfo ci) {
        NoRender mod = NoRender.getInstance();
        if (mod.isEnabled() && mod.particles.isValue()) ci.cancel();
    }

    @Inject(method = "createParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)Lnet/minecraft/client/particle/Particle;",
            at = @At("HEAD"),
            cancellable = true,
            require = 1)
    private void phaze$cancelAdd7(ParticleOptions parameters,
                                  double x, double y, double z,
                                  double velocityX, double velocityY, double velocityZ,
                                  CallbackInfoReturnable<Particle> cir) {
        if (phaze$shouldCancel(parameters)) {
            cir.setReturnValue(null);
        }
    }

    private static boolean phaze$shouldCancel(ParticleOptions parameters) {
        NoRender mod = NoRender.getInstance();
        if (mod == null || !mod.isEnabled() || parameters == null) {
            return false;
        }
        if (mod.particles.isValue()) {
            return true;
        }
        ParticleType<?> type = parameters.getType();
        if (mod.hitParticles.isValue()) {
            if (type == ParticleTypes.DAMAGE_INDICATOR
                    || type == ParticleTypes.CRIT
                    || type == ParticleTypes.ENCHANTED_HIT
                    || type == ParticleTypes.SWEEP_ATTACK) {
                return true;
            }
        }
        if (mod.potionParticles.isValue()) {
            if (type == ParticleTypes.ENTITY_EFFECT) {
                return true;
            }
        }
        if (mod.splashPotionParticles.isValue()) {
            if (type == ParticleTypes.EFFECT
                    || type == ParticleTypes.INSTANT_EFFECT) {
                return true;
            }
        }
        if (mod.foodParticles.isValue()) {
            if (type == ParticleTypes.ITEM) {
                return true;
            }
        }
        if (mod.maceParticles.isValue()) {
            var id = BuiltInRegistries.PARTICLE_TYPE.getKey(type);
            if (id != null) {
                String path = id.getPath();
                if (path.contains("gust") || path.contains("wind")) {
                    return true;
                }
            }
        }
        return false;
    }
}
