package vorga.phazeclient.api.system.gfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mojang.math.Transformation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fStack;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionfc;

final class PhazePose extends PoseStack {
    private final Matrix3x2fStack vanilla;
    private final Matrix3x2f synced = new Matrix3x2f();

    PhazePose(Matrix3x2fStack vanilla) {
        this.vanilla = vanilla;
        adoptVanilla();
    }

    void adopt() {
        if (vanilla.m00() != synced.m00() || vanilla.m01() != synced.m01() || vanilla.m10() != synced.m10()
                || vanilla.m11() != synced.m11() || vanilla.m20() != synced.m20() || vanilla.m21() != synced.m21()) {
            adoptVanilla();
        }
    }

    private void adoptVanilla() {
        last().pose().set(
                vanilla.m00(), vanilla.m01(), 0.0F, 0.0F,
                vanilla.m10(), vanilla.m11(), 0.0F, 0.0F,
                0.0F, 0.0F, 1.0F, 0.0F,
                vanilla.m20(), vanilla.m21(), 0.0F, 1.0F);
        synced.set(vanilla);
    }

    void sync() {
        Matrix4f top = last().pose();
        vanilla.set(top.m00(), top.m01(), top.m10(), top.m11(), top.m30(), top.m31());
        synced.set(vanilla);
    }

    @Override
    public void translate(double x, double y, double z) {
        super.translate(x, y, z);
        sync();
    }

    @Override
    public void translate(float x, float y, float z) {
        super.translate(x, y, z);
        sync();
    }

    @Override
    public void translate(Vec3 offset) {
        super.translate(offset);
        sync();
    }

    @Override
    public void scale(float x, float y, float z) {
        super.scale(x, y, z);
        sync();
    }

    @Override
    public void rotate(Quaternionfc by) {
        super.rotate(by);
        sync();
    }

    @Override
    public void rotate(Axis axis, float angle) {
        super.rotate(axis, angle);
        sync();
    }

    @Override
    public void rotateDegrees(Axis axis, float angle) {
        super.rotateDegrees(axis, angle);
        sync();
    }

    @Override
    public void rotateAround(Quaternionfc rotation, float pivotX, float pivotY, float pivotZ) {
        super.rotateAround(rotation, pivotX, pivotY, pivotZ);
        sync();
    }

    @Override
    public void popPose() {
        super.popPose();
        sync();
    }

    @Override
    public void setIdentity() {
        super.setIdentity();
        sync();
    }

    @Override
    public void mulPose(Matrix4fc matrix) {
        super.mulPose(matrix);
        sync();
    }

    @Override
    public void mulPose(Transformation transformation) {
        super.mulPose(transformation);
        sync();
    }
}
