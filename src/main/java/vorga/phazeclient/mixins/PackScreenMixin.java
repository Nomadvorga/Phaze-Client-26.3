package vorga.phazeclient.mixins;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.other.PackOrganizer;
import vorga.phazeclient.implement.features.modules.other.PackPreviewRenderer;
import vorga.phazeclient.implement.features.modules.other.PackSearch;
import vorga.phazeclient.base.util.Lang;

import java.util.stream.Stream;
import net.minecraft.client.gui.GuiGraphics;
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

    @Shadow private TransferableSelectionList availablePackList;
    @Shadow private TransferableSelectionList selectedPackList;

    @Unique
    private String phaze$packSearchQuery = "";

    @Unique
    private EditBox phaze$packSearchField;

    @Shadow
    private void populateLists() {
        throw new AssertionError("Mixin shadow");
    }

    protected PackScreenMixin(Component title) {
        super(title);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void phaze$addPackSearchBar(CallbackInfo ci) {
        PackPreviewRenderer.clear(this.minecraft);
        this.phaze$packSearchField = null;
        if (this.phaze$isPackSearchEnabled()) {
            int w = 180;
            int h = 18;
            int x = this.width / 2 - w / 2;
            int y = 14;
            EditBox searchField = new EditBox(this.font, x, y, w, h, Component.literal(Lang.translate("Search")));
            searchField.setHint(Component.literal(Lang.translate("Search packs...")));
            searchField.setMaxLength(256);
            // Keep the query on this screen, including when vanilla recreates its widgets.
            searchField.setValue(this.phaze$packSearchQuery);
            searchField.setResponder(query -> {
                // TextFieldWidget also notifies its listener when only the cursor moves.
                if (!this.phaze$packSearchQuery.equals(query)) {
                    this.phaze$packSearchQuery = query;
                    this.populateLists();
                    this.availablePackList.setScrollAmount(0);
                    this.selectedPackList.setScrollAmount(0);
                }
            });
            this.phaze$packSearchField = searchField;
            this.addRenderableWidget(searchField);
        }
    }

    @Inject(method = "repositionElements", at = @At("TAIL"))
    private void phaze$positionPackSearchBar(CallbackInfo ci) {
        if (this.phaze$packSearchField != null) {
            this.phaze$packSearchField.setX(this.width / 2 - this.phaze$packSearchField.getWidth() / 2);
        }
    }

    @Inject(method = "reload", at = @At("HEAD"))
    private void phaze$invalidatePackPreviews(CallbackInfo ci) {
        if (this.minecraft != null) {
            PackPreviewRenderer.clear(this.minecraft);
        }
    }

    @Override
    public void render(GuiGraphics context, int mouseX, int mouseY, float delta) {
        PackOrganizer module = PackOrganizer.getInstance();
        if (module != null && module.isEnabled() && module.packPreviews.isValue()) {
            PackPreviewRenderer.beginFrame();
        } else {
            PackPreviewRenderer.clear(this.minecraft);
        }
        super.render(context, mouseX, mouseY, delta);
    }

    @Override
    public void removed() {
        super.removed();
        PackPreviewRenderer.clear(this.minecraft);
    }

    /** Filter presentation only; vanilla retains the complete pack selection and order. */
    @ModifyVariable(method = "updateList", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private Stream<PackSelectionModel.Entry> phaze$filterPacks(Stream<PackSelectionModel.Entry> packs) {
        if (!this.phaze$isPackSearchEnabled() || this.phaze$packSearchQuery.isEmpty()) {
            return packs;
        }
        return packs.filter(pack -> PackSearch.matches(this.phaze$packSearchQuery, pack.getId(),
                pack.getTitle().getString(), pack.getDescription().getString()));
    }

    @Inject(method = "populateLists", at = @At("TAIL"))
    private void phaze$keepDoneButtonUsable(CallbackInfo ci) {
        if (this.phaze$isPackSearchEnabled() && !this.phaze$packSearchQuery.isEmpty()) {
            // An empty search result does not mean that no resource packs are enabled.
            this.doneButton.active = this.model.getSelected().findAny().isPresent();
        }
    }

    @Unique
    private boolean phaze$isPackSearchEnabled() {
        PackOrganizer module = PackOrganizer.getInstance();
        return module != null && module.isEnabled() && module.searchBar.isValue();
    }

    /** Hide vanilla's long drop hint so it cannot sit beneath the search field. */
    @ModifyArg(method = "init", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/StringWidget;<init>(Lnet/minecraft/network/chat/Component;Lnet/minecraft/client/gui/Font;)V",
            ordinal = 1), index = 0)
    private Component phaze$hideDropHint(Component original) {
        return Component.empty();
    }
}
