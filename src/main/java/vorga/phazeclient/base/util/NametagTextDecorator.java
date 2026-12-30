package vorga.phazeclient.base.util;

import net.minecraft.world.entity.player.Player;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import vorga.phazeclient.implement.features.modules.hud.NametagHud;
import vorga.phazeclient.implement.features.modules.hud.TotemCounterHud;
import vorga.phazeclient.implement.features.modules.overlay.TotemTracker;

public final class NametagTextDecorator {

    private NametagTextDecorator() {
    }

    public static Component decorate(Component original, boolean playerLabel) {
        if (original == null) {
            return null;
        }
        Component text = NametagHud.getInstance().styleName(original, false);
        return playerLabel ? prependBadgePadding(text) : text;
    }

    public static Component decoratePlayer(Component original, boolean self, Player player, Component pops) {
        Component name = NametagHud.getInstance().styleName(original, self);
        if (pops != null) {
            var counter = TotemCounterHud.getInstance();
            if (!counter.separateNametag.isValue()) name = counter.inline(name, pops);
        } else if (player != null && !self) {
            name = appendTotemSuffix(name, player);
        }
        return prependBadgePadding(name);
    }

    private static Component appendTotemSuffix(Component original, Player player) {
        TotemTracker tracker = TotemTracker.getInstance();
        if (tracker == null || !tracker.isEnabled() || !tracker.nametagSuffix.isValue()) {
            return original;
        }
        int count = tracker.getLossCount(player.getName().getString());
        if (count <= 0) {
            return original;
        }
        var decorated = original.copy();
        decorated.append(Component.literal(" | ").withStyle(ChatFormatting.GRAY));
        decorated.append(Component.literal("-" + count).withStyle(ChatFormatting.RED));
        return decorated;
    }

    private static Component prependBadgePadding(Component original) {
        String identity = PhazeBadgeUtil.extractNametagIdentity(original.getString());
        if (identity == null || !PhazeBadgeUtil.isPhazeUser(identity)) {
            return original;
        }
        return PhazeBadgeUtil.withBadge(original, PhazeBadgeUtil.isCodeBadgeUser(identity));
    }
}
