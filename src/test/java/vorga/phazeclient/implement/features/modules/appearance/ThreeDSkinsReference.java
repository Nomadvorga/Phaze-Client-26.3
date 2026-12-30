package vorga.phazeclient.implement.features.modules.appearance;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.rendertype.RenderType;
import vorga.phazeclient.api.system.render.OverlayVertexConsumers;
import net.minecraft.client.renderer.SubmitNodeCollector;
import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Vector3f;

import java.util.List;
import java.util.ArrayList;
import java.lang.reflect.Proxy;

final class ThreeDSkinsReference {
    private ThreeDSkinsReference() {}

    static void render(List<ThreeDSkinsVoxelizer.VoxelQuad> quads, PoseStack.Pose entry,
                       VertexConsumer consumer, int light, int overlay, int color) {
        int index = 0;
        for (ThreeDSkinsVoxelizer.VoxelQuad quad : quads) {
            Vector3f normal = quad.normal();
            boolean raw = quads instanceof ThreeDSkinsMesh mesh && mesh.rawNormal(index++);
            for (ThreeDSkinsVoxelizer.VoxelVertex v : quad.vertices()) {
                consumer.addVertex(entry.pose(), v.x(), v.y(), v.z())
                        .setColor(color)
                        .setUv(v.u(), v.v())
                        .setOverlay(overlay)
                        .setLight(light);
                if (raw) {
                    Vector3f transformed = entry.normal().transform(normal, new Vector3f());
                    consumer.setNormal(transformed.x, transformed.y, transformed.z);
                } else consumer.setNormal(entry, normal.x(), normal.y(), normal.z());
            }
        }
    }

    static final class Queue {
        private final List<Command> commands = new ArrayList<>();
        final SubmitNodeCollector api = (SubmitNodeCollector) Proxy.newProxyInstance(
                SubmitNodeCollector.class.getClassLoader(), new Class<?>[]{SubmitNodeCollector.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("submitCustomGeometry") && args.length == 3) {
                        commands.add(new Command(((PoseStack) args[0]).last().copy(),
                                (RenderType) args[1], (SubmitNodeCollector.CustomGeometryRenderer) args[2]));
                        return null;
                    }
                    throw new AssertionError("Unexpected queue operation: " + method);
                });

        void replay(OverlayVertexConsumers consumers) {
            for (Command command : commands) command.draw.render(command.entry, consumers.getBuffer(command.layer));
            commands.clear();
        }

        int size() { return commands.size(); }
        int layerCount(){return (int)commands.stream().map(Command::layer).distinct().count();}

        private record Command(PoseStack.Pose entry, RenderType layer, SubmitNodeCollector.CustomGeometryRenderer draw) {}
    }
}
