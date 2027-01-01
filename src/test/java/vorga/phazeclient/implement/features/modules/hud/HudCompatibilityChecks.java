package vorga.phazeclient.implement.features.modules.hud;

import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import net.minecraft.resources.Identifier;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import vorga.phazeclient.implement.config.SettingSerializer;
import vorga.phazeclient.implement.features.modules.hud.TeamViewHud.Membership;

public final class HudCompatibilityChecks {
    private static int checks;

    public static void main(String[] args) throws Exception {
        checks = 0;
        pvpHistory();
        networkHooks();
        ClassNode hud = readClass("vorga/phazeclient/mixins/InGameHudMixin");
        checkHook(hud, "extractPlayerHealth", "Saturation", "drawBars");
        checkHook(hud, "extractAirBubbles", "Saturation", "needsSecondRow");
        debugTextHooks();
        packIconDraw();
        packIconFit();
        packTextLayout();
        packTextFormatting();
        compassHeadings();
        teamRoster();
        confirmedCombo();
        hudScaleLimits();
        hudBackgroundOpacity();
        anchoredColumns();
        System.out.println("HUD compatibility checks passed: " + checks);
    }

    private static void confirmedCombo() {
        var hud = ComboCounterHud.getInstance();
        hud.resetCombo();
        hud.onAttack(12);
        hud.onMeleeDamage(15);
        check(hud.getCombo() == 0, "Unconfirmed swing and unrelated damage");
        hud.onMeleeDamage(12);
        hud.onMeleeDamage(12);
        check(hud.getCombo() == 1, "Confirm once per attempt");
        hud.onAttack(12);
        hud.onAttack(15);
        hud.onMeleeDamage(12);
        check(hud.getCombo() == 2, "Unconfirmed target switch preserves streak");
        hud.onMeleeDamage(15);
        check(hud.getCombo() == 1, "Confirmed target switch restarts streak");
        hud.onAttack(15);
        hud.onHitByEnemy();
        hud.onMeleeDamage(15);
        check(hud.getCombo() == 0, "Incoming hit clears pending attacks");
        hud.resetCombo();
    }

    private static void teamRoster() {
        var hud = TeamViewHud.getInstance();
        var players = hud.teammates;
        String saved = players.getText();
        try {
            players.reset();
            check(hud.membership("Alex", false, false, false) == Membership.HIDDEN, "No unrelated players");
            check(hud.membership("Alex", true, false, false) == Membership.TEAM, "Automatic team");
            check(players.add(" Alex ") && players.add("Steve_2"), "Add trimmed names");
            check(!players.add("aLeX") && !players.add(" ") && !players.add("A,B")
                    && !players.add("01234567890123456"), "Reject duplicates and malformed names");
            check(hud.membership("ALEX", false, false, false) == Membership.CUSTOM, "Custom without scoreboard");
            check(hud.membership("Alex", true, false, false) == Membership.CUSTOM, "Only one group per entry");
            check(hud.membership("Alex", true, true, false) == Membership.HIDDEN, "Respect self filter");
            check(hud.membership("Alex", true, false, true) == Membership.HIDDEN, "Respect spectator filter");
            var profile = SettingSerializer.writeFlat(hud);
            players.reset();
            check(players.names().isEmpty(), "Reset roster");
            SettingSerializer.CURRENT.prepare(hud, profile).run();
            check(players.names().equals(List.of("Alex", "Steve_2")), "Restore roster in order");
            players.remove("alEX");
            check(players.names().equals(List.of("Steve_2")), "Remove by name");
            check(hud.membership("Alex", false, false, false) == Membership.HIDDEN, "Removed custom member");
            check(hud.membership("Alex", true, false, false) == Membership.TEAM, "Keep server membership");
            players.setText("Alex,,Alex,invalid name,Steve_2");
            check(players.getText().equals("Alex,Steve_2"), "Normalize imported entries");
        } finally {
            players.setText(saved);
        }
    }

    private static void anchoredColumns() {
        var armor = ArmorHud.getInstance();
        var totem = TotemCounterHud.getInstance();
        var subtitles = AudioSubtitlesHud.getInstance();
        var keys = KeystrokesHud.getInstance();
        var fps = FpsHud.getInstance();
        var coordinates = CoordinatesHud.getInstance();
        var day = DayCounterHud.getInstance();
        var direction = DirectionHud.getInstance();
        var waila = WailaHud.getInstance();
        var panels = List.of(armor, totem, subtitles, keys, fps, coordinates, day, direction, waila);
        List<Boolean> enabled = panels.stream().map(RectHudModule::isEnabled).toList();
        try {
            for (var panel : panels) {
                panel.setStateSilent(true);
                panel.resetHudTransform();
                panel.setHudLayoutSize(100, 40);
            }
            check(armor.placement().columnX(armor, 1280, 100) == 1160 && rowTop(armor) == 660,
                    "Armor defaults to the original bottom right margin");
            check(rowTop(totem) == 616 && rowTop(subtitles) == 572, "Equipment stacks upwards with a four pixel gap");
            totem.setStateSilent(false);
            check(rowTop(subtitles) == 616, "Hidden counter releases its row");
            armor.setHudPosition(240, 120, 1280, 720);
            check(rowTop(subtitles) == 630, "Dragged armor is outside the automatic column");
            keys.setHudLayoutSize(210, 250);
            fps.setHudLayoutSize(100, 300);
            check(fps.placement().columnX(fps, 1280, 100) == 238, "Wide keys shift the second column");
            check(rowTop(coordinates) == 396, "Coordinates clear the taller of both columns");
            fps.setStateSilent(false);
            check(rowTop(coordinates) == 346, "Coordinates follow the remaining column");
            check(rowTop(direction) >= 44 + direction.topOverhang(), "Direction readout clears day counter");
            check(rowTop(waila) >= rowTop(direction) + 44 + direction.bottomOverhang(), "Waila clears compass labels");
        } finally {
            for (int i = 0; i < panels.size(); ++i) {
                var panel = panels.get(i);
                panel.setStateSilent(enabled.get(i));
                panel.setHudLayoutSize(0, 0);
                panel.resetHudTransform();
            }
        }
    }

    private static float rowTop(RectHudModule panel) {
        return panel.placement().rowY(panel, 720, panel.getHudLayoutHeight());
    }

    private static void compassHeadings() {
        String[] points = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
        for (int i = -16; i <= 16; i++) {
            float yaw = 45 * i;
            double rad = Math.toRadians(yaw);
            check(DirectionScale.nearest(yaw, true).equals(points[i & 7]), "Heading " + yaw);
            float bearing = DirectionScale.bearing(-Math.sin(rad), Math.cos(rad));
            check(Math.abs(DirectionScale.normalize(yaw) - bearing) < .001, "Bearing " + yaw);
        }
        check(DirectionScale.normalize(-.5f) == 359.5f, "Negative angle at the seam");
        check(DirectionScale.nearest(337.5f, true).equals("S"), "South sector begins at 337.5");
        check(DirectionScale.nearest(315, false).equals("S"), "Cardinal-only mode");
    }

    private static void pvpHistory() throws Exception {
        var folder = java.nio.file.Files.createTempDirectory("phaze-stats");
        var file = folder.resolve("stats.json");
        try {
            var stats = new PvpHistory(2);
            stats.open(file);
            var monday = java.time.LocalDate.of(2026, 6, 1);
            var sunday = monday.minusDays(1);
            stats.record(sunday, 0, 1);
            stats.record(sunday, 4, 1);
            stats.record(sunday, 2, 5);
            stats.record(monday, 0, 1);
            stats.record(monday, 4, 7);
            stats.record(monday, 2, 3);
            check(stats.select("Week", monday)[4] == 7, "Week begins on Monday");
            check(stats.select("Month", monday)[0] == 1, "Month rollover");
            check(stats.select("Day", sunday)[2] == 5, "Previous day's record");
            double[] year = stats.select("Year", monday);
            check(year[2] == 5 && year[0] / year[4] == 0.25, "Record and weighted accuracy");
            stats.resetSession();
            check(stats.select("Session", monday)[2] == 0, "Reset session");
            stats.flush();
            var loaded = new PvpHistory(2);
            loaded.open(file);
            check(loaded.select("All Time", monday)[4] == 8, "History survives session reset and reload");
        } finally {
            java.nio.file.Files.deleteIfExists(file);
            java.nio.file.Files.deleteIfExists(folder);
        }
    }

    private static void networkHooks() throws Exception {
        ClassNode player = readClass("vorga/phazeclient/mixins/ClientPlayerEntityMixin");
        ClassNode network = readClass("vorga/phazeclient/mixins/ClientPlayNetworkHandlerMixin");
        checkHook(player, "hurtTo", "PvpHealthHud", "onHealthUpdate");
        checkHook(network, "handleLogin", "TotemCounterHud", "clearCounters");
        checkHook(network, "handleEntityEvent", "TotemCounterHud", "recordPop");
        List<MethodInsnNode> pickup = checkHook(network, "handleTakeItemEntity", "ItemPickupLogger", "onPickup");
        check(pickup.stream().takeWhile(call -> !call.owner.endsWith("/ItemPickupLogger"))
                        .anyMatch(call -> call.name.equals("isSameThread")),
                "pickup checks the client thread before accessing the logger");
    }

    private static List<MethodInsnNode> checkHook(ClassNode mixin, String target, String owner, String name) {
        List<List<MethodInsnNode>> handlers = mixin.methods.stream()
                .filter(handler -> findInject(handler) != null && List.of(target).equals(annotationValue(findInject(handler), "method")))
                .map(HudCompatibilityChecks::calls).toList();
        java.util.function.Predicate<MethodInsnNode> matches = call -> call.owner.endsWith("/" + owner) && call.name.equals(name);
        check(handlers.stream().flatMap(List::stream).filter(matches).count() == 1,
                target + " must call " + owner + "." + name + " exactly once");
        return handlers.stream().filter(handler -> handler.stream().anyMatch(matches)).findFirst().orElseThrow();
    }

    private static void debugTextHooks() throws Exception {
        String DEBUG_OWNER = "net/minecraft/client/gui/components/DebugScreenOverlay";
        String RENDER_METHOD = "extractRenderState";
        ClassNode mixin = readClass("vorga/phazeclient/mixins/DebugHudMixin");
        ClassNode vanilla = readClass(DEBUG_OWNER);
        MethodNode render = method(vanilla, RENDER_METHOD);
        check(vanilla.methods.stream().anyMatch(m -> m.name.equals("extractLines") && m.desc.equals(
                        "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Ljava/util/List;ZI)V")), "native text column extraction signature");
        MethodNode hook = method(mixin,"phaze$debugText");
        AnnotationNode wrap = java.util.stream.Stream.concat(
                hook.visibleAnnotations == null ? java.util.stream.Stream.empty() : hook.visibleAnnotations.stream(),
                hook.invisibleAnnotations == null ? java.util.stream.Stream.empty() : hook.invisibleAnnotations.stream())
                .filter(n -> n.desc.equals("Lcom/llamalad7/mixinextras/injector/wrapmethod/WrapMethod;")).findFirst().orElseThrow();
        check(((List<?>)annotationValue(wrap,"method")).equals(List.of("extractLines")), "wrap only native text, never chart extraction");
        MethodInsnNode custom = calls(hook).stream().filter(c -> c.owner.endsWith("/BetterF3Renderer") && c.name.equals("render"))
                .reduce((x,y) -> { throw new AssertionError("duplicate custom text draw"); }).orElseThrow();
        int drawIndex = hook.instructions.indexOf(custom);
        boolean leftOnly = false;
        for (AbstractInsnNode i : hook.instructions) {
            if (hook.instructions.indexOf(i) >= drawIndex) break;
            if (i instanceof VarInsnNode load && load.getOpcode()==Opcodes.ILOAD && load.var==3
                    && nextInstruction(i) instanceof JumpInsnNode jump && jump.getOpcode()==Opcodes.IFEQ
                    && hook.instructions.indexOf(jump.label)>drawIndex) leftOnly = true;
        }
        check(leftOnly, "only alignLeft=true submits custom text");
        check(calls(hook).stream().filter(c -> c.owner.equals("com/llamalad7/mixinextras/injector/wrapoperation/Operation")
                        && c.name.equals("call")).count()==1, "disabled replacement delegates once to vanilla");
        check(calls(render).stream().filter(c -> c.owner.equals(DEBUG_OWNER)&&c.name.equals("extractLines")).count()==2,
                "vanilla still invokes independent left and right columns");
        for (String chart : Set.of("ProfilerPieChart","FpsDebugChart","TpsDebugChart","BandwidthDebugChart","PingDebugChart")) {
            check(calls(render).stream().anyMatch(c -> c.owner.equals("net/minecraft/client/gui/components/debugchart/"+chart)
                            && c.name.equals("extractRenderState")), "vanilla native chart preserved: " + chart);
        }
        ClassNode keyboard = readClass("net/minecraft/client/KeyboardHandler");
        check(method(keyboard,"handleDebugKeys").desc.equals("(Lnet/minecraft/client/input/KeyEvent;)Z"), "native26 F3 key event");
        for (String toggle : Set.of("toggleProfilerChart","toggleFpsCharts","toggleNetworkCharts")) {
            check(keyboard.methods.stream().flatMap(m -> calls(m).stream()).anyMatch(c -> c.owner.equals(DEBUG_OWNER)
                            && c.name.equals(toggle)), "native key bindings retain " + toggle);
        }
    }

    private static void packIconDraw() throws Exception {
        ClassNode module = readClass("vorga/phazeclient/implement/features/modules/hud/PackDisplayHud");
        MethodNode draw = method(module, "drawPackIcon");
        List<MethodInsnNode> textureDraws = calls(draw).stream().filter(call -> call.owner.equals(
                "vorga/phazeclient/api/system/gfx/PhazeGraphics") && call.name.equals("blit")).toList();
        check(textureDraws.size() == 1, "pack icon needs only one textured-quad draw");
        check(textureDraws.getFirst().desc.equals(
                        "(Lvorga/phazeclient/api/system/gfx/PhazeGraphics$Layer;Lnet/minecraft/resources/Identifier;IIFFIIIIII)V"),
                "drawTexture uses separate destination size and full source-image region");
        List<String> dimensions = new ArrayList<>();
        for (AbstractInsnNode instruction : draw.instructions) {
            if (instruction == textureDraws.getFirst()) break;
            if (instruction instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETFIELD
                    && field.owner.equals(module.name) && field.name.startsWith("cached") && field.desc.equals("I")) {
                dimensions.add(field.name);
            }
        }
        check(dimensions.subList(dimensions.size() - 6, dimensions.size()).equals(List.of(
                        "cachedDrawIconWidth", "cachedDrawIconHeight", "cachedIconWidth", "cachedIconHeight",
                        "cachedIconWidth", "cachedIconHeight")),
                "UVs sample the entire cached PNG, not a 28-by-28 corner");
        check(calls(draw).stream().noneMatch(call -> call.name.equals("loadIcon") || call.name.equals("setIconSize")
                        || call.name.equals("register") || call.owner.contains("NativeImage") || call.owner.startsWith("java/io/")),
                "rendering neither decodes nor uploads nor refits the cached image");
        check(calls(method(module, "updatePackName")).stream().noneMatch(call -> call.name.equals("loadIcon")
                        || call.owner.contains("NativeImage") || call.name.equals("register")),
                "the pack scan never decodes or uploads on the render thread");
        List<MethodInsnNode> requestCalls = calls(method(module, "requestIcon"));
        check(requestCalls.stream().anyMatch(call -> call.name.equals("supplyAsync"))
                        && requestCalls.stream().anyMatch(call -> call.name.equals("thenAcceptAsync")),
                "pack.png is decoded on a worker and handed back to the client thread");
        check(calls(method(module, "loadIcon")).stream().noneMatch(call -> call.name.equals("register")
                        || call.owner.endsWith("NativeImageBackedTexture")),
                "the worker step never touches GL textures");
        List<MethodInsnNode> applyCalls = calls(method(module, "applyIcon"));
        check(applyCalls.stream().anyMatch(call -> call.name.equals("releaseOwnedIcon"))
                        && applyCalls.stream().anyMatch(call -> call.name.equals("register")),
                "a new icon replaces the single owned texture, and the fallback releases it");
        check(calls(method(module, "onResourcesReloaded")).stream().noneMatch(call -> call.name.equals("releaseOwnedIcon")),
                "resource reload keeps the current icon until its replacement is decoded");
    }

    private static void packIconFit() throws Exception {
        PackDisplayHud module = PackDisplayHud.getInstance();
        Method size = PackDisplayHud.class.getDeclaredMethod("setIconSize", int.class, int.class);
        size.setAccessible(true);
        Field drawWidth = PackDisplayHud.class.getDeclaredField("cachedDrawIconWidth");
        Field drawHeight = PackDisplayHud.class.getDeclaredField("cachedDrawIconHeight");
        drawWidth.setAccessible(true);
        drawHeight.setAccessible(true);
        int previousWidth = module.getPackIconWidth();
        int previousHeight = module.getPackIconHeight();
        try {
            for (int[] dimensions : new int[][]{{16, 16}, {28, 28}, {64, 64}, {128, 128}, {512, 512},
                    {4096, 4096}, {128, 64}, {64, 128}, {320, 180}, {3, 5}, {1, 4096}, {4096, 1}, {0, 0}}) {
                size.invoke(module, dimensions[0], dimensions[1]);
                int sourceWidth = Math.max(1, dimensions[0]);
                int sourceHeight = Math.max(1, dimensions[1]);
                int width = drawWidth.getInt(module);
                int height = drawHeight.getInt(module);
                check(module.getPackIconWidth() == sourceWidth && module.getPackIconHeight() == sourceHeight,
                        "cached source dimensions retain the entire original image");
                check(width >= 1 && height >= 1 && Math.max(width, height) == PackDisplayHud.ICON_SIZE,
                        "square and rectangular icons fit wholly inside the reserved icon box");
                float fit = (float) PackDisplayHud.ICON_SIZE / Math.max(sourceWidth, sourceHeight);
                check(Math.abs(width - sourceWidth * fit) <= 1 && Math.abs(height - sourceHeight * fit) <= 1,
                        "fitting preserves aspect ratio within pixel rounding");
                int x = (PackDisplayHud.ICON_SIZE - width) / 2;
                int y = (PackDisplayHud.ICON_SIZE - height) / 2;
                check(x >= 0 && y >= 0 && x + width <= PackDisplayHud.ICON_SIZE && y + height <= PackDisplayHud.ICON_SIZE,
                        "the complete icon is centered without clipping");
            }
        } finally {
            size.invoke(module, previousWidth, previousHeight);
        }
    }

    private static void packTextLayout() throws Exception {
        ClassNode moduleClass = readClass("vorga/phazeclient/implement/features/modules/hud/PackDisplayHud");
        MethodNode render = method(readClass("vorga/phazeclient/implement/hud/HudPanelPainter"), "renderPackDisplayText");
        List<MethodInsnNode> renderCalls = calls(render);
        check(renderCalls.stream().filter(call -> call.name.equals("getLineX")).count() == 2,
                "title and cached description lines use their own alignment");
        List<MethodInsnNode> draws = renderCalls.stream().filter(call -> call.name.equals("drawString")).toList();
        check(draws.size() == 2, "one title draw and one cached description-line draw");
        for (MethodNode hotPath : List.of(render, method(moduleClass, "getPanelBaseWidth"), method(moduleClass, "getLineX"))) {
            check(calls(hotPath).stream().noneMatch(call -> call.name.equals("getWidth") || call.name.equals("split")
                            || call.name.equals("splitDescription") || call.name.equals("literal")),
                    "pack text layout and rendering use cached styled lines and measured widths");
        }
        check(calls(method(moduleClass, "updatePackName")).stream().filter(call -> call.name.equals("splitDescription")).count() == 1,
                "styled descriptions are split only when the cached pack changes");

        PackDisplayHud module = PackDisplayHud.getInstance();
        Map<Field, Object> saved = new HashMap<>();
        for (String name : List.of("cachedIcon", "cachedTextWidth", "cachedDescriptionWidth", "cachedDescription",
                "cachedDescriptionLines", "lineWidths")) {
            Field field = field(PackDisplayHud.class, name);
            saved.put(field, field.get(module));
        }
        boolean iconEnabled = module.displayPackIcon.isValue();
        boolean descriptionEnabled = module.displayDescription.isValue();
        try {
            field(PackDisplayHud.class, "cachedDescription").set(module, "Cached description");
            List<Component> lines = List.of(Component.literal("Cached description"));
            field(PackDisplayHud.class, "cachedDescriptionLines").set(module, lines);
            for (int[] widths : new int[][]{{100, 70}, {20, 160}, {0, 0}, {400, 1000}}) {
                field(PackDisplayHud.class, "cachedTextWidth").setInt(module, widths[0]);
                field(PackDisplayHud.class, "cachedDescriptionWidth").setInt(module, widths[1]);
                field(PackDisplayHud.class, "lineWidths").set(module, new int[]{widths[1]});
                for (boolean present : new boolean[]{false, true}) {
                    field(PackDisplayHud.class, "cachedIcon").set(module, present ? Identifier.fromNamespaceAndPath("phaze", "test/pack_icon") : null);
                    for (boolean showIcon : new boolean[]{false, true}) {
                        module.displayPackIcon.setValue(showIcon);
                        float leftEdge = showIcon ? PackDisplayHud.ICON_SIZE + 4 : 4;
                        check(module.getTextStartX() == leftEdge,
                                "text keeps a 4px inset beside the icon slot, reserved even while the icon decodes");
                        for (boolean showDescription : new boolean[]{false, true}) {
                            module.displayDescription.setValue(showDescription);
                            int width = showDescription ? Math.max(widths[0], widths[1]) : widths[0];
                            check(module.getPanelBaseWidth(null) == leftEdge + width + 4,
                                    "the widest visible styled line has equal right padding");
                            check(module.getDescriptionLines(null) == lines, "rendering reuses the cached line list");
                            int panelWidth = (int) module.getPanelBaseWidth(null);
                            check(module.getLineX(panelWidth, -1) == (showIcon ? 32 : Math.round((panelWidth - widths[0]) * .5f)),
                                    "pack title is centred without an icon and aligned beside the icon otherwise");
                            check(module.getLineX(panelWidth, 0) == (showIcon ? 32 : Math.round((panelWidth - widths[1]) * .5f)),
                                    "each description line is centred using its cached width");
                        }
                    }
                }
            }
        } finally {
            for (Map.Entry<Field, Object> entry : saved.entrySet()) entry.getKey().set(module, entry.getValue());
            module.displayPackIcon.setValue(iconEnabled);
            module.displayDescription.setValue(descriptionEnabled);
        }
    }

    private static void packTextFormatting() throws Exception {
        List<Component> lines = splitDescription(Component.literal("§aЗелёный §lжирный\r\n§rОбычный\n§cКрасный 😃"));
        check(lines.stream().map(Component::getString).toList().equals(List.of("Зелёный жирный", "Обычный", "Красный 😃")),
                "legacy colors, CRLF, LF and supplementary characters retain their text");
        List<Run> first = runs(lines.getFirst());
        check(first.size() == 2 && first.get(0).text.equals("Зелёный ") && first.get(1).text.equals("жирный"),
                "descriptions cache formatting runs, not an object for every character");
        check(first.get(0).style.getColor().getValue() == net.minecraft.network.chat.TextColor.fromLegacyFormat(ChatFormatting.GREEN).getValue() && !first.get(0).style.isBold()
                        && first.get(1).style.isBold(), "legacy color and bold formatting are preserved");
        check(runs(lines.get(1)).getFirst().style.getColor() == null && !runs(lines.get(1)).getFirst().style.isBold(),
                "legacy reset does not leak the preceding line's formatting");
        check(runs(lines.get(2)).getFirst().style.getColor().getValue() == net.minecraft.network.chat.TextColor.fromLegacyFormat(ChatFormatting.RED).getValue(),
                "color codes remain effective after a line break");

        Component styled = Component.empty().setStyle(Style.EMPTY.withColor(0x336699).withItalic(true))
                .append(Component.literal("Первая\n").withStyle(ChatFormatting.BOLD))
                .append(Component.literal("Вторая").withStyle(style -> style.withColor(0xFF8822)));
        List<Component> inherited = splitDescription(styled);
        Run firstLine = runs(inherited.getFirst()).getFirst();
        Run secondLine = runs(inherited.get(1)).getFirst();
        check(firstLine.style.isBold() && firstLine.style.isItalic() && firstLine.style.getColor().getValue() == 0x336699,
                "structured text retains inherited styling across newlines");
        check(!secondLine.style.isBold() && secondLine.style.isItalic() && secondLine.style.getColor().getValue() == 0xFF8822,
                "explicit sibling styles override only their own properties");
        List<Run> recolored = runs(splitDescription(Component.literal("§lЖирный§cКрасный")).getFirst());
        check(recolored.getFirst().style.isBold() && !recolored.getLast().style.isBold(),
                "a legacy color resets previous legacy modifiers");
        for (String separator : List.of("\n", "\r", "\r\n")) {
            check(splitDescription(Component.literal("A" + separator + separator + "B" + separator)).stream()
                    .map(Component::getString).toList().equals(List.of("A", "", "B", "")),
                    "empty and trailing description lines are preserved");
        }
    }

    private static void hudScaleLimits() throws Exception {
        Set<String> classes = new LinkedHashSet<>();
        for (MethodNode method : readClass("vorga/phazeclient/core/BuiltinModules").methods) {
            for (MethodInsnNode call : calls(method)) {
                if (call.name.equals("getInstance") && call.owner.startsWith("vorga/phazeclient/implement/features/modules/")) {
                    classes.add(call.owner.replace('/', '.'));
                }
            }
        }
        int hudCount = 0;
        List<Class<?>> samples = List.of(FpsHud.class, ArmorHud.class, InventoryHud.class, ScoreboardHud.class, TrapTimer.class, BossBarHud.class, PaperDoll.class);
        for (String name : classes) {
            Class<?> type = Class.forName(name, false, HudCompatibilityChecks.class.getClassLoader());
            if (!RectHudModule.class.isAssignableFrom(type)) continue;
            for (String method : List.of("getMinHudScale", "getMaxHudScale", "getRenderHudScale")) {
                Class<?> scaleOwner = (type == BossBarHud.class || type == ScoreboardHud.class) && method.equals("getRenderHudScale")
                        ? type : RectHudModule.class;
                check(type.getMethod(method).getDeclaringClass() == scaleOwner,
                        type.getSimpleName() + ": shared limit with native baselines for Boss Bar and Scoreboard");
            }
            hudCount++;
            if (!samples.contains(type)) continue;
            Object hud = type.getMethod("getInstance").invoke(null);
            Method getScale = type.getMethod("getHudScale");
            Method setScale = type.getMethod("setHudScale", float.class);
            float saved = (float) getScale.invoke(hud);
            float min = (float) type.getMethod("getMinHudScale").invoke(hud);
            try {
                check(min == 0.5F, type.getSimpleName() + ": every HUD exposes the same 0.5x limit");
                check((float) type.getMethod("getMaxHudScale").invoke(hud) == 3.0F,
                        type.getSimpleName() + ": every HUD exposes the same 3x limit");
                for (float scale : new float[]{-1.0F, 0.0F, 0.25F, min, 0.75F, 1.0F, 2.5F, 3.0F, 3.25F, 5.0F, 8.0F, 100.0F}) {
                    setScale.invoke(hud, scale);
                    float expected = Math.max(min, Math.min(3.0F, scale));
                    check((float) getScale.invoke(hud) == expected,
                            type.getSimpleName() + ": editor/config scale clamps to the shared limits");
                    check((float) type.getMethod("getRenderHudScale").invoke(hud) == expected * (type == BossBarHud.class ? 1.0F : 2.0F),
                            type.getSimpleName() + ": limiting scale preserves the existing visual baseline");
                }
            } finally {
                setScale.invoke(hud, saved);
            }
        }
        check(hudCount >= 25, "scale limits cover the full registered HUD catalog, not just a few examples");
        System.out.println("Uniform 3x scale checked for " + hudCount + " HUDs");
    }

    private static void hudBackgroundOpacity() {
        for (RectHudModule hud : List.of(ArmorHud.getInstance(), FpsHud.getInstance(), ScoreboardHud.getInstance(),
                NametagHud.getInstance(), KeystrokesHud.getInstance(), DirectionHud.getInstance())) {
            int savedColor = hud.backgroundColor.getColor();
            boolean savedBackground = hud.background.isValue();
            try {
                hud.background.setValue(true);
                check(hud.settings().contains(hud.backgroundColor) && hud.backgroundColor.isPopupRow()
                        && !hud.backgroundColor.isNoAlpha(), hud.getName() + ": popup with alpha");
                hud.backgroundColor.setColor(0xFF123456);
                for (int alpha : new int[]{0, 1, 51, 128, 255}) {
                    hud.backgroundColor.setAlpha(alpha / 255f);
                    check(hud.getResolvedBackgroundColor(null) == ((alpha << 24) | 0x123456),
                            hud.getName() + ": exact opacity and RGB without a second multiplier");
                }
                hud.background.setValue(false);
                check(!hud.backgroundColor.isVisible(), hud.getName() + ": no picker when the background is disabled");
            } finally {
                hud.backgroundColor.setColor(savedColor);
                hud.background.setValue(savedBackground);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Component> splitDescription(Component text) throws Exception {
        Method split = PackDisplayHud.class.getDeclaredMethod("splitDescription", Component.class);
        split.setAccessible(true);
        return (List<Component>) split.invoke(null, text);
    }

    private static List<Run> runs(Component text) {
        List<Run> runs = new ArrayList<>();
        text.visit((style, fragment) -> {
            if (!fragment.isEmpty()) runs.add(new Run(fragment, style));
            return java.util.Optional.empty();
        }, text.getStyle());
        return runs;
    }

    private static Field field(Class<?> owner, String name) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private record Run(String text, Style style) {
    }

    private static ClassNode readClass(String name) throws Exception {
        try (InputStream input = HudCompatibilityChecks.class.getClassLoader().getResourceAsStream(name + ".class")) {
            if (input == null) throw new AssertionError("Missing class: " + name);
            ClassNode node = new ClassNode(Opcodes.ASM9);
            new ClassReader(input).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return node;
        }
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(method -> method.name.equals(name)).findFirst().orElseThrow();
    }

    private static List<MethodInsnNode> calls(MethodNode method) {
        List<MethodInsnNode> calls = new ArrayList<>();
        for (AbstractInsnNode instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call) calls.add(call);
        }
        return calls;
    }

    private static AbstractInsnNode nextInstruction(AbstractInsnNode instruction) {
        do { instruction = instruction.getNext(); } while (instruction != null && instruction.getOpcode() < 0);
        return instruction;
    }

    private static AbstractInsnNode previousInstruction(AbstractInsnNode instruction) {
        do { instruction = instruction.getPrevious(); } while (instruction != null && instruction.getOpcode() < 0);
        return instruction;
    }

    private static AnnotationNode findInject(MethodNode method) {
        List<AnnotationNode> annotations = new ArrayList<>();
        if (method.visibleAnnotations != null) annotations.addAll(method.visibleAnnotations);
        if (method.invisibleAnnotations != null) annotations.addAll(method.invisibleAnnotations);
        return annotations.stream().filter(annotation -> annotation.desc.equals(
                "Lorg/spongepowered/asm/mixin/injection/Inject;")).findFirst().orElse(null);
    }

    private static Object annotationValue(AnnotationNode annotation, String name) {
        if (annotation.values != null) {
            for (int i = 0; i < annotation.values.size(); i += 2) {
                if (annotation.values.get(i).equals(name)) return annotation.values.get(i + 1);
            }
        }
        return null;
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
