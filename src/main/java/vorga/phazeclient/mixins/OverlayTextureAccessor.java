package vorga.phazeclient.mixins;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import java.util.Optional;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.resources.Identifier;

@Mixin(RenderStateShard.EmptyTextureStateShard.class)
public interface OverlayTextureAccessor {
    @Invoker("cutoutTexture") Optional<Identifier> phaze$getId();
}
