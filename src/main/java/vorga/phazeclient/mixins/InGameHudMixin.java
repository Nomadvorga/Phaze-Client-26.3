package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.hud.PotionHud;
import vorga.phazeclient.implement.features.modules.hud.TabEditor;
import vorga.phazeclient.implement.features.modules.hud.ScoreboardHud;
import vorga.phazeclient.implement.features.modules.hud.MarkersHud;
import vorga.phazeclient.implement.features.modules.overlay.BetterF3Renderer;
import vorga.phazeclient.implement.features.modules.overlay.Crosshair;
import vorga.phazeclient.implement.features.modules.chat.NickHider;
import vorga.phazeclient.implement.features.modules.graphics.NoRender;
import vorga.phazeclient.implement.hud.CustomHudRenderer;
import vorga.phazeclient.implement.hud.vanilla.HotbarTweaks;
import vorga.phazeclient.implement.features.modules.hud.Saturation;
import vorga.phazeclient.implement.hud.vanilla.TabListSlide;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.CameraType;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.scores.Objective;

@Mixin(Hud.class)
public class InGameHudMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow @Final private PlayerTabOverlay tabList;
    @Unique private boolean phaze$bubblesLifted;

    @Inject(method = "extractRenderState", at = @At("HEAD"), require = 1)
    private void beginHudFrame(GuiGraphicsExtractor context, DeltaTracker tickCounter, CallbackInfo ci) {
        CustomHudRenderer.beginFrame(this.minecraft, PhazeGraphics.of(context));
        HotbarTweaks.advanceSlide();
        ScoreboardHud.getInstance().setSidebarWidth(0);
    }

    @Inject(method = "extractRenderState", at = @At("HEAD"))
    private void phaze$tabSlideTick(GuiGraphicsExtractor context, DeltaTracker tickCounter, CallbackInfo ci) {
        TabEditor.getInstance().pollToggle(this.minecraft);
        TabListSlide.tick(this.minecraft);
    }

    @WrapOperation(
            method = "extractTabList",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;isDown()Z")
    )
    private boolean phaze$tabToggle(KeyMapping key, Operation<Boolean> operation) {
        return TabEditor.isListKeyDown(this.minecraft);
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"), require = 1)
    private void renderCustomHudFallback(GuiGraphicsExtractor context, DeltaTracker tickCounter, CallbackInfo ci) {
        PhazeGraphics graphics = PhazeGraphics.of(context);
        MarkersHud.getInstance().renderPins(graphics, minecraft);
        CustomHudRenderer.renderFrame(graphics);
        BetterF3Renderer.outsideDebug(graphics, minecraft);
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void phaze$tabSlideRenderTail(GuiGraphicsExtractor context, DeltaTracker tickCounter, CallbackInfo ci) {
        TabListSlide.renderClosing(this.minecraft, this.tabList, PhazeGraphics.of(context));
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void phaze$messengerToasts(GuiGraphicsExtractor context, DeltaTracker tickCounter, CallbackInfo ci) {
        vorga.phazeclient.implement.messenger.MessengerToasts.render(PhazeGraphics.of(context));
    }




    @Inject(method = "extractPlayerHealth", at = @At("TAIL"))
    private void phaze$onSaturationRenderStatusBars(GuiGraphicsExtractor context, CallbackInfo ci) {
        Saturation saturation = Saturation.getInstance();
        if (saturation.isEnabled() && minecraft.player != null) {
            saturation.drawBars(PhazeGraphics.of(context), minecraft.player, minecraft.gui.hud.getGuiTicks());
        }
    }

    @Inject(method = "extractAirBubbles", at = @At("HEAD"))
    private void phaze$liftAirBubblesHead(GuiGraphicsExtractor context, Player player,
                                          int heartCount, int maxAirBubbles, int top, CallbackInfo ci) {
        if (Saturation.getInstance().needsSecondRow(player)) {
            var pose = PhazeGraphics.of(context).pose();
            pose.pushPose();
            pose.translate(0, -10, 0);
            phaze$bubblesLifted = true;
        }
    }

    @Inject(method = "extractAirBubbles", at = @At("RETURN"))
    private void phaze$liftAirBubblesReturn(GuiGraphicsExtractor context, Player player,
                                            int heartCount, int maxAirBubbles, int top, CallbackInfo ci) {
        if (phaze$bubblesLifted) {
            PhazeGraphics.of(context).pose().popPose();
            phaze$bubblesLifted = false;
        }
    }

    @Inject(
            method = "extractSlot(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IILnet/minecraft/client/DeltaTracker;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;I)V",
            at = @At("TAIL")
    )
    private void phaze$drawCooldownNumber(GuiGraphicsExtractor context, int x, int y, DeltaTracker tickCounter,
                                          Player player, ItemStack stack, int seed, CallbackInfo ci) {
        HotbarTweaks.drawCooldownNumber(PhazeGraphics.of(context), x, y, tickCounter.getGameTimeDeltaPartialTick(false), player, stack);
    }

    @WrapOperation(
            method = "extractItemHotbar",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIII)V",
                    ordinal = 1), require = 1
    )
    private void phaze$slideSelection(GuiGraphicsExtractor context, RenderPipeline pipeline,
                                      Identifier texture, int x, int y, int width, int height, Operation<Void> original) {
        HotbarTweaks.renderSelection(PhazeGraphics.of(context), PhazeGraphics.Layer.TEXTURED, texture, x, y, width, height,
                drawX -> original.call(context, pipeline, texture, drawX, y, width, height));
    }

    @Inject(method = "extractItemHotbar", at = @At("TAIL"))
    private void phaze$drawHotbarUtilityHighlights(GuiGraphicsExtractor context, DeltaTracker tickCounter, CallbackInfo ci) {
        HotbarTweaks.drawUtilityHighlights(PhazeGraphics.of(context));
    }

    @Inject(method = "extractItemHotbar", at = @At("TAIL"))
    private void phaze$flushHotbarBatch(GuiGraphicsExtractor context, DeltaTracker tickCounter, CallbackInfo ci) {
        HotbarTweaks.flush(PhazeGraphics.of(context));
    }


}
