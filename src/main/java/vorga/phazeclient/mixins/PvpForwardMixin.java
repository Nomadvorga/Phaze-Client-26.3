package vorga.phazeclient.mixins;

import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.hud.PvpMeleeHud;

@Mixin(KeyMapping.class)
public abstract class PvpForwardMixin {
    @Inject(method = "setDown", at = @At("HEAD"))
    private void phaze$observeForward(boolean pressed, CallbackInfo ci) {
        Minecraft client = Minecraft.getInstance();
        if (client != null && client.player != null && (Object) this == client.options.keyUp
                && pressed != client.options.keyUp.isDown()) {
            PvpMeleeHud.getInstance().onForward(client, pressed);
        }
    }
}
