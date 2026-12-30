package vorga.phazeclient.implement.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import vorga.phazeclient.api.system.draw.GuiProjection;
import vorga.phazeclient.api.system.hud.HudCapture;
import vorga.phazeclient.testsupport.ClientGpu;

import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.util.FormattedCharSequence;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;

import java.util.ArrayList;
import java.util.Arrays;

public final class HudTextDrawClientProbe {
    private HudTextDrawClientProbe() {}

    private static final ThreadLocal<NativeTextObservation> TEXT_OBSERVATION = new ThreadLocal<>();
    private static final ThreadLocal<PhazeGraphics> TEXT_CONTEXT = new ThreadLocal<>();

    private static final class CaptureAccess {
        private static final VarHandle ACTIVE = field("active", HudCapture.class, true);
        private static final VarHandle TARGET = field("target", PhazeOffscreen.class, false);
        private static VarHandle field(String name, Class<?> type, boolean isStatic) {
            try {
                var lookup = MethodHandles.privateLookupIn(HudCapture.class, MethodHandles.lookup());
                return isStatic ? lookup.findStaticVarHandle(HudCapture.class, name, type)
                        : lookup.findVarHandle(HudCapture.class, name, type);
            } catch (ReflectiveOperationException failure) { throw new ExceptionInInitializerError(failure); }
        }
    }

    /** Test mixin scope only; the submission count changes exclusively after native Node.addText. */
    public static PhazeGraphics enterNativeTextContext(PhazeGraphics context) {
        PhazeGraphics previous = TEXT_CONTEXT.get();
        TEXT_CONTEXT.set(context);
        return previous;
    }

    public static void restoreNativeTextContext(PhazeGraphics previous) {
        if (previous == null) TEXT_CONTEXT.remove(); else TEXT_CONTEXT.set(previous);
    }

    public static void observeNativeText(GuiRenderState receiver, GuiTextRenderState submitted) {
        NativeTextObservation observation = TEXT_OBSERVATION.get();
        if (observation == null) return;
        HudCapture owner = (HudCapture) CaptureAccess.ACTIVE.get();
        observation.record(TEXT_CONTEXT.get(), receiver, owner,
                owner == null ? null : CaptureAccess.TARGET.get(owner), PhazeOffscreen.capturing(),
                HudTextAccess.TEXT.get(submitted));
    }

    private static NativeTextObservation expectNativeText(PhazeGraphics context, HudCapture owner,
                                                          PhazeOffscreen target, FormattedCharSequence text) {
        if (text == null || owner == null || CaptureAccess.ACTIVE.get() != owner
                || CaptureAccess.TARGET.get(owner) != target || PhazeOffscreen.capturing() != target)
            throw new AssertionError("Ordered label requires its original active capture, target and text identity");
        NativeTextObservation observation = new NativeTextObservation(context, context.vanilla().guiRenderState,
                owner, target, text, TEXT_OBSERVATION.get());
        TEXT_OBSERVATION.set(observation);
        return observation;
    }

    private static final class NativeTextObservation implements AutoCloseable {
        private final Object context, state, owner, target, text;
        private final NativeTextObservation previous;
        private int submissions;
        private Object observedContext;
        NativeTextObservation(Object context, Object state, Object owner, Object target, Object text,
                              NativeTextObservation previous) {
            this.context = context; this.state = state; this.owner = owner; this.target = target;
            this.text = text; this.previous = previous;
        }
        void record(Object actualContext, Object actualState, Object actualOwner, Object ownerTarget,
                    Object actualTarget, Object actualText) {
            if (actualContext == context && actualState == state && actualOwner == owner
                    && ownerTarget == target && actualTarget == target && actualText == text) {
                submissions++;
                observedContext = actualContext;
            }
        }
        void verify() {
            if (submissions != 1 || observedContext != context)
                throw new AssertionError("Ordered label missed its native enqueue. Draws=" + submissions
                        + ", current context=" + (observedContext == context));
        }
        @Override public void close() {
            if (TEXT_OBSERVATION.get() != this) throw new IllegalStateException("Text observations must close in reverse order");
            if (previous == null) TEXT_OBSERVATION.remove(); else TEXT_OBSERVATION.set(previous);
        }
    }


    public static void verify(Minecraft client) {
        int scale = client.getWindow().getGuiScale();
        var target = ClientGpu.framebuffer("hud-ordered-labels", 128 * scale, 80 * scale, true);
        byte[] reference = null;
        GuiTextRenderState firstLayout = null;
        HudTextDraw.invalidateWidths();
        try (GuiProjection.TargetSize ignored = GuiProjection.targetSize(128, 80)) {
            GuiProjection.begin();
            try {
                for (int pass = 0; pass < 13; pass++) {
                    // Initial reference, two replays, then fresh reference/replay pairs for each changed scene.
                    boolean cached = pass == 1 || (pass > 0 && pass % 2 == 0);
                    int variant = Math.max(0, (pass - 1) / 2);
                    ClientGpu.clear(target, 0);
                    var context = ClientGpu.context(client);
                    try (HudCapture capture = HudCapture.begin(target)) {
                        var matches = new ArrayList<GuiTextRenderState>();
                        scene(context, client, cached, variant, matches, capture, target);
                        if (cached) {
                            if (matches.size() != 1 || pass == 2 && matches.getFirst() != firstLayout)
                                throw new AssertionError("HUD layout pass " + pass + ", matching submissions " + matches.size());
                            var current = matches.getFirst();
                            if (pass == 1) firstLayout = current;
                            if (variant > 0) {
                                if (current == firstLayout || current.bounds() == null || current.bounds().equals(firstLayout.bounds()))
                                    throw new AssertionError("Moving text must have independent clipped bounds");
                                if ((current.ensurePrepared() == firstLayout.ensurePrepared()) != (variant == 1 || variant == 3))
                                    throw new AssertionError("Glyph reuse differs from color key in variant " + variant);
                                if ((variant == 2 || variant >= 4) && !(current.ensurePrepared() instanceof HudGlyphTint))
                                    throw new AssertionError("Color change must preserve glyph positions in variant " + variant);
                            }
                        }
                        capture.commit();
                    }
                    byte[] pixels = ClientGpu.readRgba(target);
                    if (!cached) {
                        reference = pixels;
                        // Only the translated labels occupy the bottom half of the framebuffer (GL origin is bottom-left).
                        boolean visible = false;
                        for (int i = 3; i < pixels.length / 2; i += 4) visible |= pixels[i] != 0;
                        if (!visible) {
                            saveEmptyReference(client, target.width(), target.height(), pass, variant, scale, pixels);
                            throw new AssertionError("Empty vanilla HUD text reference");
                        }
                    } else {
                        int mismatch = Arrays.mismatch(reference, pixels);
                        if (mismatch >= 0) throw new AssertionError("HUD label pass " + pass + " differs at byte " + mismatch);
                    }
                }
            } finally {
                GuiProjection.end();
            }
        } finally {
            target.close();
            HudTextDraw.invalidateWidths();
        }
        System.out.println("HUD label ordering matches vanilla RGBA on replay, motion, clipping and color changes");
    }

    /** Failure-only CPU diagnostics. Snapshots are Java caches after capture close, never GL queries. */
    private static void saveEmptyReference(Minecraft client, int width, int height, int pass, int variant,
                                           int scale, byte[] pixels) {
        try {
            var metadata = new com.google.gson.JsonObject();
            metadata.addProperty("kind", "empty-reference");
            metadata.addProperty("format", "RGBA8");
            metadata.addProperty("rawOrigin", "lower-left");
            metadata.addProperty("pngOrigin", "top-left, rows flipped from raw");
            metadata.addProperty("width", width);
            metadata.addProperty("height", height);
            metadata.addProperty("pass", pass);
            metadata.addProperty("variant", variant);
            metadata.addProperty("scale", scale);
            metadata.addProperty("cached", false);
            metadata.addProperty("sampledAlphaByteStart", 3);
            metadata.addProperty("sampledAlphaByteEndExclusive", pixels.length / 2);
            metadata.addProperty("snapshotTiming", "after readRgba and HudCapture.close; before GuiProjection.end; clip cache is NOT draw-time GL state");
            metadata.addProperty("targetGuiWidthHint", GuiProjection.width(-1));
            metadata.addProperty("targetGuiHeightHint", GuiProjection.height(-1));
            metadata.addProperty("projectionType", String.valueOf(RenderSystem.getProjectionType()));
            metadata.addProperty("projectionSlicePresent", RenderSystem.getProjectionMatrixBuffer() != null);
            metadata.addProperty("projectionMatrixStorage", "native26 GpuBufferSlice; values are not mapped or read by diagnostics");
            metadata.add("modelViewColumnMajor", new com.google.gson.Gson().toJsonTree(
                    RenderSystem.getModelViewStack().get(new float[16])));
            metadata.addProperty("postCaptureClipCacheEnabled", vorga.phazeclient.api.system.shape.batched.GuiClipState.isEnabled());
            metadata.add("postCaptureClipCacheBox", new com.google.gson.Gson().toJsonTree(new int[]{
                    vorga.phazeclient.api.system.shape.batched.GuiClipState.boxX(),
                    vorga.phazeclient.api.system.shape.batched.GuiClipState.boxY(),
                    vorga.phazeclient.api.system.shape.batched.GuiClipState.boxWidth(),
                    vorga.phazeclient.api.system.shape.batched.GuiClipState.boxHeight()}));
            metadata.addProperty("sceneTranslatedScissorEnabled", variant > 0);
            metadata.add("sceneTranslatedScissorLogicalBounds", new com.google.gson.Gson().toJsonTree(
                    new int[]{34 + variant, 38, 98, 78}));
            int alphaPixels = 0, sampledAlphaPixels = 0;
            for (int i = 3; i < pixels.length; i += 4) if (pixels[i] != 0) {
                alphaPixels++;
                if (i < pixels.length / 2) sampledAlphaPixels++;
            }
            metadata.addProperty("nonzeroAlphaPixels", alphaPixels);
            metadata.addProperty("sampledNonzeroAlphaPixels", sampledAlphaPixels);
            metadata.addProperty("referenceBytes", pixels.length);
            metadata.addProperty("referenceSha256", java.util.HexFormat.of().formatHex(
                    java.security.MessageDigest.getInstance("SHA-256").digest(pixels)));
            var sandbox = client.gameDirectory.toPath().toAbsolutePath().normalize();
            if (System.getProperty("fabric.client.gametest") == null || sandbox.getParent() == null
                    || !sandbox.getParent().getFileName().equals(java.nio.file.Path.of("build")))
                throw new java.io.IOException("HUD diagnostics require the isolated build/ game-test runner");
            var parent = sandbox.resolve("diagnostics/hud-ordered-labels");
            java.nio.file.Files.createDirectories(parent);
            var output = java.nio.file.Files.createTempDirectory(parent, "empty-pass-" + pass + "-");
            java.nio.file.Files.write(output.resolve("reference.rgba"), pixels, java.nio.file.StandardOpenOption.CREATE_NEW);
            java.nio.file.Files.writeString(output.resolve("metadata.json"), metadata.toString() + "\n",
                    java.nio.charset.StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE_NEW);
            writeMismatchPng(output.resolve("reference.png"), width, height, pixels);
            System.out.println("HUD empty reference diagnostics: " + output.toAbsolutePath());
        } catch (Throwable failure) {
            System.err.println("HUD empty reference diagnostics failed: " + failure);
        }
    }

    private static void writeMismatchPng(java.nio.file.Path path, int width, int height, byte[] rgba)
            throws java.io.IOException {
        var image = new java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
            int i = (y * width + x) * 4;
            int argb = (rgba[i + 3] & 255) << 24 | (rgba[i] & 255) << 16
                    | (rgba[i + 1] & 255) << 8 | rgba[i + 2] & 255;
            image.setRGB(x, height - 1 - y, argb);
        }
        if (!javax.imageio.ImageIO.write(image, "PNG", path.toFile()))
            throw new java.io.IOException("No PNG writer");
    }

    private static void scene(PhazeGraphics context, Minecraft client, boolean cached, int variant,
                              ArrayList<GuiTextRenderState> matches, HudCapture owner, PhazeOffscreen target) {
        String text = "Скорость 120";
        if (cached) {
            try (NativeTextObservation submitted = expectNativeText(context, owner, target, HudTextDraw.orderedText(client.font, text))) {
                HudTextDraw.renderHudTextColoredWithAlpha(context, client, text, 8.4f, 7.6f, 8, true, 0x59C6EE, 213);
                submitted.verify();
            }
        } else context.drawString(client.font, text, 8, 8, 0xD559C6EE, true);
        context.fill(10, 12, 64, 15, 0xAB341EBA);
        context.enableScissor(16, 10, 75, 41);
        try {
            if (cached) HudTextDraw.renderHudTextColoredWithAlpha(context, client, text, 6.25f, 11.5f, 12, false, 0xFFD152, 179);
            else {
                context.pose().pushPose();
                try {
                    context.pose().translate(6.25f, 11.5f, 0);
                    context.pose().scale(1.5f, 1.5f, 1);
                    context.drawString(client.font, text, 0, 0, 0xB3FFD152, false);
                } finally { context.pose().popPose(); }
            }
        } finally { context.disableScissor(); }
        if (variant > 0) context.enableScissor(34 + variant, 38, 98, 78);
        context.pose().pushPose();
        try {
            context.pose().translate(19.25f + 3 * variant, 35.75f, 0);
            float scale = variant == 0 ? 0.875f : 1.125f;
            context.pose().scale(scale, scale, 1);
            int tint = switch (variant) {
                case 2 -> 0xFFBA579A;
                case 4 -> 0x992675A3;
                case 5 -> 0x5F9026A3;
                default -> 0xFFAAF57D;
            };
            for (String label : new String[]{text, "Скорость 121", "FPS 120 שלום", "§aFPS 120"}) {
                if (cached) HudTextDraw.renderHudTextColoredWithAlpha(context, client, label, 3, 1, 8, true, tint, tint >>> 24);
                else context.drawString(client.font, label, 3, 1, tint, true);
                context.pose().translate(0, 11, 0);
            }
            // Disabling the scissor submits and clears the queue. Inspect while its layer is still active.
            if (cached) {
                var ordered = HudTextDraw.orderedText(client.font, "Скорость 121");
                context.vanilla().guiRenderState.forEachText(state -> {
                    if (HudTextAccess.TEXT.get(state) == ordered) matches.add(state);
                });
            }
        } finally {
            context.pose().popPose();
            if (variant > 0) context.disableScissor();
        }
    }
}
