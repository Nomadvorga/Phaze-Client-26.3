package vorga.phazeclient.mixins;

import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

@Mixin(targets = "net.minecraft.client.gui.components.SubtitleOverlay$Subtitle")
public interface SubtitleEntryAccessor {
    @Accessor("text") Component phaze$caption();
    @Accessor("playedAt") List<SubtitleSoundAccessor> phaze$sounds();
}
