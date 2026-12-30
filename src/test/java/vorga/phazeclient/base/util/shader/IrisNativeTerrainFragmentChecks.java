package vorga.phazeclient.base.util.shader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;

/** Source regression using actual native Iris1.12.3 driver submissions; never substitutes for GPU gates. */
public final class IrisNativeTerrainFragmentChecks {
    private static int passed;
    public static void main(String[] args) throws Exception {
        String vertex = resource("terrain.vert");
        String solid = resource("solid.frag"), cutout = resource("cutout.frag");
        require(sha(vertex).equals("14a8a7c242314c88ffafa8731a9ece11db3ef62bc43b725fad013e5e0851cf7f"), "Actual native vertex fixture hash");
        require(sha(solid).equals("c7561e7ec63c3b7d81620d2474fdd20634dbf094c82eacbf83e529082b242ba8"), "Actual native solid driver fixture hash");
        require(sha(cutout).equals("03696ba2fbc92bf1dc892d0aaff8b0f6e6ff078d0e72a2210e5e1e9708a714ca"), "Actual native cutout driver fixture hash");
        for (String source : List.of(solid, cutout)) {
            String output = IrisWorldColorShaderPatcher.patchProgram("sodium_terrain_solid", source, true, vertex);
            require(!output.equals(source), "Actual paired native terrain fragment must receive correction");
            for (String uniform : List.of("PhazeBlockColor", "PhazeBlockParams", "PhazeFluidColor", "PhazeFluidParams"))
                require(count(output, "uniform vec4 " + uniform + ";") == 1, "One real loose uniform declaration: " + uniform);
            require(count(output, "in float v_PhazeWorldColorFluid;") == 1, "Exactly one paired fragment varying");
            require(output.contains("if (params.z < 0.5) {\n        return color;\n    }"), "Disabled correction retains exact original-color early return");
            require(output.contains("texture(gtexture, probeTexcoord) * probeVertexColor"), "Keep actual pack texture and vertex-color formula");
            require(output.contains("if (sampled.a < 0.1f) discard;"), "Keep original alpha discard");
            require(output.contains("iris_FragData0 = sampled;\n    iris_FragData0 = phazeApplyWorldColorCorrection("), "Correction follows authentic primary output assignment");
            String injectedCall = "\n    iris_FragData0 = phazeApplyWorldColorCorrection(iris_FragData0, v_PhazeWorldColorFluid > 0.5 ? PhazeFluidColor : PhazeBlockColor, v_PhazeWorldColorFluid > 0.5 ? PhazeFluidParams : PhazeBlockParams);";
            int declarationStart = output.indexOf("\nin float v_PhazeWorldColorFluid;");
            int originalStart = output.indexOf("layout(std140) uniform u_Globals");
            require(declarationStart >= 0 && originalStart > declarationStart, "Only correction declarations precede real native declarations");
            String restored = output.substring(0, declarationStart) + "\n" + output.substring(originalStart);
            require(restored.replace(injectedCall, "").equals(source), "Removing only generated declarations/call reproduces entire real fragment byte-for-byte");
            require(IrisWorldColorShaderPatcher.patchProgram("sodium_terrain_solid", output, true, vertex).equals(output), "One patch per stage, idempotent");
            require(IrisWorldColorShaderPatcher.patchProgram("sodium_terrain_solid", source, true).equals(source), "Existing three-argument API does not invent a paired vertex");
            require(IrisWorldColorShaderPatcher.patchProgram("sodium_terrain_solid", source, true, null).equals(source), "Unpaired source unchanged");
            require(IrisWorldColorShaderPatcher.patchProgram("composite", source, true, vertex).equals(source), "Unrelated program name unchanged");
            require(IrisWorldColorShaderPatcher.patchProgram("sodium_shadow", source, true, vertex).equals(source), "Shadow program unchanged");
            require(IrisWorldColorShaderPatcher.patchProgram("sodium_terrain_solid", source, true, "void main() {}").equals(source), "Nonchunk paired vertex unchanged");
            String location1 = source.replace("layout(location = 0) out vec4 iris_FragData0;", "layout(location = 1) out vec4 iris_FragData0;");
            require(IrisWorldColorShaderPatcher.patchProgram("sodium_terrain_solid", location1, true, vertex).equals(location1), "Nonprimary output unchanged");
            String otherOutput = source.replace("iris_FragData0", "normalOutput");
            require(IrisWorldColorShaderPatcher.patchProgram("sodium_terrain_solid", otherOutput, true, vertex).equals(otherOutput), "Unknown output semantic unchanged");
            String unrelatedTexture = source.replace("gtexture", "normalTexture");
            require(IrisWorldColorShaderPatcher.patchProgram("sodium_terrain_solid", unrelatedTexture, true, vertex).equals(unrelatedTexture), "Different native texture layout unchanged");
            String noAssignment = source.replace("iris_FragData0 = sampled;", "// no primary write");
            require(IrisWorldColorShaderPatcher.patchProgram("sodium_terrain_solid", noAssignment, true, vertex).equals(noAssignment), "Do not add orphan declarations without output write");
            String multi = source.replace("uniform sampler2D gtexture;", "layout(location = 1) out vec4 normalOutput;\nuniform sampler2D gtexture;")
                    .replace("iris_FragData0 = sampled;", "normalOutput = vec4(0.0, 0.0, 1.0, 1.0);\n\tiris_FragData0 = sampled;");
            String multiPatched = IrisWorldColorShaderPatcher.patchProgram("sodium_terrain_solid", multi, true, vertex);
            require(multiPatched.contains("normalOutput = vec4(0.0, 0.0, 1.0, 1.0);"), "Secondary normal output preserved");
            require(!multiPatched.contains("normalOutput = phazeApplyWorldColorCorrection"), "Never tint nonprimary attachments");
        }
        for (String name : List.of("fragColor", "out_FragColor")) {
            String old = "#version 330 core\nuniform sampler2D u_BlockTex;\nout vec4 " + name + ";\nvoid main(){" + name + "=texture(u_BlockTex, vec2(0.5));}\n";
            String before = IrisWorldColorShaderPatcher.patchProgram("gbuffers_terrain", old, true);
            require(before.contains("phazeApplyWorldColorCorrection"), "Preserve previously supported fragment layout " + name);
            require(IrisWorldColorShaderPatcher.patchProgram("gbuffers_terrain", old, true, vertex).equals(before), "Paired overload preserves exact existing-layout output " + name);
        }
        System.out.println("Native Iris captured terrain fragment source regression: " + passed + " PASS");
        System.out.println("Real driver compilation/link/bind/uniforms/pixels require the unchanged opt-in active-pack GPU gate.");
    }
    private static String resource(String file) throws IOException {
        try (var input = IrisNativeTerrainFragmentChecks.class.getResourceAsStream("/fixtures/iris-native-terrain/" + file)) {
            if (input == null) throw new IOException("Missing tracked actual native shader fixture " + file);
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
    private static String sha(String source) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8))); }
    private static int count(String source, String token) { int count = 0, from = 0; while ((from = source.indexOf(token, from)) >= 0) { count++; from += token.length(); } return count; }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); passed++; }
}
