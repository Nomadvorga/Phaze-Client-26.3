package vorga.phazeclient.implement.menu;

import com.mojang.blaze3d.platform.Window;
import lombok.Getter;
import lombok.Setter;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import vorga.phazeclient.api.feature.module.ModuleCategory;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.system.animation.Animation;
import vorga.phazeclient.api.system.animation.Direction;
import vorga.phazeclient.api.system.animation.implement.DecelerateAnimation;
import vorga.phazeclient.api.system.animation.implement.LinearAnimation;
import vorga.phazeclient.api.system.shape.ShapeProperties;
import vorga.phazeclient.api.system.shape.batched.GuiClipState;
import vorga.phazeclient.api.system.shape.implement.Blur;
import vorga.phazeclient.base.QuickImports;
import vorga.phazeclient.base.util.math.MathUtil;
import vorga.phazeclient.base.util.color.ColorUtil;
import vorga.phazeclient.core.Main;
import vorga.phazeclient.implement.features.modules.client.Theme;
import vorga.phazeclient.implement.menu.components.AbstractComponent;
import vorga.phazeclient.implement.menu.components.implement.other.BackgroundComponent;
import vorga.phazeclient.implement.menu.components.implement.other.CategoryContainerComponent;
import vorga.phazeclient.implement.menu.components.implement.other.CosmeticsViewComponent;
import vorga.phazeclient.implement.menu.components.implement.other.ModuleDetailComponent;
import vorga.phazeclient.implement.menu.components.implement.other.ModuleDescriptionComponent;
import vorga.phazeclient.implement.menu.components.implement.other.MessengerViewComponent;
import vorga.phazeclient.implement.menu.components.implement.other.SearchComponent;
import vorga.phazeclient.implement.menu.components.implement.settings.TextComponent;
import vorga.phazeclient.implement.menu.components.implement.settings.multiselect.MultiSelectComponent;
import vorga.phazeclient.implement.menu.components.implement.settings.select.SelectComponent;
import vorga.phazeclient.base.util.input.KeyCodes;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static vorga.phazeclient.api.system.animation.Direction.BACKWARDS;
import static vorga.phazeclient.api.system.animation.Direction.FORWARDS;

@Setter
@Getter
public class MenuScreen extends Screen implements QuickImports {
    private static final double PREFERRED_OVERLAY_SCALE = 2.0D;
    private static final int DEFAULT_WIDTH = 462;
    private static final int DEFAULT_HEIGHT = 300;
    private static final int MIN_WIDTH = 382;
    private static final int MIN_HEIGHT = 248;
    private static final int SCREEN_MARGIN = 24;
    private static final float CATEGORY_START_X = MenuLayout.SIDEBAR_WIDTH + MenuLayout.CONTENT_INSET;
    /** Visible gap between the content pane edge and the category/search row; the 1 px sidebar separator is not part of it. */
    private static final float CONTENT_EDGE_GAP = MenuLayout.CONTENT_INSET - 1.0F;
    /** BackgroundComponent's 34 px header plus its 1 px bottom separator. */
    private static final float CONTENT_TOP = 35.0F;
    private static final float SEARCH_WIDTH = 82.0F;
    /** The 1 px panel border plus the same gap the categories keep from the sidebar. */
    private static final float SEARCH_RIGHT_MARGIN = 1.0F + CONTENT_EDGE_GAP;
    private static final float CATEGORY_SEARCH_GAP = MenuLayout.PANEL_GAP + 4.0F;
    private static final float CATEGORY_ROW_Y = CONTENT_TOP + CONTENT_EDGE_GAP;
    private static final int HEADER_DRAG_HEIGHT = 34;
    private static final int TOP_TAB_TRANSITION_MS = 145;

    public static MenuScreen INSTANCE = new MenuScreen();
    private final List<AbstractComponent> components = new ArrayList<>();
    private final BackgroundComponent backgroundComponent = new BackgroundComponent();
    private final SearchComponent searchComponent = new SearchComponent();
    private final CategoryContainerComponent categoryContainerComponent = new CategoryContainerComponent();
    private final ModuleDescriptionComponent moduleDescriptionComponent = new ModuleDescriptionComponent();
    private final ModuleDetailComponent moduleDetailComponent = new ModuleDetailComponent();
    private final vorga.phazeclient.implement.menu.components.implement.other.ConfigsViewComponent configsView =
            new vorga.phazeclient.implement.menu.components.implement.other.ConfigsViewComponent();
    private final vorga.phazeclient.implement.menu.components.implement.other.ConfigShareModalComponent configShareModal =
            new vorga.phazeclient.implement.menu.components.implement.other.ConfigShareModalComponent();
    private final CosmeticsViewComponent cosmeticsView = new CosmeticsViewComponent();
    private final MessengerViewComponent messengerView = new MessengerViewComponent();
    private final vorga.phazeclient.implement.menu.components.implement.other.WaypointEditorModal waypointEditor =
            new vorga.phazeclient.implement.menu.components.implement.other.WaypointEditorModal();
    public final Animation animation = new LinearAnimation().setMs(200).setValue(1);
    private final Animation topTabTransitionAnimation =
            new DecelerateAnimation().setMs(TOP_TAB_TRANSITION_MS).setValue(1);
    private TopTab activeTopTab = TopTab.MODS;
    private TopTab pendingTopTab;
    public ModuleCategory category = ModuleCategory.ALL;
    private boolean startupWarmup;
    @Getter(lombok.AccessLevel.NONE)
    private final MenuFrameCache frameCache = new MenuFrameCache();
    private boolean modalWasOpen;
    private long modalFadeUntil;
    public int x, y, width, height;

    private boolean menuDragging = false;
    private int dragOffsetX = 0;
    private int dragOffsetY = 0;
    private int customX = -1;
    private int customY = -1;
    private double overlayScaleFactor = PREFERRED_OVERLAY_SCALE;
    private float overlayRenderScale = 1.0F;
    private int overlayViewportWidth = -1;
    private int overlayViewportHeight = -1;

    private final Animation horizontalGuideAnimation = new DecelerateAnimation().setMs(150).setValue(1);
    private final Animation verticalGuideAnimation = new DecelerateAnimation().setMs(150).setValue(1);

    public MenuScreen() {
        super(Component.nullToEmpty("MenuScreen"));
        initialize();
    }

    public static void preload() {
        INSTANCE.updateOverlayMetrics();
        INSTANCE.categoryContainerComponent.ensureCategoryComponentsInitialized();
        INSTANCE.prewarmUiIconAtlas();
    }

    public void prewarmCategory(GuiGraphicsExtractor graphics, ModuleCategory target) {
        ModuleCategory previous = category;
        startupWarmup = true;
        category = target;
        animation.setDirectionAndFinish(FORWARDS);
        try {
            extractRenderState(graphics, -10000, -10000, 0.0F);
        } finally {
            category = previous;
            startupWarmup = false;
            graphics.nextStratum();
        }
    }

    public void initialize() {
        animation.setDirection(FORWARDS);
        topTabTransitionAnimation.setDirectionAndFinish(FORWARDS);
        categoryContainerComponent.ensureCategoryComponentsInitialized();

        backgroundComponent.setSearchComponent(searchComponent);

        components.addAll(Arrays.asList(
                backgroundComponent,
                searchComponent,
                categoryContainerComponent,
                moduleDescriptionComponent,
                moduleDetailComponent
        ));
    }

    @Override
    public void tick() {
        Minecraft client = Minecraft.getInstance();
        if (menuDragging && client != null && client.getWindow() != null
                && !KeyCodes.isMouseDown(KeyCodes.MOUSE_BUTTON_LEFT)) {
            menuDragging = false;
        }
        keepTextInputActive();
        onClose();
        components.forEach(AbstractComponent::tick);
        super.tick();
    }

    @Override
    public void added() {
        super.added();
        keepTextInputActive();
    }

    /**
     * SDL only delivers typed characters while text input is started, and vanilla starts it per focused
     * EditBox. The menu's fields are drawn by the mod, so the screen owns text input while it is open;
     * vanilla stops it when the screen is replaced.
     */
    private void keepTextInputActive() {
        Minecraft client = Minecraft.getInstance();
        if (client != null && client.gui.screen() == this) client.textInputManager().startTextInput(this);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        PhazeGraphics context = PhazeGraphics.of(graphics);
        updateOverlayMetrics();
        Theme.getInstance().applyMenuTheme();
        updateTopTabTransition();
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        int overlayMouseX = (int) Math.round(toMenuCoordinateX(mouseX));
        int overlayMouseY = (int) Math.round(toMenuCoordinateY(mouseY));

        backgroundComponent.position(x, y).size(width, height);

        float categoryX = x + CATEGORY_START_X;
        float searchX = Math.max(
                x + width - SEARCH_WIDTH - SEARCH_RIGHT_MARGIN,
                categoryX + categoryContainerComponent.getTotalWidth() + CATEGORY_SEARCH_GAP
        );
        categoryContainerComponent.position(categoryX, y + CATEGORY_ROW_Y);
        searchComponent.position(searchX, y + CATEGORY_ROW_Y);

        context.pose().pushPose();
        float guiScale = vorga.phazeclient.implement.menu.MenuUiSettings.getInstance().getGuiScale();
        float menuCenterX = x + width / 2.0F;
        float menuCenterY = y + height / 2.0F;
        context.pose().scale(overlayRenderScale, overlayRenderScale, 1.0F);
        context.pose().translate(menuCenterX, menuCenterY, 0.0F);
        context.pose().scale(guiScale, guiScale, 1.0F);
        context.pose().translate(-menuCenterX, -menuCenterY, 0.0F);
        float scaleAnimation = getScaleAnimation();
        float alphaAnimation = getAlphaAnimation();

        vorga.phazeclient.api.system.shape.batched.BatchedRectangle.beginScope();
        try {
            // Sample the current backdrop even when the menu itself replays.
            MathUtil.scale(context.pose(), x + (float) width / 2, y + (float) height / 2, scaleAnimation, () -> renderGuiRegionBlur(context));
            cosmeticsView.prepareFrame();
            long key = startupWarmup ? 0 : frameCacheKey(overlayMouseX, overlayMouseY, guiScale, scaleAnimation, alphaAnimation);
            frameCache.render(context, key, isFrameCacheable(), () -> {
                if (SearchComponent.typing || messengerView.shouldRender() || moduleDetailComponent.isOpen()) {
                    vorga.phazeclient.api.system.animation.FrameRepaint.blink(500L);
                }
                MathUtil.scale(context.pose(), x + (float) width / 2, y + (float) height / 2, scaleAnimation, () -> {
                    boolean moduleDetailOpen = moduleDetailComponent.isOpen();
                    boolean configsViewOpen = configsView.isActive();
                    boolean cosmeticsViewOpen = cosmeticsView.isOpen();
                    boolean messengerViewOpen = messengerView.isOpen();
                    boolean mouseOverWindow = windowManager.isMouseOverAnyWindow(overlayMouseX, overlayMouseY);
                    boolean editorOpen = waypointEditor.isOpen();
                    boolean configModalVisible = configShareModal.shouldRender();
                    int windowMouseX = configModalVisible ? AbstractComponent.INACTIVE_MOUSE : overlayMouseX;
                    int windowMouseY = configModalVisible ? AbstractComponent.INACTIVE_MOUSE : overlayMouseY;
                    int routedMouseX = mouseOverWindow || editorOpen ? AbstractComponent.INACTIVE_MOUSE : windowMouseX;
                    int routedMouseY = mouseOverWindow || editorOpen ? AbstractComponent.INACTIVE_MOUSE : windowMouseY;
                    for (AbstractComponent component : components) {
                        if ((moduleDetailOpen || configsViewOpen || cosmeticsViewOpen || messengerViewOpen)
                                && (component == searchComponent || component == categoryContainerComponent || component == moduleDescriptionComponent)) {
                            continue;
                        }
                        component.globalAlpha = alphaAnimation;
                        component.render(context, routedMouseX, routedMouseY, delta);
                    }
                    if (configsView.shouldRender()) {
                        configsView.position(x, y).size(width, height);
                        configsView.globalAlpha = alphaAnimation;
                        configsView.render(context, routedMouseX, routedMouseY, delta);
                    }
                    if (cosmeticsView.shouldRender()) {
                        cosmeticsView.position(x, y).size(width, height);
                        cosmeticsView.globalAlpha = alphaAnimation;
                        cosmeticsView.render(context, routedMouseX, routedMouseY, delta);
                    }
                    if (messengerView.shouldRender()) {
                        messengerView.position(x, y).size(width, height);
                        messengerView.globalAlpha = alphaAnimation;
                        messengerView.render(context, routedMouseX, routedMouseY, delta);
                    }
                    // Below the window layer: its colour picker opens on top of it.
                    waypointEditor.position(x, y).size(width, height);
                    waypointEditor.globalAlpha = alphaAnimation;
                    waypointEditor.render(context, mouseOverWindow ? AbstractComponent.INACTIVE_MOUSE : windowMouseX,
                            mouseOverWindow ? AbstractComponent.INACTIVE_MOUSE : windowMouseY, delta);
                    windowManager.render(context, windowMouseX, windowMouseY, delta);
                    // ConfigShare modal renders LAST so it floats above
                    // the windowManager output (window dialogs, etc.) and
                    // its dim layer covers the entire menu canvas. We
                    // re-anchor its bounds to the menu rect on every
                    // frame so the centred modal stays centred when the
                    // user resizes the window.
                    configShareModal.position(x, y).size(width, height);
                    configShareModal.globalAlpha = alphaAnimation;
                    configShareModal.render(context, overlayMouseX, overlayMouseY, delta);
                });
            });
        } finally {
            try { vorga.phazeclient.api.system.shape.batched.BatchedRectangle.endScope(); }
            finally { context.pose().popPose(); }
        }
        renderCenterGuides(context, mouseX, mouseY);
    }

    private long frameCacheKey(int mouseX, int mouseY, float guiScale, float scaleAnimation, float alphaAnimation) {
        Window window = Minecraft.getInstance().getWindow();
        long h = 17L;
        h = h * 31L + x;
        h = h * 31L + y;
        h = h * 31L + width;
        h = h * 31L + height;
        h = h * 31L + mouseX;
        h = h * 31L + mouseY;
        h = h * 31L + Float.floatToIntBits(overlayRenderScale);
        h = h * 31L + Float.floatToIntBits(guiScale);
        h = h * 31L + Float.floatToIntBits(scaleAnimation);
        h = h * 31L + Float.floatToIntBits(alphaAnimation);
        h = h * 31L + (window != null ? window.getWidth() : 0);
        h = h * 31L + (window != null ? window.getHeight() : 0);
        h = h * 31L + activeTopTab.ordinal();
        h = h * 31L + category.ordinal();
        h = h * 31L + System.identityHashCode(moduleDetailComponent.isOpen() ? moduleDetailComponent.getModule() : null);
        h = h * 31L + (configsView.isActive() ? 1 : 0) + (cosmeticsView.isOpen() ? 2 : 0)
                + (messengerView.isOpen() ? 4 : 0) + (messengerView.shouldRender() ? 8 : 0);
        // Published message/error updates must be visible even with a stationary pointer.
        var messenger = vorga.phazeclient.base.util.MessengerService.getInstance();
        h = h * 31L + messenger.messagesVersion();
        h = h * 31L + messenger.getStatusChangedAt();
        h = h * 31L + System.identityHashCode(messenger.getConversations());
        h = h * 31L + System.identityHashCode(messenger.getGroups());
        h = h * 31L + System.identityHashCode(messenger.getRequests());
        h = h * 31L + System.identityHashCode(messenger.getOutgoingRequests());
        h = h * 31L + System.identityHashCode(messenger.getGroupInvites());
        return h;
    }

    private boolean isFrameCacheable() {
        if (startupWarmup || menuDragging || !windowManager.getWindows().isEmpty()) return false;
        if (configShareModal.shouldRender()) return false;
        if (waypointEditor.isOpen()) {
            modalWasOpen = true;
            return false;
        }
        if (modalWasOpen) {
            modalWasOpen = false;
            modalFadeUntil = System.nanoTime() + 220_000_000L;
        }
        return modalFadeUntil == 0L || System.nanoTime() - modalFadeUntil >= 0;
    }

    private void invalidateFrame() { frameCache.invalidate(); }

    @Override
    public void removed() {
        try {
            closeCosmeticsView();
        } finally {
            frameCache.release();
            super.removed();
        }
    }

    private void renderGuiRegionBlur(PhazeGraphics context) {
        float blurRadius = Theme.getInstance().getMenuBlurRadius() * getScaleAnimation();
        if (blurRadius <= 0.0F) {
            return;
        }

        Blur.INSTANCE.renderGaussian(ShapeProperties.create(context.pose(), x, y, width, height)
                .round(8.0F)
                .softness(1.2F)
                .quality(blurRadius * 2.0F)
                .color(0xFFFFFFFF)
                .build());
    }

    private void renderCenterGuides(PhazeGraphics context, int mouseX, int mouseY) {
        Window currentWindow = Minecraft.getInstance().getWindow();
        int windowWidth = currentWindow != null ? currentWindow.getGuiScaledWidth() : getOverlayViewportWidth();
        int windowHeight = currentWindow != null ? currentWindow.getGuiScaledHeight() : getOverlayViewportHeight();
        int radius = 3;

        boolean nearHorizontalCenter = false;
        boolean nearVerticalCenter = false;

        if (menuDragging) {
            float mouseDragX = (float) (mouseX + dragOffsetX);
            float mouseDragY = (float) (mouseY + dragOffsetY);
            nearHorizontalCenter = Math.abs(mouseDragX - (windowWidth - width) / 2.0F) <= radius;
            nearVerticalCenter = Math.abs(mouseDragY - (windowHeight - height) / 2.0F) <= radius;
        }

        horizontalGuideAnimation.setDirection(nearHorizontalCenter ? FORWARDS : BACKWARDS);
        verticalGuideAnimation.setDirection(nearVerticalCenter ? FORWARDS : BACKWARDS);

        float horizontalAlpha = horizontalGuideAnimation.getOutputFloat() * 0.5F;
        float verticalAlpha = verticalGuideAnimation.getOutputFloat() * 0.5F;
        if (horizontalAlpha <= 0.0F && verticalAlpha <= 0.0F) {
            return;
        }

        GuiClipState.onDisable();
        context.pose().pushPose();
        // Above item/entity depth used inside the menu, still inside the GUI clip range.
        context.pose().translate(0.0F, 0.0F, 5000.0F);
        if (horizontalAlpha > 0.0F) {
            drawGuideLine(context, windowWidth / 2, 0, 1, windowHeight, horizontalAlpha);
        }

        if (verticalAlpha > 0.0F) {
            drawGuideLine(context, 0, windowHeight / 2, windowWidth, 1, verticalAlpha);
        }
        context.pose().popPose();
    }

    @Override
    protected void extractMenuBackground(GuiGraphicsExtractor context) {
    }

    @Override
    protected void extractMenuBackground(GuiGraphicsExtractor context, int x, int y, int width, int height) {
    }

    @Override
    protected void extractBlurredBackground(GuiGraphicsExtractor context) {
    }

    private void drawGuideLine(PhazeGraphics context, float x, float y, float width, float height, float alpha) {
        context.fill((int) Math.floor(x), (int) Math.floor(y), (int) Math.ceil(x + width), (int) Math.ceil(y + height), ColorUtil.getText(alpha));
    }

    public void openGui() {
        invalidateFrame();
        updateOverlayMetrics();
        animation.setDirection(Direction.FORWARDS);
        categoryContainerComponent.ensureCategoryComponentsInitialized();
        prewarmUiIconAtlas();
        closeModuleDetail();
        // Reset to MODS / ALL on every open. Without this, closing the
        // GUI while in CONFIGS or SETTINGS would re-open the menu on
        // the same view next time, which reads as "the menu doesn't
        // remember the home tab".
        closeConfigsView();
        closeCosmeticsView();
        closeMessengerView();
        waypointEditor.close();
        activeTopTab = TopTab.MODS;
        pendingTopTab = null;
        topTabTransitionAnimation.setDirectionAndFinish(FORWARDS);
        category = ModuleCategory.ALL;
        Theme.getInstance().applyMenuTheme();

        Minecraft client = Minecraft.getInstance();
        if (client != null) {
            client.gui.setScreen(this);
        }
        animation.reset();
    }

    private void prewarmUiIconAtlas() {
        UiMsdfIconAtlas.registerTexture("phaze:textures/menu/options_settings.png");
        UiMsdfIconAtlas.registerTexture("textures/settings.png");
        UiMsdfIconAtlas.registerTexture("textures/cross.png");
        UiMsdfIconAtlas.registerTexture("textures/trash.png");
        UiMsdfIconAtlas.registerTexture("textures/back_arrow.png");
        UiMsdfIconAtlas.registerTexture("textures/search_lunar.png");
        UiMsdfIconAtlas.registerTexture("textures/edit.png");
        UiMsdfIconAtlas.registerTexture("textures/share.png");
        UiMsdfIconAtlas.registerTexture("textures/file.png");
        UiMsdfIconAtlas.registerTexture("textures/file_import.png");
        UiMsdfIconAtlas.registerTexture("textures/size.png");
        UiMsdfIconAtlas.registerTexture("textures/cloud.png");
        UiMsdfIconAtlas.registerTexture("textures/clock.png");
        UiMsdfIconAtlas.registerTexture("textures/reset.png");
        UiMsdfIconAtlas.registerTexture("phaze:textures/menu/phaze_brand.png");
        UiMsdfIconAtlas.registerTexture("phaze:textures/cosmetics/category_all.png");
        UiMsdfIconAtlas.registerTexture("phaze:textures/cosmetics/category_wings.png");
        UiMsdfIconAtlas.registerTexture("phaze:textures/cosmetics/category_capes.png");
        UiMsdfIconAtlas.registerTexture("phaze:textures/cosmetics/category_hats.png");
        UiMsdfIconAtlas.registerTexture("phaze:textures/cosmetics/category_pets.png");

        Main main = Main.getInstance();
        if (main != null && main.getModuleProvider() != null) {
            for (Module module : main.getModuleProvider().getModules()) {
                String texture = module.getIcon() != null
                        ? "phaze:textures/modules/" + module.getIcon()
                        : "textures/modules/" + module.getCategory().getIdentifier() + ".png";
                UiMsdfIconAtlas.registerTexture(texture);
            }
        }

        UiMsdfIconAtlas.warmup();
    }

    public void openModuleDetail(vorga.phazeclient.api.feature.module.Module module) {
        if (module == null || module.isServerLocked()) {
            return;
        }
        windowManager.closeAll();
        SelectComponent.closeAllDropdowns();
        MultiSelectComponent.closeAllDropdowns();
        moduleDescriptionComponent.hide();
        moduleDetailComponent.open(module);
    }

    public void closeModuleDetail() {
        windowManager.closeAll();
        moduleDetailComponent.closeDetail();
    }

    public void openConfigShareModal() {
        configShareModal.position(x, y).size(width, height);
        configShareModal.openShare(null);
    }

    public void openConfigShareModal(String configName) {
        configShareModal.position(x, y).size(width, height);
        configShareModal.openShare(configName);
    }

    public void openConfigRenameModal(String configName, Runnable onRenamed) {
        configShareModal.position(x, y).size(width, height);
        configShareModal.openRename(configName, onRenamed);
    }

    /**
     * Opens the modal in IMPORT mode so the user can paste a
     * share-key code and download a config from the server. Refreshes
     * the configs view list once import completes so the new entry
     * shows up without a manual reload.
     */
    public void openConfigImportModal() {
        openConfigImportModal("");
    }

    public void openConfigImportModal(String code) {
        configShareModal.position(x, y).size(width, height);
        configShareModal.openImport(configsView::refreshAfterImport, code);
    }

    public boolean isConfigShareModalOpen() {
        return configShareModal.isOpen();
    }

    /** Opens the waypoint dialog; {@code existing} edits a stored point, otherwise {@code waypoint} is a draft. */
    public void openWaypointEditor(String worldKey, vorga.phazeclient.implement.waypoints.Waypoint waypoint, boolean existing,
                                   String serverLabel) {
        prepareWaypointEditor();
        waypointEditor.open(worldKey, waypoint, existing, serverLabel);
    }

    /** The same dialog in share mode: its primary button hands the configured point to {@code onSend}. */
    public void openWaypointSender(vorga.phazeclient.implement.waypoints.Waypoint draft,
                                   vorga.phazeclient.implement.menu.components.implement.other.WaypointEditorModal.CardSubmit onSend) {
        prepareWaypointEditor();
        waypointEditor.openForSend(draft, onSend);
    }

    /** Our own chat point card: saving or deleting it changes it for everyone in the chat. */
    public void openWaypointCardEditor(String serverKey, String realm, vorga.phazeclient.implement.waypoints.Waypoint card,
                                       String serverLabel, vorga.phazeclient.implement.menu.components.implement.other.WaypointEditorModal.CardSubmit onSave, Runnable onDelete) {
        prepareWaypointEditor();
        waypointEditor.openForCardEdit(serverKey, realm, card, serverLabel, onSave, onDelete);
    }

    private void prepareWaypointEditor() {
        windowManager.closeAll();
        SelectComponent.closeAllDropdowns();
        MultiSelectComponent.closeAllDropdowns();
        waypointEditor.position(x, y).size(width, height);
    }

    public boolean isWaypointEditorOpen() {
        return waypointEditor.isOpen();
    }

    public void openConfigsView() {
        closeModuleDetail();
        closeCosmeticsView();
        closeMessengerView();
        configsView.position(x, y).size(width, height);
        configsView.open();
    }

    public void closeConfigsView() {
        configsView.close();
    }

    public boolean isConfigsViewOpen() {
        return configsView.isActive();
    }

    public void openCosmeticsView() {
        closeModuleDetail();
        closeConfigsView();
        closeMessengerView();
        cosmeticsView.position(x, y).size(width, height);
        cosmeticsView.open();
    }

    public void closeCosmeticsView() {
        cosmeticsView.close();
    }

    public boolean isCosmeticsViewOpen() {
        return cosmeticsView.isOpen();
    }

    public void openMessengerView() {
        closeModuleDetail();
        closeConfigsView();
        closeCosmeticsView();
        messengerView.position(x, y).size(width, height);
        messengerView.open();
    }

    public void closeMessengerView() {
        messengerView.close();
    }

    public boolean isMessengerViewOpen() {
        return messengerView.isOpen();
    }

    public void requestTopTab(String label) {
        TopTab requested = TopTab.fromLabel(label);
        if (requested == null || (requested == activeTopTab && pendingTopTab == null)) {
            return;
        }

        // Top-level pages switch immediately. The former full-page mask
        // faded to the vanilla panel color and made MODS/SETTINGS/COSMETICS/
        // CONFIGS feel delayed even though their content was already ready.
        pendingTopTab = null;
        applyTopTab(requested);
        activeTopTab = requested;
        topTabTransitionAnimation.setDirectionAndFinish(FORWARDS);
    }

    public boolean isTopTabTransitioning() {
        return false;
    }

    private void updateTopTabTransition() {
        if (pendingTopTab == null || !topTabTransitionAnimation.isFinished(BACKWARDS)) {
            return;
        }

        TopTab next = pendingTopTab;
        pendingTopTab = null;
        applyTopTab(next);
        activeTopTab = next;
        topTabTransitionAnimation.setDirection(FORWARDS);
    }

    private void applyTopTab(TopTab tab) {
        switch (tab) {
            case SETTINGS -> {
                closeConfigsView();
                closeCosmeticsView();
                closeMessengerView();
                openModuleDetail(Theme.getInstance());
            }
            case COSMETICS -> openCosmeticsView();
            case CONFIGS -> openConfigsView();
            case CHAT -> openMessengerView();
            case MODS -> {
                closeModuleDetail();
                closeConfigsView();
                closeCosmeticsView();
                closeMessengerView();
                setCategory(ModuleCategory.ALL);
            }
        }
    }

    private enum TopTab {
        MODS,
        SETTINGS,
        COSMETICS,
        CONFIGS,
        CHAT;

        private static TopTab fromLabel(String label) {
            if (label == null) {
                return null;
            }
            try {
                return valueOf(label);
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
    }

    public float getScaleAnimation() {
        return animation.getOutputFloat();
    }

    public float getAlphaAnimation() {
        float progress = animation.getOutputFloat();
        return progress * progress;
    }


    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        invalidateFrame();
        double mouseX = event.x();
        double mouseY = event.y();
        int button = KeyCodes.fromMouseButton(event.button());
        updateOverlayMetrics();
        double overlayMouseX = toMenuCoordinateX(mouseX);
        double overlayMouseY = toMenuCoordinateY(mouseY);
        if (configShareModal.shouldRender()) {
            if (configShareModal.isOpen()) {
                configShareModal.position(x, y).size(width, height);
                configShareModal.mouseClicked(overlayMouseX, overlayMouseY, button);
            }
            return true;
        }
        boolean insideMenu = MathUtil.isHovered(overlayMouseX, overlayMouseY, x, y, width, height);
        boolean clickInsideWindow = windowManager.isMouseOverAnyWindow(overlayMouseX, overlayMouseY);

        if (!clickInsideWindow) {
            windowManager.closeAll();
        }

        if (waypointEditor.isOpen()) {
            if (clickInsideWindow) windowManager.mouseClicked(overlayMouseX, overlayMouseY, button);
            else waypointEditor.mouseClicked(overlayMouseX, overlayMouseY, button);
            return true;
        }

        // Top tabs are menu-global navigation. Route them before the open
        // module detail or full-page views: those views intentionally claim
        // most of the menu rectangle and could otherwise swallow a click on
        // SETTINGS while MODS is open.
        if (backgroundComponent.mouseClicked(overlayMouseX, overlayMouseY, button)) {
            return true;
        }

        if (shouldStartMenuDrag(overlayMouseX, overlayMouseY, button, insideMenu)) {
            startMenuDrag(mouseX, mouseY);
            return true;
        }

        // Configs view (CONFIGS top-tab content) sits between the
        // background sidebar / footer and the rest of the menu.
        // Route clicks here first so kebab pop-ups and row activates
        // don't fall through to the category grid.
        if (configsView.isActive()) {
            configsView.position(x, y).size(width, height);
            if (configsView.mouseClicked(overlayMouseX, overlayMouseY, button)) {
                return true;
            }
            // Forward to BackgroundComponent so the sidebar (config
            // list, NEW CONFIG button, top tabs) is still clickable
            // while the configs view is open.
            if (backgroundComponent.mouseClicked(overlayMouseX, overlayMouseY, button)) {
                return true;
            }
            return true;
        }

        if (cosmeticsView.isOpen()) {
            cosmeticsView.position(x, y).size(width, height);
            if (cosmeticsView.mouseClicked(overlayMouseX, overlayMouseY, button)) {
                return true;
            }
            if (backgroundComponent.mouseClicked(overlayMouseX, overlayMouseY, button)) {
                return true;
            }
            return true;
        }

        if (messengerView.isOpen()) {
            messengerView.position(x, y).size(width, height);
            if (messengerView.mouseClicked(overlayMouseX, overlayMouseY, button)) {
                return true;
            }
            if (backgroundComponent.mouseClicked(overlayMouseX, overlayMouseY, button)) {
                return true;
            }
            return true;
        }

        if (moduleDetailComponent.isOpen()) {
            boolean windowHandled = clickInsideWindow && windowManager.mouseClicked(overlayMouseX, overlayMouseY, button);
            boolean detailHandled = false;
            boolean backgroundHandled = false;

            if (!windowHandled) {
                detailHandled = moduleDetailComponent.mouseClicked(overlayMouseX, overlayMouseY, button);
                if (!detailHandled) {
                    backgroundHandled = backgroundComponent.mouseClicked(overlayMouseX, overlayMouseY, button);
                }
            }

            SelectComponent.handleGlobalClick(overlayMouseX, overlayMouseY);
            MultiSelectComponent.handleGlobalClick(overlayMouseX, overlayMouseY);

            if (detailHandled || backgroundHandled || windowHandled) {
                return true;
            }
            return true;
        }

        if (!clickInsideWindow || !windowManager.mouseClicked(overlayMouseX, overlayMouseY, button)) {
            for (AbstractComponent component : components) {
                if (component.mouseClicked(overlayMouseX, overlayMouseY, button)) {
                    return true;
                }
            }

            SelectComponent.handleGlobalClick(overlayMouseX, overlayMouseY);
            MultiSelectComponent.handleGlobalClick(overlayMouseX, overlayMouseY);
        }
        return super.mouseClicked(event, doubleClick);
    }


    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        invalidateFrame();
        if (configShareModal.shouldRender()) {
            menuDragging = false;
            return true;
        }
        double mouseX = event.x();
        double mouseY = event.y();
        int button = KeyCodes.fromMouseButton(event.button());
        updateOverlayMetrics();
        double overlayMouseX = toMenuCoordinateX(mouseX);
        double overlayMouseY = toMenuCoordinateY(mouseY);
        if (menuDragging && button == 0) {
            menuDragging = false;
            return true;
        }

        if (waypointEditor.isOpen()) {
            windowManager.mouseReleased(overlayMouseX, overlayMouseY, button);
            return true;
        }

        if (cosmeticsView.isOpen()) {
            cosmeticsView.mouseReleased(overlayMouseX, overlayMouseY, button);
            return true;
        }

        if (messengerView.isOpen()) {
            messengerView.mouseReleased(overlayMouseX, overlayMouseY, button);
            return true;
        }

        if (moduleDetailComponent.isOpen()) {
            windowManager.mouseReleased(overlayMouseX, overlayMouseY, button);
            moduleDetailComponent.mouseReleased(overlayMouseX, overlayMouseY, button);
            return true;
        }

        components.forEach(component -> component.mouseReleased(overlayMouseX, overlayMouseY, button));
        windowManager.mouseReleased(overlayMouseX, overlayMouseY, button);
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
        invalidateFrame();
        if (configShareModal.shouldRender()) return true;
        double mouseX = event.x();
        double mouseY = event.y();
        int button = KeyCodes.fromMouseButton(event.button());
        updateOverlayMetrics();
        double overlayMouseX = toMenuCoordinateX(mouseX);
        double overlayMouseY = toMenuCoordinateY(mouseY);
        double guiScale = vorga.phazeclient.implement.menu.MenuUiSettings.getInstance().getGuiScale();
        double overlayDeltaX = toOverlayCoordinate(deltaX) / guiScale;
        double overlayDeltaY = toOverlayCoordinate(deltaY) / guiScale;
        if (menuDragging) {
            float mouseDragX = (float) (overlayMouseX + dragOffsetX);
            float mouseDragY = (float) (overlayMouseY + dragOffsetY);

            int windowWidth = getOverlayViewportWidth();
            int windowHeight = getOverlayViewportHeight();
            customX = (int) Math.max(0, Math.min(mouseDragX, windowWidth - width));
            customY = (int) Math.max(0, Math.min(mouseDragY, windowHeight - height));

            int radius = 3;
            if (Math.abs(mouseDragX - (windowWidth - width) / 2.0f) <= radius) {
                customX = (windowWidth - width) / 2;
            }

            if (Math.abs(mouseDragY - (windowHeight - height) / 2.0f) <= radius) {
                customY = (windowHeight - height) / 2;
            }

            return true;
        }

        if (waypointEditor.isOpen()) {
            windowManager.mouseDragged(overlayMouseX, overlayMouseY, button, overlayDeltaX, overlayDeltaY);
            return true;
        }

        if (cosmeticsView.isOpen()) {
            cosmeticsView.mouseDragged(overlayMouseX, overlayMouseY, button, overlayDeltaX, overlayDeltaY);
            return true;
        }

        if (messengerView.isOpen()) {
            messengerView.mouseDragged(overlayMouseX, overlayMouseY, button, overlayDeltaX, overlayDeltaY);
            return true;
        }

        if (moduleDetailComponent.isOpen()) {
            if (windowManager.mouseDragged(overlayMouseX, overlayMouseY, button, overlayDeltaX, overlayDeltaY)) {
                return true;
            }
            moduleDetailComponent.mouseDragged(overlayMouseX, overlayMouseY, button, overlayDeltaX, overlayDeltaY);
            return true;
        }

        if (!windowManager.mouseDragged(overlayMouseX, overlayMouseY, button, overlayDeltaX, overlayDeltaY)) {
            components.forEach(component -> component.mouseDragged(overlayMouseX, overlayMouseY, button, overlayDeltaX, overlayDeltaY));
        }
        return super.mouseDragged(event, deltaX, deltaY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        invalidateFrame();
        if (configShareModal.shouldRender()) return true;
        updateOverlayMetrics();
        double overlayMouseX = toMenuCoordinateX(mouseX);
        double overlayMouseY = toMenuCoordinateY(mouseY);
        if (waypointEditor.isOpen()) {
            windowManager.mouseScrolled(overlayMouseX, overlayMouseY, vertical);
            return true;
        }
        if (moduleDetailComponent.isOpen()) {
            if (windowManager.mouseScrolled(overlayMouseX, overlayMouseY, vertical)) {
                return true;
            }
            // The Settings page keeps the module detail panel open, but the
            // config list remains visible in the sidebar. Give that viewport
            // the wheel before the detail panel consumes the event.
            backgroundComponent.position(x, y).size(width, height);
            if (backgroundComponent.mouseScrolled(overlayMouseX, overlayMouseY, vertical)) {
                return true;
            }
            moduleDetailComponent.mouseScrolled(overlayMouseX, overlayMouseY, vertical);
            return true;
        }

        // CONFIGS view owns the scroll wheel while open so its row
        // list can pan past the visible window. Without this branch
        // the wheel went to the category grid that sits underneath
        // (which is hidden but still in the components list), so the
        // user couldn't reach configs that overflow the bottom edge.
        if (configsView.isOpen()) {
            configsView.position(x, y).size(width, height);
            configsView.mouseScrolled(overlayMouseX, overlayMouseY, vertical);
            return true;
        }

        if (cosmeticsView.isOpen()) {
            cosmeticsView.mouseScrolled(overlayMouseX, overlayMouseY, vertical);
            return true;
        }

        if (messengerView.isOpen()) {
            messengerView.mouseScrolled(overlayMouseX, overlayMouseY, vertical);
            return true;
        }

        if (!windowManager.mouseScrolled(overlayMouseX, overlayMouseY, vertical)) {
            components.forEach(component -> component.mouseScrolled(overlayMouseX, overlayMouseY, vertical));
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        invalidateFrame();
        int keyCode = KeyCodes.fromScancode(event.key());
        int scanCode = event.key();
        int modifiers = KeyCodes.fromModifiers(event.modifiers());
        // Modal owns key input while open so Esc closes it and the
        // text field gets every keystroke before menu hotkeys.
        if (configShareModal.shouldRender()) {
            if (configShareModal.isOpen()) configShareModal.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        if (waypointEditor.isOpen() && waypointEditor.keyPressed(keyCode, scanCode, modifiers)) {
            return true;
        }
        if (messengerView.isOpen() && messengerView.keyPressed(keyCode, scanCode, modifiers)) {
            return true;
        }
        if (cosmeticsView.isOpen() && cosmeticsView.keyPressed(keyCode, scanCode, modifiers)) {
            return true;
        }
        if (backgroundComponent.keyPressed(keyCode, scanCode, modifiers)) {
            return true;
        }

        if (moduleDetailComponent.isOpen() && moduleDetailComponent.keyPressed(keyCode, scanCode, modifiers)) {
            return true;
        }

        if (keyCode == 256 && shouldCloseOnEsc()) {
            if (animation.isDirection(FORWARDS)) {
                windowManager.closeAll();
                animation.setDirection(BACKWARDS);
            }
            return true;
        }

        if (keyCode == KeyCodes.KEY_F && (modifiers & KeyCodes.MOD_CONTROL) != 0 && !SearchComponent.typing) {
            SearchComponent.typing = true;
            searchComponent.setText("");
            searchComponent.setCursorPosition(0);
            searchComponent.setPreviousCategory(category != ModuleCategory.SEARCH ? category : ModuleCategory.ALL);
            return true;
        }

        if (keyCode == KeyCodes.KEY_V && (modifiers & KeyCodes.MOD_CONTROL) != 0) {
            if (!windowManager.keyPressed(keyCode, scanCode, modifiers)) {
                components.forEach(component -> component.keyPressed(keyCode, scanCode, modifiers));
            }
            return true;
        }

        if (!windowManager.keyPressed(keyCode, scanCode, modifiers)) {
            components.forEach(component -> component.keyPressed(keyCode, scanCode, modifiers));
        }
        return super.keyPressed(event);
    }


    @Override
    public boolean keyReleased(KeyEvent event) {
        invalidateFrame();
        if (configShareModal.shouldRender()) return true;
        int keyCode = KeyCodes.fromScancode(event.key());
        int scanCode = event.key();
        int modifiers = KeyCodes.fromModifiers(event.modifiers());
        if (backgroundComponent.keyReleased(keyCode, scanCode, modifiers)) {
            return true;
        }

        if (moduleDetailComponent.isOpen() && moduleDetailComponent.keyReleased(keyCode, scanCode, modifiers)) {
            return true;
        }

        if (!windowManager.keyReleased(keyCode, scanCode, modifiers)) {
            components.forEach(component -> component.keyReleased(keyCode, scanCode, modifiers));
        }
        return super.keyReleased(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        invalidateFrame();
        boolean handled = false;
        for (char chr : Character.toChars(event.codepoint())) {
            handled |= charTyped(chr, 0);
        }
        return handled || super.charTyped(event);
    }

    private boolean charTyped(char chr, int modifiers) {
        if (configShareModal.shouldRender()) {
            if (configShareModal.isOpen()) configShareModal.charTyped(chr, modifiers);
            return true;
        }
        if (waypointEditor.isOpen() && waypointEditor.charTyped(chr, modifiers)) {
            return true;
        }
        if (messengerView.isOpen() && messengerView.charTyped(chr, modifiers)) {
            return true;
        }
        if (cosmeticsView.isOpen() && cosmeticsView.charTyped(chr, modifiers)) {
            return true;
        }
        if (backgroundComponent.charTyped(chr, modifiers)) {
            return true;
        }

        if (moduleDetailComponent.isOpen() && moduleDetailComponent.charTyped(chr, modifiers)) {
            return true;
        }

        if (!windowManager.charTyped(chr, modifiers)) {
            components.forEach(component -> component.charTyped(chr, modifiers));
        }
        return false;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        if (animation.isFinished(BACKWARDS)) {
            SelectComponent.closeAllDropdowns();
            MultiSelectComponent.closeAllDropdowns();
            // Clear the search bar so re-opening the GUI starts on
            // a blank query. Without this, a user who typed something,
            // closed the menu, and re-opened it would still see the
            // old query (and an active SEARCH category), which reads
            // as "the menu remembers stale typing across sessions".
            searchComponent.setText("");
            searchComponent.setCursorPosition(0);
            SearchComponent.typing = false;
            if (category == ModuleCategory.SEARCH) {
                category = searchComponent.getPreviousCategory();
            }
            windowManager.clear();
            super.onClose();
        }
    }

    private void updateOverlayMetrics() {
        Window currentWindow = Minecraft.getInstance().getWindow();
        if (currentWindow == null) {
            overlayScaleFactor = PREFERRED_OVERLAY_SCALE;
            overlayRenderScale = 1.0F;
            overlayViewportWidth = DEFAULT_WIDTH;
            overlayViewportHeight = DEFAULT_HEIGHT;
            return;
        }

        int framebufferWidth = Math.max(1, currentWindow.getWidth());
        int framebufferHeight = Math.max(1, currentWindow.getHeight());

        double maxScaleByWidth = framebufferWidth / (double) (MIN_WIDTH + SCREEN_MARGIN);
        double maxScaleByHeight = framebufferHeight / (double) (MIN_HEIGHT + SCREEN_MARGIN);
        double safePreferredScale = Math.min(PREFERRED_OVERLAY_SCALE, Math.min(maxScaleByWidth, maxScaleByHeight));

        width = Math.min(DEFAULT_WIDTH, Math.max(MIN_WIDTH, (int) (framebufferWidth / safePreferredScale) - SCREEN_MARGIN));
        height = Math.min(DEFAULT_HEIGHT, Math.max(MIN_HEIGHT, (int) (framebufferHeight / safePreferredScale) - SCREEN_MARGIN));
        // Keep the same logical layout when zoomed in. Fit the rendered bounds instead.
        float zoom = MenuUiSettings.getInstance().getGuiScale();
        overlayScaleFactor = Math.min(safePreferredScale, Math.min(
                framebufferWidth / (width * (double) zoom + 2), framebufferHeight / (height * (double) zoom + 2)));
        overlayRenderScale = (float) (overlayScaleFactor / currentWindow.getGuiScale());
        overlayViewportWidth = Math.max(1, (int) Math.floor(framebufferWidth / overlayScaleFactor));
        overlayViewportHeight = Math.max(1, (int) Math.floor(framebufferHeight / overlayScaleFactor));

        // Resolve the zoom pivot before converting any mouse coordinates.
        if (customX != -1 && customY != -1) {
            x = customX = fitMenu(customX, width, overlayViewportWidth, zoom);
            y = customY = fitMenu(customY, height, overlayViewportHeight, zoom);
        } else {
            x = (overlayViewportWidth - width) / 2;
            y = (overlayViewportHeight - height) / 2;
        }
        for (var popup : windowManager.getWindows()) popup.fitToViewport();
    }

    private static int fitMenu(int position, int size, int viewport, float zoom) {
        int inset = Math.max(0, (int) Math.ceil(size * (zoom - 1.0) / 2));
        return Math.max(inset, Math.min(position, viewport - size - inset));
    }

    public int getOverlayViewportWidth() {
        Window currentWindow = Minecraft.getInstance().getWindow();
        return overlayViewportWidth > 0 ? overlayViewportWidth : currentWindow != null ? currentWindow.getGuiScaledWidth() : DEFAULT_WIDTH;
    }

    public int getOverlayViewportHeight() {
        Window currentWindow = Minecraft.getInstance().getWindow();
        return overlayViewportHeight > 0 ? overlayViewportHeight : currentWindow != null ? currentWindow.getGuiScaledHeight() : DEFAULT_HEIGHT;
    }

    public int clampOverlayX(double value, float elementWidth) {
        return fitPopup(value, elementWidth, x + width / 2.0, getOverlayViewportWidth());
    }

    public int clampOverlayY(double value, float elementHeight) {
        return fitPopup(value, elementHeight, y + height / 2.0, getOverlayViewportHeight());
    }

    private static int fitPopup(double value, float size, double pivot, int viewport) {
        // Invert the menu's pivot transform to get the screen edges in popup coordinates.
        double zoom = MenuUiSettings.getInstance().getGuiScale();
        double min = Math.ceil(pivot - pivot / zoom);
        double max = Math.floor(pivot + (viewport - pivot) / zoom - size);
        return (int) Math.max(min, Math.min(value, max));
    }

    public float toOverlayCoordinate(double value) {
        return overlayRenderScale == 0.0F ? (float) value : (float) (value / overlayRenderScale);
    }

    private double toMenuCoordinateX(double value) {
        float overlay = toOverlayCoordinate(value);
        return x + width / 2.0F + (overlay - (x + width / 2.0F))
                / vorga.phazeclient.implement.menu.MenuUiSettings.getInstance().getGuiScale();
    }

    private double toMenuCoordinateY(double value) {
        float overlay = toOverlayCoordinate(value);
        return y + height / 2.0F + (overlay - (y + height / 2.0F))
                / vorga.phazeclient.implement.menu.MenuUiSettings.getInstance().getGuiScale();
    }

    private void startMenuDrag(double mouseX, double mouseY) {
        menuDragging = true;
        dragOffsetX = (int) (x - toMenuCoordinateX(mouseX));
        dragOffsetY = (int) (y - toMenuCoordinateY(mouseY));
    }

    private boolean shouldStartMenuDrag(double overlayMouseX, double overlayMouseY, int button, boolean insideMenu) {
        // While a kebab popup or the share/rename modal is up, the
        // first click is meant to dismiss / interact with that
        // overlay - it must NOT also start a menu drag, otherwise
        // closing the popup also yanks the entire window across the
        // screen.
        if (configShareModal.isOpen() || configsView.isPopupOpen()) {
            return false;
        }
        if (button != 0 || !insideMenu) {
            return false;
        }
        // The cosmetics page owns its entire content area (category buttons,
        // cards, preview and sliders). Treating an unhandled point there as a
        // window-drag surface made empty categories such as Hats/Pets move the
        // whole GUI instead of accepting the category click.
        if (cosmeticsView.isOpen() && overlayMouseY >= y + HEADER_DRAG_HEIGHT) {
            return false;
        }
        // Full-page Messenger controls own every point below the header.
        // An unhandled click on an empty chat area must never fall through
        // to the window drag handler, otherwise the second client moves the
        // whole GUI instead of activating its chat controls.
        if ((messengerView.isOpen() || configsView.isActive())
                && overlayMouseY >= y + HEADER_DRAG_HEIGHT) {
            return false;
        }

        boolean inHeaderDragZone = MathUtil.isHovered(
                overlayMouseX,
                overlayMouseY,
                x,
                y,
                width,
                HEADER_DRAG_HEIGHT
        );
        if (inHeaderDragZone) {
            return !backgroundComponent.isInteractiveHover(overlayMouseX, overlayMouseY)
                    && !windowManager.isMouseOverAnyWindow(overlayMouseX, overlayMouseY);
        }

        return !isPointerOverInteractiveElement(overlayMouseX, overlayMouseY);
    }

    private boolean isPointerOverInteractiveElement(double overlayMouseX, double overlayMouseY) {
        if (windowManager.isMouseOverAnyWindow(overlayMouseX, overlayMouseY)) {
            return true;
        }

        if (backgroundComponent.isInteractiveHover(overlayMouseX, overlayMouseY)) {
            return true;
        }

        if (moduleDetailComponent.isOpen()) {
            return moduleDetailComponent.isInteractiveHover(overlayMouseX, overlayMouseY);
        }

        if ((messengerView.isOpen() || configsView.isActive())
                && MathUtil.isHovered(overlayMouseX, overlayMouseY, x, y + HEADER_DRAG_HEIGHT,
                width, height - HEADER_DRAG_HEIGHT)) {
            return true;
        }

        if (searchComponent.isHover(overlayMouseX, overlayMouseY)) {
            return true;
        }

        return categoryContainerComponent.isInteractiveHover(overlayMouseX, overlayMouseY);
    }
}
