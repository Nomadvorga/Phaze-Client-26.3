package vorga.phazeclient.implement.menu;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import com.mojang.realmsclient.RealmsMainScreen;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import vorga.phazeclient.implement.menu.MenuPointer;
import vorga.phazeclient.implement.menu.MenuChar;
import vorga.phazeclient.implement.menu.MenuKey;
import vorga.phazeclient.api.system.font.msdf.MsdfFonts;
import vorga.phazeclient.api.system.font.msdf.MsdfRenderer;
import vorga.phazeclient.api.system.shape.ShapeProperties;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.shape.batched.GuiBatch;
import vorga.phazeclient.base.util.render.GuiMatrix;
import vorga.phazeclient.api.system.shape.implement.Blur;
import vorga.phazeclient.api.system.shape.implement.Rectangle;
import vorga.phazeclient.base.util.Lang;
import vorga.phazeclient.base.util.RemoteRulesService;
import vorga.phazeclient.implement.features.modules.client.Theme;
import vorga.phazeclient.implement.messenger.MessengerToasts;
import vorga.phazeclient.implement.update.UpdateCandidate;
import vorga.phazeclient.implement.update.UpdateService;
import java.lang.reflect.Constructor;
import java.nio.file.Path;
import java.util.List;

import static vorga.phazeclient.implement.menu.MainMenuPaint.*;

public class MainMenuScreen extends TitleScreen {
    private static final Logger LOG = LoggerFactory.getLogger(MainMenuScreen.class);
    private static final double PREFERRED_OVERLAY_SCALE = 2.0D;
    private static final double MIN_OVERLAY_SCALE = 1.0D;
    private static final int DEFAULT_OVERLAY_WIDTH = 462;
    private static final int DEFAULT_OVERLAY_HEIGHT = 300;
    private static final String FOOTER_LEFT_TEXT = "Phaze Client " + net.minecraft.SharedConstants.getCurrentVersion().name()
            + " (v" + FabricLoader.getInstance().getModContainer("phaze")
            .map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse("unknown") + ")";
    private static final float TOOLTIP_PADDING = 8.0F;
    private static final float TOOLTIP_LINE_GAP = 7.0F;
    private static final float TOOLTIP_TITLE_SIZE = 9.6F;
    private static final float TOOLTIP_LINE_SIZE = 8.6F;
    private static final float TOOLTIP_ICON_GAP = 4.0F;
    private static final int TOOLTIP_TEXT_COLOR = 0xFF9EA7BB;
    private static final int ACCOUNT_SWITCHER_NAME_COLOR = 0xFFCC8888;
    private final Rectangle rectangle = new Rectangle();
    private final MainMenuUpdateNotice updateNotice;
    private final MainMenuThemes themes = new MainMenuThemes(rectangle);
    private MainMenuButtonWidget singleplayerButton;
    private MainMenuButtonWidget multiplayerButton;
    private MainMenuButtonWidget quitButton;
    private MainMenuButtonWidget modMenuButton;
    private MainMenuButtonWidget settingsButton;
    private MainMenuButtonWidget realmsButton;
    private MainMenuButtonWidget flashbackButton;
    private MainMenuButtonWidget replayModButton;
    private MainMenuButtonWidget accountSwitcherButton;
    private MainMenuButtonWidget vanillaMainMenuButton;
    private MainMenuButtonWidget themeSelectorButton;
    private double overlayScaleFactor = PREFERRED_OVERLAY_SCALE;
    private float overlayRenderScale = 1.0F;
    private int overlayViewportWidth = -1;
    private int overlayViewportHeight = -1;
    private long themeUiLastFrameNs = -1L;
    private float themeUiSmoothing = 1.0F;
    private float themeModalSmoothing = 1.0F;
    private String lastMenuLocale = Lang.getActive();
    private final MainMenuIasOverrides iasOverrides = new MainMenuIasOverrides();

    public MainMenuScreen() {
        super(false);
        UpdateService.checkAsync();
        updateNotice = new MainMenuUpdateNotice(UpdateService::installAvailable);
    }

    MainMenuScreen(Runnable download) {
        super(false);
        updateNotice = new MainMenuUpdateNotice(download);
    }

    MainMenuScreen(Runnable download, UpdateCandidate initialCandidate) {
        super(false);
        updateNotice = new MainMenuUpdateNotice(download, initialCandidate);
    }

    public static boolean isCustomMainMenuEnabled() {
        return MenuUiSettings.getInstance().isCustomMainMenuEnabled();
    }

    public static void setCustomMainMenuEnabled(boolean enabled) {
        MenuUiSettings.getInstance().setCustomMainMenuEnabled(enabled);
    }

    @Override
    protected void init() {
        themes.invalidate();
        Theme.getInstance().syncLanguage();
        updateOverlayMetrics();
        clearWidgets();
        lastMenuLocale = Lang.getActive();
        if (this.minecraft != null) {
            MenuUiSettings.getInstance().getSelectedPanoramaPreset().getRenderer().prepareTextures(this.minecraft);
            UiMsdfIconAtlas.warmup();
        }

        // Install all supported actions first. One layout controls both pre-render clicks and rendering.
        singleplayerButton = new MainMenuButtonWidget(Component.literal(Lang.t("setting.singleplayer")), ICON_SINGLE,
                b -> this.minecraft.gui.setScreen(new SelectWorldScreen(this)));
        addRenderableWidget(singleplayerButton);
        multiplayerButton = new MainMenuButtonWidget(Component.literal(Lang.t("setting.multiplayer")), ICON_MULTI,
                b -> this.minecraft.gui.setScreen(new JoinMultiplayerScreen(this)));
        addRenderableWidget(multiplayerButton);
        quitButton = new MainMenuButtonWidget(Component.literal(Lang.t("setting.quit")), ICON_LOGOUT, true,
                b -> this.minecraft.stop());
        addRenderableWidget(quitButton);

        boolean modMenuLoaded = FabricLoader.getInstance().isModLoaded("modmenu");
        boolean flashbackLoaded = FabricLoader.getInstance().isModLoaded("flashback");
        boolean replayModLoaded = FabricLoader.getInstance().isModLoaded("replaymod");
        boolean accountSwitcherLoaded = FabricLoader.getInstance().isModLoaded("ias");

        settingsButton = new MainMenuButtonWidget(
                Component.literal(""),
                ICON_SETTINGS,
                1.7F,
                b -> this.minecraft.gui.setScreen(new OptionsScreen(this, this.minecraft.options))
        );
        addRenderableWidget(settingsButton);

        realmsButton = new MainMenuButtonWidget(
                Component.literal(""),
                ICON_REALMS,
                1.7F,
                b -> openRealms()
        );
        addRenderableWidget(realmsButton);

        flashbackButton = null;
        if (flashbackLoaded) {
            flashbackButton = new MainMenuButtonWidget(
                    Component.literal(""), ICON_FLASHBACK, 1.7F, b -> openFlashbackReplays()
            );
            addRenderableWidget(flashbackButton);
        }

        replayModButton = null;
        if (replayModLoaded) {
            replayModButton = new MainMenuButtonWidget(
                    Component.literal(""), ICON_REPLAY_MOD, 1.7F, b -> openReplayModViewer()
            );
            addRenderableWidget(replayModButton);
        }

        accountSwitcherButton = null;
        if (accountSwitcherLoaded) {
            accountSwitcherButton = new MainMenuButtonWidget(
                    Component.literal(""), ICON_ACCOUNT_SWITCHER, 1.7F, b -> openAccountSwitcher()
            );
            addRenderableWidget(accountSwitcherButton);
        }

        modMenuButton = null;
        if (modMenuLoaded) {
            modMenuButton = new MainMenuButtonWidget(
                    Component.literal(""), ICON_TAB, 1.7F, b -> openModMenu()
            );
            addRenderableWidget(modMenuButton);
        }

        vanillaMainMenuButton = new MainMenuButtonWidget(
                Component.literal(""),
                ICON_VANILLA_MAIN_MENU,
                MainMenuButtonWidget.ButtonVisualStyle.TOP_BAR_ICON,
                1.7F,
                b -> switchToVanillaMainMenu()
        );
        addRenderableWidget(vanillaMainMenuButton);
        themeSelectorButton = new MainMenuButtonWidget(
                Component.literal(""),
                ICON_PAINTBRUSH,
                MainMenuButtonWidget.ButtonVisualStyle.TOP_BAR_ICON,
                1.7F,
                b -> themes.setOpen(!themes.isOpen())
        );
        addRenderableWidget(themeSelectorButton);
        stabilizeMainMenuButtonLayout();
        if (accountSwitcherLoaded) iasOverrides.apply();
    }

    @Override
    public void extractRenderState(net.minecraft.client.gui.GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        render(PhazeGraphics.of(graphics), mouseX, mouseY, delta);
    }

    public void render(PhazeGraphics context, int mouseX, int mouseY, float delta) {
        Theme.getInstance().syncLanguage();
        refreshLocalizedMainMenuTexts();
        updateOverlayMetrics();
        suppressExternalMainMenuButtons();
        stabilizeMainMenuButtonLayout();
        updateThemeUiAnimationTiming();
        renderMainMenuBackground(context, delta);
        context.pose().pushPose();
        try {
            context.pose().scale(overlayRenderScale, overlayRenderScale, 1.0F);
            BatchedRectangle.beginScope();
            try {
                renderOverlay(context, mouseX, mouseY, delta);
            } finally {
                BatchedRectangle.endScope();
            }
        } finally {
            context.pose().popPose();
        }
        MessengerToasts.render(context);
    }

    private void renderOverlay(PhazeGraphics context, int mouseX, int mouseY, float delta) {
        int overlayMouseX = Math.round(toOverlayCoordinate(mouseX));
        int overlayMouseY = Math.round(toOverlayCoordinate(mouseY));
        float overlayW = getOverlayViewportWidth();
        float overlayH = getOverlayViewportHeight();
        renderPhazeOnlineCounter(context);
        if (updateNotice.isOpen()) {
            if (themes.isOpen()) themes.invalidate();
            renderMainMenuWidgets(context, -10000, -10000, delta);
            renderAccountSwitcherCurrentUser(context);
            renderFooterTexts(context, overlayW, overlayH);
            float blurRadius = Math.max(0.0F, Theme.getInstance().getMenuBlurRadius());
            if (blurRadius > 0.0F) {
                GuiBatch.flush();
                Blur.INSTANCE.captureMenuOverlayFrame();
                Blur.INSTANCE.renderGaussianOverlay(ShapeProperties.create(context.pose(), 0.0F, 0.0F, overlayW, overlayH)
                        .quality(blurRadius)
                        .color(0xFFFFFFFF)
                        .build());
            }
            updateNotice.layout(overlayW, overlayH, phaze$menuScale());
            updateNotice.render(context, overlayW, overlayH, overlayMouseX, overlayMouseY, themeUiSmoothing, themeModalSmoothing);
        } else if (themes.isOpen()) {
            themes.render(context, toOverlayCoordinate(mouseX), toOverlayCoordinate(mouseY), overlayW, overlayH,
                    phaze$menuScale(), themeUiSmoothing, themeModalSmoothing);
        } else {
            renderMainMenuWidgets(context, overlayMouseX, overlayMouseY, delta);
            renderAccountSwitcherCurrentUser(context);
            renderFooterTexts(context, overlayW, overlayH);
            renderSettingsTooltip(context);
            renderRealmsTooltip(context);
            renderFlashbackTooltip(context);
            renderReplayModTooltip(context);
            renderAccountSwitcherTooltip(context);
            renderModMenuTooltip(context);
            renderThemeSelectorTooltip(context);
        }
    }

    private void refreshLocalizedMainMenuTexts() {
        String activeLocale = Lang.getActive();
        if (activeLocale.equals(lastMenuLocale)) {
            return;
        }
        lastMenuLocale = activeLocale;
        if (singleplayerButton != null) {
            singleplayerButton.setMessage(Component.literal(Lang.t("setting.singleplayer")));
        }
        if (multiplayerButton != null) {
            multiplayerButton.setMessage(Component.literal(Lang.t("setting.multiplayer")));
        }
        if (quitButton != null) {
            quitButton.setMessage(Component.literal(Lang.t("setting.quit")));
        }
    }

    private void stabilizeMainMenuButtonLayout() {
        float scale = phaze$menuScale();
        float sizeMul = 1.3F / 1.2F;
        int overlayW = getOverlayViewportWidth();
        int overlayH = getOverlayViewportHeight();
        int gap = Math.max(3, Math.round(8.0F * scale));
        int mainWidth = Math.max(96, Math.round(320.0F * scale * sizeMul));
        int mainHeight = Math.max(12, Math.round(36.0F * scale * sizeMul));
        int mainY = overlayH / 2 - Math.round(72.0F * scale);
        int mainX = overlayW / 2 - mainWidth / 2;

        setButtonLayout(singleplayerButton, mainX, mainY, mainWidth, mainHeight);
        if (singleplayerButton != null) {
            mainY += singleplayerButton.getHeight() + gap;
        }
        setButtonLayout(multiplayerButton, mainX, mainY, mainWidth, mainHeight);
        if (multiplayerButton != null) {
            mainY += multiplayerButton.getHeight() + gap;
        }
        setButtonLayout(quitButton, mainX, mainY, mainWidth, mainHeight);

        int dockY = overlayH - Math.round(50.0F * scale);
        int dockGap = Math.max(6, Math.round(8.0F * scale));
        int dockSize = resolveDockButtonSize();
        int dockButtonCount = 2
                + (flashbackButton != null ? 1 : 0)
                + (replayModButton != null ? 1 : 0)
                + (accountSwitcherButton != null ? 1 : 0)
                + (modMenuButton != null ? 1 : 0);
        int dockTotalWidth = dockButtonCount * dockSize + Math.max(0, dockButtonCount - 1) * dockGap;
        int dockX = overlayW / 2 - dockTotalWidth / 2;

        setButtonLayout(settingsButton, dockX, dockY, dockSize, dockSize);
        dockX += dockSize + dockGap;
        setButtonLayout(realmsButton, dockX, dockY, dockSize, dockSize);
        dockX += dockSize + dockGap;
        if (flashbackButton != null) {
            setButtonLayout(flashbackButton, dockX, dockY, dockSize, dockSize);
            dockX += dockSize + dockGap;
        }
        if (replayModButton != null) {
            setButtonLayout(replayModButton, dockX, dockY, dockSize, dockSize);
            dockX += dockSize + dockGap;
        }
        if (accountSwitcherButton != null) {
            setButtonLayout(accountSwitcherButton, dockX, dockY, dockSize, dockSize);
            dockX += dockSize + dockGap;
        }
        setButtonLayout(modMenuButton, dockX, dockY, dockSize, dockSize);

        if (themeSelectorButton != null) {
            int topInset = screenMargin();
            setButtonLayout(
                    themeSelectorButton,
                    overlayW - topInset - dockSize * 2 - gap,
                    topInset,
                    dockSize,
                    dockSize
            );
            if (vanillaMainMenuButton != null) {
                setButtonLayout(
                        vanillaMainMenuButton,
                        overlayW - topInset - dockSize,
                        topInset,
                        dockSize,
                        dockSize
                );
            }
        }
    }

    private int resolveDockButtonSize() {
        return Math.max(12, Math.round(30.0F * phaze$menuScale() * (1.3F / 1.2F)));
    }

    private void setButtonLayout(MainMenuButtonWidget button, int x, int y, int width, int height) {
        if (button == null) {
            return;
        }
        button.phaze$setDimensions(width, height);
        if (button.getX() != x || button.getY() != y) {
            button.setPosition(x, y);
        }
    }

    private void renderMainMenuBackground(PhazeGraphics context, float delta) {
        if (this.minecraft != null && this.minecraft.level != null) {
            this.extractTransparentBackground(context.vanilla());
            return;
        }
        this.extractPanorama(context.vanilla(), delta);
    }

    private void renderMainMenuWidgets(PhazeGraphics context, int mouseX, int mouseY, float delta) {
        for (var child : this.children()) {
            String className = child.getClass().getName();
            if (className.startsWith("com.replaymod.") || className.startsWith("ru.vidtu.ias.")) {
                continue;
            }
            if (child instanceof net.minecraft.client.gui.components.Renderable drawable) {
                drawable.extractRenderState(context.vanilla(), mouseX, mouseY, delta);
            }
        }
    }

    private void renderPhazeOnlineCounter(PhazeGraphics context) {
        int count = RemoteRulesService.getInstance().getOnlineCount();
        String text = count < 0
                ? "Phaze: connecting..."
                : "Phaze: " + count + " online";

        float textSize = 10.2F * phaze$menuScale();
        float margin = screenMargin();

        MsdfRenderer.renderText(
                MsdfFonts.medium(),
                text,
                textSize,
                0xFFFFFFFF,
                GuiMatrix.mat4(context.pose()),
                textXForInkLeft(MsdfFonts.medium(), text, textSize, margin),
                margin,
                0.0F
        );
    }

    private void renderAccountSwitcherCurrentUser(PhazeGraphics context) {
        if (accountSwitcherButton == null || this.minecraft == null || this.minecraft.getUser() == null || quitButton == null) {
            return;
        }

        String username = this.minecraft.getUser().getName();
        if (username == null || username.isBlank()) {
            return;
        }

        float scale = phaze$menuScale();
        float textSize = 10.0F * scale;
        String accountText = "Current Account: " + username;
        float y = quitButton.getY() + quitButton.getHeight() + 12.0F * scale;
        float x = textXForInkCenter(MsdfFonts.medium(), accountText, textSize, quitButton.getX() + quitButton.getWidth() / 2.0F);

        MsdfRenderer.renderText(
                MsdfFonts.medium(),
                accountText,
                textSize,
                ACCOUNT_SWITCHER_NAME_COLOR,
                GuiMatrix.mat4(context.pose()),
                x,
                y,
                0.0F
        );
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void extractPanorama(net.minecraft.client.gui.GuiGraphicsExtractor graphics, float delta) {
        PhazeGraphics context = PhazeGraphics.of(graphics);
        if (this.minecraft == null) {
            super.extractPanorama(graphics, delta);
            return;
        }
        MenuUiSettings.getInstance().getSelectedPanoramaPreset().getRenderer().render(context, this.width, this.height, 1.0F);
    }

    private void openOptionalScreen(String screenClass) {
        if (this.minecraft == null) return;
        try {
            Screen screen = Class.forName(screenClass).asSubclass(Screen.class)
                    .getConstructor(Screen.class).newInstance(this);
            this.minecraft.gui.setScreen(screen);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            LOG.debug("Cannot open optional screen {}", screenClass, error);
        }
    }

    private void openModMenu() {
        openOptionalScreen("com.terraformersmc.modmenu.gui.ModsScreen");
    }

    private void switchToVanillaMainMenu() {
        if (this.minecraft == null) {
            return;
        }
        themes.setOpen(false);
        setCustomMainMenuEnabled(false);
        this.minecraft.gui.setScreen(new TitleScreen(false));
    }

    private void openRealms() {
        if (this.minecraft == null) return;
        this.minecraft.gui.setScreen(new RealmsMainScreen(this));
    }

    private void openFlashbackReplays() {
        openOptionalScreen("com.moulberry.flashback.screen.select_replay.SelectReplayScreen");
    }

    private void openReplayModViewer() {
        if (this.minecraft == null) return;
        try {
            Class<?> replayClass = Class.forName("com.replaymod.replay.ReplayModReplay");
            Object replayInstance = replayClass.getField("instance").get(null);
            if (replayInstance == null) {
                return;
            }

            Class<?> viewerClass = Class.forName("com.replaymod.replay.gui.screen.GuiReplayViewer");
            Constructor<?> ctor = viewerClass.getConstructor(replayClass);
            Object viewer = ctor.newInstance(replayInstance);
            try {
                viewerClass.getMethod("display").invoke(viewer);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError displayFailed) {
                LOG.debug("Trying the ReplayMod screen adapter", displayFailed);
                Screen screen = (Screen) viewerClass.getMethod("toMinecraft").invoke(viewer);
                this.minecraft.gui.setScreen(screen);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            LOG.debug("Cannot open ReplayMod viewer", error);
        }
    }

    private void openAccountSwitcher() {
        openOptionalScreen("ru.vidtu.ias.screen.AccountScreen");
    }

    private void renderModMenuTooltip(PhazeGraphics context) {
        renderExternalIntegrationTooltip(context, modMenuButton, Lang.t("setting.fabric_mod_menu"));
    }

    private void renderSettingsTooltip(PhazeGraphics context) {
        renderTwoLineTooltip(context, settingsButton, Lang.t("setting.minecraft_settings"), ICON_CUBE, 9.0F * phaze$menuScale(), Lang.t("ui.minecraft"));
    }

    private void renderRealmsTooltip(PhazeGraphics context) {
        renderTwoLineTooltip(context, realmsButton, Lang.t("setting.minecraft_realms"), ICON_CUBE, 9.0F * phaze$menuScale(), Lang.t("ui.minecraft"));
    }

    private void renderFlashbackTooltip(PhazeGraphics context) {
        renderExternalIntegrationTooltip(context, flashbackButton, Lang.t("setting.flashback_mod"));
    }

    private void renderReplayModTooltip(PhazeGraphics context) {
        renderExternalIntegrationTooltip(context, replayModButton, "Replay Mod");
    }

    private void renderAccountSwitcherTooltip(PhazeGraphics context) {
        renderExternalIntegrationTooltip(context, accountSwitcherButton, "In-Game Account Switcher");
    }

    private void renderExternalIntegrationTooltip(PhazeGraphics context, MainMenuButtonWidget button, String title) {
        renderTwoLineTooltip(context, button, title, ICON_EXTERNAL, (12.5F / (1.3F * 1.15F)) * phaze$menuScale(), Lang.t("setting.external"));
    }

    private void renderThemeSelectorTooltip(PhazeGraphics context) {
        if (themeSelectorButton == null || !themeSelectorButton.isHovered()) {
            return;
        }
        float scale = phaze$menuScale();
        String title = Lang.t("setting.theme_selector");
        float textSize = TOOLTIP_TITLE_SIZE * scale;
        float h = themeSelectorButton.getHeight();
        float pad = (h - capHeight(textSize)) / 2.0F;
        float w = MsdfFonts.bold().getInkWidth(title, textSize) + pad * 2.0F;
        float x = Math.max(screenMargin(), themeSelectorButton.getX() - w - 6.0F * scale);
        float y = themeSelectorButton.getY();

        renderTooltipBox(context, x, y, w, h);
        MsdfRenderer.renderText(
                MsdfFonts.bold(),
                title,
                textSize,
                TOOLTIP_TEXT_COLOR,
                GuiMatrix.mat4(context.pose()),
                textXForInkLeft(MsdfFonts.bold(), title, textSize, x + pad),
                y + pad,
                0.0F
        );
    }

    private void suppressExternalMainMenuButtons() {
        for (var child : this.children()) {
            if (child instanceof AbstractWidget widget) {
                String className = child.getClass().getName();
                String message = widget.getMessage() == null ? "" : widget.getMessage().getString();
                boolean externalWidget = className.startsWith("com.replaymod.")
                        || className.startsWith("ru.vidtu.ias.")
                        || "In-Game Account Switcher".equals(message);
                if (externalWidget) {
                    widget.visible = false;
                    widget.active = false;
                }
            }
        }
    }

    private void renderTwoLineTooltip(PhazeGraphics context, MainMenuButtonWidget button, String title, Identifier icon, float iconHeight, String line) {
        if (button == null || !button.isHovered()) {
            return;
        }
        float scale = phaze$menuScale();
        float pad = TOOLTIP_PADDING * scale;
        float titleSize = TOOLTIP_TITLE_SIZE * scale;
        float lineSize = TOOLTIP_LINE_SIZE * scale;
        float iconGap = TOOLTIP_ICON_GAP * scale;
        float iconInkW = iconInkWidth(icon, iconHeight);
        float lineHeight = Math.max(capHeight(lineSize), iconInkHeight(icon, iconHeight));
        float contentW = Math.max(MsdfFonts.bold().getInkWidth(title, titleSize),
                iconInkW + iconGap + MsdfFonts.medium().getInkWidth(line, lineSize));
        float w = contentW + pad * 2.0F;
        float h = pad + capHeight(titleSize) + TOOLTIP_LINE_GAP * scale + lineHeight + pad;
        float x = button.getX() + (button.getWidth() - w) / 2.0F;
        float y = button.getY() - h - 6.0F * scale;

        renderTooltipBox(context, x, y, w, h);
        float contentX = x + pad;
        MsdfRenderer.renderText(
                MsdfFonts.bold(), title, titleSize, TOOLTIP_TEXT_COLOR,
                GuiMatrix.mat4(context.pose()),
                textXForInkLeft(MsdfFonts.bold(), title, titleSize, contentX), y + pad, 0.0F
        );
        float lineCenterY = y + h - pad - lineHeight / 2.0F;
        renderIconInkCentered(context, icon, contentX + iconInkW / 2.0F, lineCenterY, iconHeight, ICON_TINT_COLOR);
        MsdfRenderer.renderText(
                MsdfFonts.medium(), line, lineSize, TOOLTIP_TEXT_COLOR,
                GuiMatrix.mat4(context.pose()),
                textXForInkLeft(MsdfFonts.medium(), line, lineSize, contentX + iconInkW + iconGap),
                textYForCapCenter(lineSize, lineCenterY), 0.0F
        );
    }

    private void renderTooltipBox(PhazeGraphics context, float x, float y, float w, float h) {
        rectangle.render(ShapeProperties.create(context.pose(), x, y, w, h)
                .round(menuRadius(6.0F))
                .softness(1.1F)
                .thickness(1.4F)
                .outlineColor(0xFF1E2740)
                .color(0xFF0A1020)
                .build());
    }

    private int screenMargin() {
        return Math.max(8, Math.round(10.0F * phaze$menuScale()));
    }

    private void renderFooterTexts(PhazeGraphics context, float overlayWidth, float overlayHeight) {
        float scale = phaze$menuScale();
        float footerSize = 12.0F * scale;
        float margin = screenMargin();
        float footerTextY = overlayHeight - margin - capHeight(footerSize);
        int footerColor = MenuStyle.withAlpha(TOOLTIP_TEXT_COLOR, 0.65F);

        MsdfRenderer.renderText(
                MsdfFonts.medium(),
                FOOTER_LEFT_TEXT,
                footerSize,
                footerColor,
                GuiMatrix.mat4(context.pose()),
                textXForInkLeft(MsdfFonts.medium(), FOOTER_LEFT_TEXT, footerSize, margin),
                footerTextY,
                0.0F
        );

        String rightFooterText = Lang.t("setting.description.menu.disclaimer");
        MsdfRenderer.renderText(
                MsdfFonts.medium(),
                rightFooterText,
                footerSize,
                footerColor,
                GuiMatrix.mat4(context.pose()),
                Math.max(margin, textXForInkRight(MsdfFonts.medium(), rightFooterText, footerSize, overlayWidth - margin)),
                footerTextY,
                0.0F
        );
    }

    private float phaze$menuScale() {
        return (1.0F / 1.4F) * MenuUiSettings.getInstance().getGuiScale();
    }

    private void updateThemeUiAnimationTiming() {
        long nowNs = System.nanoTime();
        float dt = themeUiLastFrameNs > 0L
                ? Math.min(0.05F, (nowNs - themeUiLastFrameNs) / 1_000_000_000.0F)
                : (1.0F / 60.0F);
        themeUiLastFrameNs = nowNs;
        themeUiSmoothing = 1.0F - (float) Math.exp(-dt * 14.0F);
        themeModalSmoothing = 1.0F - (float) Math.exp(-dt * 6.0F);
    }

    private void updateOverlayMetrics() {
        Window currentWindow = Minecraft.getInstance().getWindow();
        if (currentWindow == null) {
            overlayScaleFactor = PREFERRED_OVERLAY_SCALE;
            overlayRenderScale = 1.0F;
            overlayViewportWidth = DEFAULT_OVERLAY_WIDTH;
            overlayViewportHeight = DEFAULT_OVERLAY_HEIGHT;
            return;
        }

        int framebufferWidth = Math.max(1, currentWindow.getWidth());
        int framebufferHeight = Math.max(1, currentWindow.getHeight());
        double maxScaleByWidth = framebufferWidth / (double) DEFAULT_OVERLAY_WIDTH;
        double maxScaleByHeight = framebufferHeight / (double) DEFAULT_OVERLAY_HEIGHT;
        double safePreferredScale = Math.min(PREFERRED_OVERLAY_SCALE, Math.min(maxScaleByWidth, maxScaleByHeight));

        overlayScaleFactor = Math.max(MIN_OVERLAY_SCALE, safePreferredScale);
        overlayRenderScale = (float) (overlayScaleFactor / currentWindow.getGuiScale());
        overlayViewportWidth = Math.max(1, (int) Math.floor(framebufferWidth / overlayScaleFactor));
        overlayViewportHeight = Math.max(1, (int) Math.floor(framebufferHeight / overlayScaleFactor));
    }

    private int getOverlayViewportWidth() {
        Window currentWindow = Minecraft.getInstance().getWindow();
        return overlayViewportWidth > 0 ? overlayViewportWidth : currentWindow != null ? currentWindow.getGuiScaledWidth() : DEFAULT_OVERLAY_WIDTH;
    }

    private int getOverlayViewportHeight() {
        Window currentWindow = Minecraft.getInstance().getWindow();
        return overlayViewportHeight > 0 ? overlayViewportHeight : currentWindow != null ? currentWindow.getGuiScaledHeight() : DEFAULT_OVERLAY_HEIGHT;
    }

    private float toOverlayCoordinate(double value) {
        return overlayRenderScale == 0.0F ? (float) value : (float) (value / overlayRenderScale);
    }

    @Override
    public void resize(int width, int height) {
        super.resize(width, height);
        init(width, height);
    }

    @Override
    public void removed() {
        themes.setOpen(false);
        updateNotice.reset();
        iasOverrides.restore();
        super.removed();
    }

    public boolean mouseClicked(MenuPointer click, boolean doubled) {
        if (vorga.phazeclient.api.system.logging.FullLog.isEnabled()) {
            vorga.phazeclient.api.system.logging.FullLogGui.input(this, "SCREEN_CLICK", click.x(), click.y(), "button=" + click.button());
        }
        updateOverlayMetrics();
        float overlayMouseX = toOverlayCoordinate(click.x());
        float overlayMouseY = toOverlayCoordinate(click.y());
        int button = click.button();

        if (updateNotice.isOpen()) {
            updateNotice.layout(getOverlayViewportWidth(), getOverlayViewportHeight(), phaze$menuScale());
            updateNotice.mouseClicked(overlayMouseX, overlayMouseY, button);
            return true;
        }

        if (themes.isOpen()) {
            themes.click(overlayMouseX, overlayMouseY, button);
            return true;
        }

        return super.mouseClicked(nativePointer(toOverlayClick(click)), doubled);
    }

    private MenuPointer toOverlayClick(MenuPointer click) {
        return new MenuPointer(toOverlayCoordinate(click.x()), toOverlayCoordinate(click.y()), click.buttonInfo());
    }

    public boolean mouseReleased(MenuPointer click) {
        if (click.button() == 0) themes.release();
        if (updateNotice.isOpen()) return true;
        if (vorga.phazeclient.api.system.logging.FullLog.isEnabled()) {
            vorga.phazeclient.api.system.logging.FullLogGui.input(this, "SCREEN_RELEASE", click.x(), click.y(), "button=" + click.button());
        }
        updateOverlayMetrics();
        if (themes.isOpen()) return true;
        return super.mouseReleased(nativePointer(toOverlayClick(click)));
    }

    public boolean mouseDragged(MenuPointer click, double offsetX, double offsetY) {
        if (updateNotice.isOpen()) return true;
        if (vorga.phazeclient.api.system.logging.FullLog.isEnabled()) {
            vorga.phazeclient.api.system.logging.FullLogGui.input(this, "SCREEN_DRAG", click.x(), click.y(),
                    "button=" + click.button() + " dx=" + offsetX + " dy=" + offsetY);
        }
        updateOverlayMetrics();
        if (themes.isOpen()) {
            themes.drag(toOverlayCoordinate(click.x()), click.button());
            return true;
        }
        return super.mouseDragged(nativePointer(toOverlayClick(click)), toOverlayCoordinate(offsetX), toOverlayCoordinate(offsetY));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (updateNotice.isOpen()) return true;
        if (vorga.phazeclient.api.system.logging.FullLog.isEnabled()) {
            vorga.phazeclient.api.system.logging.FullLogGui.input(this, "SCREEN_SCROLL", mouseX, mouseY,
                    "horizontal=" + horizontalAmount + " vertical=" + verticalAmount);
        }
        updateOverlayMetrics();
        if (themes.isOpen()) {
            themes.scroll(toOverlayCoordinate(mouseX), toOverlayCoordinate(mouseY), verticalAmount);
            return true;
        }
        return super.mouseScrolled(
                toOverlayCoordinate(mouseX),
                toOverlayCoordinate(mouseY),
                horizontalAmount,
                verticalAmount
        );
    }

    @Override
    public void onFilesDrop(List<Path> paths) {
        if (updateNotice.isOpen()) return;
        if (!themes.drop(paths)) super.onFilesDrop(paths);
    }

    public boolean keyPressed(MenuKey input) {
        if (updateNotice.isOpen()) {
            updateNotice.keyPressed(input);
            return true;
        }
        if (themes.isOpen()) {
            themes.keyPressed(input, minecraft);
            return true;
        }
        return super.keyPressed(nativeKey(input));
    }

    public boolean keyReleased(MenuKey input) {
        return updateNotice.isOpen() || themes.isOpen() || super.keyReleased(nativeKey(input));
    }

    public boolean charTyped(MenuChar input) {
        if (updateNotice.isOpen()) return true;
        if (themes.isOpen()) {
            themes.charTyped(input);
            return true;
        }
        return super.charTyped(new net.minecraft.client.input.CharacterEvent(input.codepoint()));
    }

    private final class MainMenuButtonWidget extends Button {
        private enum ButtonVisualStyle {
            DEFAULT,
            TOP_BAR_ICON
        }

        private final Identifier leftIcon;
        private final boolean dangerStyle;
        private final ButtonVisualStyle visualStyle;
        private final float iconScaleMultiplier;
        private float hoverAnim = 0.0F;
        private long lastFrameTimeNs = -1L;

        MainMenuButtonWidget(net.minecraft.network.chat.Component message, Identifier leftIcon, OnPress onPress) {
            this(message, leftIcon, false, ButtonVisualStyle.DEFAULT, 1.0F, onPress);
        }

        MainMenuButtonWidget(net.minecraft.network.chat.Component message, Identifier leftIcon, float iconScaleMultiplier, OnPress onPress) {
            this(message, leftIcon, false, ButtonVisualStyle.DEFAULT, iconScaleMultiplier, onPress);
        }

        MainMenuButtonWidget(net.minecraft.network.chat.Component message, Identifier leftIcon, ButtonVisualStyle visualStyle, float iconScaleMultiplier, OnPress onPress) {
            this(message, leftIcon, false, visualStyle, iconScaleMultiplier, onPress);
        }

        MainMenuButtonWidget(net.minecraft.network.chat.Component message, Identifier leftIcon, boolean dangerStyle, OnPress onPress) {
            this(message, leftIcon, dangerStyle, ButtonVisualStyle.DEFAULT, 1.0F, onPress);
        }

        MainMenuButtonWidget(net.minecraft.network.chat.Component message, Identifier leftIcon, boolean dangerStyle, ButtonVisualStyle visualStyle, float iconScaleMultiplier, OnPress onPress) {
            super(0, 0, 1, 1, message, onPress, DEFAULT_NARRATION);
            this.leftIcon = leftIcon;
            this.dangerStyle = dangerStyle;
            this.visualStyle = visualStyle;
            this.iconScaleMultiplier = iconScaleMultiplier;
        }

        private void phaze$setDimensions(int width, int height) {
            this.width = width;
            this.height = height;
        }

        @Override
        public void onPress(net.minecraft.client.input.InputWithModifiers input) {
            if (vorga.phazeclient.api.system.logging.FullLog.isEnabled()) {
                vorga.phazeclient.api.system.logging.FullLogGui.input(this, "BUTTON_PRESS", getX(), getY(),
                        "label=" + getMessage().getString() + " icon=" + leftIcon
                                + " width=" + getWidth() + " height=" + getHeight());
            }
            super.onPress(input);
        }

        @Override
        protected void extractContents(net.minecraft.client.gui.GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            PhazeGraphics context = PhazeGraphics.of(graphics);
            boolean hovered = this.isHovered();
            boolean topBarIconStyle = visualStyle == ButtonVisualStyle.TOP_BAR_ICON && this.getMessage().getString().isEmpty();
            float target = hovered ? 1.0F : 0.0F;
            long nowNs = System.nanoTime();
            float dt = lastFrameTimeNs > 0L ? Math.min(0.05F, (nowNs - lastFrameTimeNs) / 1_000_000_000.0F) : (1.0F / 60.0F);
            lastFrameTimeNs = nowNs;
            float smoothing = 1.0F - (float) Math.exp(-dt * 14.0F);
            hoverAnim += (target - hoverAnim) * smoothing;
            if (Math.abs(target - hoverAnim) < 0.01F) {
                hoverAnim = target;
            }

            int outline = topBarIconStyle
                    ? lerpArgb(0xFF0A1020, 0xFF101828, hoverAnim)
                    : dangerStyle
                    ? lerpArgb(0xFF7A2A36, 0xFF8A3341, hoverAnim)
                    : 0xFF27324A;
            int fill = topBarIconStyle
                    ? lerpArgb(0xFF090F1C, 0xFF101827, hoverAnim)
                    : dangerStyle
                    ? lerpArgb(0xFF2A0C13, 0xFF351018, hoverAnim)
                    : 0xFF090F1C;
            int hoverOverlayBase = dangerStyle ? 0xC14A61 : 0xFFFFFF;
            int hoverOverlayAlpha = dangerStyle ? (int) (hoverAnim * 14.0F) : (topBarIconStyle ? (int) (hoverAnim * 10.0F) : (int) (hoverAnim * 26.0F));
            int hoverOverlay = (hoverOverlayAlpha << 24) | hoverOverlayBase;

            rectangle.render(ShapeProperties.create(
                            context.pose(),
                            this.getX(),
                            this.getY(),
                            this.width,
                            this.height
                    )
                    .round(menuRadius(7.0F / 1.3F))
                    .softness(1.2F)
                    .thickness(topBarIconStyle ? 1.0F : 1.8F)
                    .outlineColor(outline)
                    .color(fill)
                    .build());
            if (hoverAnim > 0.001F) {
                rectangle.render(ShapeProperties.create(
                                context.pose(),
                                this.getX(),
                                this.getY(),
                                this.width,
                                this.height
                        )
                        .round(menuRadius(7.0F / 1.3F))
                        .softness(1.0F)
                        .color(hoverOverlay)
                        .build());
            }

            float contentScale = MenuUiSettings.getInstance().getGuiScale();
            String label = this.getMessage().getString();
            boolean compactIconButton = label.isEmpty();
            float size = ((compactIconButton ? 8.6F : 10.6F) / 1.3F) * contentScale;
            int textColor = lerpArgb(0xFFB8BCC8, 0xFFDCE1EC, hoverAnim);
            float centerX = this.getX() + this.width / 2.0F;
            float centerY = this.getY() + this.height / 2.0F;
            boolean hasLabel = !label.isEmpty();
            float textX = textXForInkCenter(MsdfFonts.bold(), label, size, centerX);
            if (leftIcon != null) {
                float iconH = (compactIconButton ? 8.0F : 10.0F) * this.iconScaleMultiplier * contentScale;
                float iconInkW = iconInkWidth(leftIcon, iconH);
                float gap = hasLabel ? 6.0F * contentScale : 0.0F;
                float totalW = iconInkW + gap + (hasLabel ? MsdfFonts.bold().getInkWidth(label, size) : 0.0F);
                float left = centerX - totalW / 2.0F;
                renderIconInkCentered(context, leftIcon, left + iconInkW / 2.0F, centerY, iconH, ICON_TINT_COLOR);
                textX = textXForInkLeft(MsdfFonts.bold(), label, size, left + iconInkW + gap);
            }
            if (hasLabel) {
                MsdfRenderer.renderText(
                        MsdfFonts.bold(),
                        label,
                        size,
                        textColor,
                        GuiMatrix.mat4(context.pose()),
                        textX,
                        textYForCapCenter(size, centerY),
                        0.0F
                );
            }
        }
    }

    private static net.minecraft.client.input.MouseButtonEvent nativePointer(MenuPointer p) {
        return new net.minecraft.client.input.MouseButtonEvent(p.x(), p.y(), new net.minecraft.client.input.MouseButtonInfo(vorga.phazeclient.base.util.input.KeyCodes.toMouseButton(p.button()), 0));
    }
    private static net.minecraft.client.input.KeyEvent nativeKey(MenuKey key) {
        return new net.minecraft.client.input.KeyEvent(vorga.phazeclient.base.util.input.KeyCodes.toScancode(key.key()), key.scancode(), key.nativeModifiers());
    }
    @Override public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent p, boolean doubled) { return mouseClicked(new MenuPointer(p.x(), p.y(), vorga.phazeclient.base.util.input.KeyCodes.fromMouseButton(p.button())), doubled); }
    @Override public boolean mouseReleased(net.minecraft.client.input.MouseButtonEvent p) { return mouseReleased(new MenuPointer(p.x(), p.y(), vorga.phazeclient.base.util.input.KeyCodes.fromMouseButton(p.button()))); }
    @Override public boolean mouseDragged(net.minecraft.client.input.MouseButtonEvent p, double dx, double dy) { return mouseDragged(new MenuPointer(p.x(), p.y(), vorga.phazeclient.base.util.input.KeyCodes.fromMouseButton(p.button())), dx, dy); }
    @Override public boolean keyPressed(net.minecraft.client.input.KeyEvent key) { return keyPressed(new MenuKey(vorga.phazeclient.base.util.input.KeyCodes.fromScancode(key.key()), key.keycode(), vorga.phazeclient.base.util.input.KeyCodes.fromModifiers(key.modifiers()))); }
    @Override public boolean keyReleased(net.minecraft.client.input.KeyEvent key) { return keyReleased(new MenuKey(vorga.phazeclient.base.util.input.KeyCodes.fromScancode(key.key()), key.keycode(), vorga.phazeclient.base.util.input.KeyCodes.fromModifiers(key.modifiers()))); }
    @Override public boolean charTyped(net.minecraft.client.input.CharacterEvent input) { return charTyped(new MenuChar(input.codepoint(), 0)); }
}
