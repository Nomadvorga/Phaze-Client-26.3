package vorga.phazeclient.mixins;

import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(RenderType.CompositeState.class)
public interface OverlayLayerParametersAccessor {
    @Accessor("textureState") RenderStateShard.EmptyTextureStateShard phaze$getTexture();
}
