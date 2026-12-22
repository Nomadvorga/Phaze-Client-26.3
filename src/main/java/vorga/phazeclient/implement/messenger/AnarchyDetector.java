package vorga.phazeclient.implement.messenger;

import vorga.phazeclient.base.util.ServerUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

public final class AnarchyDetector {
    private static final int SCAN_TICKS = 10;
    public static final Pattern LABEL = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N} #().-]{0,23}");
    private static final Pattern FUNTIME = Pattern.compile("Анархия\\s*[-–—#№:]?\\s*(\\d{1,4})",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern HOLYWORLD = Pattern.compile(
            "(\\p{L}{3,16})\\s*(\\(\\s*\\d{1,2}(?:\\.\\d{1,2}){0,2}\\s*\\))?\\s*#\\s*(\\d{1,4})",
            Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern LEGACY_FUNTIME = Pattern.compile("Анархия-(\\d{1,4})");

    private enum Network { FUNTIME, HOLYWORLD }

    private static volatile String current;
    private static ClientLevel world;
    private static int ticks;

    private AnarchyDetector() {
    }

    public static String current() {
        return current;
    }

    public static void tick(Minecraft client) {
        if (client.level != world) {
            world = client.level;
            current = null;
            ticks = 0;
        }
        if (world == null || ticks++ % SCAN_TICKS != 0) return;
        Network network = networkOf(ServerUtil.getCurrentServerHost());
        if (network == null) {
            current = null;
            return;
        }
        String found = scan(world.getScoreboard(), network);
        if (found != null) current = found;
    }

    private static Network networkOf(String host) {
        if (host == null || host.isEmpty()) return null;
        for (String segment : host.split("\\.")) {
            switch (segment) {
                case "funtime" -> {
                    return Network.FUNTIME;
                }
                case "holyworld", "hollyworld" -> {
                    return Network.HOLYWORLD;
                }
                default -> {
                }
            }
        }
        return null;
    }

    private static String scan(Scoreboard scoreboard, Network network) {
        Objective objective = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR);
        if (objective == null) return null;
        List<PlayerScoreEntry> entries = new ArrayList<>();
        for (PlayerScoreEntry entry : scoreboard.listPlayerScores(objective)) {
            if (!entry.isHidden()) entries.add(entry);
        }
        entries.sort((a, b) -> {
            int byValue = Integer.compare(a.value(), b.value());
            return byValue != 0 ? byValue : String.CASE_INSENSITIVE_ORDER.compare(b.owner(), a.owner());
        });
        for (PlayerScoreEntry entry : entries) {
            PlayerTeam team = scoreboard.getPlayersTeam(entry.owner());
            String line = ChatFormatting.stripFormatting(PlayerTeam.formatNameForTeam(team, entry.ownerName()).getString());
            String label = parse(line, network);
            if (label != null) return label;
        }
        return network == Network.FUNTIME ? parse(ChatFormatting.stripFormatting(objective.getDisplayName().getString()), network) : null;
    }

    private static String parse(String line, Network network) {
        if (line == null || line.isEmpty()) return null;
        if (network == Network.FUNTIME) {
            Matcher matcher = FUNTIME.matcher(line);
            return matcher.find() ? valid("Анархия " + Integer.parseInt(matcher.group(1))) : null;
        }
        Matcher matcher = HOLYWORLD.matcher(line);
        if (!matcher.find()) return null;
        String version = matcher.group(2) == null ? "" : matcher.group(2).replaceAll("\\s+", "");
        return valid(matcher.group(1) + version + " #" + Integer.parseInt(matcher.group(3)));
    }

    public static String normalize(String label) {
        if (label == null) return null;
        Matcher legacy = LEGACY_FUNTIME.matcher(label);
        return legacy.matches() ? "Анархия " + legacy.group(1) : label;
    }

    public static String parseFunTime(String line) {
        return parse(line, Network.FUNTIME);
    }

    public static String parseHolyWorld(String line) {
        return parse(line, Network.HOLYWORLD);
    }

    private static String valid(String label) {
        return LABEL.matcher(label).matches() ? label : null;
    }

    public static boolean isValidLabel(String label) {
        return label != null && LABEL.matcher(label).matches();
    }
}
