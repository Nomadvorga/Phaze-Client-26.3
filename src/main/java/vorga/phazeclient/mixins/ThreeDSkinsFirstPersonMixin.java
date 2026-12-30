package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import vorga.phazeclient.implement.cosmetics.CosmeticsRenderer;
import vorga.phazeclient.implement.features.modules.appearance.ThreeDSkinsHelper;

@Mixin(AvatarRenderer.class)
public abstract class ThreeDSkinsFirstPersonMixin {
    @WrapMethod(method = "renderHand(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/Identifier;Lnet/minecraft/client/model/geom/ModelPart;Z)V", require = 1)
    private void phaze$renderHand(PoseStack matrices, SubmitNodeCollector collector, int light, Identifier skin,
                                  ModelPart arm, boolean sleeve, Operation<Void> original) {
        var model = ((AvatarRenderer<?>) (Object) this).getModel();
        boolean slim = ((PlayerEntityModelArmsAccessor) (Object) model).phaze$hasThinArms();
        var mesh = sleeve ? ThreeDSkinsHelper.firstPersonMesh(skin, model, arm, slim) : null;
        boolean replace = mesh != null && !mesh.isEmpty();
        original.call(matrices, collector, light, skin, arm, sleeve && !replace);
        if (replace) ThreeDSkinsHelper.renderFirstPerson(matrices, collector, light, skin, model, arm, slim, mesh);
        CosmeticsRenderer.renderFirstPersonArm(matrices, collector, light, arm, arm == model.rightArm);
    }
}
