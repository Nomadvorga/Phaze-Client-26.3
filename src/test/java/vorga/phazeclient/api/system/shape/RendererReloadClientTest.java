package vorga.phazeclient.api.system.shape;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import org.joml.Matrix4f;
import vorga.phazeclient.api.system.draw.GuiProjection;
import vorga.phazeclient.api.system.font.FontRenderer;
import vorga.phazeclient.api.system.font.Fonts;
import vorga.phazeclient.api.system.font.msdf.MsdfFonts;
import vorga.phazeclient.api.system.font.msdf.MsdfRenderer;
import vorga.phazeclient.api.system.hud.HudCapture;
import vorga.phazeclient.api.system.hud.HudBlurClientTest;
import vorga.phazeclient.api.system.shape.batched.GuiBatch;
import vorga.phazeclient.api.system.snapshot.CardSnapshotCache;
import vorga.phazeclient.testsupport.ClientGpu;
import vorga.phazeclient.base.QuickImports;

/** Actual resource reload stress: no driver mock, no manual reload-callback substitution. */
public final class RendererReloadClientTest implements FabricClientGameTest {
    private static final Object SNAPSHOT = new Object();
    @Override public void runTest(ClientGameTestContext context) {
        context.waitFor(client -> client.gui.overlay() == null);
        FontRenderer raw = context.computeOnClient(client -> Fonts.create(18, "inter"));
        try {
            for (int iteration = 1; iteration <= 100; iteration++) {
                var reload = context.computeOnClient(client -> client.reloadResourcePacks());
                context.waitFor(client -> reload.isDone() && client.gui.overlay() == null);
                reload.join();
                int current = iteration;
                CardSnapshotCache.Snapshot snapshot = context.computeOnClient(client -> {
                    try { var captured = probe(client, raw); new HudBlurClientTest().runReloadProbe(); return captured; }
                    catch (Throwable failure) { throw new AssertionError("Renderer failed after actual reload " + current, failure); }
                });
                // Native26 visibility is published by a GPU readback completion callback.
                // Yield the render thread so that callback can complete before testing its result.
                context.waitFor(client -> !CardSnapshotCache.visibilityPending(snapshot));
                context.runOnClient(client -> check(snapshot.populated && CardSnapshotCache.hasVisiblePixels(snapshot),
                        "snapshot has real visible pixels after reload " + current));
            }
        } finally {
            context.runOnClient(client -> { raw.close(); CardSnapshotCache.invalidate(SNAPSHOT); });
        }
        System.out.println("Renderer resource reload client checks passed: 100 actual reloads, raw glyphs, MSDF, snapshot replay and blur pixels");
    }
    private static CardSnapshotCache.Snapshot probe(net.minecraft.client.Minecraft client, FontRenderer raw) {
        var target = ClientGpu.framebuffer("renderer-reload-pixels",128,64,false);
        var draw = ClientGpu.context(client);
        float inv = (float)(1.0 / client.getWindow().getGuiScale());
        var pose = draw.pose();
        pose.scale(inv,inv,1);
        try (GuiProjection.TargetSize dimensions=GuiProjection.targetSize(128*inv,64*inv)) {
            GuiProjection.begin();
            try {
                var snapshot=CardSnapshotCache.getOrCreate(SNAPSHOT,32,32);
                CardSnapshotCache.beginCapture(snapshot,32*inv,32*inv);
                boolean complete=false;
                try { QuickImports.rectangle.render(ShapeProperties.create(pose,0,0,32,32).color(0xFFFFFFFF).build()); complete=true; }
                finally { CardSnapshotCache.endCapture(complete); }
                check(snapshot.populated,"snapshot capture commits after reload");
                ClientGpu.clear(target,0);
                try (HudCapture capture=HudCapture.begin(target)) {
                    raw.drawString(pose,"Glyph AV",3,3,0xFFFFFFFF);
                    MsdfRenderer.renderText(MsdfFonts.medium(),"MSDF AV",9,0xFFFFFFFF,new Matrix4f(pose.last().pose()),3,28,0);
                    CardSnapshotCache.blit(draw,snapshot,96,32,24,24,1);
                    GuiBatch.flush();
                    check(!MsdfRenderer.isUsingFallback(),"reloaded MSDF uses its real native shader");
                    capture.commit();
                }
                byte[] pixels=ClientGpu.readRgba(target);
                check(coverage(pixels,2,2,85,22)>20,"raw glyph pixels survive resource reload");
                check(coverage(pixels,2,26,85,24)>20,"MSDF pixels survive resource reload");
                check(coverage(pixels,98,34,20,20)>200,"snapshot replay survives resource reload");
                return snapshot;
            } finally { GuiProjection.end(); }
        } finally { target.close(); draw.close(); }
    }
    private static int coverage(byte[] rgba,int x,int y,int w,int h) {
        int total=0;
        for(int py=y;py<y+h;py++)for(int px=x;px<x+w;px++)if((rgba[((63-py)*128+px)*4+3]&255)>16)total++;
        return total;
    }
    private static void check(boolean condition,String message) { if(!condition)throw new AssertionError(message); }
}
