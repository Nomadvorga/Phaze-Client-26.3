package vorga.phazeclient.base.util.shader;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Adds the World Animator to Sodium's terrain shader: the vertex stage reads one float per section from
 * {@code u_PhazeChunkAnim} (see {@code SodiumSectionAnimBuffer}) and slides or scales the section; the
 * fragment stage blends a fading section towards the fog colour. Mode and direction come from
 * {@code PhazeChunkAnim} in the mod's {@code Globals} block.
 */
public final class SodiumChunkAnimShaderPatcher {
    private static final Logger LOGGER = LoggerFactory.getLogger(SodiumChunkAnimShaderPatcher.class);
    public static final String VERTEX_FILE = "shaders/" + WorldColorChunkShaderPatcher.SODIUM_TERRAIN_SHADER + ".vsh";
    public static final String FRAGMENT_FILE = "shaders/" + WorldColorChunkShaderPatcher.SODIUM_TERRAIN_SHADER + ".fsh";

    private static final String INCLUDE_ANCHOR = "#include <sodium:globals.glsl>";
    private static final String UNIFORM_ANCHOR = "uniform isamplerBuffer u_SectionTimeInfo;";
    private static final String VERTEX_INIT_ANCHOR = "_vert_init();";
    private static final String REGION_ID_ANCHOR = "uint u_RegionID;";
    private static final String FUNCTION_ANCHOR = "vec4 calculateFinalColor(vec4 color)";
    private static final String FRAGMENT_INPUT_ANCHOR = "uniform sampler2D u_BlockTex;";
    private static final String OUTPUT_ANCHOR = "fragColor = calculateFinalColor(color);";

    // Sodium Extra 0.9.x reserves terrain varyings 4 and 5 for planar and cylindrical fog distances.
    private static final String VARYING = "layout(location = 6) %s float v_PhazeChunkAnimFade;";

    private static final String VERTEX_DECLARATIONS = """

            uniform samplerBuffer u_PhazeChunkAnim;
            """ + VARYING.formatted("out");

    private static final String VERTEX_BODY = """

                int phazeAnimMode = int(PhazeChunkAnim.w);
                float phazeAnim = 0.0;
                if (phazeAnimMode != 0) {
                    int phazeAnimIndex = int(u_RegionID * 256u + _draw_id);
                    if (phazeAnimIndex < textureSize(u_PhazeChunkAnim)) {
                        phazeAnim = texelFetch(u_PhazeChunkAnim, phazeAnimIndex).r;
                    }
                }
                if (phazeAnimMode == 1) {
                    _vert_position += PhazeChunkAnim.xyz * phazeAnim;
                } else if (phazeAnimMode == 3 && phazeAnim > 0.0) {
                    _vert_position = mix(vec3(8.0), _vert_position, 1.0 - phazeAnim);
                }
                v_PhazeChunkAnimFade = phazeAnimMode >= 2 ? 1.0 - phazeAnim : 1.0;
            """;

    private static final String FRAGMENT_FUNCTION = """
            vec4 phazeChunkAnimFade(vec4 color) {
                if (v_PhazeChunkAnimFade >= 1.0) {
                    return color;
                }
                #ifdef OIT_ACCUMULATE
                vec3 fog = u_FogColor.rgb * color.a;
                #else
                vec3 fog = u_FogColor.rgb;
                #endif
                return vec4(mix(color.rgb, fog, 1.0 - v_PhazeChunkAnimFade), color.a);
            }

            """;

    private static volatile boolean enabled;

    private SodiumChunkAnimShaderPatcher() {
    }

    public static boolean isSodiumTerrainVertex(String namespace, String path) {
        return WorldColorChunkShaderPatcher.SODIUM_NAMESPACE.equals(namespace) && VERTEX_FILE.equals(path);
    }

    /**
     * Called with both sources before either is patched. The fragment stage reads a varying only the patched
     * vertex stage writes, so the two are patched together or not at all.
     */
    public static void inspect(String vertex, String fragment) {
        boolean present = vertex != null && fragment != null;
        enabled = present
                && vertex.contains(INCLUDE_ANCHOR)
                && vertex.contains(UNIFORM_ANCHOR)
                && vertex.contains(VERTEX_INIT_ANCHOR)
                && vertex.contains(REGION_ID_ANCHOR)
                && fragment.contains(FUNCTION_ANCHOR)
                && fragment.contains(FRAGMENT_INPUT_ANCHOR)
                && fragment.contains(OUTPUT_ANCHOR);
        if (present && !enabled) {
            LOGGER.warn("Sodium's terrain shader has changed; World Animator is off");
        }
    }

    public static String patchVertex(String source) {
        if (!enabled || source == null) {
            return source;
        }
        return source
                .replace(INCLUDE_ANCHOR, INCLUDE_ANCHOR + "\n#include <minecraft:globals.glsl>")
                .replace(UNIFORM_ANCHOR, UNIFORM_ANCHOR + VERTEX_DECLARATIONS)
                .replace(VERTEX_INIT_ANCHOR, VERTEX_INIT_ANCHOR + VERTEX_BODY);
    }

    /** Run before the world colour patch, so the fade is applied to the tinted colour. */
    public static String patchFragment(String source) {
        if (!enabled || source == null) {
            return source;
        }
        return source
                .replace(FRAGMENT_INPUT_ANCHOR, VARYING.formatted("in") + "\n" + FRAGMENT_INPUT_ANCHOR)
                .replace(FUNCTION_ANCHOR, FRAGMENT_FUNCTION + FUNCTION_ANCHOR)
                .replace(OUTPUT_ANCHOR, OUTPUT_ANCHOR + "\n    fragColor = phazeChunkAnimFade(fragColor);");
    }
}
