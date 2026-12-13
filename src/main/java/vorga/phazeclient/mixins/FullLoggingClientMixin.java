package vorga.phazeclient.mixins;

import net.minecraft.client.Minecraft;
import net.minecraft.CrashReport;
import net.minecraft.ReportType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.api.system.logging.FullLog;
import vorga.phazeclient.api.system.logging.FullLogRuntime;

import java.io.File;

@Mixin(Minecraft.class)
public abstract class FullLoggingClientMixin {
    @Inject(method = "startAttack", at = @At("HEAD"), require = 1)
    private void phaze$fullLogSwing(CallbackInfoReturnable<Boolean> cir) {
        if (FullLog.isEnabled()) FullLog.event("ATTACK_INPUT", FullLogRuntime.target(((Minecraft) (Object) this).hitResult));
    }

    @Inject(method = {"startUseItem", "pickBlockOrEntity"}, at = @At("HEAD"), require = 1)
    private void phaze$fullLogItemInput(CallbackInfo ci) {
        if (FullLog.isEnabled()) FullLog.event("ITEM_INPUT", "method=" + ci.getId() + " "
                + FullLogRuntime.target(((Minecraft) (Object) this).hitResult));
    }

    @Inject(method = "crash",
            at = @At("HEAD"), require = 1)
    private static void phaze$fullLogCrash(Minecraft client, File directory, CrashReport report, int exitCode, CallbackInfo ci) {
        if (FullLog.isEnabled()) {
            FullLog.critical("CRASH_REPORT", report.getFriendlyReport(ReportType.CRASH));
            FullLog.stop();
        }
    }
}
