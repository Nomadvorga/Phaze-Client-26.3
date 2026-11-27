package vorga.phazeclient.mixins;

import net.minecraft.client.gui.screens.packs.PackSelectionModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.minecraft.client.gui.screens.packs.TransferableSelectionList$PackEntry")
public interface ResourcePackEntryAccessor {
    @Accessor("pack")
    PackSelectionModel.Entry phaze$getPack();
}
