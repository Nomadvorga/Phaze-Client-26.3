package vorga.phazeclient.mixins;

import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.List;

@Mixin(PlayerTabOverlay.class)
public interface TeamViewTabAccessor {
    @Accessor("visible")
    boolean phaze$isPlayerListVisible();

    @Invoker("getPlayerInfos")
    List<PlayerInfo> phaze$visibleTeamEntries();
}
