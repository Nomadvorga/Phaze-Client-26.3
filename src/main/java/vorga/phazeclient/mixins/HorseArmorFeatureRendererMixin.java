package vorga.phazeclient.mixins;

import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.client.renderer.entity.layers.SimpleEquipmentLayer;
import net.minecraft.client.resources.model.EquipmentClientInfo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import vorga.phazeclient.implement.hitcolor.OverlayRendered;

@Mixin(SimpleEquipmentLayer.class)
public class HorseArmorFeatureRendererMixin implements OverlayRendered {
    @Shadow
    @Final
    private EquipmentLayerRenderer equipmentRenderer;

    @Shadow
    @Final
    private EquipmentClientInfo.LayerType layer;

    @Override
    public void setOverlay(int coords) {
        // The layer class is shared with saddles and other animals' equipment; only horse armor takes the overlay.
        if (this.layer == EquipmentClientInfo.LayerType.HORSE_BODY && this.equipmentRenderer instanceof OverlayRendered rendered) {
            rendered.setOverlay(coords);
        }
    }
}
