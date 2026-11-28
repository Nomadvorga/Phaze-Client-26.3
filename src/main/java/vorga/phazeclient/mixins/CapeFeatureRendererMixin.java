package vorga.phazeclient.mixins;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.CapeLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.cosmetics.CosmeticsRenderer;
import vorga.phazeclient.implement.cosmetics.CosmeticsState;
import vorga.phazeclient.implement.features.modules.other.WaveCapes;
import vorga.phazeclient.implement.features.modules.other.WavyCapeRenderer;

/**
 * Renders Phaze capes and handles WaveCapes 16-segment cloth physics for
 * both custom Phaze capes and vanilla player capes.
 */
@Mixin(CapeLayer.class)
public abstract class CapeFeatureRendererMixin
        extends RenderLayer<AvatarRenderState, PlayerModel> {
    @Shadow
    @Final
    private HumanoidModel<AvatarRenderState> model;

    private CapeFeatureRendererMixin(
            RenderLayerParent<AvatarRenderState, PlayerModel> context
    ) {
        super(context);
    }

    @Inject(method = "submit", at = @At("HEAD"), cancellable = true)
    private void phaze$renderCape(
            PoseStack matrices,
            SubmitNodeCollector collector,
            int light,
            AvatarRenderState state,
            float limbAngle,
            float limbDistance,
            CallbackInfo ci
    ) {
        if (state.isInvisible || !state.showCape) return;

        WaveCapes waveCapes = WaveCapes.getInstance();
        boolean wavy = waveCapes != null && waveCapes.isEnabled();

        // 1. Phaze Custom Cape check
        String selection = CosmeticsRenderer.capeSelectionFor(state);
        if (CosmeticsState.isCape(selection)) {
            ci.cancel();
            Identifier texture = CosmeticsRenderer.capeTexture(selection);
            if (texture == null) return;

            if (wavy) {
                matrices.pushPose();
                getParentModel().body.translateAndRotate(matrices);
                WavyCapeRenderer.renderWavyCape(matrices, collector, texture, light, state);
                matrices.popPose();
            } else {
                matrices.pushPose();
                collector.submitModel(model, state, matrices, RenderTypes.entitySolid(texture), light,
                        OverlayTexture.NO_OVERLAY, state.outlineColor);
                matrices.popPose();
            }
            return;
        }

        // 2. Vanilla / Official Cape with WavyCapes enabled
        if (wavy) {
            PlayerSkin skinTextures = state.skin;
            if (skinTextures != null && skinTextures.cape() != null) {
                ci.cancel();
                matrices.pushPose();
                getParentModel().body.translateAndRotate(matrices);
                WavyCapeRenderer.renderWavyCape(matrices, collector, skinTextures.cape().texturePath(), light, state);
                matrices.popPose();
            }
        }
    }
}
