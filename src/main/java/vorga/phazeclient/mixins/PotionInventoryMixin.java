package vorga.phazeclient.mixins;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.EffectsInInventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.hud.PotionHud;

@Mixin(EffectsInInventory.class)
abstract class PotionInventoryMixin {
    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
    private void phaze$inventoryEffects(GuiGraphicsExtractor context, int mouseX, int mouseY, CallbackInfo ci) {
        PotionHud module = PotionHud.getInstance();
        if (module.isEnabled() && !module.showInInventory.isValue()) ci.cancel();
    }
}
