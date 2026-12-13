package vorga.phazeclient.test;

import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.level.material.FogType;
import vorga.phazeclient.api.system.colorcorrection.WorldColorCorrectionController;
import vorga.phazeclient.api.system.colorcorrection.WorldColorShaderHelper;
import vorga.phazeclient.implement.features.modules.other.ColorCorrection;
import vorga.phazeclient.implement.features.modules.other.CustomFog;
import vorga.phazeclient.implement.features.modules.other.Zoom;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class CameraWorldFogClientTest {
    private CameraWorldFogClientTest() {}

    public static void run(Minecraft mc) {
        check(mc.isSameThread() && mc.level != null && mc.player != null, "Requires client thread in world");
        Camera camera = new Camera();
        camera.setLevel(mc.level);
        camera.setEntity(mc.player);
        camera.tick();
        camera.tick();
        zoom(camera);
        worldColor();
        fog(mc, camera);
    }

    private static void zoom(Camera camera) {
        Zoom zoom = Zoom.getInstance();
        boolean enabled = zoom.state, active = Zoom.isZoomActive(), resume = zoom.isResumeZoom();
        float level = zoom.getCurrentZoomLevel(), duration = zoom.getZoomInDuration();
        String curve = zoom.getZoomInInterpolation();
        try {
            zoom.resumeZoom.setValue(false);
            zoom.setStateSilent(true);
            Zoom.setZoomActive(false);
            zoom.zoomInInterpolation.setSelected("Default");
            zoom.zoomInDuration.setValue(1F);
            CameraRenderState state = new CameraRenderState();
            camera.update(DeltaTracker.ONE);
            camera.extractRenderState(state, DeltaTracker.ONE);
            float world = camera.getFov(), hand = state.hudFov;
            Zoom.setZoomActive(true);
            zoom.setCurrentZoomLevel(4F);
            camera.update(DeltaTracker.ONE);
            camera.extractRenderState(state, DeltaTracker.ONE);
            near(world / camera.getFov(), 2.35F, "One default zoom step");
            near(hand / state.hudFov, 2.35F, "Matching hand zoom");
            zoom.zoomInDuration.setValue(0.1F);
            camera.update(DeltaTracker.ONE);
            near(world / camera.getFov(), 4F, "Long frame stays within zoom target");
        } finally {
            zoom.zoomInDuration.setValue(duration);
            zoom.zoomInInterpolation.setSelected(curve);
            Zoom.setZoomActive(active);
            zoom.setCurrentZoomLevel(level);
            zoom.resumeZoom.setValue(resume);
            zoom.setStateSilent(enabled);
        }
    }

    private static void worldColor() {
        ColorCorrection color = ColorCorrection.getInstance();
        boolean enabled = color.state;
        float brightness = color.getBrightness();
        try {
            color.setStateSilent(true);
            color.brightness.setValue(0.5F);
            check(color.isEnabled() && color.settings().size() == 8, "General and seven global sliders");
            for (var target : WorldColorCorrectionController.Target.values()) {
                check(WorldColorCorrectionController.applyToArgb(target, 0x803399CC) == 0x803399CC,
                        "Global correction must not tint twice for " + target);
            }
            var block = ByteBuffer.allocate(WorldColorShaderHelper.BLOCK_BYTES).order(ByteOrder.nativeOrder());
            WorldColorShaderHelper.putBlock(block);
            check(block.position() == 128, "World color std140 layout");
            for (int offset = 0; offset < 128; offset += 32) {
                near(block.getFloat(offset + 24), 0F, "Per-target shader correction disabled");
            }
        } finally {
            color.brightness.setValue(brightness);
            color.setStateSilent(enabled);
        }
    }

    private static void fog(Minecraft mc, Camera camera) {
        CustomFog fog = CustomFog.getInstance();
        boolean enabled = fog.state, sky = fog.isAffectSky(), previous = CustomFog.isSkyFogActive();
        float distance = fog.getDistance(), density = fog.getDensity();
        int view = mc.options.getEffectiveRenderDistance();
        // Iris retains the last fog buffer for the next shadow and horizon passes.
        // Use the live renderer so those passes never receive a closed test buffer.
        try {
            var field = mc.gameRenderer.getClass().getDeclaredField("fogRenderer");
            field.setAccessible(true);
            FogRenderer renderer = (FogRenderer) field.get(mc.gameRenderer);
            fog.setStateSilent(true);
            fog.distance.setValue(80F);
            fog.density.setValue(0.25F);
            fog.affectSky.setValue(true);
            FogData data = renderer.setupFog(camera, view, DeltaTracker.ONE, 0F, mc.level);
            if (camera.getFluidInCamera() != FogType.NONE || mc.player.hasEffect(net.minecraft.world.effect.MobEffects.BLINDNESS)
                    || mc.player.hasEffect(net.minecraft.world.effect.MobEffects.DARKNESS)) {
                check(!CustomFog.isSkyFogActive(), "Special fog preserved");
                return;
            }
            near(data.renderDistanceStart, 60F, "Cylinder start");
            near(data.renderDistanceEnd, 80F, "Cylinder end");
            near(data.skyEnd, 80F, "Sky end");
            near(data.cloudEnd, 80F, "Cloud end");
            check(CustomFog.isSkyFogActive() && data.environmentalStart == Float.MAX_VALUE, "Custom sky and cylinder");
            int rgb = fog.getResolvedRgb();
            near(data.color.x, (rgb >> 16 & 255) / 255F, "Fog red");
            near(data.color.y, (rgb >> 8 & 255) / 255F, "Fog green");
            near(data.color.z, (rgb & 255) / 255F, "Fog blue");
            near(data.color.w, 1F, "Opaque fog");
            boolean wasEnabled = !FogRenderer.toggleFog();
            if (!wasEnabled) FogRenderer.toggleFog();
            try {
                var empty = renderer.getBuffer(FogRenderer.FogMode.NONE).buffer();
                check(renderer.getBuffer(FogRenderer.FogMode.WORLD).buffer() != empty, "Custom world buffer");
                fog.affectSky.setValue(false);
                data = renderer.setupFog(camera, view, DeltaTracker.ONE, 0F, mc.level);
                check(!CustomFog.isSkyFogActive() && data.renderDistanceEnd == 80F, "Terrain only");
                fog.setStateSilent(false);
                renderer.setupFog(camera, view, DeltaTracker.ONE, 0F, mc.level);
                check(renderer.getBuffer(FogRenderer.FogMode.WORLD).buffer() == empty, "Vanilla toggle restored");
            } finally {
                if (wasEnabled) FogRenderer.toggleFog();
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        } finally {
            fog.distance.setValue(distance);
            fog.density.setValue(density);
            fog.affectSky.setValue(sky);
            fog.setStateSilent(enabled);
            CustomFog.setSkyFogActive(previous);
        }
    }

    private static void near(float actual, float expected, String message) {
        check(Math.abs(actual - expected) < 0.0001F, message + " expected " + expected + ", got " + actual);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
