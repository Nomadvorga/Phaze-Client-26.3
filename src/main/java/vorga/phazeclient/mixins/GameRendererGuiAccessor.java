package vorga.phazeclient.mixins;

import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(GameRenderer.class)
public interface GameRendererGuiAccessor {
    @Accessor("guiRenderer") GuiRenderer phaze$getGuiRenderer();
    @Accessor("fogRenderer") FogRenderer phaze$getFogRenderer();
}
