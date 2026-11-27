package vorga.phazeclient.mixins;

import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import vorga.phazeclient.implement.hitcolor.OverlayRendered;

@Mixin(HumanoidArmorLayer.class)
public class ArmorFeatureRendererMixin implements OverlayRendered {
    @Shadow
    @Final
    private EquipmentLayerRenderer equipmentRenderer;

    @Override
    public void setOverlay(int overlay) {
        if (equipmentRenderer instanceof OverlayRendered rendered) {
            rendered.setOverlay(overlay);
        }
    }
}
