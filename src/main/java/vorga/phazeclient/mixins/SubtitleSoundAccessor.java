package vorga.phazeclient.mixins;

import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.minecraft.client.gui.components.SubtitleOverlay$SoundPlayedAt")
public interface SubtitleSoundAccessor {
    @Accessor("location") Vec3 phaze$location();
    @Accessor("time") long phaze$time();
}
