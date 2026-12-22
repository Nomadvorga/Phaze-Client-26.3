package vorga.phazeclient.base.util.shader;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class IrisChunkAnimShaderPatcher {
    public static final String BUFFER_UNIFORM = "u_PhazeChunkAnim";
    public static final String PARAMS_UNIFORM = "u_PhazeChunkAnimParams";

    private static final Pattern VERT_INIT = Pattern.compile("\\b_vert_init\\s*\\(\\s*\\)\\s*;");
    private static final Pattern CHUNK_FADE = Pattern.compile("\\bmc_chunkFade\\s*=(?!=)[^;]+;");

    private static final String DECLARATIONS = """

            uniform samplerBuffer u_PhazeChunkAnim;
            uniform vec4 u_PhazeChunkAnimParams;
            """;

    private static final String BODY = """

                if (u_PhazeChunkAnimParams.w != 0.0) {
                    int phazeAnimIndex = int(iris_RegionID * 256u + _draw_id);
                    float phazeAnim = phazeAnimIndex < textureSize(u_PhazeChunkAnim)
                        ? texelFetch(u_PhazeChunkAnim, phazeAnimIndex).r
                        : 0.0;
                    if (u_PhazeChunkAnimParams.w == 1.0) {
                        _vert_position += u_PhazeChunkAnimParams.xyz * phazeAnim;
                    } else if (u_PhazeChunkAnimParams.w == 3.0 && phazeAnim > 0.0) {
                        _vert_position = mix(vec3(8.0), _vert_position, 1.0 - phazeAnim);
                    }
                }
            """;

    private IrisChunkAnimShaderPatcher() {
    }

    public static String patch(String source) {
        if (source == null
                || source.contains(BUFFER_UNIFORM)
                || !source.contains("_vert_position")
                || !source.contains("iris_RegionID")) {
            return source;
        }
        Matcher init = VERT_INIT.matcher(source);
        int declarationsAt = endOfLeadingDirectives(source);
        if (!init.find() || declarationsAt < 0 || declarationsAt > init.start() || !source.contains("_draw_id")) {
            return source;
        }
        String body = BODY;
        if (CHUNK_FADE.matcher(source).find() && !source.contains("const float mc_chunkFade")) {
            body = BODY.replace("if (u_PhazeChunkAnimParams.w == 1.0)", """
                    if (u_PhazeChunkAnimParams.w >= 2.0) {
                                mc_chunkFade = 1.0 - phazeAnim;
                            }
                            if (u_PhazeChunkAnimParams.w == 1.0)""");
        }
        return source.substring(0, declarationsAt)
                + DECLARATIONS
                + source.substring(declarationsAt, init.end())
                + body
                + source.substring(init.end());
    }

    private static int endOfLeadingDirectives(String source) {
        int position = 0;
        int lastDirectiveEnd = -1;
        while (position < source.length()) {
            int lineEnd = source.indexOf('\n', position);
            if (lineEnd < 0) {
                lineEnd = source.length();
            }
            String line = source.substring(position, lineEnd).trim();
            if (line.startsWith("#")) {
                lastDirectiveEnd = lineEnd;
            } else if (!line.isEmpty() && !line.startsWith("//")) {
                break;
            }
            position = lineEnd + 1;
        }
        return lastDirectiveEnd;
    }
}
