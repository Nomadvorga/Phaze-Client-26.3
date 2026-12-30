package vorga.phazeclient.implement.features.modules.feedback;

import com.mojang.blaze3d.platform.NativeImage;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import vorga.phazeclient.mixins.OverlayTextureMixin;

/** Exercises the production pixel writer on a real native image, without a GPU. */
public final class HitColorOverlayChecks {
    private static int checks;
    public static void main(String[] args) throws Exception {
        var write = OverlayTextureMixin.class.getDeclaredMethod("phaze$writeHurtPixels", NativeImage.class, int.class);
        var color = OverlayTextureMixin.class.getDeclaredMethod("getColorInt", int.class, int.class, int.class, int.class);
        write.setAccessible(true); color.setAccessible(true);
        int untouched = 0x13579BDF;
        try (NativeImage image = new NativeImage(16, 16, false)) {
            for (int argb : new int[]{0x00123456,0x01123456,0x7F123456,0x80123456,0xFE123456,0xFF123456,0xAAFF0000}) {
                int overlay = (int) color.invoke(null, argb >>> 16 & 255, argb >>> 8 & 255, argb & 255, argb >>> 24);
                check(overlay == ((255 - (argb >>> 24)) << 24 | argb & 0xFFFFFF), "source hurt alpha is inverted once; RGB is ARGB");
                for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) image.setPixel(x, y, untouched);
                write.invoke(null, image, overlay);
                for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++)
                    check(image.getPixel(x, y) == (y < 8 ? overlay : untouched), "only the top eight hurt rows change, including channel order and alpha");
            }
        }
        ClassNode mixin = new ClassNode();
        try (var stream = HitColorOverlayChecks.class.getClassLoader().getResourceAsStream("vorga/phazeclient/mixins/OverlayTextureMixin.class")) {
            if (stream == null) throw new AssertionError("missing production overlay mixin");
            new ClassReader(stream).accept(mixin, 0);
        }
        MethodNode update = mixin.methods.stream().filter(method -> method.name.equals("setColor")).findFirst().orElseThrow();
        check(calls(update, "vorga/phazeclient/mixins/OverlayTextureMixin", "phaze$writeHurtPixels") == 1, "update executes the tested native pixel writer");
        check(calls(update, "net/minecraft/client/renderer/texture/DynamicTexture", "upload") == 1, "update uploads the actual native texture once");
        MethodNode writer = mixin.methods.stream().filter(method -> method.name.equals("phaze$writeHurtPixels")).findFirst().orElseThrow();
        check(calls(writer, "com/mojang/blaze3d/platform/NativeImage", "setPixel") == 1, "pixel write uses a real mapped native API");
        for (MethodNode method : mixin.methods) for (var instruction : method.instructions)
            if (instruction instanceof MethodInsnNode call)
                check(!call.owner.startsWith("java/lang/reflect/") && !call.name.equals("getDeclaredMethod"), "production never guesses intermediary method names through reflection");
        
        System.out.println("HitColorOverlayChecks: " + checks + " checks passed (real native image)");
    }
    private static long calls(MethodNode method, String owner, String name) {
        long result = 0;
        for (var instruction : method.instructions)
            if (instruction instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)) result++;
        return result;
    }
    private static void check(boolean value, String message) { checks++; if (!value) throw new AssertionError(message); }
}
