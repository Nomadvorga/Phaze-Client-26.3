package vorga.phazeclient.mixins;

import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.minecraft.client.renderer.rendertype.RenderType$CompositeRenderType")
public interface OverlayLayerAccessor {
    @Accessor("state") RenderType.CompositeState phaze$getPhases();
}
