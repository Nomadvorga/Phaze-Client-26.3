package vorga.phazeclient.implement.cosmetics;

import com.mojang.blaze3d.vertex.PoseStack;

public interface CosmeticsBatchWriter {
    boolean phaze$writeCosmetics(float[] quads, PoseStack.Pose transform, int light, int color);
}
