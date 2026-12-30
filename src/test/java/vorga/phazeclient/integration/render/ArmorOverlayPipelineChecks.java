package vorga.phazeclient.integration.render;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.renderer.rendertype.*;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.resources.Identifier;
import java.lang.reflect.Field;
import java.util.*;

/** Checks actual native armor/glint declarations without a GPU or synthetic pipeline fixture. */
public final class ArmorOverlayPipelineChecks {
    private static int checked;
    public static void main(String[] args) throws Exception {
        Identifier texture = Identifier.withDefaultNamespace("textures/entity/equipment/humanoid/diamond.png");
        for (boolean glint : new boolean[]{false, true}) {
            RenderType nativeLayer = glint ? RenderTypes.armorCutoutNoCullGlint(texture) : RenderTypes.armorCutoutNoCull(texture);
            RenderType overlay = ArmorOverlayRenderTypes.armor(texture, glint);
            RenderPipeline source = nativeLayer.pipeline(), actual = overlay.pipeline();
            check(overlay == ArmorOverlayRenderTypes.armor(texture, glint), "stable per-texture layer cache");
            check(!source.getLocation().equals(actual.getLocation()), "separate pipeline identity");
            check(source.getShaders().equals(actual.getShaders()), "native shaders retained");
            Set<Object> expectedBindings = new HashSet<>(source.getBindGroupLayouts()); expectedBindings.add(BindGroupLayouts.SAMPLER1);
            check(expectedBindings.equals(new HashSet<>(actual.getBindGroupLayouts())), "all native bind groups retained plus actual overlay sampler");
            check(source.getDepthStencilState().equals(actual.getDepthStencilState()), "native depth/write policy");
            check(source.getColorTargetStates().equals(actual.getColorTargetStates()), "native blend/write mask");
            check(source.isCull() == actual.isCull() && source.getPolygonMode() == actual.getPolygonMode(), "native cull/polygon policy");
            check(source.getVertexFormatBindings().equals(actual.getVertexFormatBindings()) && source.getPrimitiveTopology() == actual.getPrimitiveTopology(), "native armor vertex layout/topology");
            check(source.pushConstantSize() == actual.pushConstantSize(), "native push constants");
            Map<String,String> values = new HashMap<>(source.getShaderDefines().values()); values.remove("NO_OVERLAY");
            Set<String> flags = new HashSet<>(source.getShaderDefines().flags()); flags.remove("NO_OVERLAY");
            check(source.getShaderDefines().flags().contains("NO_OVERLAY"), "native regression trigger exists");
            check(actual.getShaderDefines().equals(new ShaderDefines(values,flags)), "only overlay-disabling define removed");
            check(actual.getShaderDefines().flags().contains("GLINT") == glint, "integrated glint retained exactly when requested");
            Object nativeState = field(nativeLayer,"state"), actualState = field(overlay,"state");
            for (Field member : RenderSetup.class.getDeclaredFields()) {
                if (member.getName().equals("pipeline")) continue;
                member.setAccessible(true);
                check(Objects.equals(member.get(nativeState),member.get(actualState)), "native RenderSetup property " + member.getName());
            }
            check(Boolean.TRUE.equals(field(actualState,"useOverlay")), "actual overlay sampler enabled");
        }
        check(ArmorOverlayRenderTypes.armor(texture,false)!=ArmorOverlayRenderTypes.armor(texture,true), "plain/glint caches independent");
        System.out.println("ArmorOverlayPipelineChecks PASSED " + checked);
    }
    private static Object field(Object target,String name) throws Exception { Field f=target.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(target); }
    private static void check(boolean value,String message) { checked++; if(!value)throw new AssertionError(message); }
}
