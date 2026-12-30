package vorga.phazeclient.integration.render;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import vorga.phazeclient.base.util.PhazeBadgeUtil;
import java.util.Optional;

/** GUI badge slots become actual native bitmap glyphs only in world labels. */
public final class WorldNametagText {
    private WorldNametagText() {}
    public static Component glyphs(Component text) {
        if (text == null || !PhazeBadgeUtil.hasBadge(text)) return text;
        MutableComponent result = Component.empty();
        text.visit((style, part) -> {
            if (PhazeBadgeUtil.BADGE_FONT.equals(style.getFont())) {
                part = part.replace('\uE000', '\uE002').replace('\uE001', '\uE003');
                style = style.withoutShadow();
            }
            result.append(Component.literal(part).setStyle(style));
            return Optional.empty();
        }, Style.EMPTY);
        return result;
    }
}
