package vorga.phazeclient.api.system.shape;

import vorga.phazeclient.api.system.shape.batched.GuiBatch;

public final class GuiBatchReentrancyChecks {
    public static void main(String[] args) {
        check(!GuiBatch.isRenderingVanillaGui(), "starts outside a vanilla GUI render");
        GuiBatch.enterVanillaGuiRender();
        check(GuiBatch.isRenderingVanillaGui(), "marks an active GUI render");

        GuiBatch.enterVanillaGuiRender();
        GuiBatch.exitVanillaGuiRender();
        check(GuiBatch.isRenderingVanillaGui(), "nested render exit keeps the outer render active");

        GuiBatch.exitVanillaGuiRender();
        check(!GuiBatch.isRenderingVanillaGui(), "outer render exit clears the guard");

        GuiBatch.exitVanillaGuiRender();
        check(!GuiBatch.isRenderingVanillaGui(), "unmatched exits are harmless");
        check(!GuiBatch.hasPending(), "empty-work probe starts without queued geometry");
        int snapshots = vorga.phazeclient.api.system.shape.batched.GuiDrawStats.stateSnapshots;
        for (int attempt = 0; attempt < 100; attempt++) {
            // Intentionally no GL context/device: an empty flush must never touch either.
            GuiBatch.flush();
            vorga.phazeclient.api.system.shape.batched.BatchedRectangle.flush();
            vorga.phazeclient.api.system.shape.batched.BatchedRectangle.flushForForeignDraw();
        }
        check(snapshots == vorga.phazeclient.api.system.shape.batched.GuiDrawStats.stateSnapshots,
                "empty lifecycle flushes do not capture native state");
        check(!vorga.phazeclient.api.system.shape.batched.BatchedRectangle.isFlushing(),
                "empty flush leaves the reentrancy guard clear");
        System.out.println("GUI batch reentrancy checks passed: 8");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
