package vorga.phazeclient.api.system.font.msdf;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import vorga.phazeclient.api.system.gfx.PhazeGfx;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.joml.Matrix4f;
import vorga.phazeclient.api.system.font.Fonts;
import vorga.phazeclient.implement.menu.font.GuiFonts;
import vorga.phazeclient.implement.menu.font.GuiTextRenderer;

import java.lang.reflect.Field;
import vorga.phazeclient.api.system.shape.batched.GuiBatch;
import com.mojang.renderpearl.api.textures.FilterMode;

public final class MsdfTextClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        context.waitFor(client -> client.gui.overlay() == null);
        Screen saved = context.computeOnClient(client -> client.gui.screen());
        Fixture fixture = context.computeOnClient(client -> new Fixture());
        try {
            context.runOnClient(client -> client.gui.setScreen(fixture));
            context.waitFor(client -> fixture.finished);
            context.runOnClient(client -> {
                if (fixture.failure != null) throw new AssertionError("MSDF text client regression", fixture.failure);
            });
        } finally {
            context.runOnClient(client -> client.gui.setScreen(saved));
        }
    }

    private static final class Fixture extends Screen {
        private boolean finished;
        private Throwable failure;

        private void recordFailure(Throwable error) {
            if (failure == null) failure = error; else failure.addSuppressed(error);
        }
        private Fixture() { super(Component.literal("MSDF text state and recovery fixture")); }

        @Override
        public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            PhazeGraphics context = PhazeGraphics.of(graphics);
            if (finished) return;
            State initial = State.capture();
            var saved = vorga.phazeclient.api.system.hud.Render2DState.capture();
            try {
                MsdfFont font = MsdfFonts.medium();
                Matrix4f matrix = context.pose().last().pose();
                check(!MsdfRenderer.isUsingFallback(), "fixture requires the real shader initially");
                for (boolean tinted : new boolean[]{false, true}) {
                    for (boolean translucent : new boolean[]{false, true}) {
                        seed(font, tinted, translucent);
                        State before = State.capture();
                        MsdfRenderer.renderText(font, "AV Цвет HUD", 7, 0xAD12ABEF, matrix, 20, 20, 0);
                        vorga.phazeclient.api.system.shape.batched.GuiBatch.flush();
                        check(!MsdfRenderer.isUsingFallback(), "normal rendering uses MSDF");
                        check(before.equals(State.capture()), "successful draw restores incoming tint and batch state");
                    }
                }
                earlyFailure(font, matrix);
                partialGlyphFailure(font, matrix);
                GuiTextRenderer explicit = GuiFonts.atSize(7, Fonts.Type.INTER_DEFAULT);
                var legacy = GuiFonts.getSize(14, Fonts.Type.INTER_DEFAULT);
                check(explicit == legacy, "explicit and legacy sizes share their cached adapter");
                near(explicit.measure("Цвет HUD").width(), legacy.getStringWidth("Цвет HUD"), "width compatibility");
                near(explicit.measure("A\nB").height() * 2, legacy.getStringHeight("A\nB"), "doubled legacy height is isolated");
                State before = State.capture();
                MsdfRenderer.renderText(font, "ignored", Float.NaN, -1, matrix, 0, 0, 0);
                vorga.phazeclient.api.system.shape.batched.GuiBatch.flush();
                check(before.equals(State.capture()), "invalid size is a safe no-op");
                System.out.println("MSDF text state, partial-buffer cleanup and reload recovery PASSED");
            } catch (Throwable error) {
                failure = error;
            } finally {
                try { MsdfFonts.onResourcesReloaded(); }
                catch (Throwable cleanup) { recordFailure(cleanup); }
                try { saved.close(); check(initial.equals(State.capture()), "fixture restores native global state after failure probes"); }
                catch (Throwable cleanup) { recordFailure(cleanup); }
                finished = true;
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void earlyFailure(MsdfFont font, Matrix4f matrix) throws Exception {
        Field atlas = field(MsdfFont.class, "atlas");
        Object original = atlas.get(font);
        check(original != null, "MSDF range metadata loaded");
        atlas.set(font, null);
        try {
            seed(font, false, false);
            State before = State.capture();
            MsdfRenderer.renderText(font, "AV Цвет", 14, 0xCCFFFFFF, matrix, 20, 40, 0);
            vorga.phazeclient.api.system.shape.batched.GuiBatch.flush();
            check(MsdfRenderer.isUsingFallback(), "missing atlas selects fallback");
            check(MsdfRenderer.getLastFailure() instanceof NullPointerException, "missing atlas diagnostic retained");
            check(before.equals(State.capture()), "failure and immediately flushed vanilla fallback restore state");
            Throwable diagnostic = MsdfRenderer.getLastFailure();
            MsdfRenderer.renderText(font, "AV Цвет", 7, -1, matrix, 20, 60, 0);
            vorga.phazeclient.api.system.shape.batched.GuiBatch.flush();
            check(MsdfRenderer.getLastFailure() == diagnostic, "subsequent frames retain one diagnostic without retry/log spam");
            check(before.equals(State.capture()), "latched fallback restores state too");
        } finally {
            atlas.set(font, original);
            MsdfFonts.onResourcesReloaded();
        }
        check(!MsdfRenderer.isUsingFallback() && MsdfRenderer.getLastFailure() == null, "reload re-arms failed renderer");
        MsdfRenderer.renderText(font, "Recovered", 7, -1, matrix, 20, 80, 0);
        vorga.phazeclient.api.system.shape.batched.GuiBatch.flush();
        check(!MsdfRenderer.isUsingFallback(), "MSDF succeeds after recovery");
    }

    @SuppressWarnings("unchecked")
    private static void partialGlyphFailure(MsdfFont font, Matrix4f matrix) throws Exception {
        Field glyphField = field(MsdfFont.class, "glyphs");
        Int2ObjectMap<MsdfGlyph> original = (Int2ObjectMap<MsdfGlyph>) glyphField.get(font);
        Int2ObjectOpenHashMap<MsdfGlyph> injected = new Int2ObjectOpenHashMap<>(original) {
            private int lookups;
            @Override
            public MsdfGlyph get(int codepoint) {
                if (++lookups == 2) throw new IllegalStateException("Expected fixture failure after first glyph");
                return super.get(codepoint);
            }
        };
        glyphField.set(font, injected);
        MsdfGlyph[] direct = (MsdfGlyph[]) field(MsdfFont.class, "directGlyphs").get(font);
        MsdfGlyph[] directOriginal = direct.clone();
        java.util.Arrays.fill(direct, null);
        try {
            seed(font, true, true);
            State before = State.capture();
            MsdfRenderer.renderText(font, "AB", 9, -1, matrix, 20, 100, 0);
            vorga.phazeclient.api.system.shape.batched.GuiBatch.flush();
            check(MsdfRenderer.isUsingFallback(), "partial glyph failure selects fallback");
            check(before.equals(State.capture()), "partial glyph failure/fallback restores all incoming state");
            check(!GuiBatch.hasPending(), "partial glyphs are discarded");
            check(field(GuiBatch.class, "textureCount").getInt(null) == 0, "discard releases texture slots");
        } finally {
            glyphField.set(font, original);
            System.arraycopy(directOriginal, 0, direct, 0, direct.length);
            MsdfFonts.onResourcesReloaded();
        }
        check(!GuiBatch.hasPending(), "reload leaves no pending batch");
        check(font.getSampler().getMagFilter() == FilterMode.LINEAR, "reload restores atlas filtering");
        MsdfRenderer.renderText(font, "AB", 9, -1, matrix, 20, 120, 0);
        vorga.phazeclient.api.system.shape.batched.GuiBatch.flush();
        check(!MsdfRenderer.isUsingFallback(), "subsequent MSDF draw is not poisoned by the unfinished builder");
    }

    private static void seed(MsdfFont font, boolean tinted, boolean translucent) {
        GuiBatch.flush();
        check(!font.getTextureView().isClosed(), "atlas texture is live");
        PhazeGfx.setShaderColor(tinted ? 0.3F : 1, 0.6F, 0.8F, translucent ? 0.4F : 1);
    }

    private record State(float red, float green, float blue, float alpha, boolean recording, boolean pending,
            Matrix4f modelView, com.mojang.renderpearl.api.buffers.GpuBufferSlice projection,
            com.mojang.blaze3d.ProjectionType projectionType, Object captureTarget, Object extraction,
            java.util.List<Integer> scissor) {
        static State capture() {
            float[] color = PhazeGfx.getShaderColor();
            return new State(color[0], color[1], color[2], color[3], PhazeGfx.isRecording(), GuiBatch.hasPending(),
                    new Matrix4f(com.mojang.blaze3d.systems.RenderSystem.getModelViewStack()),
                    com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrixBuffer(),
                    com.mojang.blaze3d.systems.RenderSystem.getProjectionType(),
                    vorga.phazeclient.api.system.gfx.PhazeOffscreen.capturing(),
                    vorga.phazeclient.api.system.gfx.PhazeGui.extractingState(),
                    java.util.List.of(vorga.phazeclient.api.system.shape.batched.GuiClipState.isEnabled()?1:0,
                            vorga.phazeclient.api.system.shape.batched.GuiClipState.boxX(),
                            vorga.phazeclient.api.system.shape.batched.GuiClipState.boxY(),
                            vorga.phazeclient.api.system.shape.batched.GuiClipState.boxWidth(),
                            vorga.phazeclient.api.system.shape.batched.GuiClipState.boxHeight()));
        }
    }

    private static Field field(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static void near(float actual, float expected, String message) {
        check(Math.abs(actual - expected) < 0.001F, message);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
