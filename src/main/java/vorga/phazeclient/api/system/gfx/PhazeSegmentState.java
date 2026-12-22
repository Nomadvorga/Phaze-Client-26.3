package vorga.phazeclient.api.system.gfx;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

public final class PhazeSegmentState implements GuiElementRenderState {
    static final RenderPipeline MARKER = RenderPipeline.builder()
            .withLocation(PhazePipelines.phaze("pipeline/gui_segment_marker"))
            .withVertexShader("core/gui")
            .withFragmentShader("core/gui")
            .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .build();

    private final List<PhazeCommand> commands;
    private final ScreenRectangle bounds;
    private final boolean drawsOnly;
    private @Nullable List<PhazeDraw> ready;
    private @Nullable PhazeTarget readyTarget;

    public PhazeSegmentState(List<PhazeCommand> commands, ScreenRectangle bounds) {
        this.commands = commands;
        this.bounds = bounds;
        boolean draws = true;
        for (int i = 0, size = commands.size(); i < size && draws; i++) draws = commands.get(i) instanceof PhazeDraw;
        this.drawsOnly = draws;
    }

    public List<PhazeCommand> commands() {
        return commands;
    }

    public boolean drawsOnly() {
        return drawsOnly;
    }

    public void prepare(PhazeTarget target) {
        List<PhazeDraw> list = ready;
        if (list == null) ready = list = new ArrayList<>(commands.size());
        list.clear();
        readyTarget = target;
        List<PhazeCommand> outer = PhazeGfx.record(null);
        try {
            for (int i = 0, size = commands.size(); i < size; i++) {
                PhazeDraw draw = (PhazeDraw) commands.get(i);
                if (draw.prepare(target)) list.add(draw);
            }
        } finally {
            PhazeGfx.record(outer);
        }
    }

    public void draw(RenderPass pass) {
        List<PhazeDraw> list = ready;
        PhazeTarget target = readyTarget;
        if (list == null || list.isEmpty() || target == null) return;
        pass.disableScissor();
        try {
            for (int i = 0, size = list.size(); i < size; i++) list.get(i).draw(pass, target);
        } finally {
            list.clear();
            readyTarget = null;
        }
    }

    @Override
    public void buildVertices(VertexConsumer vertexConsumer) {
    }

    @Override
    public RenderPipeline pipeline() {
        return MARKER;
    }

    @Override
    public TextureSetup textureSetup() {
        return TextureSetup.noTexture();
    }

    @Override
    public @Nullable ScreenRectangle scissorArea() {
        return null;
    }

    @Override
    public ScreenRectangle bounds() {
        return bounds;
    }
}
