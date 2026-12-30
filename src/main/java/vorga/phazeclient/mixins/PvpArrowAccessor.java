package vorga.phazeclient.mixins;

import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(AbstractArrow.class)
public interface PvpArrowAccessor {
    @Invoker("isInGround") boolean phaze$embedded();
}
