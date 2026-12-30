package vorga.phazeclient.test.irisprobe;

import java.util.regex.Pattern;

/** Acceptance of captured final sources; never patches or supplies missing native tokens. */
public final class ProbeSourceChecks {
    private ProbeSourceChecks() {}

    public static boolean nativeTerrainVertex(String s) {
        return s != null && s.contains("_vert_position") && s.contains("iris_RegionID") && s.contains("_draw_id");
    }

    public static void requireTerrainPair(String vertex, String fragment) {
        require(nativeTerrainVertex(vertex), "No actual native region-buffer terrain vertex source");
        require(count(vertex, "uniform samplerBuffer u_PhazeChunkAnim;") == 1, "Native sampler ABI must be inserted once");
        require(count(vertex, "uniform vec4 u_PhazeChunkAnimParams;") == 1, "Native params ABI must be inserted once");
        require(!vertex.contains("u_PhazeChunkAnimMode"), "Generic and native animation ABIs coexist");
        require(Pattern.compile("iris_RegionID\\s*\\*\\s*256u\\s*\\+\\s*_draw_id").matcher(vertex).find(), "Wrong native region/section index");
        require(vertex.contains("u_PhazeChunkAnimParams.w == 3.0") && vertex.contains("mix(vec3(8.0), _vert_position, 1.0 - phazeAnim)"), "Missing native section-centred Scale mode3");
        var init = Pattern.compile("\\b_vert_init\\s*\\(\\s*\\)\\s*;").matcher(vertex);
        require(init.find(), "Missing actual native decode call");
        int body = vertex.indexOf("int phazeAnimIndex");
        require(body > init.end(), "Animation is not after real native vertex decode");
        require(Pattern.compile("\\s*if\\s*\\(\\s*u_PhazeChunkAnimParams\\.w\\s*!=\\s*0\\.0\\s*\\)\\s*\\{\\s*")
                        .matcher(vertex.substring(init.end(), body)).matches(),
                "Animation must immediately follow native decode, before pre-existing transforms");
        require(vertex.contains("out float v_PhazeWorldColorFluid;"), "Missing terrain vertex world-color varying");
        require(fragment != null && fragment.contains("in float v_PhazeWorldColorFluid;")
                && fragment.contains("phazeApplyWorldColorCorrection"), "Missing corresponding fragment world-color patch");
        for (String uniform : new String[]{"PhazeBlockColor", "PhazeBlockParams", "PhazeFluidColor", "PhazeFluidParams"}) {
            require(count(fragment, "uniform vec4 " + uniform + ";") == 1, "Missing/duplicate fragment uniform " + uniform);
        }
    }

    public static int count(String source, String needle) {
        int n = 0;
        for (int p = 0; (p = source.indexOf(needle, p)) >= 0; p += needle.length()) n++;
        return n;
    }

    public static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
