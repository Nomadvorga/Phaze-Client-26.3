package vorga.phazeclient.implement.features.modules.hud;

import net.minecraft.network.chat.Component;

/** Scoreboard row data kept outside the mixin package. */
public record ScoreboardSidebarEntry(Component name, Component score, boolean hasScore, int scoreWidth) {
}
