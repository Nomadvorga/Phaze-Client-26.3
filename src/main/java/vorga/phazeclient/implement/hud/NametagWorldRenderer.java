package vorga.phazeclient.implement.hud;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.RenderPass;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.feature.phase.SimpleFeatureRenderPhase;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import vorga.phazeclient.api.system.gfx.PhazeCommand;
import vorga.phazeclient.api.system.gfx.PhazeGfx;
import vorga.phazeclient.api.system.shape.implement.Blur;
import vorga.phazeclient.implement.features.modules.hud.NametagHud;
import vorga.phazeclient.mixins.PreparedFrameAccessor;

/**
 * The {@link NametagHud} backdrop of nametags in the world.
 *
 * <p>A blurred backdrop samples the finished world, so it cannot be drawn among the level's features. It is
 * queued while the label is submitted and drawn after the level's passes, depth tested; the label's depth tested
 * text goes to {@link #LATE_TEXTS} and is drawn over it. The see-through copy of the label stays with vanilla.
 */
public final class NametagWorldRenderer {
    /** Texts drawn after their backdrops. Vanilla prepares them with the level's other features. */
    public static final SimpleFeatureRenderPhase LATE_TEXTS = new SimpleFeatureRenderPhase();

    private static final List<Backdrop> BACKDROPS = new ArrayList<>();
    private static boolean blurQueued;
    private static boolean lateTextsQueued;
    private static boolean nextTextIsLate;
    private static float labelDistance = Float.NaN;
    private static long lastBackgroundSettingsSignature = Long.MIN_VALUE;
    private static int lastBackgroundInputColor = Integer.MIN_VALUE;
    private static int lastBackgroundResolvedColor;

    /** @param blurOpacity zero for a plain tint */
    private record Backdrop(Matrix4f pose, float x, float y, float width, float height, float quality, int color,
                            boolean tint, float blurOpacity) {
    }

    private NametagWorldRenderer() {
    }

    public static void beginFrame() {
        BACKDROPS.clear();
        blurQueued = false;
        lateTextsQueued = false;
        nextTextIsLate = false;
    }

    /** The labels submitted until {@link #endEntity} belong to an entity this far from the camera. */
    public static void beginEntity(float distance) {
        labelDistance = distance;
    }

    public static void endEntity() {
        labelDistance = Float.NaN;
    }

    /**
     * The background color of one part of a label, for an enabled module. A backdrop the text cannot carry itself
     * is queued here; the part then has no background and {@link #takeLateText} tells that it is drawn late.
     *
     * @param x         the text's left edge; the text is centered on the pose's origin
     * @param twoPart   the label also has a see-through copy
     */
    public static int background(Matrix4f pose, float x, float y, Font.DisplayMode mode, boolean twoPart, int vanillaBackground) {
        NametagHud module = NametagHud.getInstance();
        int background = resolvedBackgroundColor(module, vanillaBackground);
        if (!module.background.isValue() || !RenderSystem.isRenderingLevel) {
            return background;
        }
        float blurRadius = module.backgroundBlurRadius.getValue();
        if (mode != Font.DisplayMode.NORMAL) {
            // With a blur, the see-through copy carries the tint that shows where the blur is hidden.
            return blurRadius > 0.0F ? background : 0;
        }
        if (blurRadius <= 0.0F) {
            return background;
        }

        // Half-pixel steps keep the sub-pixel drift of the label's interpolation out of the blur.
        float left = snapHalfPixel(x - 1.0F);
        float top = snapHalfPixel(y - 1.0F);
        float width = snapHalfPixel(Math.max(0.0F, -2.0F * x + 1.0F));
        float height = 10.0F;
        float distance = Float.isNaN(labelDistance)
                ? (float) Math.sqrt(Mth.lengthSquared(pose.m30(), pose.m31(), pose.m32()))
                : labelDistance;
        float distanceFactor = blurDistanceFactor(distance);
        if (width * height < 50.0F || distanceFactor <= 0.001F) {
            if (!twoPart) {
                BACKDROPS.add(new Backdrop(pose, left, top, width, height, 0.0F, background, true, 0.0F));
                nextTextIsLate = true;
            }
            return 0;
        }

        float quality = Mth.clamp(0.35F + blurRadius * 0.10F, 0.35F, 4.2F) * distanceFactor;
        float playerSpeed = Blur.INSTANCE.getPlayerSpeed(Minecraft.getInstance());
        if (playerSpeed > 20.0F) {
            quality *= Mth.clamp(20.0F / playerSpeed, 0.3F, 1.0F);
        }
        BACKDROPS.add(new Backdrop(pose, left, top, width, height, quality, background, !twoPart, distanceFactor));
        blurQueued = true;
        nextTextIsLate = true;
        return 0;
    }

    /** Whether the text part whose background was just resolved is drawn late; asked once per part. */
    public static boolean takeLateText() {
        boolean late = nextTextIsLate;
        nextTextIsLate = false;
        lateTextsQueued |= late;
        return late;
    }

    /** Takes the world image the backdrops blur: call when the level is drawn but its see-through labels are not. */
    public static void capture() {
        if (blurQueued) {
            Blur.INSTANCE.prepareWorldRectInput();
        }
    }

    /** Draws the queued backdrops and late texts; the level's model-view and projection must still be current. */
    public static void draw(FeatureRenderDispatcher.PreparedFrame frame) {
        if (!BACKDROPS.isEmpty()) {
            if (PhazeGfx.isRecording()) {
                submitBackdrops();
            } else {
                // Drawn at once, each backdrop would be a render pass of its own.
                List<PhazeCommand> commands = new ArrayList<>(BACKDROPS.size() * 2);
                PhazeGfx.record(commands);
                try {
                    submitBackdrops();
                } finally {
                    PhazeGfx.record(null);
                }
                PhazeGfx.run(commands, PhazeGfx.mainTarget());
            }
        }
        BACKDROPS.clear();
        blurQueued = false;
        if (!lateTextsQueued) {
            return;
        }
        lateTextsQueued = false;

        PreparedFrameAccessor access = (PreparedFrameAccessor) frame;
        RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "Phaze nametags",
                main.getColorTextureView(), Optional.empty(), main.getDepthTextureView(), OptionalDouble.empty())) {
            RenderSystem.bindDefaultUniforms(pass);
            access.phaze$executePhase(LATE_TEXTS, access.phaze$getContext(), pass);
        }
    }

    private static void submitBackdrops() {
        for (int i = 0, size = BACKDROPS.size(); i < size; i++) {
            Backdrop backdrop = BACKDROPS.get(i);
            if (backdrop.blurOpacity > 0.0F) {
                Blur.INSTANCE.renderWorldRect(backdrop.pose, backdrop.x, backdrop.y, backdrop.width, backdrop.height,
                        backdrop.quality, backdrop.color, backdrop.tint, backdrop.blurOpacity);
            } else {
                Blur.INSTANCE.renderWorldTint(backdrop.pose, backdrop.x, backdrop.y, backdrop.width, backdrop.height,
                        backdrop.color);
            }
        }
    }

    private static int resolvedBackgroundColor(NametagHud module, int vanillaBackground) {
        if (!module.background.isValue()) {
            return 0;
        }
        long settingsSignature = backgroundSettingsSignature(module);
        if (settingsSignature == lastBackgroundSettingsSignature && vanillaBackground == lastBackgroundInputColor) {
            return lastBackgroundResolvedColor;
        }
        int resolved = module.getResolvedBackgroundColor(Minecraft.getInstance());
        lastBackgroundSettingsSignature = settingsSignature;
        lastBackgroundInputColor = vanillaBackground;
        lastBackgroundResolvedColor = resolved;
        return resolved;
    }

    private static long backgroundSettingsSignature(NametagHud module) {
        long h = 0x9E3779B97F4A7C15L;
        h = (h * 0x100000001B3L) ^ (module.background.isValue() ? 1 : 0);
        String preset = module.backgroundPreset.getSelected();
        h = (h * 0x100000001B3L) ^ (preset == null ? 0 : preset.hashCode());
        h = (h * 0x100000001B3L) ^ Math.round(module.colorBrightness.getValue() * 100.0F);
        h = (h * 0x100000001B3L) ^ Math.round(module.backgroundOpacity.getValue() * 100.0F);
        return h;
    }

    private static float blurDistanceFactor(float distance) {
        if (distance <= 24.0F) {
            return 1.0F;
        }
        if (distance >= 30.0F) {
            return 0.0F;
        }
        float t = Mth.clamp((distance - 24.0F) / 6.0F, 0.0F, 1.0F);
        return 1.0F - t * t * (3.0F - 2.0F * t);
    }

    private static float snapHalfPixel(float value) {
        return Math.round(value * 2.0F) * 0.5F;
    }
}
