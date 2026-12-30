package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import vorga.phazeclient.api.system.hud.BossBarColorContext;
import vorga.phazeclient.implement.hud.HudLabel;

@Mixin(GuiGraphicsExtractor.class)
public abstract class DrawContextBossBarMixin {
    @ModifyVariable(
            method = "innerBlit(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIIIFFFFI)V",
            at = @At("HEAD"), argsOnly = true, ordinal = 4, require = 1)
    private int phaze$bossBarVertexTint(int color) {
        return BossBarColorContext.applyTint(color);
    }

    // Preserve the native state/queue path; only bounded HUD labels reuse their prepared layout.
    @ModifyArg(method = "text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;IIIZ)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/state/gui/GuiRenderState;addText(Lnet/minecraft/client/renderer/state/gui/GuiTextRenderState;)V"),
            index = 0, require = 1, allow = 1)
    private GuiTextRenderState phaze$reuseHudLabel(GuiTextRenderState state,
                                                 @Local(argsOnly = true) FormattedCharSequence text) {
        return text instanceof HudLabel label ? label.layout(state) : state;
    }
}
