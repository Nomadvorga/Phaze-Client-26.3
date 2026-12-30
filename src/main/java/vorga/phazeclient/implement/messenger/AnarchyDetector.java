package vorga.phazeclient.implement.messenger;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.ChatFormatting;
import vorga.phazeclient.base.util.ServerUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public final class AnarchyDetector {
    private static final int SCAN_TICKS = 10;
    public static final Pattern LABEL = MessengerWorldKeys.LABEL;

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
        MessengerRealm network = MessengerRealm.forHost(ServerUtil.getCurrentServerHost());
        if (network == null) {
            current = null;
            return;
        }
        String found = scan(world.getScoreboard(), network);
        if (found != null) current = found;
    }

    private static String scan(Scoreboard scoreboard, MessengerRealm network) {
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
            String label = network.parse(line);
            if (label != null) return label;
        }
        return network == MessengerRealm.FUNTIME ? network.parse(ChatFormatting.stripFormatting(objective.getDisplayName().getString())) : null;
    }

    public static String normalize(String label) {
        return MessengerWorldKeys.normalize(label);
    }

    public static String parseFunTime(String line) {
        return MessengerRealm.FUNTIME.parse(line);
    }

    public static String parseHolyWorld(String line) {
        return MessengerRealm.HOLYWORLD.parse(line);
    }

    public static boolean isValidLabel(String label) {
        return MessengerWorldKeys.isValidLabel(label);
    }
}
