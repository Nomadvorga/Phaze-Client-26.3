package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Items;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.implement.hud.PaperDollRenderer;
import vorga.phazeclient.implement.features.modules.hud.ReachHud;
import vorga.phazeclient.implement.features.modules.overlay.FakeFps;
import vorga.phazeclient.implement.features.modules.inventory.FastExp;
import vorga.phazeclient.implement.features.modules.overlay.HitRange;
import vorga.phazeclient.implement.features.modules.graphics.NoRender;
import vorga.phazeclient.implement.menu.MainMenuScreen;
import vorga.phazeclient.implement.menu.MenuUiSettings;

@Mixin(Minecraft.class)
public abstract class MinecraftClientMixin {
    @Unique
    private boolean phaze$redirectingMainMenuInRender;

    @ModifyExpressionValue(method = "renderFrame", at = @At(value = "CONSTANT", args = "intValue=260"), require = 1, allow = 1)
    private int phaze$menuFpsThreshold(int unlimitedThreshold) {
        return MenuUiSettings.limitsMenuFps((Minecraft) (Object) this)
                ? MenuUiSettings.MAX_GUI_FPS_LIMIT + 1 : unlimitedThreshold;
    }


    @Shadow private int rightClickDelay;

    @Shadow public HitResult hitResult;

    @Shadow @Mutable private static int fps;


    @Inject(method = "shouldEntityAppearGlowing(Lnet/minecraft/world/entity/Entity;)Z",
            at = @At("HEAD"),
            cancellable = true)
    private void phaze$skipGlowOutline(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (PaperDollRenderer.isDrawing()) {
            cir.setReturnValue(false);
            return;
        }
        NoRender mod = NoRender.getInstance();
        if (mod == null || !mod.isEnabled()) {
            return;
        }
        if (mod.glowing.isValue()) {
            cir.setReturnValue(false);
        }
    }


    @Inject(method = "tick", at = @At("TAIL"))
    private void phaze$updateHitRangeNearest(CallbackInfo ci) {
        HitRange config = HitRange.getInstance();
        if (!config.isEnabled() || !config.nearestOnly.isValue()) {
            return;
        }

        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }

        Player nearest = player.level().getNearestPlayer(
                player.getX(),
                player.getY(),
                player.getZ(),
                config.maxSearchDistance.getInt(),
                e -> !e.equals(player)
        );
        config.setNearest(nearest);
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void phaze$ensureCustomMainMenuBeforeFrame(CallbackInfo ci) {
        Minecraft client = (Minecraft) (Object) this;
        if (!MainMenuScreen.isCustomMainMenuEnabled()) {
            return;
        }
        if (client.gui.overlay() != null) {
            return;
        }

        if (client.gui.screen() == null && client.level == null) {
            client.gui.setScreen(new MainMenuScreen());
            return;
        }

        if (client.gui.screen() instanceof TitleScreen
                && !(client.gui.screen() instanceof MainMenuScreen)) {
            client.gui.setScreen(new MainMenuScreen());
        }
    }

    @Inject(method = "runTick", at = @At("HEAD"))
    private void phaze$ensureCustomMainMenuDuringRender(boolean tick, CallbackInfo ci) {
        if (this.phaze$redirectingMainMenuInRender) {
            return;
        }

        Minecraft client = (Minecraft) (Object) this;
        if (!MainMenuScreen.isCustomMainMenuEnabled()) {
            return;
        }
        if (client.gui.overlay() != null) {
            return;
        }

        boolean shouldOpenMainMenu =
                (client.gui.screen() == null && client.level == null)
                        || (client.gui.screen() instanceof TitleScreen
                        && !(client.gui.screen() instanceof MainMenuScreen));

        if (!shouldOpenMainMenu) {
            return;
        }

        this.phaze$redirectingMainMenuInRender = true;
        try {
            client.gui.setScreen(new MainMenuScreen());
        } finally {
            this.phaze$redirectingMainMenuInRender = false;
        }
    }


    @WrapOperation(method = "startUseItem", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;useItem(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;"), require = 1)
    private InteractionResult phaze$experienceBottleCooldown(MultiPlayerGameMode gameMode, Player player,
            InteractionHand hand, Operation<InteractionResult> original) {
        boolean bottle = player.getItemInHand(hand).is(Items.EXPERIENCE_BOTTLE);
        InteractionResult result = original.call(gameMode, player, hand);
        if (bottle && result instanceof InteractionResult.Success && FastExp.getInstance().isEnabled()) {
            rightClickDelay = Math.min(rightClickDelay, FastExp.getInstance().cooldownTicks());
        }
        return result;
    }


    @Inject(method = "startAttack", at = @At("HEAD"))
    private void phaze$reachHudAirSwingReset(CallbackInfoReturnable<Boolean> cir) {
        ReachHud reachHud = ReachHud.getInstance();
        if (!reachHud.isEnabled()) {
            return;
        }
        if (hitResult == null || hitResult.getType() != HitResult.Type.ENTITY) {
            reachHud.notifyAirSwing();
        }
    }


    @Inject(method = "getFps", at = @At("HEAD"), cancellable = true)
    private void phaze$fakeFps(CallbackInfoReturnable<Integer> cir) {
        FakeFps module = FakeFps.getInstance();
        if (module == null || !module.isEnabled()) {
            return;
        }
        int fake = module.getFakeFps();
        fps = fake;
        cir.setReturnValue(fake);
    }

    @Inject(method = "createTitle", at = @At("HEAD"), cancellable = true)
    private void phaze$windowTitle(CallbackInfoReturnable<String> cir) {
        cir.setReturnValue("Phaze Client* " + net.minecraft.SharedConstants.getCurrentVersion().name());
    }
}
