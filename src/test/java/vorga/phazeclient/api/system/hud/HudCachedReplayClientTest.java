package vorga.phazeclient.api.system.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import org.joml.Matrix4f;
import vorga.phazeclient.api.system.draw.GuiProjection;
import vorga.phazeclient.api.system.gfx.PhazeCommand;
import vorga.phazeclient.api.system.gfx.PhazeGfx;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import vorga.phazeclient.testsupport.ClientGpu;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

public final class HudCachedReplayClientTest implements FabricClientGameTest {
    private static int checks;
    @Override public void runTest(ClientGameTestContext context) {
        checks = 0;
        context.waitFor(client -> client.gui.overlay() == null);
        context.runOnClient(client -> {
            int width = client.getWindow().getWidth(), height = client.getWindow().getHeight();
            HudBuffer source = new HudBuffer(FilterMode.LINEAR), neighbour = new HudBuffer();
            PhazeOffscreen target = ClientGpu.framebuffer("hud-replay-target", width, height, true);
            PhazeOffscreen sentinel = ClientGpu.framebuffer("hud-replay-sentinel", 4, 4, false);
            try (Render2DState original = Render2DState.capture()) {
                ClientGpu.clear(sentinel, 0xAF236789);
                byte[] sentinelPixels = ClientGpu.readRgba(sentinel);
                var sentinelView = sentinel.colorView();
                GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
                PhazeOffscreen pixels;
                try (HudCapture capture = source.openCapture()) {
                    check(capture != null, "isolated cache capture ready");
                    pixels = PhazeOffscreen.capturing();
                    check(pixels != null && pixels != target, "entity/item stream sees independent child target");
                    capture.commit();
                }
                // Seed the already committed native attachment through the real transfer API.
                ClientGpu.clear(pixels, 0);
                clearRect(pixels,32,48,16,12,1,0,0,1);
                clearRect(pixels,48,48,16,12,0,0,1,1);
                clearRect(pixels,32,60,16,12,0,1,0,1);
                clearRect(pixels,48,60,16,12,0.5F,0.25F,0,0.5F);
                clearRect(pixels,220,24,12,12,1,0,1,1);
                try (HudCapture capture = neighbour.openCapture()) {
                    check(capture != null, "ordinary neighbour capture ready");
                    check(policy(neighbour) == FilterMode.NEAREST, "ordinary HUD textures remain nearest");
                    capture.commit();
                }
                byte[] reference = read(pixels);
                HudCachedTransform transform = HudCachedTransform.capture(32,48,32,24,2,4,width,height);
                check(policy(source) == FilterMode.LINEAR, "only isolated editor texture is linear");
                for (float[] live : new float[][]{{143,91,2},{153.25F,93.25F,3},{210.125F,141.375F,1.5F}}) {
                    ClientGpu.clear(target,0);
                    try (HudCapture capture = HudCapture.begin(target)) {
                        ClientGpu.useOrtho(ClientGpu.orthoYDown(17,23),true);
                        RenderSystem.getModelViewStack().identity().translate(3,5,7);
                        var projection = RenderSystem.getProjectionMatrixBuffer();
                        Matrix4f modelView = new Matrix4f(RenderSystem.getModelViewStack());
                        check(source.drawCached(transform,live[0],live[1],live[2]), "transformed replay submitted");
                        check(projection == RenderSystem.getProjectionMatrixBuffer()
                                && modelView.equals(RenderSystem.getModelViewStack()),"replay preserves projection/model-view");
                        check(nearest == RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST),
                                "replay preserves independent immutable sampler selection");
                        capture.commit();
                    }
                    compare(read(target),reference,width,height,transform,live);
                    check(sentinelView == sentinel.colorView() && !sentinelView.isClosed()
                            && java.util.Arrays.equals(sentinelPixels,read(sentinel)),
                            "replay preserves foreign texture allocation and every pixel");
                    ClientGpu.clear(target,0);
                    RenderSystem.getModelViewStack().identity();
                    var draw = ClientGpu.context(client);
                    float guiScale = client.getWindow().getGuiScale();
                    try (HudCapture capture = HudCapture.begin(target);
                         var ignored = GuiProjection.targetSize(width/guiScale,height/guiScale)) {
                        check(source.queueCached(draw,transform,live[0],live[1],live[2]),"editor replay queued");
                        capture.commit();
                    }
                    compare(read(target),reference,width,height,transform,live);
                }
                check(policy(source)==FilterMode.LINEAR,"replay never mutates allocation filter policy");
                regionalReplay(client);
            } finally { source.cleanup(); neighbour.cleanup(); target.close(); sentinel.close(); }
        });
        System.out.println("HUD transformed replay native checks passed: "+checks);
    }
    private static void clearRect(PhazeOffscreen target,int x,int y,int w,int h,float r,float g,float b,float a) {
        ClientGpu.fillRect(target,x,y,w,h,r,g,b,a);
    }
    private static void regionalReplay(net.minecraft.client.Minecraft client) {
        GpuSampler sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        for (int[] size : new int[][]{{256,192},{321,181}}) {
            int width=size[0],height=size[1];
            PhazeOffscreen pixels=ClientGpu.framebuffer("hud-region-source",width,height,false);
            PhazeOffscreen target=ClientGpu.framebuffer("hud-region-target",width,height,false);
            try (Render2DState state=Render2DState.capture()) {
                ClientGpu.clear(pixels,0);
                var draw=ClientGpu.context(client);
                float guiScale=client.getWindow().getGuiScale();
                try (HudCapture capture=HudCapture.begin(pixels);
                     var ignored=GuiProjection.targetSize(width/guiScale,height/guiScale)) {
                    draw.pose().pushPose();
                    try {
                        draw.pose().scale(1/guiScale,1/guiScale,1);
                        draw.fill(13,17,53,46,0x80CC6633);
                        draw.fill(31,30,81,61,0x99338055);
                        draw.fill(width-10,height-11,width,height,0x80FF0000);
                    } finally { draw.pose().popPose(); }
                    capture.commit();
                }
                HudBlitRegions coverage=new HudBlitRegions(width,height);
                coverage.add(13,17,40,29,2); coverage.add(31,30,50,31,2);
                coverage.add(width-10,height-11,12,13,2);
                var regions=coverage.snapshot();
                List<HudBlurPlanner.Rect> many = new ArrayList<>();
                for (int index = 0; index < 31; index++) many.add(new HudBlurPlanner.Rect(4 * index, 100, 2, 2));
                many.addAll(regions);
                check(queuedBatches(pixels, sampler, List.of()) == 0, "empty coverage submits nothing");
                check(queuedBatches(pixels, sampler, regions) == 1, "disjoint regions share a single native batch");
                check(queuedBatches(pixels, sampler, many) == 2, "coverage over one uniform block splits into two batches");
                for(int iteration=0;iteration<3;iteration++) {
                    check(regions==coverage.snapshot(),"stable native coverage snapshot reused");
                    check(!regions.isEmpty() && regions.stream().allMatch(r->r.x()>=0 && r.y()>=0
                            && r.x()+r.width()<=width && r.y()+r.height()<=height),"coverage clipped to attachment dimensions");
                    byte[] reference=null;
                    for(int mode=0;mode<4;mode++) {
                        ClientGpu.clear(target,0xFF203040);
                        try(HudCapture capture=HudCapture.begin(target);
                            var ignored=GuiProjection.targetSize(width/guiScale,height/guiScale)) {
                            draw.fill(3,4,30,20,0x802244CC);
                            // PhazeGraphics vanilla enqueue closes the preceding native segment.
                            if(mode==0 || mode==2) check(HudBlit.draw(pixels,sampler),"native full replay");
                            else check(HudBlit.drawRegions(pixels,sampler,mode == 3 ? many : regions),"native regional replay");
                            draw.fill(11,11,28,16,0xACFFDD11);
                            draw.vanilla().nextStratum();
                            draw.fill(10,10,25,18,0xA0111122);
                            capture.commit();
                        }
                        byte[] actual=read(target);
                        if(reference==null)reference=actual;
                        else for(int i=0;i<actual.length;i++)check(actual[i]==reference[i],
                                "replay mode "+mode+" is pixel-exact for overlap, alpha and resize at "+width+" byte "+i
                                +": "+(actual[i]&255)+" vs "+(reference[i]&255));
                    }
                    if(iteration==1) {
                        coverage.begin(width,height);
                        for(var region:regions)coverage.add(region.x(),region.y(),region.width(),region.height(),0);
                        regions=coverage.snapshot();
                    }
                }
            } finally { pixels.close();target.close(); }
        }
        System.out.println("Regional HUD replay passed: exact fullscreen pixels, overlapping alpha, clipped edges and recreated buffers");
    }
    private static FilterMode policy(HudBuffer buffer) {
        try { Field field=HudBuffer.class.getDeclaredField("textureFilter");field.setAccessible(true);return (FilterMode)field.get(buffer); }
        catch(ReflectiveOperationException failure){throw new AssertionError("editor filter policy unreadable",failure);}
    }
    private static int queuedBatches(PhazeOffscreen source, GpuSampler sampler, List<HudBlurPlanner.Rect> regions) {
        List<PhazeCommand> commands = new ArrayList<>();
        var previous = PhazeGfx.record(commands);
        try {
            check(HudBlit.drawRegions(source, sampler, regions), "regional replay accepted");
            return commands.size();
        } finally { PhazeGfx.record(previous); }
    }

    private static byte[] read(PhazeOffscreen target){return ClientGpu.readRgba(target);}

    private static void compare(byte[] actual, byte[] source, int width, int height, HudCachedTransform captured, float[] live) {
        float ratio = live[2] / captured.scale();
        float left = captured.mapX(captured.left(), live[0], live[2]);
        float right = captured.mapX(captured.right(), live[0], live[2]);
        float top = captured.mapY(captured.top(), live[1], live[2]);
        float bottom = captured.mapY(captured.bottom(), live[1], live[2]);
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
            boolean inside = x + 0.5F >= left && x + 0.5F < right && y + 0.5F >= top && y + 0.5F < bottom;
            float sx = captured.x() + (x + 0.5F - live[0]) / ratio - 0.5F;
            float sy = captured.y() + (y + 0.5F - live[1]) / ratio - 0.5F;
            int ix = (int) Math.floor(sx), iy = (int) Math.floor(sy);
            float fx = sx - ix, fy = sy - iy;
            for (int channel = 0; channel < 4; channel++) {
                float expected = 0;
                if (inside) {
                    expected = sample(source, width, height, ix, iy, channel) * (1 - fx) * (1 - fy)
                            + sample(source, width, height, ix + 1, iy, channel) * fx * (1 - fy)
                            + sample(source, width, height, ix, iy + 1, channel) * (1 - fx) * fy
                            + sample(source, width, height, ix + 1, iy + 1, channel) * fx * fy;
                }
                int value = sample(actual, width, height, x, y, channel);
                checks++;
                if (Math.abs(value - expected) > 2) {
                    StringBuilder around = new StringBuilder();
                    for (int dx = -2; dx <= 2; dx++) {
                        around.append(" x").append(x + dx).append('=');
                        for (int c = 0; c < 4; c++) around.append(sample(actual, width, height, x + dx, y, c)).append(c < 3 ? "," : "");
                    }
                    throw new AssertionError("bilinear/crop/premultiplied mismatch at " + x + "," + y + "/" + channel
                            + ": " + value + " vs " + expected + " live=" + java.util.Arrays.toString(live)
                            + " crop=" + left + ".." + right + "," + top + ".." + bottom + around);
                }
            }
        }
    }

    private static int sample(byte[] pixels, int width, int height, int x, int y, int channel) {
        x = Math.clamp(x, 0, width - 1);
        y = Math.clamp(y, 0, height - 1);
        return pixels[((height - 1 - y) * width + x) * 4 + channel] & 255;
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
