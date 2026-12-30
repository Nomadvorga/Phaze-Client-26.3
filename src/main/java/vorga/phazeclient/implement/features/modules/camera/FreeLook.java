package vorga.phazeclient.implement.features.modules.camera;

import vorga.phazeclient.api.feature.module.ConnectionScoped;
import net.minecraft.client.Minecraft;
import net.minecraft.client.CameraType;
import net.minecraft.util.Mth;
import vorga.phazeclient.base.util.input.KeyCodes;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.ModuleCategory;
import vorga.phazeclient.api.feature.module.setting.implement.*;

public final class FreeLook extends Module implements ConnectionScoped.Input {
    private static final FreeLook INSTANCE = new FreeLook();

    public final SectionSetting generalSection = new SectionSetting("General");
    public final BindSetting keybind = new BindSetting("Keybind", "Key to activate freelook");
    public final BooleanSetting hold = new BooleanSetting("Hold", "Hold the key to keep freelook active. When off, the key toggles freelook on/off.")
            .setValue(false);

    private boolean active = false;
    private net.minecraft.client.player.LocalPlayer owner;
    private float anchorYaw;
    private float anchorPitch;
    private float lookYaw;
    private float lookPitch;
    private float prevLookYaw;
    private float prevLookPitch;
    private CameraType originalPerspective = CameraType.FIRST_PERSON;

    private FreeLook() {
        super("freelook", "Free Look", ModuleCategory.UTILITIES);

        keybind.setFullWidth(true);
        hold.setFullWidth(true);
        hold.onChange(enabled -> {
            if (enabled && active) deactivate();
        });
        setup(generalSection, keybind, hold);
    }

    public static FreeLook getInstance() {
        return INSTANCE;
    }

    @Override
    public String getDescription() {
        return "Look around without moving your player";
    }

    @Override
    public String getIcon() {
        return "freelook.png";
    }

    @Override
    public float getIconSize() {
        return 21.0F;
    }

    @Override
    public boolean isCanBind() {
        return false;
    }

    public void tick() {
        Minecraft mc = Minecraft.getInstance();

        if (!active) {
            return;
        }

        if (!isEnabled() || mc.player != owner || !mc.isWindowActive()) {
            deactivate();
            return;
        }

        mc.player.setYRot(anchorYaw);
        mc.player.setXRot(anchorPitch);
    }

    public boolean onMouseLook(double cursorDeltaX, double cursorDeltaY) {
        Minecraft mc = Minecraft.getInstance();

        if (!active || mc.player == null) {
            return false;
        }

        double yawDelta = cursorDeltaX * 0.15D;
        double pitchDelta = cursorDeltaY * 0.15D;

        prevLookYaw = lookYaw;
        prevLookPitch = lookPitch;
        lookYaw += (float) yawDelta;
        lookPitch = Mth.clamp(lookPitch + (float) pitchDelta, -90.0f, 90.0f);
        return true;
    }

    public void activate() {
        Minecraft mc = Minecraft.getInstance();

        if (!isEnabled() || active || mc.player == null || mc.gui.screen() != null) {
            return;
        }

        owner = mc.player;
        anchorYaw = mc.player.getYRot();
        anchorPitch = mc.player.getXRot();
        lookYaw = anchorYaw;
        lookPitch = anchorPitch;
        prevLookYaw = lookYaw;
        prevLookPitch = lookPitch;
        originalPerspective = mc.options.getCameraType();
        mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        active = true;
    }

    public void deactivate() {
        Minecraft mc = Minecraft.getInstance();

        if (!active) {
            return;
        }

        if (mc.player == owner && owner != null) {
            mc.player.setYRot(anchorYaw);
            mc.player.setXRot(anchorPitch);
        }

        mc.options.setCameraType(originalPerspective);
        owner = null;
        active = false;
    }

    public float getCameraYaw(float tickDelta) {
        return Mth.rotLerp(tickDelta, prevLookYaw, lookYaw);
    }

    public float getCameraPitch(float tickDelta) {
        return Mth.lerp(tickDelta, prevLookPitch, lookPitch);
    }

    public boolean isActive() {
        return active && Minecraft.getInstance().player == owner;
    }

    public void onBindStateChanged(int code, int action) {

        if (code == KeyCodes.KEY_F5 && action == KeyCodes.PRESS && active) {
            deactivate();
            return;
        }

        if (code < 0 || code != keybind.getKey()) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getWindow() != null) {
            long handle = mc.getWindow().handle();
            if (action == KeyCodes.PRESS && (!mc.isWindowActive() || (com.mojang.blaze3d.platform.InputConstants.isKeyDown(KeyCodes.KEY_F3) ? KeyCodes.PRESS : KeyCodes.RELEASE) == KeyCodes.PRESS)) {
                return;
            }
        }

        if (hold.isValue()) {

            if (action == 1) {
                activate();
            } else if (action == 0) {
                deactivate();
            }
        } else {

            if (action == 1) {
                if (active) {
                    deactivate();
                } else {
                    activate();
                }
            }
        }
    }

    protected void onDisable() {
        deactivate();
    }

    @Override
    public void resetConnectionState() {
        deactivate();
    }
}
