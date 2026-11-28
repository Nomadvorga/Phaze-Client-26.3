package vorga.phazeclient.mixins;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.TntRenderer;
import net.minecraft.client.renderer.entity.state.TntRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.render.IrisCompat;
import vorga.phazeclient.implement.features.modules.other.TntCountdown;

@Mixin(TntRenderer.class)
public abstract class TntEntityRendererMixin extends EntityRenderer<PrimedTnt, TntRenderState> {

    protected TntEntityRendererMixin(EntityRendererProvider.Context context) {
        super(context);
    }

    @Inject(
            method = "submit(Lnet/minecraft/client/renderer/entity/state/TntRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
            at = @At("TAIL")
    )
    private void phaze$renderTntCountdown(TntRenderState state, PoseStack matrices, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
        TntCountdown module = TntCountdown.getInstance();
        if (module == null || !module.showText.isValue() || IrisCompat.isShadowPass()) {
            return;
        }
        // TNT does not normally have a name label, so its render state leaves
        // nameLabelPos null. Populate the label anchor before using the
        // vanilla label renderer; without this guard it returns immediately.
        state.nameTagAttachment = new Vec3(0.0, 1.0, 0.0);
        TntCountdown.renderTimer(state, matrices, collector, camera.orientation, this.getFont());
    }
}
