package vorga.phazeclient.mixins;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.properties.conditional.IsUsingItem;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShieldItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.implement.features.modules.other.OldAnimations;

/**
 * Suppresses the 3D shield blocking model transformation when OldAnimations
 * sword blocking is active, so only the sword blocking animation is shown.
 */
@Mixin(IsUsingItem.class)
public abstract class UsingItemPropertyMixin {

    @Inject(method = "get", at = @At("HEAD"), cancellable = true)
    private void phaze$suppressShieldBlockModel(
            ItemStack stack,
            ClientLevel world,
            LivingEntity entity,
            int seed,
            ItemDisplayContext mode,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (stack.getItem() instanceof ShieldItem && entity instanceof Player player) {
            if (OldAnimations.isSwordBlockingActive(player)) {
                cir.setReturnValue(false);
            }
        }
    }
}
