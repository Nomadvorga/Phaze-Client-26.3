package vorga.phazeclient.base.util;

import net.minecraft.util.FormattedCharSequence;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class BadgeChecks {
    private static int checks;

    public static void main(String[] args) {
        senderLine();
        chatPlacement();
        detection();
        System.out.println("Badge checks passed: " + checks);
    }

    private static void senderLine() {
        expect(PhazeBadgeUtil.senderLineStart("Nick: hi", "nick") == 0, "single line");
        expect(PhazeBadgeUtil.senderLineStart("\n\n[VIP] Nick: hi", "nick") == 2, "leading blank lines are skipped");
        expect(PhazeBadgeUtil.senderLineStart(" \n\u00A7r\n[VIP] Nick: hi", "nick") == 5, "blank and colour-only lines");
        expect(PhazeBadgeUtil.senderLineStart("=====\n[VIP] Nick: hi", "nick") == 6, "decorative line above the sender");
        expect(PhazeBadgeUtil.senderLineStart("\nHidden: hi", "nick") == 1, "unknown name falls back to first content");
        expect(PhazeBadgeUtil.senderLineStart("\n\n", null) == 0, "all blank");
    }

    private static void chatPlacement() {
        Component message = Component.literal("\n").append(Component.literal("[VIP] ").withStyle(ChatFormatting.RED))
                .append(Component.literal("Nick: hi"));
        Component badged = PhazeBadgeUtil.withChatBadge(message, "nick", false);
        expect(badged.getString().equals("\n\uE000[VIP] Nick: hi"), "slot opens the sender's line");
        List<Style> styles = new ArrayList<>();
        List<String> parts = new ArrayList<>();
        badged.visit((style, part) -> {
            styles.add(style);
            parts.add(part);
            return Optional.empty();
        }, Style.EMPTY);
        int slot = parts.indexOf("\uE000");
        expect(slot >= 0 && PhazeBadgeUtil.BADGE_FONT.equals(styles.get(slot).getFont()), "slot uses the badge font");
        int rank = parts.indexOf("[VIP] ");
        expect(rank > slot && styles.get(rank).getColor() != null
                && styles.get(rank).getColor().getValue() == 0xFF5555, "server styling is kept");
        expect(PhazeBadgeUtil.withChatBadge(badged, "nick", true) == badged, "a badged message is not badged twice");
        Component dev = PhazeBadgeUtil.withChatBadge(Component.literal("Nick: hi"), "nick", true);
        expect(dev.getString().equals("\uE001Nick: hi"), "developer slot at the start");
        Component tab = PhazeBadgeUtil.withBadge(Component.literal("[A] Nick"), false, 1);
        expect(tab.getString().equals("\uE000 [A] Nick"), "TAB slot ahead of the prefix, extra space after it");
        expect(message.getString().equals("\n[VIP] Nick: hi"), "original message is untouched");
    }

    private static void detection() {
        Style badgeFont = Style.EMPTY.withFont(PhazeBadgeUtil.BADGE_FONT);
        expect(PhazeBadgeUtil.badgeAt(FormattedCharSequence.forward("\uE000Nick", badgeFont))
                == PhazeBadgeUtil.USER_BADGE, "user line");
        expect(PhazeBadgeUtil.badgeAt(FormattedCharSequence.forward("\uE001Nick", badgeFont))
                == PhazeBadgeUtil.CODE_BADGE, "developer line");
        expect(PhazeBadgeUtil.badgeAt(FormattedCharSequence.forward("  Centered", Style.EMPTY))
                == PhazeBadgeUtil.NO_BADGE, "server lines with leading spaces carry no badge");
        expect(PhazeBadgeUtil.badgeAt(FormattedCharSequence.forward("\uE000x", Style.EMPTY))
                == PhazeBadgeUtil.NO_BADGE, "the mark counts only in the badge font");
        expect(!PhazeBadgeUtil.hasBadge(Component.literal("  Nick")), "spaces are not a badge");
        expect(PhazeBadgeUtil.badgeAt(FormattedCharSequence.forward("continued message", Style.EMPTY))
                == PhazeBadgeUtil.NO_BADGE, "wrapped continuation carries no badge");
        expect(PhazeBadgeUtil.badgeAt(null) == PhazeBadgeUtil.NO_BADGE, "null line resets detection");
    }

    private static void expect(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
