package vorga.phazeclient.mixins;

import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.client.Minecraft;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.implement.features.modules.hud.ComboCounterHud;
import vorga.phazeclient.implement.features.modules.graphics.OldAnimations;

@Mixin(LivingEntity.class)
public class LivingEntityMixin {

    @Inject(method = "handleDamageEvent", at = @At("HEAD"))
    private void phaze$onDamaged(DamageSource source, CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (!self.level().isClientSide()) return;
        if (!(self instanceof Player)) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (self == mc.player) {
            ComboCounterHud.getInstance().onHitByEnemy();
        } else if (source.getEntity() == mc.player && source.getDirectEntity() == mc.player
                && (source.is(DamageTypes.PLAYER_ATTACK) || source.is(DamageTypes.MACE_SMASH)
                || source.is(DamageTypes.SPEAR))) {
            ComboCounterHud.getInstance().onMeleeDamage(self.getId());
        }
    }

    @Inject(method = "getModifiedSwingDuration", at = @At("RETURN"), cancellable = true, require = 1)
    private void phaze$modifySwingDuration(SwingAnimation animation, CallbackInfoReturnable<Integer> cir) {
        OldAnimations mod = OldAnimations.getInstance();
        if (mod == null || !mod.isEnabled()) return;
        LivingEntity self = (LivingEntity) (Object) this;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.player.equals(self)) {
            float speed = mod.swingSpeed.getValue();
            if (Math.abs(speed - 1.0f) > 0.02f) {
                int base = cir.getReturnValue();
                int modified = Math.max(1, Math.round(base / speed));
                cir.setReturnValue(modified);
            }
        }
    }
}
