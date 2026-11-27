package vorga.phazeclient.mixins;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.SequencedMap;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderType;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import java.util.Map;

@Mixin(MultiBufferSource.BufferSource.class)
public interface VertexConsumerProviderImmediateAccessor {
    @Accessor("fixedBuffers")
    SequencedMap<RenderType, ByteBufferBuilder> phaze$getLayerBuffers();

    @Accessor("startedBuilders")
    Map<RenderType, BufferBuilder> phaze$getPendingLayers();
}
