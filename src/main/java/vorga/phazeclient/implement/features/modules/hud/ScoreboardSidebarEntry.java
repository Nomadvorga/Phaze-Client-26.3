package vorga.phazeclient.implement.features.modules.hud;

import net.minecraft.network.chat.Component;

public record ScoreboardSidebarEntry(Component name, Component score, boolean hasScore, int scoreWidth) {
}
