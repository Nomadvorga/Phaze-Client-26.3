package vorga.phazeclient.mixins;

import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ModelPart.Cube.class)
public interface ModelPartCuboidAccessor {
    @Accessor("polygons")
    ModelPart.Polygon[] phaze$getSides();

    @Mutable
    @Accessor("polygons")
    void phaze$setSides(ModelPart.Polygon[] sides);
}
