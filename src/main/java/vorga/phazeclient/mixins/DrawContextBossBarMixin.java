package vorga.phazeclient.mixins;

import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import vorga.phazeclient.api.system.hud.BossBarColorContext;

@Mixin(GuiGraphics.class)
public abstract class DrawContextBossBarMixin {
    @ModifyVariable(method = "innerBlit(Ljava/util/function/Function;Lnet/minecraft/resources/Identifier;IIIIFFFFI)V",
            at = @At("HEAD"), argsOnly = true, ordinal = 4, require = 1)
    private int phaze$bossBarVertexTint(int color) {
        return BossBarColorContext.applyTint(color);
    }
}
