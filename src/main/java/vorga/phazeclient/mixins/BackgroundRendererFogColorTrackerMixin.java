package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import vorga.phazeclient.base.util.render.FogColorTracker;

@Mixin(value = FogRenderer.class, priority = 1)
public abstract class BackgroundRendererFogColorTrackerMixin {
    @ModifyReturnValue(method = "computeFogColor", at = @At("RETURN"))
    private static Vector4f phaze$trackFogColor(Vector4f color, Camera camera, float tickDelta, ClientLevel world,
                                                int viewDistance, float skyDarkness) {
        FogColorTracker.update(color);
        return color;
    }
}
