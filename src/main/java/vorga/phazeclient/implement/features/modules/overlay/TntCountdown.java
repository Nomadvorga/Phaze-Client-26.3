package vorga.phazeclient.implement.features.modules.overlay;

import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import vorga.phazeclient.api.system.render.OverlayVertexConsumers;
import net.minecraft.client.renderer.entity.state.TntRenderState;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.ModuleCategory;
import vorga.phazeclient.api.feature.module.setting.implement.BooleanSetting;
import vorga.phazeclient.api.feature.module.setting.implement.ColorSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SelectSetting;
import vorga.phazeclient.api.feature.module.setting.implement.ValueSetting;
import vorga.phazeclient.api.system.render.IrisCompat;
import vorga.phazeclient.api.system.render.WorldOverlayRenderer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class TntCountdown extends Module {
    private static final TntCountdown INSTANCE = new TntCountdown();
    // Render thread only. No entity, world, renderer or camera survives the extraction pass.
    private static final List<TimerSnapshot> SNAPSHOTS = new ArrayList<>();
    private static final int MAX_RETAINED = 512;
    private static final PoseStack BILLBOARD = new PoseStack();
    private static final Vec3 DEFAULT_LABEL = new Vec3(0.0, 1.0, 0.0);
    private static int pendingCount;
    private static long frame;
    private static final int BACKGROUND_COLOR = 0x90000000;
    private static final float LABEL_LIFT = 0.5f;

    public final BooleanSetting showText = new BooleanSetting("Show Text", "Show the countdown above primed TNT").setValue(true);
    public final BooleanSetting showBackground = new BooleanSetting("Text Background", "Show a dark background behind the countdown").setValue(true);
    public final SelectSetting timeFormat = new SelectSetting("Time Format", "Countdown format")
            .value("0.0s", "0.00s", "Ticks").selected("0.00s");
    public final BooleanSetting dynamicColor = new BooleanSetting("Dynamic Color", "Shift green -> yellow -> red as fuse runs down").setValue(true);
    public final ColorSetting staticColor = new ColorSetting("Color", "Custom countdown text color").value(0xFFFF3333)
            .visible(() -> !dynamicColor.isValue());
    public final ValueSetting scale = new ValueSetting("Scale", "Size of the countdown tag").range(0.5f, 2.5f).step(0.1f).setValue(1.0f);

    private TntCountdown() {
        super("tnt_countdown", "TNT Countdown", ModuleCategory.OTHER);
        setup(showText, showBackground, timeFormat, dynamicColor, staticColor, scale);
    }

    public static TntCountdown getInstance() {
        return INSTANCE;
    }

    public String getDisplayText(float fuse) {
        return format().label(fuse).value;
    }

    private TimerFormat format() {
        return switch (timeFormat.getSelected()) {
            case "0.0s" -> TimerFormat.TENTHS;
            case "Ticks" -> TimerFormat.TICKS;
            default -> TimerFormat.HUNDREDTHS;
        };
    }

    public int getDisplayColor(float fuse) {
        if (!dynamicColor.isValue()) return staticColor.getColor();
        if (fuse > 40.0f) return 0xFF00FF88;
        if (fuse > 20.0f) return 0xFFFFAA00;
        return 0xFFFF2222;
    }

    @Override
    public boolean isEnabledByDefault() {
        return true;
    }

    @Override
    public String getDescription() {
        return "Display billboard detonation timer above primed TNT entities";
    }

    @Override
    public String getIcon() {
        return "tnt_countdown.png";
    }

    public static void beginOverlayFrame() {
        if (!IrisCompat.isShadowPass()) resetTimers();
    }

    private static void resetTimers() {
        pendingCount = 0;
        if (SNAPSHOTS.size() > MAX_RETAINED) SNAPSHOTS.subList(MAX_RETAINED, SNAPSHOTS.size()).clear();
    }

    public static void captureTimer(TntRenderState state) {
        TntCountdown module = getInstance();
        if (state == null || !module.showText.isValue() || !module.isEnabled() || IrisCompat.isShadowPass()) return;
        if (pendingCount == SNAPSHOTS.size()) SNAPSHOTS.add(new TimerSnapshot());
        TimerSnapshot timer = SNAPSHOTS.get(pendingCount++);
        timer.fuse = state.fuseRemainingInTicks;
        timer.x = state.x;
        timer.y = state.y;
        timer.z = state.z;
        timer.labelPosition = state.nameTagAttachment == null ? DEFAULT_LABEL : state.nameTagAttachment;
        timer.light = state.lightCoords;
    }

    public static void renderCapturedTimers(Vec3 cameraPosition, Quaternionf cameraRotation) {
        // A nested shadow pass must leave the main camera's queue intact.
        if (pendingCount == 0 || IrisCompat.isShadowPass()) return;
        try {
            if (!WorldOverlayRenderer.isRecording() || cameraPosition == null || cameraRotation == null) return;
            Minecraft client = Minecraft.getInstance();
            TntCountdown module = getInstance();
            if (client == null || client.font == null || !module.showText.isValue() || !module.isEnabled()) return;

            TimerFormat format = module.format();
            frame++;
            for (int i = 0; i < pendingCount; i++) {
                TimerSnapshot timer = SNAPSHOTS.get(i);
                renderTimer(timer, cameraPosition, cameraRotation, module, client.font, format.label(timer.fuse));
            }
        } finally {
            resetTimers();
        }
    }

    private static void renderTimer(TimerSnapshot timer, Vec3 cameraPosition, Quaternionf cameraRotation,
                                    TntCountdown module, Font textRenderer, TimerLabel labelText) {
        float textX = -labelText.width(textRenderer) / 2.0f;
        int color = module.getDisplayColor(timer.fuse);
        Vec3 label = timer.labelPosition;
        PoseStack matrices = BILLBOARD;
        matrices.pushPose();
        try {
            matrices.translate(timer.x - cameraPosition.x, timer.y - cameraPosition.y, timer.z - cameraPosition.z);
            matrices.translate(label.x, label.y + LABEL_LIFT, label.z);
            matrices.rotate(cameraRotation);
            float scale = 0.025f * module.scale.getValue();
            matrices.scale(scale, -scale, scale);

            if (module.showBackground.isValue()) {
                drawBackground(matrices, textX - 1.0f, -textX + 1.0f,
                        -1.0f, textRenderer.lineHeight + 1.0f, BACKGROUND_COLOR);
            }

            OverlayVertexConsumers consumers = WorldOverlayRenderer.CONSUMERS;
            WorldOverlayRenderer.text(textRenderer, labelText.text, textX, 0.0f, color, false,
                    matrices.last().pose(), timer.light, false);
        } finally {
            matrices.popPose();
        }
    }

    private static void drawBackground(PoseStack matrices, float left, float right, float top, float bottom, int color) {
        BufferBuilder buffer = WorldOverlayRenderer.buffer(PrimitiveTopology.QUADS,
                DefaultVertexFormat.POSITION_COLOR, 1.0f, false);
        Matrix4f matrix = matrices.last().pose();
        buffer.addVertex(matrix, left, top, 0.0f).setColor(color);
        buffer.addVertex(matrix, left, bottom, 0.0f).setColor(color);
        buffer.addVertex(matrix, right, bottom, 0.0f).setColor(color);
        buffer.addVertex(matrix, right, top, 0.0f).setColor(color);
    }

    private static final class TimerSnapshot {
        float fuse;
        double x, y, z;
        Vec3 labelPosition;
        int light;
    }

    private enum TimerFormat {
        TICKS(1, 200, "%.0f"), TENTHS(10, 100, "%.1fs"), HUNDREDTHS(100, 1000, "%.2fs");

        private final int units;
        private final TimerLabel[] labels;
        private final String pattern;

        TimerFormat(int units, int max, String pattern) {
            this.units = units;
            this.labels = new TimerLabel[max + 1]; // Common fuses up to ten seconds.
            this.pattern = pattern;
        }

        TimerLabel label(float fuse) {
            float value = this == TICKS ? fuse : Math.max(0.0f, fuse / 20.0f);
            // Widen before scaling to preserve Formatter rounding at e.g. 0.005f.
            double scaled = (double) value * units;
            if (Float.floatToRawIntBits(value) < 0 || !(scaled <= labels.length - 1)) {
                return new TimerLabel(String.format(Locale.ROOT, pattern, value));
            }
            int index = (int) Math.round(scaled);
            TimerLabel label = labels[index];
            if (label == null) labels[index] = label = new TimerLabel(String.format(Locale.ROOT, pattern, value));
            return label;
        }
    }

    private static final class TimerLabel {
        final String value;
        final Component text;
        private long measuredFrame = -1;
        private int width;

        TimerLabel(String value) {
            this.value = value;
            text = Component.literal(value);
        }

        int width(Font renderer) {
            // Font packs may change even when the Font instance does not.
            if (measuredFrame != frame) {
                width = renderer.width(text);
                measuredFrame = frame;
            }
            return width;
        }
    }
}
