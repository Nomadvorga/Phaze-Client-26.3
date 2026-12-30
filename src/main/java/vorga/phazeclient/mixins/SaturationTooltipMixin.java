package vorga.phazeclient.mixins;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.implement.features.modules.hud.Saturation;

import java.util.Optional;

@Mixin(ItemStack.class)
public abstract class SaturationTooltipMixin {
    @Inject(method = "getTooltipImage", at = @At("RETURN"), cancellable = true)
    private void phaze$foodTooltip(CallbackInfoReturnable<Optional<TooltipComponent>> result) {
        ItemStack stack = (ItemStack) (Object) this;
        if (result.getReturnValue().isPresent() || !stack.has(DataComponents.FOOD)) return;
        TooltipComponent tooltip = Saturation.getInstance().tooltip(stack);
        if (tooltip != null) result.setReturnValue(Optional.of(tooltip));
    }
}
