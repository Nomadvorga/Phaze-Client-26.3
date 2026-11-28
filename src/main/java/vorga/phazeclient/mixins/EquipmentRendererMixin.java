package vorga.phazeclient.mixins;

import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import vorga.phazeclient.implement.features.modules.other.HitColor;
import vorga.phazeclient.implement.hitcolor.ArmorOverlay;
import vorga.phazeclient.implement.hitcolor.OverlayRendered;

@Mixin(EquipmentLayerRenderer.class)
public abstract class EquipmentRendererMixin implements OverlayRendered {
    @ModifyArg(
            method = "renderLayers(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;Lnet/minecraft/resources/ResourceKey;"
                    + "Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;"
                    + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;I"
                    + "Lnet/minecraft/resources/Identifier;II)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;submitModel(Lnet/minecraft/client/model/Model;"
                            + "Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;"
                            + "Lnet/minecraft/client/renderer/rendertype/RenderType;III"
                            + "Lnet/minecraft/client/renderer/texture/UvMapping;I)V"
            ),
            index = 5,
            require = 1
    )
    private int phaze$applyOverlayToArmor(int overlay) {
        return phaze$shouldRenderHurtOverlay() ? ArmorOverlay.current : overlay;
    }

    @Unique
    private boolean phaze$shouldRenderHurtOverlay() {
        HitColor module = HitColor.getInstance();
        return module.isEnabled()
                && module.showDamageInArmor.isValue();
    }

    @Override
    public void setOverlay(int overlay) {
        ArmorOverlay.current = overlay;
    }
}
