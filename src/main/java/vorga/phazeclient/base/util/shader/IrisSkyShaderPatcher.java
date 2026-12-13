package vorga.phazeclient.base.util.shader;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Iris shader-pack sky patcher used by the GlShader compile hook.
 *
 * <p>Scope:
 * <ul>
 *   <li>Direct sky passes such as {@code gbuffers_skybasic},
 *       {@code gbuffers_skytextured}, {@code d0_sky_map}, etc.</li>
 *   <li>Composite passes that assemble the final sky only on pixels
 *       where the depth buffer says "this is sky" (used by packs like
 *       Sildur's).</li>
 * </ul>
 *
 * <p>The patcher stays fail-open. If the source doesn't look like one
 * of the recognised sky paths, it's returned unchanged.
 */
public final class IrisSkyShaderPatcher {

    private static final String PATCH_MARKER = "phaze_apply_sky_tint";

    private static final Pattern UNIFORM_SKY_COLOR_DECL = Pattern.compile(
            "\\buniform\\s+vec3\\s+skyColor\\s*;"
    );

    private static final Pattern OUT_DECL = Pattern.compile(
            "(?m)^\\s*(?:layout\\s*\\([^\\n]+\\)\\s*)?out\\s+vec[34]\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*;"
    );

    private static final Pattern GL_FRAGDATA_ASSIGN = Pattern.compile(
            "(gl_FragData\\s*\\[\\s*\\d+\\s*\\])\\s*="
    );

    private static final String HELPERS =
              "\nvec3 phaze_apply_sky_tint(vec3 color) {"
            + "\n    float phazeSkyLum = max(dot(skyColor, vec3(0.2126, 0.7152, 0.0722)), 0.0001);"
            + "\n    vec3 phazeSkyUnit = clamp(skyColor / phazeSkyLum, vec3(0.0), vec3(4.0));"
            + "\n    vec3 phazeSkyTinted = clamp(color * phazeSkyUnit, vec3(0.0), vec3(1.0));"
            + "\n    return mix(color, phazeSkyTinted, 0.78);"
            + "\n}\n";

    private IrisSkyShaderPatcher() {
    }

    public static String patch(String shaderName, String original) {
        if (shaderName == null || original == null || original.isEmpty()) {
            return original;
        }
        if (original.contains(PATCH_MARKER)) {
            return original;
        }
        if (isBslShader(shaderName, original)) {
            return original;
        }

        PatchMode mode = detectMode(shaderName, original);
        if (mode == PatchMode.NONE) {
            return original;
        }

        String outputToken = detectOutputToken(original);
        if (outputToken == null) {
            return original;
        }

        int insertAt = findUniformInsertionPoint(original);
        if (insertAt < 0) {
            return original;
        }

        Matcher uniform = UNIFORM_SKY_COLOR_DECL.matcher(original);
        String declarations = HELPERS;
        if (uniform.find()) {
            insertAt = uniform.end();
        } else {
            if (original.contains("skyColor")) return original;
            declarations = "\nuniform vec3 skyColor;" + HELPERS;
        }
        String patched = patchFinalColor(original, outputToken, mode, PATCH_MARKER);
        if (patched == original) return original;
        return patched.substring(0, insertAt) + declarations + patched.substring(insertAt);
    }

    private static PatchMode detectMode(String shaderName, String source) {
        String lowerName = shaderName.toLowerCase(Locale.ROOT);
        String lower = source.toLowerCase(Locale.ROOT);

        boolean obviousSkyName = lowerName.contains("sky")
                || lowerName.contains("skymap")
                || lowerName.contains("sky_map");
        boolean skyContent = lower.contains("/include/sky/")
                || lower.contains("draw_sky(")
                || lower.contains("getskycolor(")
                || lower.contains("mc_render_stage_custom_sky")
                || lower.contains("skybox")
                || lower.contains("defskybox");

        if (lowerName.contains("composite") || lowerName.contains("deferred") || lowerName.contains("final")) {
            return skyContent && lower.contains("bool sky =") && lower.contains("depthtex0")
                    ? PatchMode.COMPOSITE_SKY_ONLY : PatchMode.NONE;
        }
        if (obviousSkyName
                && !lowerName.contains("shadow")
                && !lowerName.contains("terrain")
                && !lowerName.contains("water")
                && !lower.contains("u_blocktex")) {
            return PatchMode.DIRECT;
        }

        return PatchMode.NONE;
    }

    private static String detectOutputToken(String source) {
        Matcher outMatcher = OUT_DECL.matcher(source);
        String fallback = null;
        while (outMatcher.find()) {
            String name = outMatcher.group(1);
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.contains("sky") || lower.contains("frag")) {
                return name;
            }
            if (fallback == null) {
                fallback = name;
            }
        }
        if (fallback != null) {
            return fallback;
        }

        Matcher fragData = GL_FRAGDATA_ASSIGN.matcher(source);
        String last = null;
        while (fragData.find()) {
            last = fragData.group(1).replaceAll("\\s+", "");
        }
        return last;
    }

    private static boolean isBslShader(String shaderName, String source) {
        String lowerName = shaderName.toLowerCase(Locale.ROOT);
        String lowerSource = source.toLowerCase(Locale.ROOT);
        return lowerName.contains("bsl")
                || lowerSource.contains("bsl shaders")
                || lowerSource.contains("capttatsu.com");
    }

    private static String patchFinalColor(String source, String outputToken, PatchMode mode, String helperName) {
        Pattern assignPattern = Pattern.compile("(" + Pattern.quote(outputToken) + "\\s*=\\s*[^;]+;)");
        Matcher matcher = assignPattern.matcher(source);
        int lastStart = -1;
        int lastEnd = -1;
        while (matcher.find()) {
            lastStart = matcher.start(1);
            lastEnd = matcher.end(1);
        }
        if (lastStart < 0) {
            return source;
        }

        StringBuilder patch = new StringBuilder(source.substring(lastStart, lastEnd));
        if (mode == PatchMode.COMPOSITE_SKY_ONLY) {
            patch.append("\n    if (sky) ").append(outputToken)
                    .append(".rgb = ").append(helperName).append("(").append(outputToken).append(".rgb);");
        } else {
            patch.append("\n    ").append(outputToken)
                    .append(".rgb = ").append(helperName).append("(").append(outputToken).append(".rgb);");
        }

        return source.substring(0, lastStart) + patch + source.substring(lastEnd);
    }

    private static int findUniformInsertionPoint(String source) {
        int charPos = 0;
        int lastDirectiveEnd = -1;
        while (charPos < source.length()) {
            int lineEnd = source.indexOf('\n', charPos);
            if (lineEnd < 0) lineEnd = source.length();
            String line = source.substring(charPos, lineEnd).trim();
            if (line.isEmpty() || line.startsWith("//")) {
                charPos = lineEnd + 1;
                continue;
            }
            if (line.startsWith("#")) {
                lastDirectiveEnd = lineEnd;
                charPos = lineEnd + 1;
                continue;
            }
            return lastDirectiveEnd >= 0 ? lastDirectiveEnd : charPos;
        }
        return lastDirectiveEnd;
    }

    private enum PatchMode {
        NONE,
        DIRECT,
        COMPOSITE_SKY_ONLY
    }
}
