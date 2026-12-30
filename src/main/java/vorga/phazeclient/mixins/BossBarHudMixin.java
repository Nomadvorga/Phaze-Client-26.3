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
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import vorga.phazeclient.api.system.hud.BossBarHudAccess;

import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.gui.GuiGraphicsExtractor;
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

    @Invoker("extractBar")
    protected abstract void phaze$renderBossBar(GuiGraphicsExtractor context, int x, int y, BossEvent bossBar);

    @Unique private LerpingBossEvent phaze$preview;

    @Override
    public void phaze$updateLayout() {
        vorga.phazeclient.implement.features.modules.hud.BossBarHud.getInstance().updateLayout(minecraft, events.values());
    }

    @WrapMethod(method = "extractRenderState", require = 1)
    private void phaze$renderTransformed(GuiGraphicsExtractor context, Operation<Void> original) {
        var module = vorga.phazeclient.implement.features.modules.hud.BossBarHud.getInstance();
        if (!module.isEnabled() || events.isEmpty()) {
            original.call(context);
            return;
        }
        phaze$updateLayout();
        PhazeGraphics graphics = PhazeGraphics.of(context);
        graphics.pose().pushPose();
        try {
            module.applyTransform(graphics);
            original.call(context);
        } finally {
            graphics.pose().popPose();
        }
    }

    @WrapWithCondition(method = "extractRenderState", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/components/BossHealthOverlay;extractBar(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IILnet/minecraft/world/BossEvent;)V"), require = 1, allow = 1)
    private boolean phaze$renderHealth(BossHealthOverlay hud, GuiGraphicsExtractor context, int x, int y, BossEvent bar) {
        var module = vorga.phazeclient.implement.features.modules.hud.BossBarHud.getInstance();
        return !module.isEnabled() || module.renderHealth.isValue();
    }

    @WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/GuiGraphicsExtractor;text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)V"), require = 1, allow = 1)
    private void phaze$renderText(GuiGraphicsExtractor context, Font renderer, Component text, int x, int y, int color, Operation<Void> original) {
        var module = vorga.phazeclient.implement.features.modules.hud.BossBarHud.getInstance();
        if (!module.isEnabled()) {
            original.call(context, renderer, text, x, y, color);
        } else if (module.renderText.isValue()) {
            context.text(renderer, text, x, y, module.textColor.getColor(), module.textShadow.isValue());
        }
    }

    @WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/Font;width(Lnet/minecraft/network/chat/FormattedText;)I"), require = 1, allow = 1)
    private int phaze$measureText(Font renderer, FormattedText text, Operation<Integer> original) {
        var module = vorga.phazeclient.implement.features.modules.hud.BossBarHud.getInstance();
        if (!module.isEnabled()) return original.call(renderer, text);
        return module.renderText.isValue() ? module.getNameWidth(renderer, text) : 0;
    }

    @WrapOperation(method = "extractBar(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IILnet/minecraft/world/BossEvent;I[Lnet/minecraft/resources/Identifier;[Lnet/minecraft/resources/Identifier;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIIIIIII)V"), require = 2, allow = 2)
    private void phaze$tintProgress(GuiGraphicsExtractor context, RenderPipeline pipeline, Identifier texture,
                                    int spriteWidth, int spriteHeight, int textureX, int textureY, int x, int y, int width, int height,
                                    Operation<Void> original, @Local(argsOnly = true, ordinal = 0) Identifier[] textures) {
        var module = vorga.phazeclient.implement.features.modules.hud.BossBarHud.getInstance();
        if (textures != BAR_PROGRESS_SPRITES || !module.isEnabled() || module.colorMode.isSelected("Vanilla")) {
            original.call(context, pipeline, texture, spriteWidth, spriteHeight, textureX, textureY, x, y, width, height);
            return;
        }
        for (Identifier vanilla : BAR_PROGRESS_SPRITES) {
            if (texture.equals(vanilla)) {
                texture = BAR_PROGRESS_SPRITES[BossEvent.BossBarColor.WHITE.ordinal()];
                break;
            }
        }
        context.blitSprite(pipeline, texture, spriteWidth, spriteHeight, textureX, textureY, x, y, width, height,
                module.getActiveFillColor());
    }

    @Override
    public void phaze$renderPreview(PhazeGraphics context) {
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
            if (module.renderHealth.isValue()) phaze$renderBossBar(context.vanilla(), centerX - 91, 12, phaze$preview);
            if (module.renderText.isValue()) {
                Component name = phaze$preview.getName();
                context.vanilla().text(minecraft.font, name, centerX - module.getNameWidth(minecraft.font, name) / 2, 3,
                        module.textColor.getColor(), module.textShadow.isValue());
            }
        } finally {
            context.pose().popPose();
        }
    }

    @Inject(method = {"update", "reset"}, at = @At("TAIL"), require = 1)
    private void phaze$invalidateLayout(CallbackInfo ci) {
        vorga.phazeclient.implement.features.modules.hud.BossBarHud.getInstance().invalidateNameWidths();
    }
}
