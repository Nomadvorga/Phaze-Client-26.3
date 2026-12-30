package vorga.phazeclient.api.system.shape;

import com.mojang.blaze3d.systems.RenderSystem;
import vorga.phazeclient.api.system.shape.batched.GuiClipState;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;
import org.joml.Matrix4f;
import vorga.phazeclient.api.system.draw.GuiProjection;
import vorga.phazeclient.api.system.hud.HudCapture;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.shape.batched.GuiBatch;
import vorga.phazeclient.api.system.shape.batched.GuiDrawStats;
import vorga.phazeclient.base.util.render.Render2DUtil;
import vorga.phazeclient.testsupport.ClientGpu;

public final class NativeGuiStreamClientTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        context.waitFor(client -> client.gui.overlay() == null);
        context.runOnClient(client -> {
            GuiBatch.flush();
            float inverseScale = (float) (1.0 / client.getWindow().getGuiScale());
            Matrix4f pose = new Matrix4f().scale(inverseScale, inverseScale, 1);
            Matrix3x2f shapePose = new Matrix3x2f().scale(inverseScale);
            PhazeOffscreen target = ClientGpu.framebuffer("mixed-gui-test", 64, 64, false);
            PhazeOffscreen[] textures = new PhazeOffscreen[9];
            int[] textureColors = {0xFFFFFFFF, 0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0xFFFFFF00,
                    0xFF00FFFF, 0xFFFF00FF, 0xFF808080, 0xFFFF8000};
            try {
                for (int slot = 0; slot < textures.length; slot++) {
                    textures[slot] = ClientGpu.framebuffer("mixed-gui-slot-" + slot, 2, 2, false);
                    ClientGpu.clear(textures[slot], textureColors[slot]);
                }
                ClientGpu.clear(target, 0xFF000000);
                try (TargetProjection projection = new TargetProjection(64 * inverseScale);
                     HudCapture capture = HudCapture.begin(target)) {
                    GuiDrawStats.reset();
                    BatchedRectangle.beginScope();
                    try {
                        rect(shapePose, 0, 0, 64, 64, 0xFF0000FF);
                        GuiBatch.msdf(textures[0].colorView(), sampler(), 12, 0, .3F, 0, 0, 0, 0, 0)
                                .quad(pose, 8, 8, 32, 32, 0, 0, 0, 1, 1, 0xFFFF0000, 0);
                        image(textures[0], pose, 16, 16, 32, 32, 0xFF00FF00);
                        clip(0, 0, 8, 64);
                        image(textures[0], pose, 0, 0, 64, 64, 0xFFFFFF00);
                        clip(56, 0, 8, 64);
                        GuiBatch.msdf(textures[0].colorView(), sampler(), 12, 0, .3F, 0, 0, 0, 0, 0)
                                .quad(pose, 0, 0, 64, 64, 0, 0, 0, 1, 1, 0xFFFF00FF, 0);
                        unclip();
                        rect(shapePose, 24, 24, 16, 16, 0xFFFFFFFF);
                        check(GuiDrawStats.rectDraws == 0, "primitive/atlas/clip switches do not flush");
                    } finally { BatchedRectangle.endScope(); }
                    check(GuiDrawStats.rectDraws == 1 && GuiDrawStats.batchInstances == 6, "six mixed primitives, one native draw");
                    capture.commit();
                }
                byte[] pixels = ClientGpu.readRgba(target);
                rgb(pixels, 2, 32, 0xFFFF00, "first local clip");
                rgb(pixels, 60, 32, 0xFF00FF, "second local clip");
                rgb(pixels, 12, 12, 0xFF0000, "MSDF covers earlier rectangle");
                rgb(pixels, 20, 20, 0x00FF00, "image covers earlier MSDF");
                rgb(pixels, 32, 32, 0xFFFFFF, "last rectangle covers image");
                rgb(pixels, 50, 32, 0x0000FF, "clip does not bleed");

                try (TargetProjection projection = new TargetProjection(64 * inverseScale);
                     HudCapture capture = HudCapture.begin(target)) {
                    GuiDrawStats.reset();
                    BatchedRectangle.beginScope();
                    try {
                        for (int slot = 0; slot < 9; slot++) image(textures[slot], pose, slot * 6, 0, 6, 6, 0xFFFFFFFF);
                    } finally { BatchedRectangle.endScope(); }
                    check(GuiDrawStats.rectDraws == 2 && GuiDrawStats.batchInstances == 9,
                            "only the ninth distinct texture splits the stream");
                    capture.commit();
                }
                pixels = ClientGpu.readRgba(target);
                for (int slot = 0; slot < 9; slot++) rgb(pixels, slot * 6 + 2, 2,
                        textureColors[slot], "slot " + slot + " preserves its texture through rollover");

                ClientGpu.clear(target, 0xFF000000);
                GuiDrawStats.reset();
                try (TargetProjection projection = new TargetProjection(64 * inverseScale);
                     HudCapture capture = HudCapture.begin(target)) {
                    BatchedRectangle.beginScope();
                    try {
                        rect(shapePose, 0, 0, 64, 64, 0xFFFFFFFF);
                        capture.close(false);
                    } finally { BatchedRectangle.endScope(); }
                }
                check(GuiDrawStats.rectDraws == 0 && !GuiBatch.hasPending(), "aborted capture never submits stale geometry");
                rgb(ClientGpu.readRgba(target), 32, 32, 0x000000, "aborted target remains clear");
            } finally {
                GuiBatch.discardMsdf();
                for (PhazeOffscreen texture : textures) if (texture != null) texture.close();
                target.close();
            }
            RoundedPhoto.checkPixels(client);
            standaloneCaptures(client);
        });
        System.out.println("Native mixed GUI stream client checks passed");
    }

    /** Actual native render drains an independent state, including adoption after capture begin. */
    private static void standaloneCaptures(Minecraft client) {
        float inv = 1F / client.getWindow().getGuiScale();
        PhazeOffscreen parent = ClientGpu.framebuffer("standalone-parent",256,192,false);
        PhazeOffscreen child = ClientGpu.framebuffer("standalone-child",321,181,false);
        vorga.phazeclient.api.system.gfx.PhazeGraphics draw = null;
        Object mainState = client.gameRenderer.gameRenderState().guiRenderState;
        try (var incoming = vorga.phazeclient.api.system.hud.Render2DState.capture();
             var size = GuiProjection.targetSize(256*inv,192*inv)) {
            ClientGpu.clear(parent,0xFF112233);
            ClientGpu.clear(child,0xFF203040);
            GuiProjection.begin();
            try {
                try (HudCapture outer = HudCapture.begin(parent)) {
                    rect(new Matrix3x2f().scale(inv),4,4,8,8,0xFFFFFF00);
                    check(vorga.phazeclient.api.system.gfx.PhazeGui.extractingState()==null, "late-adoption fixture starts without an extraction");
                    draw = ClientGpu.context(client); // deliberately late: earlier own commands must survive
                    check(vorga.phazeclient.api.system.gfx.PhazeGui.extractingState()!=mainState,
                            "standalone capture never adopts the unrelated main GUI queue");
                    draw.pose().scale(inv,inv,1);
                    draw.fill(20,20,60,60,0xFFFF0000);
                    try (var childSize=GuiProjection.targetSize(321*inv,181*inv)) {
                        GuiProjection.begin();
                        try {
                            try (HudCapture inner=HudCapture.begin(child)) {
                                draw.fill(0,0,40,40,0xFF00FF00);
                                draw.drawString(client.font,"nested",45,8,0xFFFFFFFF,false);
                                inner.commit();
                            }
                            try (HudCapture aborted=HudCapture.begin(child)) {
                                draw.fill(0,0,321,181,0xFFFF00FF);
                                aborted.close(false);
                            }
                        } finally { GuiProjection.end(); }
                    }
                    draw.fill(32,32,48,48,0xFF0000FF);
                    outer.commit();
                }
                check(vorga.phazeclient.api.system.gfx.PhazeGui.extractingState()==null,
                        "outer close synchronously drains and releases standalone extraction");
                byte[] parentPixels=ClientGpu.readRgba(parent), childPixels=ClientGpu.readRgba(child);
                nativeRgb(parentPixels,256,192,7,7,0xFFFF00,"late registration retains earlier custom commands");
                nativeRgb(parentPixels,256,192,25,25,0xFF0000,"vanilla before nested capture stays in parent");
                nativeRgb(parentPixels,256,192,40,40,0x0000FF,"vanilla after nested capture preserves painter order");
                nativeRgb(parentPixels,256,192,200,160,0x112233,"preserving capture keeps untouched parent pixels");
                nativeRgb(childPixels,321,181,20,20,0x00FF00,"committed nested vanilla pixels survive aborted later capture");
                nativeRgb(childPixels,321,181,250,150,0x203040,"aborted nested commands never modify their target");
                int textPixels=0;
                for(int y=5;y<23;y++)for(int x=43;x<100;x++) {
                    int i=((180-y)*321+x)*4;
                    if((childPixels[i]&255)>80&&(childPixels[i+1]&255)>80&&(childPixels[i+2]&255)>80)textPixels++;
                }
                check(textPixels>8,"independent native renderer prepares and rasterizes real vanilla text");
            } finally { GuiProjection.end(); }
        } finally {
            if(draw!=null)draw.close();
            child.close(); parent.close();
        }
        System.out.println("Standalone native GUI capture checks passed: late adoption, nested commit/abort, retained pixels and vanilla text");
    }
    private static void nativeRgb(byte[] pixels,int width,int height,int x,int y,int expected,String message) {
        int i=((height-1-y)*width+x)*4;
        for(int channel=0;channel<3;channel++) {
            int wanted=(expected>>>(16-8*channel))&255,actual=pixels[i+channel]&255;
            check(Math.abs(wanted-actual)<=2,message+" channel="+channel+" expected="+wanted+" actual="+actual);
        }
    }

    private static void image(PhazeOffscreen texture, Matrix4f pose, float x, float y, float w, float h, int color) {
        GuiBatch.texture(texture.colorView(), sampler())
                .quad(pose, x, y, w, h, 0, 0, 0, 1, 1, color, 0);
    }
    private static void rect(Matrix3x2f pose, float x, float y, float w, float h, int color) {
        BatchedRectangle.submit(ShapeProperties.create(pose, x, y, w, h).color(color).build());
    }
    private static void rgb(byte[] pixels, int x, int y, int expected, String message) {
        int offset = ((63 - y) * 64 + x) * 4;
        for (int channel = 0; channel < 3; channel++) {
            int shift = 16 - 8 * channel;
            int actual = pixels[offset + channel] & 255, wanted = (expected >>> shift) & 255;
            if (Math.abs(actual - wanted) > 2)
                throw new AssertionError(message + " at " + x + "," + y + " channel=" + channel
                        + " expected=" + wanted + " actual=" + actual);
        }
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }


    /** Scope projection as well as viewport: these backends submit native matrices. */
    private static final class TargetProjection implements AutoCloseable {
        private final GuiProjection.TargetSize size;
        TargetProjection(float extent) {
            size = GuiProjection.targetSize(extent, extent);
            try { GuiProjection.begin(); }
            catch (RuntimeException | Error failure) { size.close(); throw failure; }
        }
        @Override public void close() { try { GuiProjection.end(); } finally { size.close(); } }
    }
    private static void clip(int x, int y, int w, int h) {
        GuiClipState.onBox(x, y, w, h); GuiClipState.onEnable();
    }
    private static void unclip() { GuiClipState.onDisable(); }

    private static com.mojang.renderpearl.api.textures.GpuSampler sampler() {
        return RenderSystem.getSamplerCache().getClampToEdge(com.mojang.renderpearl.api.textures.FilterMode.LINEAR);
    }

    private static final class RoundedPhoto {
        private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("phaze", "test/rounded-photo-crop");
        private static final int CLEAR = 0xFF102030, RIM = 0xFF305070, TINT = 0x80C08040;
        private static final int[] SOURCE = {0xFF40C080, 0xFFC08040, 0x808040C0, 0xFFC0E0A0};
        private static final int CENTER = 0xFFB0D0F0;

        private static void checkPixels(Minecraft client) {
            var texture = new DynamicTexture(() -> "rounded photo regression", 16, 16, false);
            PhazeOffscreen target = null;
            boolean registered = false;
            try {
                var image = texture.getPixels();
                check(image != null, "rounded photo fixture has a native image");
                for (int y = 0; y < 16; y++) {
                    for (int x = 0; x < 16; x++) {
                        int color = 0xFFFF00FF;
                        if (x >= 4 && x < 12 && y >= 4 && y < 12)
                            color = SOURCE[(y >= 8 ? 2 : 0) + (x >= 8 ? 1 : 0)];
                        if (x >= 7 && x <= 8 && y >= 7 && y <= 8) color = CENTER;
                        image.setPixel(x, y, color);
                    }
                }
                
                texture.upload();
                client.getTextureManager().register(TEXTURE, texture);
                registered = true;
                target = ClientGpu.framebuffer("rounded-photo-test", 64, 64, false);

                byte[] rim = render(client, target, null, 7, TINT, false, false);
                byte[] photo = render(client, target, TEXTURE, 7, TINT, false, false);
                byte[] square = render(client, target, TEXTURE, 0, TINT, false, false);
                for (int cornerY : new int[]{8, 54}) for (int cornerX : new int[]{8, 54}) {
                    for (int y = cornerY; y < cornerY + 2; y++) for (int x = cornerX; x < cornerX + 2; x++) {
                        rgb(photo, x, y, pixel(rim, x, y), "photo excludes rounded corner " + x + "," + y);
                        check(difference(square, rim, x, y) > 6, "square-photo negative control covers corner " + x + "," + y);
                    }
                }
                sample(photo, rim, 20, 20, SOURCE[0], "top-left cropped quadrant");
                sample(photo, rim, 44, 20, SOURCE[1], "top-right cropped quadrant");
                sample(photo, rim, 20, 44, SOURCE[2], "bottom-left crop with texture alpha");
                sample(photo, rim, 44, 44, SOURCE[3], "bottom-right cropped quadrant");
                sample(photo, rim, 32, 32, CENTER, "photo center retains tint and alpha");
                for (int[] edge : new int[][]{{32, 8}, {55, 32}, {32, 55}, {8, 32}}) {
                    int x = edge[0], y = edge[1];
                    rgb(photo, x, y, pixel(square, x, y), "straight photo edge retains cropped texture " + x + "," + y);
                    check(difference(photo, rim, x, y) > 6, "straight edge contains the photo, not only its rim");
                }
                byte[] transparent = render(client, target, TEXTURE, 7, TINT & 0x00FFFFFF, false, false);
                for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++)
                    rgb(transparent, x, y, pixel(rim, x, y), "zero photo tint alpha preserves the rim");

                byte[] movedRim = render(client, target, null, 7, TINT, true, false);
                byte[] moved = render(client, target, TEXTURE, 7, TINT, true, false);
                sample(moved, movedRim, 20, 19, SOURCE[0], "transformed crop top-left");
                sample(moved, movedRim, 38, 19, SOURCE[1], "transformed crop top-right");
                sample(moved, movedRim, 20, 31, SOURCE[2], "transformed crop bottom-left");
                sample(moved, movedRim, 38, 31, SOURCE[3], "transformed crop bottom-right");
                sample(moved, movedRim, 29, 25, CENTER, "transformed photo center");
                rgb(moved, 8, 25, CLEAR, "translation moves the photo away from its original bounds");
                rgb(moved, 49, 25, CLEAR, "nonuniform scale preserves transformed bounds");
                byte[] clipped = render(client, target, TEXTURE, 7, TINT, true, true);
                for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) {
                    boolean inside = x >= 20 && x < 38 && y >= 16 && y < 34;
                    rgb(clipped, x, y, inside ? pixel(moved, x, y) : CLEAR,
                            "native scissor preserves transformed photo only inside clip: " + x + "," + y);
                }
                System.out.println("Rounded photo Render2DUtil GPU pixel checks passed: four corners, center/edges, crop/tint/alpha, transform/scissor");
            } finally {
                try { GuiBatch.flush(); }
                finally {
                    if (target != null) target.close();
                    if (registered) client.getTextureManager().release(TEXTURE);
                    else texture.close();
                }
            }
        }

        private static byte[] render(Minecraft client, PhazeOffscreen target, Identifier id,
                                     float radius, int tint, boolean transformed, boolean clipped) {
            ClientGpu.clear(target, CLEAR);
            float inverseScale = (float) (1.0 / client.getWindow().getGuiScale());
            var draw = ClientGpu.context(client);
            var matrices = draw.pose();
            matrices.scale(inverseScale, inverseScale, 1);
            if (transformed) {
                matrices.translate(5, 9, 0);
                matrices.scale(.75F, .5F, 1);
            }
            Matrix4f before = new Matrix4f(matrices.last().pose());
            try (draw; TargetProjection projection = new TargetProjection(64 * inverseScale);
                 HudCapture capture = HudCapture.begin(target)) {
                if (clipped) clip(20, 64 - 16 - 18, 18, 18);
                Render2DUtil.drawTexture(draw, id, 8, 8, 48, radius, 4, 8, 16, RIM, tint);
                check(matrices.last().pose().equals(before), "rounded photo preserves the caller's matrix");
                capture.commit();
            }
            return ClientGpu.readRgba(target);
        }

        private static void sample(byte[] photo, byte[] rim, int x, int y, int source, String label) {
            int background = pixel(rim, x, y);
            double alpha = (source >>> 24) / 255.0 * (TINT >>> 24) / 255.0;
            int expected = 0xFF000000;
            for (int shift : new int[]{16, 8, 0}) {
                double foreground = ((source >>> shift) & 255) * ((TINT >>> shift) & 255) / 255.0;
                int channel = (int) Math.round(foreground * alpha + ((background >>> shift) & 255) * (1 - alpha));
                expected |= channel << shift;
            }
            rgb(photo, x, y, expected, label);
        }

        private static int pixel(byte[] pixels, int x, int y) {
            int offset = ((63 - y) * 64 + x) * 4;
            return 0xFF000000 | ((pixels[offset] & 255) << 16)
                    | ((pixels[offset + 1] & 255) << 8) | (pixels[offset + 2] & 255);
        }

        private static int difference(byte[] first, byte[] second, int x, int y) {
            int a = pixel(first, x, y), b = pixel(second, x, y), maximum = 0;
            for (int shift : new int[]{16, 8, 0})
                maximum = Math.max(maximum, Math.abs(((a >>> shift) & 255) - ((b >>> shift) & 255)));
            return maximum;
        }
    }
}
