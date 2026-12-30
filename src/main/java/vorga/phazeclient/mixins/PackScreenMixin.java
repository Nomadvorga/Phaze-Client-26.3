package vorga.phazeclient.mixins;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.packs.PackOrganizer;
import vorga.phazeclient.implement.features.modules.packs.PackPreviewRenderer;
import vorga.phazeclient.implement.features.modules.packs.PackSearch;

import java.util.stream.Stream;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.packs.PackSelectionModel;
import net.minecraft.client.gui.screens.packs.PackSelectionScreen;
import net.minecraft.client.gui.screens.packs.TransferableSelectionList;
import net.minecraft.network.chat.Component;

@Mixin(PackSelectionScreen.class)
public abstract class PackScreenMixin extends Screen {
    @Shadow @Final
    private PackSelectionModel model;

    @Shadow
    private Button doneButton;

    @Shadow
    private EditBox search;

    protected PackScreenMixin(Component title) {
        super(title);
    }

    @Inject(method = "init", at = @At("TAIL"), require = 1)
    private void phaze$clearPackPreviews(CallbackInfo ci) {
        PackPreviewRenderer.clear(this.minecraft);
        PackOrganizer module = PackOrganizer.getInstance();
        if (search != null && module != null && module.isEnabled() && !module.searchBar.isValue()) {
            search.setValue("");
            search.visible = false;
            search.active = false;
        }
    }

    @Inject(method = "setInitialFocus()V", at = @At("HEAD"), cancellable = true)
    private void phaze$skipHiddenSearch(CallbackInfo ci) {
        if (search != null && !search.visible) {
            super.setInitialFocus();
            ci.cancel();
        }
    }

    @Inject(method = "reload", at = @At("HEAD"), require = 1)
    private void phaze$invalidatePackPreviews(CallbackInfo ci) {
        if (this.minecraft != null) {
            PackPreviewRenderer.clear(this.minecraft);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        PackOrganizer module = PackOrganizer.getInstance();
        if (module != null && module.isEnabled() && module.packPreviews.isValue()) {
            PackPreviewRenderer.beginFrame();
        } else {
            PackPreviewRenderer.clear(this.minecraft);
        }
        super.extractRenderState(context, mouseX, mouseY, delta);
    }

    @Override
    public void removed() {
        super.removed();
        PackPreviewRenderer.clear(this.minecraft);
    }

    @Inject(method = "filterEntries", at = @At("HEAD"), cancellable = true, require = 1)
    private void phaze$filterPacks(String value, Stream<PackSelectionModel.Entry> oldEntries, TransferableSelectionList listToUpdate,
                                   PackSelectionModel.EntryBase transferredEntry, CallbackInfo ci) {
        if (listToUpdate == null || !this.phaze$isPackSearchEnabled()) {
            return;
        }
        listToUpdate.updateList(oldEntries.filter(pack -> PackSearch.matches(value, pack.getId(),
                pack.getTitle().getString(), pack.getDescription().getString())), transferredEntry);
        ci.cancel();
    }

    @Inject(method = {"populateLists(Lnet/minecraft/client/gui/screens/packs/PackSelectionModel$EntryBase;)V",
            "updateFilteredEntries(Ljava/lang/String;Lnet/minecraft/client/gui/screens/packs/PackSelectionModel$EntryBase;)V"}, at = @At("TAIL"), require = 2)
    private void phaze$keepDoneButtonUsable(CallbackInfo ci) {
        if (this.phaze$isPackSearchEnabled() && this.search != null && !this.search.getValue().isBlank()) {
            this.doneButton.active = this.model.getSelected().findAny().isPresent();
        }
    }

    @Unique
    private boolean phaze$isPackSearchEnabled() {
        PackOrganizer module = PackOrganizer.getInstance();
        return module != null && module.isEnabled() && module.searchBar.isValue();
    }
}
