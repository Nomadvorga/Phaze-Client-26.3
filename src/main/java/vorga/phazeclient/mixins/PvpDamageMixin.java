package vorga.phazeclient.mixins;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.hud.PvpMeleeHud;

@Mixin(LivingEntity.class)
public abstract class PvpDamageMixin {
    @Inject(method = "handleDamageEvent", at = @At("HEAD"))
    private void phaze$observeMeleeDamage(DamageSource source, CallbackInfo ci) {
        if ((Object) this instanceof Player victim && victim.level().isClientSide()) {
            PvpMeleeHud.getInstance().onDamage(Minecraft.getInstance().player, victim, source);
        }
    }
}
