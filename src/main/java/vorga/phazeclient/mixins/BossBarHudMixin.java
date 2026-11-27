package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.injector.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.hud.BossBarColorContext;
import vorga.phazeclient.api.system.hud.BossBarHudAccess;

import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.Identifier;
import net.minecraft.world.BossEvent;

@Mixin(BossHealthOverlay.class)
public abstract class BossBarHudMixin implements BossBarHudAccess {

    @Shadow @Final private Minecraft minecraft;
    @Shadow @Final private Map<UUID, LerpingBossEvent> events;
    @Shadow @Final private static Identifier[] BAR_PROGRESS_SPRITES;

    @Invoker("drawBar")
    protected abstract void phaze$renderBossBar(GuiGraphics context, int x, int y, BossEvent bossBar);

    @Unique private LerpingBossEvent phaze$preview;

    @Override
    public void phaze$updateLayout() {
        vorga.phazeclient.implement.features.modules.hud.BossBarHud.getInstance().updateLayout(minecraft, events.values());
    }

    @WrapMethod(method = "render")
    private void phaze$renderTransformed(GuiGraphics context, Operation<Void> original) {
        var module = vorga.phazeclient.implement.features.modules.hud.BossBarHud.getInstance();
        if (!module.isEnabled() || events.isEmpty()) {
            original.call(context);
            return;
        }
        phaze$updateLayout();
        context.pose().pushPose();
        try {
            module.applyTransform(context);
            original.call(context);
        } finally {
            context.pose().popPose();
        }
    }

    @WrapWithCondition(method = "render", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/components/BossHealthOverlay;drawBar(Lnet/minecraft/client/gui/GuiGraphics;IILnet/minecraft/world/BossEvent;)V"), require = 1)
    private boolean phaze$renderHealth(BossHealthOverlay hud, GuiGraphics context, int x, int y, BossEvent bar) {
        var module = vorga.phazeclient.implement.features.modules.hud.BossBarHud.getInstance();
        return !module.isEnabled() || module.renderHealth.isValue();
    }

    @WrapOperation(method = "render", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)I"), require = 1)
    private int phaze$renderText(GuiGraphics context, Font renderer, Component text, int x, int y, int color, Operation<Integer> original) {
        var module = vorga.phazeclient.implement.features.modules.hud.BossBarHud.getInstance();
        return !module.isEnabled() || module.renderText.isValue() ? original.call(context, renderer, text, x, y, color) : 0;
    }

    @WrapOperation(method = "render", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/Font;width(Lnet/minecraft/network/chat/FormattedText;)I"), require = 1)
    private int phaze$measureText(Font renderer, FormattedText text, Operation<Integer> original) {
        var module = vorga.phazeclient.implement.features.modules.hud.BossBarHud.getInstance();
        if (!module.isEnabled()) return original.call(renderer, text);
        return module.renderText.isValue() ? module.getNameWidth(renderer, text) : 0;
    }

    @WrapMethod(method = "drawBar(Lnet/minecraft/client/gui/GuiGraphics;IILnet/minecraft/world/BossEvent;I[Lnet/minecraft/resources/Identifier;[Lnet/minecraft/resources/Identifier;)V")
    private void phaze$tintProgress(GuiGraphics context, int x, int y, BossEvent bar, int width,
                                   Identifier[] textures, Identifier[] notchedTextures, Operation<Void> original) {
        var module = vorga.phazeclient.implement.features.modules.hud.BossBarHud.getInstance();
        int previous = BossBarColorContext.setTint(textures == BAR_PROGRESS_SPRITES && module.isEnabled()
                ? module.getActiveFillColor() : 0xFFFFFFFF);
        try {
            original.call(context, x, y, bar, width, textures, notchedTextures);
        } finally {
            BossBarColorContext.setTint(previous);
        }
    }

    @ModifyArg(method = "drawBar(Lnet/minecraft/client/gui/GuiGraphics;IILnet/minecraft/world/BossEvent;I[Lnet/minecraft/resources/Identifier;[Lnet/minecraft/resources/Identifier;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;blitSprite(Ljava/util/function/Function;Lnet/minecraft/resources/Identifier;IIIIIIII)V", ordinal = 0), index = 1, require = 1)
    private Identifier phaze$neutralProgressTexture(Identifier texture, @Local(argsOnly = true, ordinal = 0) Identifier[] textures) {
        if (textures == BAR_PROGRESS_SPRITES && vorga.phazeclient.implement.features.modules.hud.BossBarHud.getInstance().isEnabled()) {
            for (Identifier vanilla : BAR_PROGRESS_SPRITES) {
                if (texture.equals(vanilla)) return BAR_PROGRESS_SPRITES[BossEvent.BossBarColor.WHITE.ordinal()];
            }
        }
        return texture;
    }

    @Override
    public void phaze$renderPreview(GuiGraphics context) {
        var module = vorga.phazeclient.implement.features.modules.hud.BossBarHud.getInstance();
        if (!events.isEmpty() || !module.isEnabled()) return;
        if (phaze$preview == null) {
            phaze$preview = new LerpingBossEvent(new UUID(0, 0), vorga.phazeclient.implement.features.modules.hud.BossBarHud.PREVIEW_NAME,
                    0.75F, BossEvent.BossBarColor.PURPLE, BossEvent.BossBarOverlay.PROGRESS, false, false, false);
        }
        context.pose().pushPose();
        try {
            module.applyTransform(context);
            int centerX = context.guiWidth() / 2;
            if (module.renderHealth.isValue()) phaze$renderBossBar(context, centerX - 91, 12, phaze$preview);
            if (module.renderText.isValue()) {
                Component name = phaze$preview.getName();
                context.drawString(minecraft.font, name, centerX - module.getNameWidth(minecraft.font, name) / 2, 3, 0xFFFFFFFF);
            }
        } finally {
            context.pose().popPose();
        }
    }

    @Inject(method = {"update", "reset"}, at = @At("TAIL"))
    private void phaze$invalidateLayout(CallbackInfo ci) {
        vorga.phazeclient.implement.features.modules.hud.BossBarHud.getInstance().invalidateNameWidths();
    }
}
