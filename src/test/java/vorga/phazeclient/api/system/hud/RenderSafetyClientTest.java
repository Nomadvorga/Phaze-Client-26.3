package vorga.phazeclient.api.system.hud;

import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import org.joml.Matrix4f;
import vorga.phazeclient.api.system.gfx.PhazeGfx;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.shape.batched.GuiClipState;
import vorga.phazeclient.testsupport.ClientGpu;
import java.util.Arrays;

/** Native26 uses explicit render-pass attachments and immutable pipelines, with no ambient GL state. */
public final class RenderSafetyClientTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        context.waitFor(client->client.gui.overlay()==null);
        context.runOnClient(client->{
            HudRenderLifecycle.cleanup();
            PhazeOffscreen draw=ClientGpu.framebuffer("safety-draw",48,48,true);
            PhazeOffscreen read=ClientGpu.framebuffer("safety-read",32,32,true);
            HudBuffer nested=new HudBuffer(),grandchild=new HudBuffer();
            try(Render2DState original=Render2DState.capture()) {
                ClientGpu.clear(draw,0xAF294567); ClientGpu.clear(read,0xED839DEF);
                byte[] drawPixels=ClientGpu.readRgba(draw),readPixels=ClientGpu.readRgba(read);
                ClientGpu.useOrtho(ClientGpu.orthoYDown(48,48),true);
                RenderSystem.getModelViewStack().set(new Matrix4f().translation(3,4,0).scale(0.5F,0.75F,1));
                GuiClipState.onBox(5,6,9,10); GuiClipState.onEnable();
                PhazeGfx.setShaderColor(0.25F,0.5F,0.75F,0.625F);
                BatchedRectangle.restoreRenderTargetFbHeight(48);
                Snapshot expected=Snapshot.read();
                RuntimeException injected=new RuntimeException("injected capture render failure");
                var graphics=ClientGpu.context(client);
                try(HudCapture capture=BatchedHudBuffer.INSTANCE.openCapture()) {
                    check(capture!=null && PhazeOffscreen.capturing()!=null,"batch redirect active");
                    check(!GuiClipState.isEnabled(),"full cache clear ignores parent scissor");
                    graphics.fill(1,1,20,20,0xFFAB2319);
                    throw injected;
                } catch(RuntimeException failure){check(failure==injected,"original failure preserved");}
                expected.assertCurrent("abort");
                check(!BatchedHudBuffer.INSTANCE.hasContent(),"partial capture never cached");
                check(PhazeOffscreen.capturing()==null,"abort restores capture sentinel");
                check(BatchedRectangle.getRenderTargetFbHeight()==48,"abort restores parent height");
                try(HudCapture batch=BatchedHudBuffer.INSTANCE.openCapture()) {
                    check(batch!=null,"capture reusable after failure");
                    PhazeOffscreen parent=PhazeOffscreen.capturing();
                    float parentHeight=BatchedRectangle.getRenderTargetFbHeight();
                    Snapshot parentState=Snapshot.read();
                    try(HudCapture child=nested.openCapture()) {
                        check(child!=null,"nested capture ready");
                        PhazeOffscreen childTarget=PhazeOffscreen.capturing();
                        check(childTarget!=null && childTarget!=parent,"child owns independent attachment");
                        try(HudCapture inner=grandchild.openCapture()) {
                            check(inner!=null && PhazeOffscreen.capturing()!=childTarget,"third level owns innermost target");
                            graphics.fill(2,2,17,19,0xFF00FFFF);
                            throw injected;
                        } catch(RuntimeException failure){check(failure==injected,"nested original exception preserved");}
                        check(PhazeOffscreen.capturing()==childTarget,"grandchild abort restores child reference");
                        check(!grandchild.hasContent(),"failed grandchild never published");
                        child.commit();
                    }
                    parentState.assertCurrent("nested close");
                    check(PhazeOffscreen.capturing()==parent,"nested close restores parent attachment");
                    check(BatchedRectangle.getRenderTargetFbHeight()==parentHeight,"nested close restores parent height");
                    batch.commit();
                }
                expected.assertCurrent("commit");
                check(BatchedHudBuffer.INSTANCE.hasContent(),"completed capture published");
                // This aborted outer target receives no replay pixels, even though the inner cache committed.
                try(HudCapture outer=HudCapture.begin(draw)) { BatchedHudBuffer.INSTANCE.blit(); }
                expected.assertCurrent("blit");
                check(Arrays.equals(drawPixels,ClientGpu.readRgba(draw)),"aborted outer capture preserves all preset pixels");
                check(Arrays.equals(readPixels,ClientGpu.readRgba(read)),"unrelated explicit source attachment never modified");
                BatchedRectangle.beginScope();
                try {throw injected;}
                catch(RuntimeException failure){check(failure==injected,"batch failure propagated");}
                finally {BatchedRectangle.endScope();}
                check(!BatchedRectangle.isBatching(),"batch scope unwound");
                expected.assertCurrent("batch scope");
                // Execute real vanilla geometry after failure; every output channel must match a clean draw.
                GuiClipState.onDisable(); PhazeGfx.setShaderColor(1,1,1,1);
                ClientGpu.clear(draw,0); RenderSystem.getModelViewStack().identity();
                try(HudCapture capture=HudCapture.begin(draw)) {
                    graphics.fill(0,0,8,8,0xFFB24A17);capture.commit();
                }
                byte[] recovered=ClientGpu.readRgba(draw);
                check(nonzero(recovered),"native renderer usable and produces pixels after aborted geometry");
                ClientGpu.clear(draw,0);
                try(HudCapture capture=HudCapture.begin(draw)) {
                    graphics.fill(0,0,8,8,0xFFB24A17);capture.commit();
                }
                check(Arrays.equals(recovered,ClientGpu.readRgba(draw)),"pipeline blend/write/depth state gives identical clean pixels after failure");
                HudRenderLifecycle.cleanup();
                try(HudCapture batch=BatchedHudBuffer.INSTANCE.openCapture();
                    HudCapture child=nested.openCapture();HudCapture inner=grandchild.openCapture()) {
                    check(batch!=null&&child!=null&&inner!=null,"lifecycle interrupts three live scopes");
                    HudRenderLifecycle.cleanup();
                    check(PhazeOffscreen.capturing()==null&&!HudCapture.isActive(),"interrupted lifecycle clears all target references");
                }
                HudRenderLifecycle.cleanup();
                check(PhazeOffscreen.capturing()==null,"repeated lifecycle clears redirect");
                check(BatchedRectangle.getRenderTargetFbHeight()==-1,"lifecycle clears height override");
                check(!BatchedHudBuffer.INSTANCE.hasContent()&&!nested.hasContent(),"lifecycle invalidates every HUD cache");
            } finally {
                nested.cleanup();grandchild.cleanup();BatchedHudBuffer.INSTANCE.cleanup();
                BatchedRectangle.restoreRenderTargetFbHeight(-1);draw.close();read.close();
            }
        });
        System.out.println("HUD/2D native render safety checks passed");
    }
    record Snapshot(PhazeOffscreen target,boolean recording,boolean scissor,int x,int y,int w,int h,
                    float[] color,GpuBufferSlice projection,ProjectionType projectionType,Matrix4f modelView) {
        static Snapshot read(){return new Snapshot(PhazeOffscreen.capturing(),PhazeGfx.isRecording(),GuiClipState.isEnabled(),
            GuiClipState.boxX(),GuiClipState.boxY(),GuiClipState.boxWidth(),GuiClipState.boxHeight(),PhazeGfx.getShaderColor().clone(),
            RenderSystem.getProjectionMatrixBuffer(),RenderSystem.getProjectionType(),new Matrix4f(RenderSystem.getModelViewStack()));}
        void assertCurrent(String stage){Snapshot a=read();
            check(target==a.target&&recording==a.recording,stage+" restores target and command recorder");
            check(scissor==a.scissor&&x==a.x&&y==a.y&&w==a.w&&h==a.h,stage+" restores complete scissor state");
            check(Arrays.equals(color,a.color),stage+" restores all shader color channels");
            check(projection==a.projection&&projectionType==a.projectionType&&modelView.equals(a.modelView),stage+" restores projection/model-view");
        }
    }
    private static boolean nonzero(byte[] bytes){for(byte b:bytes)if(b!=0)return true;return false;}
    private static void check(boolean success,String message){if(!success)throw new AssertionError(message);}
}
