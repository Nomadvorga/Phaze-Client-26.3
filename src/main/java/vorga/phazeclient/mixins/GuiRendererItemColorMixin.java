package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import vorga.phazeclient.implement.cosmetics.CosmeticItemIcon;

@Mixin(GuiRenderer.class)
public abstract class GuiRendererItemColorMixin {
    @ModifyArg(method = "submitBlitFromItemAtlas", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/state/gui/GuiRenderState;addBlitToCurrentLayer(Lnet/minecraft/client/renderer/state/gui/BlitRenderState;)V"), require = 1)
    private BlitRenderState phaze$colorCosmeticItem(BlitRenderState quad,
            @Local(argsOnly = true) GuiItemRenderState item) {
        return item.itemStackRenderState() instanceof CosmeticItemIcon icon ? icon.quad(quad) : quad;
    }
}
