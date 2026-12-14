package vorga.phazeclient.implement.features.modules.other;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import vorga.phazeclient.base.util.input.KeyCodes;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.ModuleCategory;
import vorga.phazeclient.api.feature.module.setting.implement.*;

public final class FreeLook extends Module {
    private static final FreeLook INSTANCE = new FreeLook();

    // Settings
    public final SectionSetting generalSection = new SectionSetting("General");
    public final BindSetting keybind = new BindSetting("Keybind", "Key to activate freelook");
    public final BooleanSetting hold = new BooleanSetting("Hold", "Hold the key to keep freelook active. When off, the key toggles freelook on/off.")
            .setValue(false);

    // Runtime state
    private boolean active = false;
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
            // Toggle mode may have already consumed the key release.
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

        if (!isEnabled() || mc.player == null) {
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

        // The mixin captures these locals AFTER vanilla has applied
        // sensitivity scaling, optional Smooth Camera smoothing, and
        // our own Cinematic Zoom hook. They're already the per-frame
        // yaw/pitch step in degrees vanilla would have fed into
        // {@code changeLookDirection}, so we just read them as-is.
        // Re-applying the sensitivity ramp here would double-scale
        // the mouse and produce a snappier-than-normal feel that the
        // user reported as "Smooth/Cinematic camera doesn't work
        // under freelook".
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

        if (mc.player != null) {
            mc.player.setYRot(anchorYaw);
            mc.player.setXRot(anchorPitch);
        }

        mc.options.setCameraType(originalPerspective);
        active = false;
    }

    public float getCameraYaw(float tickDelta) {
        return Mth.rotLerp(tickDelta, prevLookYaw, lookYaw);
    }

    public float getCameraPitch(float tickDelta) {
        return Mth.lerp(tickDelta, prevLookPitch, lookPitch);
    }

    public boolean isActive() {
        return active;
    }

    public void onBindStateChanged(int code, int action) {
        // F5 always overrides freelook: if the user is mid-freelook
        // and presses Perspective, we deactivate so the next F5 press
        // cycles vanilla perspectives normally and the player can
        // turn their head with the mouse again. Without this,
        // pressing F5 inside freelook leaves us anchoring the player
        // yaw/pitch to the start angles and the user feels stuck.
        if (code == KeyCodes.KEY_F5 && action == KeyCodes.PRESS && active) {
            deactivate();
            return;
        }

        if (code != keybind.getKey()) {
            return;
        }

        // F3 + <key> combos are reserved for vanilla debug toggles
        // (F3+F4 = gamemode picker, F3+A = chunk reload, F3+G =
        // chunk borders, etc.). When the user has freelook bound
        // to one of those keys (most often F4) the bare F4 press
        // shouldn't activate freelook AND open the gamemode UI -
        // only the vanilla combo should fire. We detect the F3
        // hold via raw GLFW state because Minecraft's onKey
        // {@code modifiers} parameter only carries Shift/Ctrl/Alt/
        // Super flags, not arbitrary held keys.
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getWindow() != null) {
            if (KeyCodes.isKeyDown(KeyCodes.KEY_F3)) {
                return;
            }
        }

        if (hold.isValue()) {
            // Hold mode: PRESS activates, RELEASE deactivates
            if (action == 1) {
                activate();
            } else if (action == 0) {
                deactivate();
            }
        } else {
            // Toggle mode: each PRESS flips the state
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
}
