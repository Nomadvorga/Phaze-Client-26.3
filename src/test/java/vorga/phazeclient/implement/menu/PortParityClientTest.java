package vorga.phazeclient.implement.menu;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.world.Difficulty;
import vorga.phazeclient.api.feature.module.setting.Setting;
import vorga.phazeclient.api.feature.module.setting.implement.*;
import vorga.phazeclient.api.system.animation.Direction;
import vorga.phazeclient.core.Main;
import vorga.phazeclient.implement.features.modules.client.Theme;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public final class PortParityClientTest implements FabricClientGameTest {
    private static void collect(List<String> rows, String parent, List<Setting> settings) {
        int index = 0;
        for (Setting s : settings) {
            String key = parent + "/" + index++ + "/" + s.getRawName();
            Object value = switch (s) {
                case ValueSetting v -> Arrays.asList(v.getValue(), v.getMin(), v.getMax(), v.getStep(), v.isInteger());
                case BooleanSetting b -> b.isValue();
                case ColorSetting c -> c.getColor();
                case SelectSetting c -> Arrays.asList(c.getSelected(), c.getList());
                case MultiSelectSetting c -> Arrays.asList(c.getSelected(), c.getList());
                case TextSetting t -> Arrays.asList(t.getText(), t.getMin(), t.getMax());
                case GroupSetting g -> g.isValue();
                case BindSetting b -> b.getKey();
                case ItemPickerSetting p -> Arrays.asList(p.isActive(), p.isEnabled(), p.getHighlightColor(), p.getItemId(), p.getMatchName());
                default -> "";
            };
            rows.add(key + "\t" + s.getClass().getSimpleName() + "\t" + s.isVisible() + "\t" + s.isSaveToConfig() + "\t" + value);
            if (s instanceof GroupSetting g) collect(rows, key, g.getSubSettings());
            if (s instanceof MultiColorSetting c) collect(rows, key, new ArrayList<>(c.getColors()));
        }
    }

    private static <T> void exercise(List<String> out, String key, List<Setting> siblings,
                                     java.util.function.Supplier<T> read, java.util.function.Consumer<T> write, List<T> values) {
        T initial = read.get();
        try {
            for (T value : values) {
                if (Objects.equals(initial, value)) continue;
                write.accept(value);
                StringBuilder visibility = new StringBuilder();
                for (Setting sibling : siblings) visibility.append(sibling.isVisible() ? '1' : '0');
                out.add(key + "\t" + value + "\t" + read.get() + "\t" + visibility);
            }
        } finally {
            write.accept(initial);
        }
        if (!Objects.equals(initial, read.get())) throw new AssertionError("Failed to restore " + key);
    }

    private static void probeSettings() {
        List<String> out = new ArrayList<>();
        for (var module : Main.getInstance().getModuleProvider().getModules()) {
            List<Setting> all = module.settings();
            for (int i = 0; i < all.size(); i++) {
                Setting s = all.get(i);
                String key = module.getIdentifier() + "/" + i + "/" + s.getRawName();
                switch (s) {
                    case BooleanSetting b -> exercise(out, key, all, b::isValue, b::setValue, List.of(!b.isValue()));
                    case ValueSetting v -> exercise(out, key, all, v::getValue, v::setValue, List.of(v.getMin(), v.getMax()));
                    case SelectSetting c -> exercise(out, key, all, c::getSelected, c::setSelected, c.getList());
                    case MultiSelectSetting m -> exercise(out, key, all, m::getSelected, x -> m.selected(x.toArray(String[]::new)), List.of(List.of(), m.getList()));
                    case ColorSetting c -> exercise(out, key, all, c::getColor, c::setColor, List.of(c.getColor() ^ 0x5588AA));
                    case TextSetting t -> exercise(out, key, all, t::getText, t::setText, List.of("test"));
                    case BindSetting b -> exercise(out, key, all, b::getKey, b::setKey, List.of(b.getKey() == 65 ? 66 : 65));
                    case ItemPickerSetting p -> exercise(out, key, all, p::isEnabled, p::setEnabled, List.of(!p.isEnabled()));
                    case ButtonSetting b -> {
                        var slots = all.stream().filter(ItemPickerSetting.class::isInstance).map(ItemPickerSetting.class::cast)
                                .filter(p -> !p.isActive()).toList();
                        b.getRunnable().run();
                        if (slots.isEmpty() || !slots.getFirst().isActive() || slots.stream().filter(ItemPickerSetting::isActive).count() != 1)
                            throw new AssertionError(key);
                        out.add(key + "\tactivated\t" + slots.getFirst().getRawName());
                        slots.getFirst().setActive(false);
                    }
                    case WaypointListSetting w -> {
                        var store = vorga.phazeclient.implement.waypoints.WaypointStore.get();
                        String world = "sp-" + UUID.randomUUID().toString().replace("-", "").repeat(2);
                        var point = store.put(world, new vorga.phazeclient.implement.waypoints.Waypoint(0, "test", "minecraft:overworld", 12, 64, 9, 0xffaabbcc, true, true, false, true, 1, 0));
                        if (point == null) throw new AssertionError(key);
                        try {
                            if (!store.list(world).equals(List.of(point))) throw new AssertionError(key);
                            var edit = store.put(world, point.withDisplayBits(6));
                            if (edit == null || store.find(world, point.id()).displayBits() != 6) throw new AssertionError(key);
                            out.add(key + "\tupdated\t" + edit.displayBits());
                        } finally { store.remove(world, point.id()); }
                        if (!store.list(world).isEmpty()) throw new AssertionError(key);
                    }
                    case SectionSetting section -> { }
                    default -> throw new AssertionError(key);
                }
            }
        }
        try { Files.write(Path.of("port-changes.tsv"), out); } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
        System.out.println("PARITY changes=" + out.size());
    }

    @Override public void runTest(ClientGameTestContext context) {
        context.waitFor(c -> c.gui.overlay() == null);
        context.runOnClient(c -> {
            var rows = new ArrayList<String>();
            var modules = Main.getInstance().getModuleProvider().getModules();
            for (var module : modules) collect(rows, module.getIdentifier(), module.settings());
            Collections.sort(rows);
            try { Files.write(Path.of("port-settings.tsv"), rows); } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
            System.out.println("PARITY modules=" + modules.size() + " rows=" + rows.size());
            if (Boolean.getBoolean("phaze.probeSettings")) probeSettings();
            c.options.pauseOnLostFocus = false;
            c.options.framerateLimit().set(260);
            c.options.enableVsync().set(false);
            c.options.renderDistance().set(2);
            c.options.guiScale().set(2);
        });
        if (Boolean.getBoolean("phaze.probeSettings")) return;
        context.getInput().resizeWindow(1920, 1080);
        long comboStart = 0;
        try (var world = context.worldBuilder().adjustSettings(w -> {
            w.setName("Phaze parity");
            w.setSeed("849325");
            w.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
            w.setDifficulty(Difficulty.PEACEFUL);
        }).create()) {
            world.getConnection().waitForChunksRender();
            if (System.getProperty("phaze.probeHooks") != null) {
                HookParity.run(context);
                if ("vanilla".equals(System.getProperty("phaze.probeHooks"))) {
                    comboStart = context.computeOnClient(c -> {
                        var hud = vorga.phazeclient.implement.features.modules.hud.ComboCounterHud.getInstance();
                        var target = new net.minecraft.world.entity.decoration.ArmorStand(c.level, 0, 0, 0);
                        target.setId(Integer.MAX_VALUE);
                        hud.resetCombo();
                        for (int hit = 0; hit < 4; hit++) {
                            hud.onAttack(target.getId());
                            hud.onMeleeDamage(target.getId());
                        }
                        if (hud.getCombo() != 4) throw new AssertionError("Expected four hits before disconnect");
                        return System.nanoTime();
                    });
                }
                return;
            }
            context.runOnClient(c -> c.options.renderDistance().set(8));
            context.waitTicks(300);
            context.runOnClient(c -> {
                c.gui.toastManager().clear();
                System.out.println("PARITY distance=" + c.options.renderDistance().get() + " gui=" + c.options.guiScale().get() + " vsync=" + c.options.enableVsync().get() + " cap=" + c.options.framerateLimit().get());
                String[] scenes = {"world", "mods", "settings", "cosmetics"};
                double[][] samples = new double[scenes.length][7];
                for (int r = 0; r < 7; r++) for (int s = 0; s < scenes.length; s++) {
                    if (s == 0) c.gui.setScreen(null);
                    else {
                        var menu = MenuScreen.INSTANCE;
                        if (c.gui.screen() != menu) menu.openGui();
                        menu.animation.setDirectionAndFinish(Direction.FORWARDS);
                        menu.closeModuleDetail();
                        menu.closeCosmeticsView();
                        if (s == 2) menu.openModuleDetail(Theme.getInstance());
                        if (s == 3) menu.openCosmeticsView();
                    }
                    for (int i = 0; i < 25; i++) frame(c);
                    long start = System.nanoTime();
                    for (int i = 0; i < 100; i++) frame(c);
                    samples[s][r] = 1e11 / (System.nanoTime() - start);
                }
                for (int s = 0; s < scenes.length; s++) {
                    Arrays.sort(samples[s]);
                    System.out.println("PARITY " + scenes[s] + " " + c.getWindow().getWidth() + "x" + c.getWindow().getHeight() + " median FPS=" + samples[s][3] + " " + Arrays.toString(samples[s]));
                }
                c.gui.setScreen(null);
            });
        } finally {
            if (comboStart != 0) {
                long start = comboStart;
                context.waitFor(c -> c.level == null && System.nanoTime() - start >= 5_100_000_000L);
                context.runOnClient(c -> {
                    var hud = vorga.phazeclient.implement.features.modules.hud.ComboCounterHud.getInstance();
                    if (hud.getCombo() != 0 || !"No Combo".equals(hud.getComboText()))
                        throw new AssertionError("Combo survived five seconds outside the world");
                    System.out.println("Combo timeout after disconnect passed");
                });
            }
        }
    }

    private static void frame(Minecraft c) { c.renderFrame(true); }
}
