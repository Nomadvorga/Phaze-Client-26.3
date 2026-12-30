package vorga.phazeclient.mixins;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.hud.PvpProjectileHud;

@Mixin(ClientPacketListener.class)
public abstract class PvpProjectileMixin {
    @Inject(method = "handleAddEntity", at = @At("TAIL"))
    private void phaze$noteShot(ClientboundAddEntityPacket packet, CallbackInfo ci) {
        PvpProjectileHud.getInstance().onSpawn(Minecraft.getInstance(), packet.getId());
    }

    @Inject(method = "handleDamageEvent", at = @At("TAIL"))
    private void phaze$noteImpact(ClientboundDamageEventPacket packet, CallbackInfo ci) {
        PvpProjectileHud.getInstance().onDamage(Minecraft.getInstance(), packet.sourceDirectId(), packet.sourceCauseId());
    }
}
