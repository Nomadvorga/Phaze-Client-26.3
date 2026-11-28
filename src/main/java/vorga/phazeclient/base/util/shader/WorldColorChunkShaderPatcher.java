package vorga.phazeclient.base.util.shader;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Adds the world colour correction to Sodium's terrain fragment shader as vanilla loads its source. The
 * parameters come from vanilla's {@code Globals} block, which {@code RenderPipelineBuilderWorldColorMixin}
 * adds to every pipeline using this shader. Fluid quads are marked with vertex alpha 254 by
 * {@code DefaultFluidRendererWorldColorMixin}; the shader restores the alpha.
 */
public final class WorldColorChunkShaderPatcher {
    public static final String SODIUM_NAMESPACE = "sodium";
    public static final String SODIUM_TERRAIN_SHADER = "blocks/block_layer_opaque";

    private static final Logger LOGGER = LoggerFactory.getLogger(WorldColorChunkShaderPatcher.class);
    private static final String FRAGMENT_FILE = "shaders/" + SODIUM_TERRAIN_SHADER + ".fsh";

    private static final String INCLUDE_ANCHOR = "#include <sodium:globals.glsl>";
    private static final String FUNCTION_ANCHOR = "vec4 calculateFinalColor(vec4 color)";
    private static final String VERTEX_COLOR_ANCHOR = "color *= v_Color;";
    private static final String OUTPUT_ANCHOR = "fragColor = calculateFinalColor(color);";
    private static final String OIT_FOG_ANCHOR = "vec4(u_FogColor.rgb * color.a, u_FogColor.a)";

    private static final String FUNCTIONS = """
            bool phazeWorldColorFluid() {
                return v_Color.a < 0.999;
            }

            vec4 phazeWorldColor(vec4 color) {
                return phazeWorldColorFluid()
                    ? phazeApply(color, PhazeFluidColor, PhazeFluidParams)
                    : phazeApply(color, PhazeBlockColor, PhazeBlockParams);
            }

            """;

    // With order-independent transparency the output is a weighted sum, so the correction has to go in
    // before the fog, on the colour and the fog colour alike.
    private static final String OUTPUT = """
            #ifdef OIT_ACCUMULATE
                fragColor = calculateFinalColor(phazeWorldColor(color));
                #else
                fragColor = phazeWorldColor(calculateFinalColor(color));
                #endif""";

    private WorldColorChunkShaderPatcher() {
    }

    public static boolean isSodiumTerrainFragment(String namespace, String path) {
        return SODIUM_NAMESPACE.equals(namespace) && FRAGMENT_FILE.equals(path);
    }

    public static boolean isSodiumTerrainShader(String namespace, String path) {
        return SODIUM_NAMESPACE.equals(namespace) && SODIUM_TERRAIN_SHADER.equals(path);
    }

    public static String patchFragment(String source) {
        if (source == null
                || !source.contains(INCLUDE_ANCHOR)
                || !source.contains(FUNCTION_ANCHOR)
                || !source.contains(VERTEX_COLOR_ANCHOR)
                || !source.contains(OUTPUT_ANCHOR)) {
            LOGGER.warn("Sodium's terrain shader has changed; the block and fluid colour correction is off");
            return source;
        }

        return source
                .replace(INCLUDE_ANCHOR, INCLUDE_ANCHOR + "\n#include <minecraft:globals.glsl>\n#include <phaze:world_color.glsl>")
                .replace(FUNCTION_ANCHOR, FUNCTIONS + FUNCTION_ANCHOR)
                .replace(OIT_FOG_ANCHOR, "vec4(phazeWorldColor(u_FogColor).rgb * color.a, u_FogColor.a)")
                .replace(VERTEX_COLOR_ANCHOR, "color *= phazeWorldColorFluid() ? vec4(v_Color.rgb, 1.0) : v_Color;")
                .replace(OUTPUT_ANCHOR, OUTPUT);
    }
}
