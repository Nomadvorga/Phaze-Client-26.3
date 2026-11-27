package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.hud.PotionHud;
import vorga.phazeclient.implement.features.modules.hud.TabEditor;
import vorga.phazeclient.implement.features.modules.hud.ScoreboardHud;
import vorga.phazeclient.implement.features.modules.other.Crosshair;
import vorga.phazeclient.implement.features.modules.other.NickHider;
import vorga.phazeclient.implement.features.modules.other.NoRender;
import vorga.phazeclient.implement.hud.CustomHudRenderer;
import vorga.phazeclient.implement.hud.vanilla.HotbarTweaks;
import vorga.phazeclient.implement.hud.vanilla.SaturationOverlay;
import vorga.phazeclient.implement.hud.vanilla.TabListSlide;

import java.util.function.Function;
import net.minecraft.client.CameraType;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.scores.Objective;

/**
 * Hook points into the vanilla in-game HUD. All behaviour lives in plain classes under
 * {@code implement.hud}; injectors sharing a target run in declaration order, so keep it stable.
 */
@Mixin(Gui.class)
public class InGameHudMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow @Final private PlayerTabOverlay tabList;

    @Inject(method = "render", at = @At("HEAD"))
    private void beginHudFrame(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
        CustomHudRenderer.beginFrame(this.minecraft, context);
    }

    @Inject(method = "render", at = @At("HEAD"))
    private void phaze$tabSlideTick(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
        TabEditor.getInstance().pollToggle(this.minecraft);
        TabListSlide.tick(this.minecraft);
    }

    @WrapOperation(
            method = "renderTabList",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;isDown()Z")
    )
    private boolean phaze$tabToggle(KeyMapping key, Operation<Boolean> operation) {
        return TabEditor.isListKeyDown(this.minecraft);
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void renderCustomHudFallback(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
        CustomHudRenderer.renderFrame(context);
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void phaze$tabSlideRenderTail(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
        TabListSlide.renderClosing(this.minecraft, this.tabList, context);
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void phaze$messengerToasts(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
        vorga.phazeclient.implement.messenger.MessengerToasts.render(context);
    }

    /** The Phaze Potion HUD replaces the vanilla top-right effect icons instead of duplicating them. */
    @Inject(method = "renderEffects", at = @At("HEAD"), cancellable = true)
    private void phaze$suppressVanillaStatusEffectOverlay(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
        if (PotionHud.getInstance().isEnabled()) {
            ci.cancel();
        }
    }

    @Inject(method = "displayScoreboardSidebar(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/world/scores/Objective;)V", at = @At("HEAD"), cancellable = true)
    private void phaze$suppressVanillaScoreboardSidebar(GuiGraphics context, Objective objective, CallbackInfo ci) {
        NoRender noRender = NoRender.getInstance();
        boolean hideByNoRender = noRender != null && noRender.isEnabled() && noRender.scoreboard.isValue();
        if (ScoreboardHud.getInstance().isEnabled() || hideByNoRender) {
            ci.cancel();
        }
    }

    @Inject(method = "method_55808", at = @At("HEAD"), cancellable = true, require = 1)
    private void phaze$suppressVanillaBossBar(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
        NoRender noRender = NoRender.getInstance();
        if (noRender != null && noRender.isEnabled() && noRender.bossBar.isValue()) {
            ci.cancel();
        }
    }

    @Inject(method = "renderPlayerHealth", at = @At("TAIL"))
    private void phaze$onSaturationRenderStatusBars(GuiGraphics context, CallbackInfo ci) {
        SaturationOverlay.renderStatusBars(context);
    }

    @Inject(method = "renderAirBubbles", at = @At("HEAD"))
    private void phaze$liftAirBubblesHead(GuiGraphics context, Player player,
                                          int heartCount, int maxAirBubbles, int top, CallbackInfo ci) {
        SaturationOverlay.beforeAirBubbles(context);
    }

    @Inject(method = "renderAirBubbles", at = @At("RETURN"))
    private void phaze$liftAirBubblesReturn(GuiGraphics context, Player player,
                                            int heartCount, int maxAirBubbles, int top, CallbackInfo ci) {
        SaturationOverlay.afterAirBubbles(context);
    }

    @Inject(
            method = "renderSlot(Lnet/minecraft/client/gui/GuiGraphics;IILnet/minecraft/client/DeltaTracker;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;I)V",
            at = @At("TAIL")
    )
    private void phaze$drawCooldownNumber(GuiGraphics context, int x, int y, DeltaTracker tickCounter,
                                          Player player, ItemStack stack, int seed, CallbackInfo ci) {
        HotbarTweaks.drawCooldownNumber(context, x, y, tickCounter.getGameTimeDeltaPartialTick(false), player, stack);
    }

    @WrapOperation(
            method = "renderItemHotbar",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphics;blitSprite(Ljava/util/function/Function;Lnet/minecraft/resources/Identifier;IIII)V",
                    ordinal = 1), require = 1
    )
    private void phaze$slideSelection(GuiGraphics context, Function<Identifier, RenderType> layerFactory,
                                      Identifier texture, int x, int y, int width, int height, Operation<Void> original) {
        HotbarTweaks.renderSelection(context, layerFactory, texture, x, y, width, height,
                drawX -> original.call(context, layerFactory, texture, drawX, y, width, height));
    }

    @Inject(method = "renderItemHotbar", at = @At("TAIL"))
    private void phaze$drawHotbarUtilityHighlights(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
        HotbarTweaks.drawUtilityHighlights(context);
    }

    @Inject(method = "renderItemHotbar", at = @At("TAIL"))
    private void phaze$flushHotbarBatch(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
        HotbarTweaks.flush(context);
    }

    @ModifyArg(
            method = "displayScoreboardSidebar(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/world/scores/Objective;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIIZ)I")
    )
    private Component phaze$hideOwnNickInSidebar(Component original) {
        NickHider hider = NickHider.getInstance();
        if (hider == null || !hider.isEnabled()) return original;
        return hider.rewrite(original);
    }

    @Redirect(
            method = "renderCrosshair",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/CameraType;isFirstPerson()Z")
    )
    private boolean phaze$forceFirstPersonForCrosshair(CameraType perspective) {
        Crosshair module = Crosshair.getInstance();
        if (module != null && module.isEnabled() && module.showInThirdPerson.isValue()) {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.options != null && mc.options.hideGui) {
                return perspective.isFirstPerson();
            }
            return true;
        }
        return perspective.isFirstPerson();
    }
}
