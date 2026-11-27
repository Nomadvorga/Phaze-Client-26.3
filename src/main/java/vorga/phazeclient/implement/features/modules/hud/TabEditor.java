package vorga.phazeclient.implement.features.modules.hud;

import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.ModuleCategory;
import vorga.phazeclient.api.feature.module.setting.implement.BooleanSetting;
import vorga.phazeclient.api.feature.module.setting.implement.ColorSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SectionSetting;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

/** Edits the vanilla player list in place: visibility, colours, names and ping. */
public final class TabEditor extends Module {
    private static final TabEditor INSTANCE = new TabEditor();
    private static final int VANILLA_PANEL_COLOR = 0x80000000;
    private static final int VANILLA_ROW_COLOR = 0x20FFFFFF;
    private static final int PING_ROW_ALPHA = 0x40;
    private static final int PING_HIDE_ABOVE = 500;

    // Half-width settings pair up left/right in declaration order.
    public final SectionSetting generalSection = new SectionSetting("General");
    public final BooleanSetting toggleTab = new BooleanSetting("Toggle Tab", "Tab opens and closes the list instead of holding it").setValue(false);
    public final BooleanSetting disableHeader = new BooleanSetting("Disable Header", "Hide the server's tab header").setValue(false);
    public final BooleanSetting displayPlayerHead = new BooleanSetting("Display Player Head", "Show player heads where the server sends skins").setValue(true);
    public final BooleanSetting disableFooter = new BooleanSetting("Disable Footer", "Hide the server's tab footer").setValue(false);

    public final SectionSetting colorSection = new SectionSetting("Color");
    public final ColorSetting headerColor = new ColorSetting("Header Color", "Background behind the tab header")
            .value(VANILLA_PANEL_COLOR).visible(() -> !disableHeader.isValue());
    public final ColorSetting footerColor = new ColorSetting("Footer Color", "Background behind the tab footer")
            .value(VANILLA_PANEL_COLOR).visible(() -> !disableFooter.isValue());
    public final ColorSetting backgroundColor = new ColorSetting("Background Color", "Background behind the player list")
            .value(VANILLA_PANEL_COLOR);
    public final BooleanSetting usePingColorForRow = new BooleanSetting("Use Ping Color For Row", "Tint each player's row by their ping").setValue(false);
    public final ColorSetting rowColor = new ColorSetting("Row Color", "Background of each player row")
            .value(VANILLA_ROW_COLOR).visible(() -> !usePingColorForRow.isValue());

    public final SectionSetting nameSection = new SectionSetting("Name");
    public final BooleanSetting highlightOwnName = new BooleanSetting("Highlight Own Name On Tab", "Recolour your own nickname in the list").setValue(true);
    public final ColorSetting tabNameColor = new ColorSetting("Tab Name Color", "Colour of your own nickname")
            .value(0xFFFF5555).noAlpha();
    public final BooleanSetting nameShadow = new BooleanSetting("Add Shadow for Name", "Draw player names with a shadow").setValue(true);
    public final BooleanSetting moveSelfToTop = new BooleanSetting("Move Self To Top", "Put your own row first in the list").setValue(false);

    public final SectionSetting pingSection = new SectionSetting("Ping Options");
    public final BooleanSetting hidePing = new BooleanSetting("Hide Ping", "Hide everyone's ping").setValue(false);
    public final BooleanSetting hidePingOver500 = new BooleanSetting("Hide Ping If Over 500", "Hide ping above 500 ms").setValue(false);
    public final BooleanSetting pingNumberShadow = new BooleanSetting("Ping Number Shadow", "Draw the ping number with a shadow").setValue(true)
            .visible(() -> !hidePing.isValue());
    public final BooleanSetting dynamicPingNumber = new BooleanSetting("Dynamic Ping Number", "Colour the ping number by latency").setValue(true)
            .visible(() -> !hidePing.isValue());
    public final ColorSetting lowPingColor = pingColorSetting("Low Ping Color (< 65)", 0xFF55FF55);
    public final ColorSetting mediumPingColor = pingColorSetting("Medium Ping Color (> 65)", 0xFFFFFF55);
    public final ColorSetting highPingColor = pingColorSetting("High Ping Color (> 120)", 0xFFFF5555);
    public final ColorSetting extremePingColor = pingColorSetting("Extremely High Ping Color (> 250)", 0xFFAA0000);

    private boolean toggledOpen;
    private boolean toggleArmed;

    public static TabEditor getInstance() {
        return INSTANCE;
    }

    private TabEditor() {
        // Keep the identifier so existing configs and server rules still apply.
        super("tab_hud", "Tab Editor", ModuleCategory.HUD);
        for (var setting : List.of(headerColor, footerColor, backgroundColor, usePingColorForRow, rowColor,
                lowPingColor, mediumPingColor, highPingColor, extremePingColor)) {
            setting.setFullWidth(true);
        }
        setup(generalSection, toggleTab, disableHeader, displayPlayerHead, disableFooter,
                colorSection, headerColor, footerColor, backgroundColor, usePingColorForRow, rowColor,
                nameSection, highlightOwnName, tabNameColor, nameShadow, moveSelfToTop,
                pingSection, hidePing, hidePingOver500, pingNumberShadow, dynamicPingNumber,
                lowPingColor, mediumPingColor, highPingColor, extremePingColor);
    }

    private ColorSetting pingColorSetting(String name, int color) {
        return new ColorSetting(name, "Ping number colour in this range").value(color).noAlpha()
                .visible(() -> (!hidePing.isValue() && dynamicPingNumber.isValue()) || usePingColorForRow.isValue());
    }

    @Override
    public String getDescription() {
        return "Customize the tab player list";
    }

    @Override
    public String getIcon() {
        return "tab_hud.png";
    }

    @Override
    public float getIconSize() {
        return 21.0F;
    }

    /**
     * Once per frame, before anything asks whether the list is open. Toggle mode counts
     * key presses rather than sampling the key, so a tap shorter than a frame still counts.
     */
    public void pollToggle(Minecraft client) {
        if (!isEnabled() || !toggleTab.isValue() || client == null || client.options == null || client.player == null) {
            toggledOpen = false;
            toggleArmed = false;
            return;
        }
        KeyMapping key = client.options.keyPlayerList;
        int presses = 0;
        while (key.consumeClick()) {
            presses++;
        }
        // Presses counted before toggle mode was on are stale: the vanilla list never reads them.
        if (!toggleArmed) {
            toggleArmed = true;
            return;
        }
        if ((presses & 1) == 1) {
            toggledOpen = !toggledOpen;
        }
    }

    /** Whether the player wants the list shown: the held key, or the toggled state. */
    public static boolean isListKeyDown(Minecraft client) {
        TabEditor editor = INSTANCE;
        if (editor.isEnabled() && editor.toggleTab.isValue()) {
            return editor.toggledOpen;
        }
        return client != null && client.options != null && client.options.keyPlayerList.isDown();
    }

    public boolean showsPlayerHeads() {
        return !isEnabled() || displayPlayerHead.isValue();
    }

    public boolean hidesHeader() {
        return isEnabled() && disableHeader.isValue();
    }

    public boolean hidesFooter() {
        return isEnabled() && disableFooter.isValue();
    }

    public int headerColor(int vanilla) {
        return isEnabled() ? headerColor.getColor() : vanilla;
    }

    public int footerColor(int vanilla) {
        return isEnabled() ? footerColor.getColor() : vanilla;
    }

    public int backgroundColor(int vanilla) {
        return isEnabled() ? backgroundColor.getColor() : vanilla;
    }

    public int rowColor(int vanilla, PlayerInfo entry) {
        if (!isEnabled()) {
            return vanilla;
        }
        if (usePingColorForRow.isValue()) {
            if (entry == null) {
                return vanilla;
            }
            return (PING_ROW_ALPHA << 24) | (pingColor(entry.getLatency()) & 0x00FFFFFF);
        }
        return rowColor.getColor();
    }

    /** Space the vanilla layout reserves for the ping, sized for a three-digit number. */
    public int pingSlotWidth(int vanilla, Font renderer) {
        if (!isEnabled()) {
            return vanilla;
        }
        if (hidePing.isValue()) {
            return 2;
        }
        return Math.max(vanilla, renderer.width("000") + 3);
    }

    public boolean hidesPing(int latency) {
        return hidePing.isValue() || latency < 0 || (hidePingOver500.isValue() && latency > PING_HIDE_ABOVE);
    }

    public int pingTextColor(int latency) {
        return dynamicPingNumber.isValue() ? pingColor(latency) : 0xFFFFFFFF;
    }

    public int pingColor(int latency) {
        if (latency < 65) return 0xFF000000 | lowPingColor.getColor();
        if (latency <= 120) return 0xFF000000 | mediumPingColor.getColor();
        if (latency <= 250) return 0xFF000000 | highPingColor.getColor();
        return 0xFF000000 | extremePingColor.getColor();
    }

    public boolean drawsNameShadow() {
        return !isEnabled() || nameShadow.isValue();
    }

    /** Recolours just the player's own nickname, leaving server prefixes and suffixes as sent. */
    public Component styleOwnName(PlayerInfo entry, Component name) {
        Minecraft client = Minecraft.getInstance();
        if (!isEnabled() || !highlightOwnName.isValue() || name == null || client == null || client.player == null) {
            return name;
        }
        String nickname = client.player.getGameProfile().getName();
        if (!isSelf(entry) && !containsWord(name.getString(), nickname)) {
            return name;
        }
        return recolor(name, nickname, tabNameColor.getColor() & 0x00FFFFFF);
    }

    static Component recolor(Component text, String nickname, int rgb) {
        String flat = text.getString();
        int start = nickname == null || nickname.isEmpty() ? -1
                : flat.toLowerCase(Locale.ROOT).indexOf(nickname.toLowerCase(Locale.ROOT));
        if (start < 0) {
            MutableComponent whole = text.copy();
            return whole.setStyle(whole.getStyle().withColor(rgb));
        }
        int end = start + nickname.length();
        MutableComponent out = Component.empty();
        int[] offset = {0};
        text.visit((style, part) -> {
            int from = offset[0];
            int to = from + part.length();
            offset[0] = to;
            int cutStart = Math.max(start, from) - from;
            int cutEnd = Math.min(end, to) - from;
            if (cutStart >= cutEnd) {
                if (!part.isEmpty()) out.append(Component.literal(part).setStyle(style));
                return Optional.empty();
            }
            if (cutStart > 0) out.append(Component.literal(part.substring(0, cutStart)).setStyle(style));
            out.append(Component.literal(part.substring(cutStart, cutEnd)).setStyle(style.withColor(rgb)));
            if (cutEnd < part.length()) out.append(Component.literal(part.substring(cutEnd)).setStyle(style));
            return Optional.empty();
        }, Style.EMPTY);
        return out;
    }

    /**
     * Puts the player's row first. Vanilla keeps only the first 80 sorted rows, so on big
     * servers the player is often not among them, and layout plugins replace the real
     * entry with fake ones that only carry the name: both are looked for here.
     */
    public List<PlayerInfo> moveSelfFirst(List<PlayerInfo> shown, Collection<PlayerInfo> listed) {
        if (!isEnabled() || !moveSelfToTop.isValue() || shown == null) {
            return shown;
        }
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.player == null) {
            return shown;
        }
        int index = indexOfSelf(shown, client.player.getUUID(), client.player.getGameProfile().getName());
        if (index == 0) {
            return shown;
        }
        List<PlayerInfo> reordered = new ArrayList<>(shown);
        if (index > 0) {
            reordered.add(0, reordered.remove(index));
            return reordered;
        }
        PlayerInfo self = listed == null ? null : findByUuid(listed, client.player.getUUID());
        if (self == null) {
            return shown;
        }
        reordered.add(0, self);
        if (reordered.size() > 80) {
            reordered.remove(reordered.size() - 1);
        }
        return reordered;
    }

    private static int indexOfSelf(List<PlayerInfo> entries, UUID uuid, String nickname) {
        for (int i = 0; i < entries.size(); i++) {
            if (uuid.equals(entries.get(i).getProfile().getId())) return i;
        }
        for (int i = 0; i < entries.size(); i++) {
            if (nickname.equalsIgnoreCase(entries.get(i).getProfile().getName())) return i;
        }
        for (int i = 0; i < entries.size(); i++) {
            Component display = entries.get(i).getTabListDisplayName();
            if (display != null && containsWord(display.getString(), nickname)) return i;
        }
        return -1;
    }

    private static PlayerInfo findByUuid(Collection<PlayerInfo> entries, UUID uuid) {
        for (PlayerInfo entry : entries) {
            if (uuid.equals(entry.getProfile().getId())) return entry;
        }
        return null;
    }

    private boolean isSelf(PlayerInfo entry) {
        Minecraft client = Minecraft.getInstance();
        if (entry == null || client == null || client.player == null) {
            return false;
        }
        return client.player.getUUID().equals(entry.getProfile().getId())
                || client.player.getGameProfile().getName().equalsIgnoreCase(entry.getProfile().getName());
    }

    static boolean containsWord(String text, String word) {
        if (text == null || word == null || word.isEmpty()) {
            return false;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        String needle = word.toLowerCase(Locale.ROOT);
        for (int at = lower.indexOf(needle); at >= 0; at = lower.indexOf(needle, at + 1)) {
            int end = at + needle.length();
            boolean leftEdge = at == 0 || !isNameChar(lower.charAt(at - 1));
            boolean rightEdge = end == lower.length() || !isNameChar(lower.charAt(end));
            if (leftEdge && rightEdge) return true;
        }
        return false;
    }

    private static boolean isNameChar(char c) {
        return c == '_' || Character.isLetterOrDigit(c);
    }
}
