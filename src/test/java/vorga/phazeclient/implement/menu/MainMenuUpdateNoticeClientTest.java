package vorga.phazeclient.implement.menu;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import com.mojang.blaze3d.platform.InputConstants;
import vorga.phazeclient.api.system.cursor.CursorManager;
import vorga.phazeclient.api.system.font.msdf.MsdfFonts;
import vorga.phazeclient.base.util.Lang;
import vorga.phazeclient.implement.features.modules.client.Settings;
import vorga.phazeclient.implement.messenger.MessengerToasts;
import vorga.phazeclient.implement.update.UpdateCandidate;
import vorga.phazeclient.implement.update.UpdateService;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

public final class MainMenuUpdateNoticeClientTest implements FabricClientGameTest {
    private static int checks;
    private static final UpdateCandidate CANDIDATE = new UpdateCandidate("99.1", "26.3", "PhazeClient-test.jar",
            "https://example.invalid/update.jar", null, UpdateCandidate.Source.MODRINTH);

    @Override public void runTest(ClientGameTestContext context) {
        context.waitFor(client -> client.gui.overlay() == null);
        var previous = context.computeOnClient(client -> client.gui.screen());
        int[] window = context.computeOnClient(client -> new int[]{client.getWindow().getWidth(), client.getWindow().getHeight()});
        float guiScale = MenuUiSettings.getInstance().getGuiScale();
        String language = Settings.getInstance().language.getSelected();
        UpdateService service = UpdateService.getInstance();
        boolean dismissed = (boolean) field(service, "noticeDismissed");
        int failures = UpdateService.failedAttempts();
        Object available = field(service, "available");
        Object toastShownAt = field(MessengerToasts.class, "updateToastShownAt");
        Object toastFailed = field(MessengerToasts.class, "updateToastFailed");
        Object preferenceStore = preferenceStore();
        Object loaded = field(preferenceStore, "loaded");
        Object ignoredVersion = field(preferenceStore, "ignoredVersion");
        Object ignoredClientVersion = field(preferenceStore, "ignoredClientVersion");
        AtomicInteger downloads = new AtomicInteger();
        Path preferenceFile = context.computeOnClient(client -> client.gameDirectory.toPath().resolve("Phaze/files/updates.json"));
        byte[] preferences = readPreferences(preferenceFile);
        MainMenuScreen menu = context.computeOnClient(client -> new MainMenuScreen(downloads::incrementAndGet, CANDIDATE));
        try {
            context.runOnClient(client -> {
                set(service, "noticeDismissed", false);
                selectLanguage(Lang.RU);
                notice(menu).reset();
                client.gui.setScreen(menu);
            });
            context.waitTicks(20);
            checkLayout(context, menu);
            context.takeScreenshot("update-notice-ru");
            context.runOnClient(client -> {
                check(notice(menu).isOpen(), "update notice opens on the main menu");
                menu.keyPressed(new net.minecraft.client.input.KeyEvent(InputConstants.KEY_RETURN, 0, 0));
                check(client.gui.screen() == menu && notice(menu).isOpen() && downloads.get() == 0,
                        "unfocused Enter cannot activate covered menu buttons or download");
                check(menu.charTyped(new net.minecraft.client.input.CharacterEvent('x')), "modal consumes typed characters");
                check(menu.mouseScrolled(0, 0, 0, 1), "modal consumes wheel input");
                check(menu.mouseDragged(new net.minecraft.client.input.MouseButtonEvent(0, 0,
                        new net.minecraft.client.input.MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)), 1, 1), "modal consumes drag input");
                menu.onFilesDrop(java.util.List.of(Path.of("nonexistent.zip")));
                check(notice(menu).isOpen(), "file drops do not replace the update screen");
            });
            context.getInput().setCursorPos(2, 2);
            click(context);
            context.runOnClient(client -> check(notice(menu).isOpen(), "outside clicks cannot pass through the modal"));
            clickControl(context, menu, 3);
            context.runOnClient(client -> {
                check(!notice(menu).isOpen() && downloads.get() == 0, "close dismisses without downloading");
                leaveAndReturn(client, menu);
                check(!notice(menu).isOpen(), "close survives returning to the same menu");
                MainMenuScreen fresh = new MainMenuScreen(downloads::incrementAndGet, CANDIDATE);
                client.gui.setScreen(fresh);
                check(!notice(fresh).isOpen(), "close suppresses fresh menu instances");
                MainMenuScreen newer = new MainMenuScreen(downloads::incrementAndGet,
                        new UpdateCandidate("99.2", "26.3", "test.jar", "https://example.invalid/test.jar", null, UpdateCandidate.Source.MODRINTH));
                client.gui.setScreen(newer);
                check(!notice(newer).isOpen(), "session dismissal also suppresses later releases");
                restart(menu);
                client.gui.setScreen(menu);
            });
            context.waitTicks(20);
            clickControl(context, menu, 0);
            context.runOnClient(client -> check(notice(menu).isChecked(), "mouse checks the ignore box"));
            context.waitTicks(5);
            context.takeScreenshot("update-notice-checkbox");
            clickControl(context, menu, 0);
            context.runOnClient(client -> check(!notice(menu).isChecked(), "mouse unchecks the ignore box"));
            clickControl(context, menu, 2);
            context.runOnClient(client -> check(!notice(menu).isOpen(), "Later dismisses the notice"));
            context.getInput().resizeWindow(1920, 1080);
            context.waitTicks(5);
            context.runOnClient(client -> {
                check(!notice(menu).isOpen(), "resize does not reopen dismissed updates");
                leaveAndReturn(client, menu);
                check(!notice(menu).isOpen(), "Later survives returning to the menu");
                restart(menu);
                selectLanguage(Lang.EN);
                leaveAndReturn(client, menu);
            });
            context.waitTicks(20);
            checkLayout(context, menu);
            context.getInput().setCursorPos(2, 2);
            context.takeScreenshot("update-notice-en-1080p");
            clickControl(context, menu, 1);
            context.runOnClient(client -> {
                check(downloads.get() == 1 && !notice(menu).isOpen(), "Download triggers one callback and closes");
                check(!new MainMenuUpdateNotice(downloads::incrementAndGet, CANDIDATE).isOpen(), "Download stays dismissed for the session");
                restart(menu); leaveAndReturn(client, menu);
                key(menu, InputConstants.KEY_TAB); key(menu, InputConstants.KEY_RETURN);
                check(!notice(menu).isOpen() && downloads.get() == 1, "Tab selects header close first");
                restart(menu); leaveAndReturn(client, menu);
                key(menu, InputConstants.KEY_TAB); key(menu, InputConstants.KEY_TAB); key(menu, InputConstants.KEY_SPACE);
                check(notice(menu).isChecked(), "keyboard checks the checkbox");
                key(menu, InputConstants.KEY_SPACE);
                check(!notice(menu).isChecked(), "keyboard unchecks the checkbox");
                menu.keyPressed(new net.minecraft.client.input.KeyEvent(InputConstants.KEY_TAB, 0, InputConstants.MOD_SHIFT)); key(menu, InputConstants.KEY_RETURN);
                check(!notice(menu).isOpen() && downloads.get() == 1, "Shift+Tab moves back to header close");
                restart(menu); leaveAndReturn(client, menu);
                for (int i = 0; i < 3; i++) key(menu, InputConstants.KEY_TAB);
                key(menu, InputConstants.KEY_RETURN);
                check(!notice(menu).isOpen() && downloads.get() == 1, "Later precedes Download in keyboard focus order");
                restart(menu); leaveAndReturn(client, menu);
                for (int i = 0; i < 4; i++) key(menu, InputConstants.KEY_TAB);
                key(menu, InputConstants.KEY_RETURN);
                check(!notice(menu).isOpen() && downloads.get() == 2, "keyboard Download runs once");
            });
            context.getInput().resizeWindow(640, 360);
            context.runOnClient(client -> {
                MenuUiSettings.getInstance().setGuiScale(MenuUiSettings.MAX_GUI_SCALE);
                restart(menu); leaveAndReturn(client, menu);
            });
            context.waitTicks(20);
            checkLayout(context, menu);
            context.takeScreenshot("update-notice-small-window");
            clickControl(context, menu, 2);
            context.runOnClient(client -> {
                check(!notice(menu).isOpen(), "small-window hit boxes match the controls");
                restart(menu); leaveAndReturn(client, menu);
                key(menu, InputConstants.KEY_ESCAPE);
                check(!notice(menu).isOpen() && client.gui.screen() == menu, "Escape closes only the modal");
                leaveAndReturn(client, menu);
                check(!notice(menu).isOpen(), "Escape remains dismissed until restart");
                restart(menu); leaveAndReturn(client, menu);
                key(menu, InputConstants.KEY_TAB); key(menu, InputConstants.KEY_TAB); key(menu, InputConstants.KEY_SPACE);
                key(menu, InputConstants.KEY_ESCAPE);
                check(UpdateService.isIgnored(CANDIDATE.version()), "checked dismissal saves the installed-version preference");
                set(service, "noticeDismissed", false);
                notice(menu).reset();
                check(!notice(menu).isOpen(), "persistent checkbox still suppresses the notice after a simulated restart");
                check(net.fabricmc.loader.api.FabricLoader.getInstance().isDevelopmentEnvironment(),
                        "failed-install fixture runs against development classes, never an installed JAR");
                set(service, "available", new UpdateCandidate(CANDIDATE.version(), CANDIDATE.minecraftVersion(), CANDIDATE.fileName(),
                        CANDIDATE.downloadUrl(), null, UpdateCandidate.Source.GITHUB));
                MainMenuScreen retryMenu = new MainMenuScreen();
                client.gui.setScreen(retryMenu);
                UpdateService.dismissNoticeUntilRestart();
                UpdateService.installAvailable();
            });
            context.waitFor(client -> UpdateService.failedAttempts() == failures + 1 && !(boolean) field(service, "installing"));
            context.runOnClient(client -> {
                check(notice((MainMenuScreen) client.gui.screen()).isOpen(), "real installation failure reopens the notice even after explicit ignore");
                check(Lang.t("updates.retry").equals("Retry"), "retry label follows active language");
            });
            context.waitTicks(20);
            context.takeScreenshot("update-notice-retry");
            context.runOnClient(client -> {
                key((MainMenuScreen) client.gui.screen(), InputConstants.KEY_ESCAPE);
                MessengerToasts.showRestartRequired();
            });
            context.waitTicks(10);
            context.takeScreenshot("update-notice-restart-toast");
            context.runOnClient(client -> MessengerToasts.showUpdateFailed());
            context.waitTicks(10);
            context.takeScreenshot("update-notice-error-toast");
        } finally {
            context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
            context.getInput().resizeWindow(window[0], window[1]);
            context.runOnClient(client -> {
                MenuUiSettings.getInstance().setGuiScale(guiScale);
                selectLanguage(language);
                set(service, "noticeDismissed", dismissed);
                set(service, "failedAttempts", failures);
                set(service, "available", available);
                set(preferenceStore, "loaded", loaded);
                set(preferenceStore, "ignoredVersion", ignoredVersion);
                set(preferenceStore, "ignoredClientVersion", ignoredClientVersion);
                set(MessengerToasts.class, "updateToastShownAt", toastShownAt);
                set(MessengerToasts.class, "updateToastFailed", toastFailed);
                client.gui.setScreen(previous);
            });
            restorePreferences(preferenceFile, preferences);
        }
        System.out.println("Main-menu update notice client checks passed: " + checks
                + " (mouse, keyboard, resizing, both locales, persistent dismissal, retry and result toasts)");
    }

    private static void checkLayout(ClientGameTestContext context, MainMenuScreen menu) {
        context.runOnClient(client -> {
            var l = notice(menu).currentLayout();
            double scale = (float) field(menu, "overlayRenderScale") * client.getWindow().getGuiScale();
            check(l.x() >= 0 && l.y() >= 0 && l.x() + l.w() <= client.getWindow().getWidth() / scale + 1
                    && l.y() + l.h() <= client.getWindow().getHeight() / scale + 1, "panel fits the viewport");
            for (int i = 0; i < 4; i++) {
                var b = l.control(i);
                check(b.x() >= l.x() && b.y() >= l.y() && b.x() + b.w() <= l.x() + l.w() + 0.01F
                        && b.y() + b.h() <= l.y() + l.h() + 0.01F, "control fits its panel");
            }
            String[] keys = {"updates.title", "updates.line1", "updates.line2", "updates.failed_line1", "updates.failed_line2", "updates.ignore"};
            for (String key : keys) {
                String text = Lang.t(key);
                float fontSize = (key.equals("updates.title") ? 26 : key.equals("updates.ignore") ? 18 : 20) * l.scale();
                check(!text.equals(key) && MsdfFonts.medium().getInkWidth(text, fontSize) <= l.w() - 56 * l.scale(), "localized text fits: " + key);
            }
        });
    }

    private static void clickControl(ClientGameTestContext context, MainMenuScreen menu, int index) {
        double[] point = context.computeOnClient(client -> {
            var b = notice(menu).currentLayout().control(index);
            double scale = (float) field(menu, "overlayRenderScale") * client.getWindow().getGuiScale();
            return new double[]{(b.x() + b.w() / 2) * scale, (b.y() + b.h() / 2) * scale};
        });
        context.getInput().setCursorPos(point[0], point[1]);
        context.waitTicks(4);
        context.runOnClient(client -> {
            check((int) field(CursorManager.class, "requestedShape") == CursorManager.SHAPE_HAND, "control requests a hand cursor");
        });
        click(context);
    }

    private static void leaveAndReturn(net.minecraft.client.Minecraft client, MainMenuScreen menu) {
        client.gui.setScreen(new Screen(Component.empty()) { });
        client.gui.setScreen(menu);
    }
    private static void key(MainMenuScreen menu, int key) { menu.keyPressed(new net.minecraft.client.input.KeyEvent(key, 0, 0)); }
    private static void click(ClientGameTestContext context) { context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT); context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT); }
    private static void selectLanguage(String language) { Settings.getInstance().language.setSelected(language); Settings.getInstance().syncLanguage(); }
    private static MainMenuUpdateNotice notice(MainMenuScreen menu) { return (MainMenuUpdateNotice) field(menu, "updateNotice"); }
    private static void restart(MainMenuScreen menu) { set(UpdateService.getInstance(), "noticeDismissed", false); notice(menu).reset(); }
    private static Object field(Object object, String name) {
        try { var f = (object instanceof Class<?> type ? type : object.getClass()).getDeclaredField(name); f.setAccessible(true); return f.get(object instanceof Class<?> ? null : object); }
        catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }
    private static void set(Object object, String name, Object value) {
        try { var f = (object instanceof Class<?> type ? type : object.getClass()).getDeclaredField(name); f.setAccessible(true); f.set(object instanceof Class<?> ? null : object, value); }
        catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }
    private static byte[] readPreferences(Path file) {
        try { return Files.exists(file) ? Files.readAllBytes(file) : null; }
        catch (Exception error) { throw new AssertionError(error); }
    }
    private static void restorePreferences(Path file, byte[] bytes) {
        try { if (bytes == null) Files.deleteIfExists(file); else Files.write(file, bytes); }
        catch (Exception error) { throw new AssertionError(error); }
    }
    private static Object preferenceStore() {
        try {
            var type = Class.forName("vorga.phazeclient.implement.update.UpdatePreferences");
            var method = type.getDeclaredMethod("get");
            method.setAccessible(true);
            return method.invoke(null);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); checks++; }
}
