package vorga.phazeclient.implement.features.modules.hud;

import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;
import vorga.phazeclient.mixins.SubtitleEntryAccessor;
import vorga.phazeclient.mixins.SubtitleSoundAccessor;

import java.util.ArrayList;
import java.util.List;

public final class AudioSubtitlesHud extends RectHudModule implements HudContent {
    private static final AudioSubtitlesHud INSTANCE = new AudioSubtitlesHud();
    public static AudioSubtitlesHud getInstance() { return INSTANCE; }
    private record Caption(Component label, int color, int arrow) {}
    private List<SubtitleEntryAccessor> audible = List.of();
    private final List<Caption> rows = new ArrayList<>();
    private int width;

    private AudioSubtitlesHud() {
        super("audio_subtitles_hud", "Audio Subtitles", 0, 0, 1);
        removeSetting(showBrackets);
        removeSetting(bracketColor);
        textShadow.setDefaultValue(false);
        textShadow.reset();
        backgroundPreset.setDefaultSelected("Custom Color");
        backgroundPreset.reset();
        customBackgroundColor.setDefaultColor(0xFF000000);
        customBackgroundColor.reset();
        backgroundOpacity.setDefaultValue(80f).reset();
    }
    @Override public String getIcon() { return "audio_subtitles_hud.png"; }
    @Override public String getDescription() { return "Positions and colors Minecraft sound captions. Turn on subtitles in Sound Settings to see them in game."; }
    public void setAudibleEntries(List<SubtitleEntryAccessor> entries) { audible = entries; }
    @Override public void deactivate() { audible = List.of(); rows.clear(); }
    @Override public void tickHud(Minecraft client) {
        if (client.level == null || !client.options.showSubtitles().get()) deactivate();
    }

    @Override public Bounds measure(Minecraft client, boolean editing) {
        rows.clear();
        if (editing) {
            rows.add(new Caption(Component.literal("Gravel crunches"), textColor.getColor(), -1));
            rows.add(new Caption(Component.literal("Campfire crackles"), textColor.getColor(), 0));
            rows.add(new Caption(Component.literal("Oars splash"), textColor.getColor(), 1));
        } else {
            if (!client.options.showSubtitles().get() || audible.isEmpty()) return null;
            var listener = client.getSoundManager().getListenerTransform();
            long now = Util.getMillis();
            double lifetime = client.options.notificationDisplayTime().get() * 3000;
            for (SubtitleEntryAccessor entry : audible) {
                SubtitleSoundAccessor nearest = null;
                double distance = Double.POSITIVE_INFINITY;
                for (SubtitleSoundAccessor sound : entry.phaze$sounds()) {
                    double d = listener.position().distanceToSqr(sound.phaze$location());
                    if (d < distance && now - sound.phaze$time() < lifetime) {
                        nearest = sound;
                        distance = d;
                    }
                }
                if (nearest == null) continue;
                Vec3 direction = nearest.phaze$location().subtract(listener.position()).normalize();
                int arrow = direction.dot(listener.forward()) > .5 ? 0 : (int) Math.signum(direction.dot(listener.right()));
                double age = Math.clamp((now - nearest.phaze$time()) / lifetime, 0d, 1d);
                rows.add(new Caption(entry.phaze$caption(), fade(textColor.getColor(), age), arrow));
            }
        }
        int longest = 0;
        for (Caption row : rows) longest = Math.max(longest, client.font.width(row.label));
        width = longest + client.font.width("<  >") + 2;
        return rows.isEmpty() ? null : new Bounds(width, 9 * rows.size() + 1);
    }

    private static int fade(int rgb, double age) {
        double f = 1 - age * 180 / 255;
        int red = (int) ((rgb >> 16 & 255) * f), green = (int) ((rgb >> 8 & 255) * f), blue = (int) ((rgb & 255) * f);
        return 0xFF000000 | red << 16 | green << 8 | blue;
    }

    @Override public void paint(PhazeGraphics ctx, Minecraft client, boolean editing) {
        int y = rows.size() * 9 + 1;
        for (Caption row : rows) {
            y -= 9;
            if (row.arrow != 0) {
                String arrow = row.arrow > 0 ? ">" : "<";
                int x = row.arrow > 0 ? width - client.font.width(arrow) - 1 : 1;
                ctx.drawString(client.font, arrow, x, y, row.color, textShadow.isValue());
            }
            int left = (width - client.font.width(row.label)) / 2;
            ctx.drawString(client.font, row.label, left, y, row.color, textShadow.isValue());
        }
    }
}
