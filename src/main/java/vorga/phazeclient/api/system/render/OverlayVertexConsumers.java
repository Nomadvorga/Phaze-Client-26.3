package vorga.phazeclient.api.system.render;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.rendertype.RenderType;
/** Vertex sink used by late world overlay writers after vanilla moved to submit collectors. */
@FunctionalInterface public interface OverlayVertexConsumers { VertexConsumer getBuffer(RenderType layer); }
