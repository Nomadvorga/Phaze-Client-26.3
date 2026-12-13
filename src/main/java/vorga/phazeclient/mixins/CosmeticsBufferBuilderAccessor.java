package vorga.phazeclient.mixins;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(BufferBuilder.class)
public interface CosmeticsBufferBuilderAccessor {
    @Accessor("buffer") ByteBufferBuilder phaze$buffer();
    @Accessor("entityFormat") boolean phaze$entityFormat();
    @Accessor("primitiveTopology") PrimitiveTopology phaze$topology();
    @Accessor("vertexSize") int phaze$vertexSize();
    @Accessor("vertices") int phaze$vertices();
    @Accessor("vertices") void phaze$setVertices(int value);
    @Accessor("vertexPointer") void phaze$setVertexPointer(long value);
    @Accessor("elementsToFill") void phaze$setElementsToFill(int value);
    @Invoker("ensureBuilding") void phaze$ensureBuilding();
    @Invoker("endLastVertex") void phaze$endLastVertex();
}
