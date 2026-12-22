package vorga.phazeclient.api.system.motionblur;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import vorga.phazeclient.api.system.gfx.PhazePipelines;
import vorga.phazeclient.implement.features.modules.other.MotionBlur;

public class Shader {
    private final MotionBlur config;
    private final PostEffectShader motionBlurShader;

    private static final float FPS_SMOOTHING = 0.1f;
    private static final float TIER_GUARD = 0.06f;

    private long lastNano = System.nanoTime();
    private float currentBlur = 0.0f;
    private float currentFPS = 0.0f;
    private int sampleTier = -1;
    private int staticFrames = 0;
    private static final int STATIC_FRAMES_TO_SKIP = 8;

    private final float[] params = new float[78];

    private final Matrix4f tempPrevModelView = new Matrix4f();
    private final Matrix4f tempPrevProjection = new Matrix4f();
    private final Matrix4f tempProjInverse = new Matrix4f();
    private final Matrix4f tempMvInverse = new Matrix4f();

    public Shader(MotionBlur config) {
        this.config = config;
        motionBlurShader = new PostEffectShader(PhazePipelines.MOTION_BLUR, true);
    }

    public void applyMotionBlurBeforeHands() {
        long now = System.nanoTime();
        float deltaTime = (now - lastNano) / 1_000_000_000.0f;
        lastNano = now;

        if (deltaTime > 0 && deltaTime < 1.0f) {
            float instantFps = 1.0f / deltaTime;
            currentFPS = currentFPS <= 0.0f
                    ? instantFps
                    : currentFPS + (instantFps - currentFPS) * FPS_SMOOTHING;
        } else {
            currentFPS = 0.0f;
        }

        if (config.getStrength() == 0 || !config.isEnabled()) {
            return;
        }

        if (staticFrames >= STATIC_FRAMES_TO_SKIP) {
            return;
        }
        applyMotionBlur();
    }

    private void applyMotionBlur() {
        Minecraft client = Minecraft.getInstance();
        MonitorInfoProvider.updateDisplayInfo();
        int displayRefreshRate = MonitorInfoProvider.getRefreshRate();
        float baseStrength = config.getStrength();
        float scaledStrength = baseStrength;
        if (config.isUseRRC()) {
            float fpsOverRefresh = (displayRefreshRate > 0) ? currentFPS / displayRefreshRate : 1.0f;
            if (fpsOverRefresh < 1.0f) fpsOverRefresh = 1.0f;
            scaledStrength = baseStrength * fpsOverRefresh;
        }
        currentBlur = scaledStrength;

        int sampleAmount = getSampleAmountForFPS(currentFPS);
        RenderTarget main = client.gameRenderer.mainRenderTarget();

        params[67] = scaledStrength;
        params[71] = 1.0f / sampleAmount;
        params[72] = main.width;
        params[73] = main.height;
        params[74] = config.getHandDepthThreshold();
        params[75] = Float.intBitsToFloat(sampleAmount);
        params[76] = Float.intBitsToFloat(sampleAmount / 2);
        params[77] = Float.intBitsToFloat(1);

        motionBlurShader.render(params);
    }

    private int getSampleAmountForFPS(float fps) {
        int quality = config.getQuality();

        int baseSamples = switch (quality) {
            case 0 -> 8;
            case 1 -> 12;
            case 2 -> 16;
            case 3 -> 24;
            default -> 12;
        };

        sampleTier = resolveSampleTier(fps);

        return switch (sampleTier) {
            case 0 -> Math.max(6, baseSamples / 2);
            case 1 -> Math.max(8, (int) (baseSamples * 0.75f));
            case 3 -> (int) (baseSamples * 1.25f);
            default -> baseSamples;
        };
    }

    private int resolveSampleTier(float fps) {
        if (sampleTier < 0) {
            return fps < 30.0f ? 0 : fps < 60.0f ? 1 : fps > 144.0f ? 3 : 2;
        }
        if (sampleTier > 0 && fps < tierLowerBound(sampleTier) * (1.0f - TIER_GUARD)) {
            return sampleTier - 1;
        }
        if (sampleTier < 3 && fps > tierUpperBound(sampleTier) * (1.0f + TIER_GUARD)) {
            return sampleTier + 1;
        }
        return sampleTier;
    }

    private static float tierLowerBound(int tier) {
        return switch (tier) {
            case 1 -> 30.0f;
            case 2 -> 60.0f;
            case 3 -> 144.0f;
            default -> 0.0f;
        };
    }

    private static float tierUpperBound(int tier) {
        return switch (tier) {
            case 0 -> 30.0f;
            case 1 -> 60.0f;
            case 2 -> 144.0f;
            default -> Float.MAX_VALUE;
        };
    }

    public void setFrameMotionBlur(Matrix4f modelView, Matrix4f prevModelView,
                                   Matrix4f projection, Matrix4f prevProjection,
                                   Vector3f cameraPos, Vector3f prevCameraPos) {
        boolean unchanged = modelView.equals(prevModelView)
                && projection.equals(prevProjection)
                && cameraPos.equals(prevCameraPos);
        staticFrames = unchanged ? Math.min(staticFrames + 1, STATIC_FRAMES_TO_SKIP) : 0;

        tempMvInverse.set(modelView).invert().get(params, 0);
        tempProjInverse.set(projection).invert().get(params, 16);
        tempPrevModelView.set(prevModelView).get(params, 32);
        tempPrevProjection.set(prevProjection).get(params, 48);
        params[64] = cameraPos.x;
        params[65] = cameraPos.y;
        params[66] = cameraPos.z;
        params[68] = prevCameraPos.x;
        params[69] = prevCameraPos.y;
        params[70] = prevCameraPos.z;
    }

    public void updateBlurStrength(float strength) {
        currentBlur = strength;
    }

    public void reload() {
        motionBlurShader.reload();
        currentBlur = Float.NaN;
    }
}
