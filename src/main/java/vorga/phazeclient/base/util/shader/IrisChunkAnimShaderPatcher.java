package vorga.phazeclient.base.util.shader;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Adds the World Animator to the terrain vertex shaders Iris builds for a shader pack. They keep Sodium's
 * {@code _vert_init()}, so the section is moved right after its index is known, before the pack's own code
 * reads the position. Values come from the same buffer as without a pack; Iris programs are plain GL
 * programs, so mode and direction are an ordinary uniform (see {@code IrisSectionAnimBinding}).
 */
public final class IrisChunkAnimShaderPatcher {
    public static final String BUFFER_UNIFORM = "u_PhazeChunkAnim";
    public static final String PARAMS_UNIFORM = "u_PhazeChunkAnimParams";

    private static final Pattern DRAW_ID_ASSIGN = Pattern.compile("_draw_id\\s*=\\s*[^;]+;");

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
        Matcher drawId = DRAW_ID_ASSIGN.matcher(source);
        int declarationsAt = endOfLeadingDirectives(source);
        if (!drawId.find() || declarationsAt < 0 || declarationsAt > drawId.start()) {
            return source;
        }
        return source.substring(0, declarationsAt)
                + DECLARATIONS
                + source.substring(declarationsAt, drawId.end())
                + BODY
                + source.substring(drawId.end());
    }

    /** End of the last {@code #} line before the first declaration; {@code #extension} has to stay in front. */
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
