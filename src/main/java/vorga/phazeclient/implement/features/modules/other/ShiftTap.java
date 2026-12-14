package vorga.phazeclient.implement.features.modules.other;

import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.ModuleCategory;
import vorga.phazeclient.api.feature.module.setting.implement.*;
import vorga.phazeclient.base.util.ServerUtil;

public final class ShiftTap extends Module {
    private static final ShiftTap INSTANCE = new ShiftTap();
    private static final int MIN_DURATION = 10;
    private static final int MAX_DURATION = 200;

    // Settings
    public final SectionSetting generalSection = new SectionSetting("General");
    public final ValueSetting sneakDuration = new ValueSetting("Sneak Duration", "Duration of sneak in milliseconds")
            .range(MIN_DURATION, MAX_DURATION)
            .setValue(50);

    private int remainingSamples;
    private int playerId;

    private ShiftTap() {
        super("shifttap", "Shift Tap", ModuleCategory.UTILITIES);
        
        sneakDuration.setFullWidth(true);
        setup(generalSection, sneakDuration);
    }

    public static ShiftTap getInstance() {
        return INSTANCE;
    }

    @Override
    public String getDescription() {
        return "Automatically taps shift for short duration";
    }

    @Override
    public String getIcon() {
        return "shifttap.png";
    }

    @Override
    public float getIconSize() {
        return 21.0F;
    }

    @Override
    public boolean isServerAllowed() {
        return ServerUtil.isShiftTapSupported();
    }

    public void triggerShiftTap() {
        var player = Minecraft.getInstance().player;
        if (!isEnabled() || player == null || player.isSpectator() || !isServerAllowed()) return;
        // Movement is sampled every 50 ms. Even a 10 ms tap must reach one sample.
        remainingSamples = Math.ceilDiv(sneakDuration.getInt(), 50);
        playerId = player.getId();
    }

    public boolean sampleSneak() {
        if (remainingSamples == 0) return false;
        var player = Minecraft.getInstance().player;
        if (player == null || playerId != player.getId() || player.isSpectator() || !isEnabled() || !isServerAllowed()) {
            deactivate();
            return false;
        }
        remainingSamples--;
        return true;
    }

    @Override
    public void deactivate() {
        remainingSamples = 0;
    }
}
