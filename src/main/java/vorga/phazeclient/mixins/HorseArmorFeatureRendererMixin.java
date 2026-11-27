package vorga.phazeclient.mixins;

import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.client.renderer.entity.layers.HorseArmorLayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import vorga.phazeclient.implement.hitcolor.OverlayRendered;

@Mixin(HorseArmorLayer.class)
public class HorseArmorFeatureRendererMixin implements OverlayRendered {
    @Shadow
    @Final
    private EquipmentLayerRenderer equipmentRenderer;

    @Override
    public void setOverlay(int coords) {
        if (this.equipmentRenderer instanceof OverlayRendered rendered) {
            rendered.setOverlay(coords);
        }
    }
}
