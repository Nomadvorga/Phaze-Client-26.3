package vorga.phazeclient.implement.features.modules.hud;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.DynamicTexture;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;

/** Native26 ownership audit: uploads borrow CPU pixels; reset owns retirement. */
public final class MinimapUploadChecks {
    private static int checks;
    public static void main(String[] args) throws Exception {
        ClassNode surface = read(MinimapSurface.class);
        MethodNode upload = surface.methods.stream().filter(m -> m.name.equals("uploadChanges")).findFirst().orElseThrow();
        int writes = 0;
        boolean pixels = false;
        for (AbstractInsnNode instruction : upload.instructions) {
            if (!(instruction instanceof MethodInsnNode call)) continue;
            if (call.name.equals("writeToTexture")) {
                check(call.desc.equals("(Lcom/mojang/renderpearl/api/textures/GpuTexture;Ljava/nio/ByteBuffer;IIIIII)V"),
                        "native26 dirty rectangles use borrowed ByteBuffer uploads");
                writes++;
            }
            pixels |= call.owner.equals("com/mojang/blaze3d/platform/NativeImage") && call.name.equals("getPixelBytes");
            check(!call.name.equals("close") && !call.name.equals("memFree"), "upload never retires native image or reusable scratch");
        }
        check(writes == 1 && pixels, "native upload reads the current resident atlas bytes");
        MethodNode reset = surface.methods.stream().filter(m -> m.name.equals("reset")).findFirst().orElseThrow();
        boolean free = false, release = false;
        for (AbstractInsnNode instruction : reset.instructions) {
            if (!(instruction instanceof MethodInsnNode call)) continue;
            free |= call.owner.equals("org/lwjgl/system/MemoryUtil") && call.name.equals("memFree");
            release |= call.owner.equals("net/minecraft/client/renderer/texture/TextureManager") && call.name.equals("release");
        }
        check(free && release, "world/reset retires staging allocation and texture manager ownership");
        MethodNode textureUpload = read(DynamicTexture.class).methods.stream()
                .filter(m -> m.name.equals("upload")).findFirst().orElseThrow();
        for (AbstractInsnNode instruction : textureUpload.instructions) {
            if (instruction instanceof MethodInsnNode call)
                check(!call.name.equals("close"), "initial DynamicTexture upload retains its image");
        }
        for (int generation = 0; generation < 3; generation++) {
            try (NativeImage image = new NativeImage(512, 512, false)) {
                image.fillRect(0, 0, 512, 512, 0xFF151821);
                for (int tick = 0; tick < 100; tick++) {
                    int x = (tick & 31) * 16, y = ((tick * 7) & 31) * 16;
                    int color = 0xFF123456 + tick + generation;
                    image.fillRect(x, y, 16, 16, color);
                    var bytes = image.getPixelBytes();
                    check(bytes.remaining() == 512 * 512 * 4 && image.getPixel(x, y) == color
                                    && image.getPixel(x + 15, y + 15) == color,
                            "borrowed pixel storage remains reusable across tile updates and generations");
                }
            }
        }
        System.out.println("Minimap native26 upload ownership checks passed: " + checks + " (no GPU device)");
    }
    private static ClassNode read(Class<?> type) throws Exception {
        ClassNode node = new ClassNode();
        try (var input = type.getResourceAsStream("/" + type.getName().replace('.', '/') + ".class")) {
            if (input == null) throw new AssertionError("Missing native bytecode " + type.getName());
            new ClassReader(input).accept(node, 0);
        }
        return node;
    }
    private static void check(boolean success, String message) {
        checks++;
        if (!success) throw new AssertionError(message);
    }
}
