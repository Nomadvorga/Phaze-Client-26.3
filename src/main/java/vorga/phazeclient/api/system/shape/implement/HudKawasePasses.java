package vorga.phazeclient.api.system.shape.implement;
import com.mojang.blaze3d.systems.RenderSystem;
import vorga.phazeclient.api.system.hud.HudBlurPassPlan;
import vorga.phazeclient.api.system.hud.HudBlurPlanner;
import java.util.List;
import com.mojang.renderpearl.api.textures.FilterMode;
import vorga.phazeclient.api.system.gfx.*;

final class HudKawasePasses {
    private final BlurFramebuffers targets;
    private final HudBlurPassPlan.Cache plans=new HudBlurPassPlan.Cache();
    HudKawasePasses(BlurFramebuffers targets) {this.targets=targets;}
    private final NativePlan[] hudGpuPlans = new NativePlan[HudBlurPassPlan.CACHE_CAPACITY];
    void clear() {
        for (int i = 0; i < hudGpuPlans.length; i++) {
            NativePlan old = hudGpuPlans[i]; hudGpuPlans[i] = null;
            if (old != null) old.close();
        }
        plans.clear();
    }
    void run(BlurFramebuffer input,BlurFramebuffer output,float radius,List<HudBlurPlanner.Rect> regions) {
        int index = plans.select(input.textureWidth,input.textureHeight,radius,regions);
        var logical = plans.get(index);
        NativePlan plan = hudGpuPlans[index];
        if (plan == null || plan.logical != logical) {
            if (plan != null) { hudGpuPlans[index] = null; plan.close(); }
            plan = new NativePlan(logical);
            hudGpuPlans[index] = plan;
        }
        int last=plan.passes.length-1;
        run(input,targets.hudHalfInput,plan.passes[0]);
        run(targets.hudHalfInput,targets.quarterA,plan.passes[1]);
        BlurFramebuffer src=targets.quarterA,dst=targets.quarterB;
        for(int i=2;i<last;i++) { run(src,dst,plan.passes[i]);BlurFramebuffer swap=src;src=dst;dst=swap; }
        run(src,output,plan.passes[last]);
    }
    private void run(BlurFramebuffer source, BlurFramebuffer target, PhazeCachedPass pass) {
        pass.submit(target.getColorAttachmentView(), source.getColorAttachmentView(),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
    }
    private static final class NativePlan implements AutoCloseable {
        final HudBlurPassPlan logical;
        final PhazeCachedPass[] passes;
        NativePlan(HudBlurPassPlan logical) {
            this.logical = logical;
            passes = new PhazeCachedPass[logical.passes.size()];
            try {
                for (int i = 0; i < passes.length; i++) {
                    var p = logical.passes.get(i).compacted();
                    int[] boxes = new int[p.regions().size() * 4]; int at = 0;
                    for (var r : p.regions()) { boxes[at++] = r.x(); boxes[at++] = r.y(); boxes[at++] = r.width(); boxes[at++] = r.height(); }
                    passes[i] = new PhazeCachedPass(PhazePipelines.BLUR_DUAL_KAWASE,
                            new float[]{1F / p.sourceWidth(), 1F / p.sourceHeight(), p.offset(), Float.intBitsToFloat(p.downsample() ? 1 : 0)}, boxes);
                }
            } catch (RuntimeException | Error failure) { close(); throw failure; }
        }
        public void close() { for (var pass : passes) if (pass != null) pass.close(); }
    }
    static void draw(BlurFramebuffer source,BlurFramebuffer target,float offset,boolean down,List<HudBlurPlanner.Rect> regions) {
        int[] boxes=new int[regions.size()*4];int i=0;
        for(var r:regions) {boxes[i++]=r.x();boxes[i++]=r.y();boxes[i++]=r.width();boxes[i++]=r.height();}
        PhazePass.submit(target.getColorAttachmentView(),PhazePipelines.BLUR_DUAL_KAWASE,
                new float[]{1F/source.textureWidth,1F/source.textureHeight,offset,Float.intBitsToFloat(down?1:0)},
                source.getColorAttachmentView(),RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR),boxes);
    }
}
