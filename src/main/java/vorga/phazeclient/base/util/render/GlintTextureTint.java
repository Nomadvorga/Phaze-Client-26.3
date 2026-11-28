package vorga.phazeclient.base.util.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.GpuTexture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.ReloadableTexture;
import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.resources.Identifier;
import vorga.phazeclient.implement.features.modules.other.GlintColorizer;
import org.lwjgl.system.MemoryUtil;

/**
 * Colours the enchantment glint by multiplying the pixels of the two vanilla glint textures. Entity and item
 * shaders sample the glint themselves and there is no global shader colour, so the texture is the one place
 * every glint pass reads. Render thread only, and never while a render pass is open.
 */
public final class GlintTextureTint {
    private static final int WHITE = 0xFFFFFFFF;
    /** The glint shader used to drop fragments whose tinted alpha fell below 0.1. */
    private static final int DISCARD_ALPHA = 26;
    private static final int[] CHANNEL_A = new int[256], CHANNEL_R = new int[256],
            CHANNEL_G = new int[256], CHANNEL_B = new int[256];

    private static final Slot[] SLOTS = {
            new Slot(ItemFeatureRenderer.ENCHANTED_GLINT_ITEM),
            new Slot(ItemFeatureRenderer.ENCHANTED_GLINT_ARMOR)
    };

    private GlintTextureTint() {
    }

    /** Once per frame, before anything is drawn. */
    public static void update() {
        GlintColorizer module = GlintColorizer.getInstance();
        int tint = module != null && module.isEnabled() ? module.getActiveGlintColor() : WHITE;
        for (Slot slot : SLOTS) {
            slot.apply(tint);
        }
    }

    private static final class Slot {
        private final Identifier id;
        /** The texture {@link #original} was read for; a resource reload replaces it. */
        private GpuTexture gpu;
        private boolean loaded;
        private int[] original;
        private NativeImage tinted;
        private int appliedTint = WHITE;

        private Slot(Identifier id) {
            this.id = id;
        }

        private void apply(int tint) {
            if (tint == WHITE && appliedTint == WHITE) {
                return;
            }
            AbstractTexture texture = Minecraft.getInstance().getTextureManager().getTexture(id);
            GpuTexture current;
            try {
                current = texture.getTexture();
            } catch (IllegalStateException notLoaded) {
                return;
            }
            if (current != gpu) {
                forget();
                gpu = current;
            }
            if (tint == appliedTint) {
                return;
            }
            if (!loaded) {
                load(texture, current);
            }
            if (original == null) {
                return;
            }

            // Per channel, every source value has one result for this tint.
            int[] alpha = CHANNEL_A, red = CHANNEL_R, green = CHANNEL_G, blue = CHANNEL_B;
            int tintA = tint >>> 24;
            int tintR = (tint >> 16) & 0xFF;
            int tintG = (tint >> 8) & 0xFF;
            int tintB = tint & 0xFF;
            for (int c = 0; c < 256; c++) {
                alpha[c] = scale(c, tintA);
                red[c] = scale(c, tintR);
                green[c] = scale(c, tintG);
                blue[c] = scale(c, tintB);
            }
            boolean discard = tint != WHITE;
            int[] source = original;
            long out = tinted.getPointer();
            for (int i = 0, pixels = source.length; i < pixels; i++, out += 4L) {
                int abgr = source[i];
                int a = alpha[abgr >>> 24];
                int pixel = discard && a < DISCARD_ALPHA
                        ? a << 24
                        : a << 24 | blue[(abgr >> 16) & 0xFF] << 16 | green[(abgr >> 8) & 0xFF] << 8 | red[abgr & 0xFF];
                MemoryUtil.memPutInt(out, pixel);
            }
            RenderSystem.getDevice().createCommandEncoder().writeToTexture(current, tinted);
            appliedTint = tint;
        }

        private void forget() {
            loaded = false;
            original = null;
            appliedTint = WHITE;
            if (tinted != null) {
                tinted.close();
                tinted = null;
            }
        }

        private void load(AbstractTexture texture, GpuTexture current) {
            loaded = true;
            if (!(texture instanceof ReloadableTexture reloadable)) {
                return;
            }
            try (TextureContents contents = reloadable.loadContents(Minecraft.getInstance().getResourceManager())) {
                NativeImage image = contents.image();
                if (image.getWidth() != current.getWidth(0) || image.getHeight() != current.getHeight(0)) {
                    return;
                }
                original = image.getPixelsABGR();
                tinted = new NativeImage(image.getWidth(), image.getHeight(), false);
            } catch (Exception unreadable) {
                original = null;
            }
        }

        private static int scale(int channel, int tint) {
            return (channel * tint + 127) / 255;
        }
    }
}
