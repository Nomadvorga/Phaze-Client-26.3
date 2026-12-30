package vorga.phazeclient.mixins;

import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.base.util.HolyWorldFeatureControlService;
import vorga.phazeclient.base.util.RemoteRulesService;
import vorga.phazeclient.base.util.ServerUtil;
import vorga.phazeclient.core.Main;
import vorga.phazeclient.implement.features.modules.hud.ComboCounterHud;
import vorga.phazeclient.implement.features.modules.graphics.ColorCorrection;
import vorga.phazeclient.implement.features.modules.camera.FreeLook;
import vorga.phazeclient.implement.features.modules.input.MouseClicker;
import vorga.phazeclient.implement.features.modules.overlay.TotemTracker;

@Mixin(LocalPlayer.class)
public class ClientPlayerEntityMixin {

    private static String phaze$lastObservedHost = null;

    @Inject(method = "respawn", at = @At("HEAD"))
    private void onRequestRespawn(CallbackInfo ci) {
        ComboCounterHud.getInstance().resetCombo();
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void onTick(CallbackInfo ci) {
        phaze$detectHostChange();
        phaze$enforceServerLocks();
        FreeLook.getInstance().tick();
        ColorCorrection.getInstance().tick();
        MouseClicker.getInstance().onTick();
        TotemTracker.getInstance().pruneStaleEntries();
        vorga.phazeclient.implement.features.modules.hud.TrapTimer.getInstance().tick();
        vorga.phazeclient.implement.features.modules.integration.FTHelper.getInstance().tickTrackedSnowballs();
        vorga.phazeclient.implement.features.modules.trajectory.Predictions.getInstance().tickTrails();

        net.minecraft.client.Minecraft mc =
                net.minecraft.client.Minecraft.getInstance();
        if (mc != null && mc.level != null) {
            vorga.phazeclient.implement.features.modules.hud.TpsHud.getInstance()
                    .recordSample(mc.level.getGameTime());
        }
    }

    private static void phaze$detectHostChange() {
        String current = ServerUtil.getCurrentServerHost();
        if (current == null) {
            current = "";
        }
        if (!current.equals(phaze$lastObservedHost)) {
            phaze$lastObservedHost = current;
            RemoteRulesService.getInstance().requestRefresh();
            HolyWorldFeatureControlService.getInstance().onHostChange();
        }
    }

    private static void phaze$enforceServerLocks() {
        HolyWorldFeatureControlService.enforceServerLocks();
    }
}
