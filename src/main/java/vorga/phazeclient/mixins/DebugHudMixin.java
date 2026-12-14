package vorga.phazeclient.mixins;

import org.spongepowered.asm.mixin.Mixin;
import vorga.phazeclient.implement.features.modules.other.BetterF3;
import vorga.phazeclient.implement.features.modules.other.BetterF3Renderer;
import vorga.phazeclient.implement.features.modules.other.FakeFps;
import vorga.phazeclient.implement.features.modules.other.StreamerMode;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.gui.components.DebugScreenOverlay;

/**
 * Consolidated {@link DebugScreenOverlay} mixin: BetterF3 layout replacement,
 * StreamerMode coord masking, FakeFps line rewrite, all applied where the
 * overlay draws its two text columns.
 */
@Mixin(DebugScreenOverlay.class)
public abstract class DebugHudMixin {

    /** Coord-line prefixes for StreamerMode mask. F3 is not
     *  localised so prefix-match against literal English labels is
     *  stable across language switches. */
    private static final String[] PHAZE_COORD_PREFIXES = {
            "XYZ:",
            "Block:",
            "Chunk:"
    };

    /** Regex for the leading {@code "<n> fps"} prefix that FakeFps
     *  rewrites. Compiled once at class init. */
    private static final Pattern PHAZE_FPS_PREFIX = Pattern.compile("^\\d+\\s*fps");

    /**
     * Both text columns pass through here. BetterF3 replaces them, vanilla keeps rendering the F3+1/2/3
     * charts; otherwise StreamerMode masks the coordinate lines and FakeFps rewrites the fps line.
     */
    @WrapMethod(method = "extractLines")
    private void phaze$debugText(GuiGraphicsExtractor context, List<String> lines, boolean alignLeft, int scaledScreenWidth,
                                 Operation<Void> original) {
        BetterF3 module = BetterF3.getInstance();
        // Pinned vanilla entries also call extractLines while F3 is closed.
        if (module != null && module.isEnabled() && Minecraft.getInstance().debugEntries.isOverlayVisible()) {
            if (alignLeft) BetterF3Renderer.render(PhazeGraphics.of(context));
            return;
        }
        original.call(context, phaze$rewriteFpsLine(phaze$maskCoordinates(lines)), alignLeft, scaledScreenWidth);
    }

    private static List<String> phaze$maskCoordinates(List<String> original) {
        StreamerMode streamer = StreamerMode.getInstance();
        if (streamer == null || !streamer.isHideCoordinatesEnabled() || original == null || original.isEmpty()) {
            return original;
        }
        List<String> masked = new ArrayList<>(original.size());
        for (String line : original) {
            masked.add(phaze$maskLine(line));
        }
        return masked;
    }

    private static List<String> phaze$rewriteFpsLine(List<String> original) {
        FakeFps module = FakeFps.getInstance();
        if (module == null || !module.isEnabled() || original == null || original.isEmpty()) {
            return original;
        }
        // Defensive copy so we never mutate vanilla's list.
        List<String> patched = new ArrayList<>(original);
        for (int i = 0; i < patched.size(); i++) {
            String line = patched.get(i);
            if (line == null) continue;
            Matcher m = PHAZE_FPS_PREFIX.matcher(line);
            if (m.find()) {
                int fake = module.getFakeFps();
                patched.set(i, fake + " fps" + line.substring(m.end()));
                break;
            }
        }
        return patched;
    }

    private static String phaze$maskLine(String line) {
        if (line == null || line.isEmpty()) {
            return line;
        }
        String probe = line.startsWith(" ") ? line.stripLeading() : line;
        for (String prefix : PHAZE_COORD_PREFIXES) {
            if (probe.startsWith(prefix)) {
                int colon = line.indexOf(':');
                return colon >= 0 ? line.substring(0, colon + 1) + " hidden" : "hidden";
            }
        }
        return line;
    }
}
