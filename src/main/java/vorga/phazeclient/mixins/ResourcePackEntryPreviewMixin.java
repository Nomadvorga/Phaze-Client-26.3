package vorga.phazeclient.mixins;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ObjectSelectionList;
import org.objectweb.asm.Opcodes;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.gui.screens.packs.PackSelectionModel;
import net.minecraft.client.gui.screens.packs.TransferableSelectionList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.other.PackOrganizer;
import vorga.phazeclient.implement.features.modules.other.PackPreviewRenderer;

@Mixin(TransferableSelectionList.PackEntry.class)
public abstract class ResourcePackEntryPreviewMixin {
    // Vanilla draws the icon and its controls first, then the name/description.
    // Replace only that final text section, preserving all pack actions.
    @Inject(method = "extractContent", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD, ordinal = 0,
            target = "Lnet/minecraft/client/gui/screens/packs/TransferableSelectionList$PackEntry;nameWidget:Lnet/minecraft/client/gui/components/StringWidget;"),
            cancellable = true, require = 1)
    private void phaze$renderPackPreview(GuiGraphicsExtractor context, int mouseX, int mouseY, boolean hovered,
                                         float tickDelta, CallbackInfo ci) {
        PackOrganizer module = PackOrganizer.getInstance();
        if (!hovered || module == null || !module.isEnabled() || !module.packPreviews.isValue()) {
            return;
        }

        PackSelectionModel.Entry pack = ((ResourcePackEntryAccessor) (Object) this).phaze$getPack();
        ObjectSelectionList.Entry<?> entry = (ObjectSelectionList.Entry<?>) (Object) this;
        if (pack != null && PackPreviewRenderer.render(PhazeGraphics.of(context), pack.getId(), entry.getContentX() + 34,
                entry.getContentY(), entry.getContentWidth() - 44, Math.min(32, entry.getContentHeight()))) {
            ci.cancel();
        }
    }
}
