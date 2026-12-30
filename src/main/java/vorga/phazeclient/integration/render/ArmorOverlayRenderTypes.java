package vorga.phazeclient.integration.render;

import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.rendertype.*;
import net.minecraft.resources.Identifier;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Native armor layers with hurt-overlay sampling, retaining the integrated glint pipeline. */
public final class ArmorOverlayRenderTypes {
    private static final RenderPipeline PLAIN = withOverlay(RenderPipelines.ARMOR_CUTOUT_NO_CULL, "armor_overlay");
    private static final RenderPipeline GLINT = withOverlay(RenderPipelines.ARMOR_CUTOUT_NO_CULL_GLINT, "armor_overlay_glint");
    private static final Map<Identifier, RenderType> PLAIN_LAYERS = new ConcurrentHashMap<>();
    private static final Map<Identifier, RenderType> GLINT_LAYERS = new ConcurrentHashMap<>();
    private ArmorOverlayRenderTypes() {}

    public static RenderType armor(Identifier texture, boolean glint) {
        return (glint ? GLINT_LAYERS : PLAIN_LAYERS).computeIfAbsent(texture, key -> create(key, glint));
    }

    private static RenderPipeline withOverlay(RenderPipeline nativePipeline, String name) {
        // Retain every native property and add the sampler omitted by native NO_OVERLAY armor.
        Map<String, String> values = new HashMap<>(nativePipeline.getShaderDefines().values());
        Set<String> flags = new HashSet<>(nativePipeline.getShaderDefines().flags());
        values.remove("NO_OVERLAY");
        flags.remove("NO_OVERLAY");
        RenderPipeline.Snippet copy = new RenderPipeline.Snippet(
                nativePipeline.getShaders(), Optional.of(new ShaderDefines(Map.copyOf(values), Set.copyOf(flags))),
                Optional.of(nativePipeline.getBindGroupLayouts()),
                nativePipeline.getColorTargetStates().toArray(ColorTargetState[]::new), nativePipeline.getColorTargetStates().size(),
                Optional.ofNullable(nativePipeline.getDepthStencilState()), Optional.of(nativePipeline.getPolygonMode()),
                Optional.of(nativePipeline.isCull()), nativePipeline.getVertexFormatBindings().toArray(VertexFormat[]::new),
                Optional.of(nativePipeline.getPrimitiveTopology()), nativePipeline.pushConstantSize());
        return RenderPipeline.builder(copy).withBindGroupLayout(BindGroupLayouts.SAMPLER1).withLocation(Identifier.fromNamespaceAndPath("phaze", "pipeline/" + name)).build();
    }

    private static RenderType create(Identifier texture, boolean glint) {
        // Matches RenderTypes' armor factories, including the animated armor glint sampler/transform.
        var setup = RenderSetup.builder(glint ? GLINT : PLAIN).withTexture("Sampler0", texture);
        if (glint) setup.withTexture("GlintSampler", ItemFeatureRenderer.ENCHANTED_GLINT_ARMOR)
                .setTextureTransform(TextureTransform.ARMOR_ENTITY_GLINT_TEXTURING);
        return RenderType.create(glint ? "phaze_armor_overlay_glint" : "phaze_armor_overlay", setup
                .useLightmap().useOverlay().setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING)
                .affectsCrumbling().setOutline(RenderSetup.OutlineProperty.AFFECTS_OUTLINE).createRenderSetup());
    }
}
