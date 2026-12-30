package vorga.phazeclient.mixins;

import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.base.util.input.KeyCodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.implement.features.modules.integration.AucHelper;
import vorga.phazeclient.implement.features.modules.inventory.AutoSwap;
import vorga.phazeclient.implement.features.modules.input.Binds;
import vorga.phazeclient.implement.features.modules.graphics.ChangeHand;
import vorga.phazeclient.implement.features.modules.world.ChunkAnimator;
import vorga.phazeclient.implement.features.modules.inventory.ElytraUtility;
import vorga.phazeclient.implement.features.modules.inventory.FastSwap;
import vorga.phazeclient.implement.features.modules.camera.FreeLook;
import vorga.phazeclient.implement.features.modules.camera.Zoom;
import vorga.phazeclient.implement.features.modules.chat.ChatHelper;
import vorga.phazeclient.implement.features.modules.hud.CoordinatesHud;
import vorga.phazeclient.implement.features.modules.hud.MarkersHud;
import vorga.phazeclient.implement.features.modules.hud.NametagHud;
import vorga.phazeclient.implement.features.modules.hud.TotemCounterHud;

@Mixin(KeyboardHandler.class)
public abstract class KeyboardMixin {

    @Inject(method = "keyPress", at = @At("HEAD"))
    private void phaze$onKeyAucHelper(long window, int rawAction, KeyEvent event, CallbackInfo ci) {
        int key = KeyCodes.fromScancode(event.key());
        int action = KeyCodes.fromAction(rawAction);
        AucHelper.getInstance().onBindPressed(key, action);
    }

    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void phaze$onKeyAutoSwap(long window, int rawAction, KeyEvent event, CallbackInfo ci) {
        int key = KeyCodes.fromScancode(event.key());
        int action = KeyCodes.fromAction(rawAction);
        if (!AutoSwap.getInstance().isEnabled() || !AutoSwap.getInstance().canActivateInGame()) {
            return;
        }
        int bindKey = AutoSwap.getInstance().keybind.getKey();
        if (bindKey == key && bindKey != KeyCodes.KEY_UNKNOWN && action == KeyCodes.PRESS) {
            AutoSwap.getInstance().activateDirectSwap();
            ci.cancel();
        }
    }

    @Inject(method = "keyPress", at = @At("HEAD"))
    private void phaze$onKeyBinds(long window, int rawAction, KeyEvent event, CallbackInfo ci) {
        int key = KeyCodes.fromScancode(event.key());
        int action = KeyCodes.fromAction(rawAction);
        MarkersHud.getInstance().onInput(key, action);
        TotemCounterHud.getInstance().onInput(key, action);
        Binds.getInstance().onKey(key, action);
        CoordinatesHud.getInstance().onCopyKey(key, action);
        if (action == KeyCodes.PRESS && key >= 0) {
            Minecraft client = Minecraft.getInstance();
            if (client.gui.screen() == null && client.player != null) {
                ChatHelper.getInstance().onVisibilityKey(key);
                NametagHud.getInstance().onKey(key);
            }
        }
    }

    @Inject(method = "keyPress", at = @At("HEAD"))
    private void phaze$onKeyFastSwap(long window, int rawAction, KeyEvent event, CallbackInfo ci) {
        int key = KeyCodes.fromScancode(event.key());
        int action = KeyCodes.fromAction(rawAction);
        FastSwap.getInstance().onKey(key, action);
    }

    @Inject(method = "keyPress", at = @At("HEAD"))
    private void phaze$onKeyElytraUtility(long window, int rawAction, KeyEvent event, CallbackInfo ci) {
        int key = KeyCodes.fromScancode(event.key());
        int action = KeyCodes.fromAction(rawAction);
        ElytraUtility module = ElytraUtility.getInstance();
        if (module == null) {
            return;
        }
        module.onBindStateChanged(key, action);
    }

    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void phaze$onKeyZoom(long window, int rawAction, KeyEvent event, CallbackInfo ci) {
        int key = KeyCodes.fromScancode(event.key());
        int action = KeyCodes.fromAction(rawAction);
        FreeLook freeLook = FreeLook.getInstance();
        if (freeLook != null && freeLook.isEnabled()) {
            freeLook.onBindStateChanged(key, action);
        }

        ChangeHand changeHand = ChangeHand.getInstance();
        if (changeHand != null && changeHand.isEnabled()) {
            changeHand.onBindStateChanged(key, action);
        }

        if (Zoom.getInstance().onInput(Minecraft.getInstance(), window, key, action)) ci.cancel();
    }

    @Inject(
            method = "handleDebugKeys(Lnet/minecraft/client/input/KeyEvent;)Z",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;allChanged()V"
            )
    )
    private void phaze$chunkAnimatorOnF3A(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
        ChunkAnimator.getInstance().onF3AReload();
    }
}
