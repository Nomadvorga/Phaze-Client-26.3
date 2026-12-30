package vorga.phazeclient.base.util.math;
import lombok.experimental.UtilityClass;
import net.minecraft.client.Minecraft;
import net.minecraft.client.DeltaTracker;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3x2fStack;
import org.joml.Vector3d;
import vorga.phazeclient.api.system.draw.PhazeAlpha;
import static net.minecraft.util.Mth.lerp;
@UtilityClass
public class MathUtil {
    public double PI2 = Math.PI * 2;
    public boolean isHovered(double mouseX, double mouseY, double x, double y, double width, double height) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
    }
    public Vec3 closestPointToBox(AABB box) {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.player == null || client.getDeltaTracker() == null) {
            return box.getCenter();
        }
        Vec3 eye = client.player.getEyePosition(client.getDeltaTracker().getGameTimeDeltaPartialTick(true));
        return new Vec3(Math.min(Math.max(eye.x, box.minX), box.maxX), Math.min(Math.max(eye.y, box.minY), box.maxY), Math.min(Math.max(eye.z, box.minZ), box.maxZ));
    }
    public void scale(Matrix3x2fStack stack, float x, float y, float scale, Runnable data) {
        if (scale != 1) {
            float scale2 = 0.5F + scale / 2;
            stack.pushMatrix();
            stack.translate(x, y);
            stack.scale(scale2, scale2);
            stack.translate(-x, -y);
            setAlpha(scale, data);
            stack.popMatrix();
        } else {
            data.run();
        }
    }
    public void scale(Matrix3x2fStack stack, float x, float y, float scaleX, float scaleY, Runnable data) {
        float sumScale = scaleX * scaleY;
        if (sumScale != 1) {
            stack.pushMatrix();
            stack.translate(x, y);
            stack.scale(scaleX, scaleY);
            stack.translate(-x, -y);
            setAlpha(sumScale, data);
            stack.popMatrix();
        } else {
            data.run();
        }
    }
    public void scale(PoseStack stack, float x, float y, float scale, Runnable data) {
        if (scale != 1) {
            float scale2 = 0.5F + scale / 2;
            stack.pushPose();
            stack.translate(x, y, 0);
            stack.scale(scale2, scale2, 1);
            stack.translate(-x, -y, 0);
            setAlpha(scale, data);
            stack.popPose();
        } else {
            data.run();
        }
    }
    public void scale(PoseStack stack, float x, float y, float scaleX, float scaleY, Runnable data) {
        float sumScale = scaleX * scaleY;
        if (sumScale != 1) {
            stack.pushPose();
            stack.translate(x, y, 0);
            stack.scale(scaleX, scaleY, 1);
            stack.translate(-x, -y, 0);
            setAlpha(sumScale, data);
            stack.popPose();
        } else {
            data.run();
        }
    }
    public float blinking(double speed, float f) {
        vorga.phazeclient.api.system.animation.FrameRepaint.now();
        float red = (float) (System.currentTimeMillis() % speed / (speed / f));
        if (red > f / 2) red = f - red;
        return red;
    }
    public float textScrolling(float textWidth) {
        int speed = (int) (textWidth * 75);
        vorga.phazeclient.api.system.animation.FrameRepaint.now();
        return (float) Mth.clamp((System.currentTimeMillis() % speed * Math.PI / speed), 0, 1) * textWidth;
    }
    public void setAlpha(float alpha, Runnable data) {
        setColor(1.0F, 1.0F, 1.0F, alpha, data);
    }
    public void setColor(float red, float green, float blue, float alpha, Runnable data) {
        PhazeAlpha.push(Mth.clamp(alpha, 0.0F, 1.0F));
        try {
            data.run();
        } finally {
            PhazeAlpha.pop();
        }
    }
    public double round(double num, double increment) {
        double rounded = Math.round(num / increment) * increment;
        return Math.round(rounded * 100.0) / 100.0;
    }
    public int floorNearestMulN(int x, int n) {
        return n * (int) Math.floor((double) x / (double) n);
    }
    public int getRed(int hex) {
        return hex >> 16 & 255;
    }
    public int getGreen(int hex) {
        return hex >> 8 & 255;
    }
    public int getBlue(int hex) {
        return hex & 255;
    }
    public int getAlpha(int hex) {
        return hex >> 24 & 255;
    }
    public int applyOpacity(int color, float opacity) {
        return ARGB.color((int) (getAlpha(color) * opacity / 255), getRed(color), getGreen(color), getBlue(color));
    }
    public Vec3 cosSin(int i, int size, double width) {
        int index = Math.min(i, size);
        float cos = (float) (Math.cos(index * MathUtil.PI2 / size) * width);
        float sin = (float) (-Math.sin(index * MathUtil.PI2 / size) * width);
        return new Vec3(cos, 0, sin);
    }
    public double absSinAnimation(double input) {
        return Math.abs(1 + Math.sin(input)) / 2;
    }
    public Vector3d interpolate(Vector3d prevPos, Vector3d pos) {
        return new Vector3d(interpolate(prevPos.x, pos.x), interpolate(prevPos.y, pos.y), interpolate(prevPos.z, pos.z));
    }
    public Vec3 interpolate(Vec3 prevPos, Vec3 pos) {
        return new Vec3(interpolate(prevPos.x, pos.x), interpolate(prevPos.y, pos.y), interpolate(prevPos.z, pos.z));
    }
    public Vec3 interpolate(Entity entity) {
        if (entity == null) return Vec3.ZERO;
        return new Vec3(interpolate(entity.xo, entity.getX()), interpolate(entity.yo, entity.getY()), interpolate(entity.zo, entity.getZ()));
    }
    public float interpolate(float prev, float orig) {
        DeltaTracker tickCounter = currentTickCounter();
        return tickCounter != null ? lerp(tickCounter.getGameTimeDeltaPartialTick(false), prev, orig) : orig;
    }
    public double interpolate(double prev, double orig) {
        DeltaTracker tickCounter = currentTickCounter();
        return tickCounter != null ? lerp(tickCounter.getGameTimeDeltaPartialTick(false), prev, orig) : orig;
    }
    public float interpolateSmooth(double smooth, float prev, float orig) {
        return (float) interpolateSmooth(smooth, (double) prev, (double) orig);
    }
    public double interpolateSmooth(double smooth, double prev, double orig) {
        DeltaTracker tickCounter = currentTickCounter();
        double value = tickCounter != null ? lerp(tickCounter.getRealtimeDeltaTicks() / smooth, prev, orig) : orig;
        if (Math.abs(value - orig) > 0.02) vorga.phazeclient.api.system.animation.FrameRepaint.now();
        return value;
    }
    private DeltaTracker currentTickCounter() {
        Minecraft client = Minecraft.getInstance();
        return client != null ? client.getDeltaTracker() : null;
    }
}
