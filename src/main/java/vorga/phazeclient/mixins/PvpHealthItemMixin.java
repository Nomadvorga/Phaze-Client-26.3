package vorga.phazeclient.mixins;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.implement.features.modules.hud.PvpHealthHud;
import vorga.phazeclient.implement.features.modules.hud.PvpProjectileHud;

@Mixin(ItemStack.class)
public abstract class PvpHealthItemMixin {
    // Vanilla supplies the original stack here even when the last item was consumed.
    @Inject(method = "applyAfterUseComponentSideEffects", at = @At("HEAD"))
    private void phaze$trackUsedItems(LivingEntity user, ItemStack original, CallbackInfoReturnable<ItemStack> cir) {
        if (user instanceof LocalPlayer && user == Minecraft.getInstance().player) {
            PvpHealthHud.getInstance().onItemUsed(original);
            PvpProjectileHud.getInstance().onItemUsed(original);
        }
    }
}
