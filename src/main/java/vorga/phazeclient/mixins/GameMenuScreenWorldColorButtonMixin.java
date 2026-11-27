package vorga.phazeclient.mixins;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.other.ColorCorrection;

@Mixin(PauseScreen.class)
public abstract class GameMenuScreenWorldColorButtonMixin extends Screen {

    protected GameMenuScreenWorldColorButtonMixin(Component title) {
        super(title);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void phaze$addWorldColorButton(CallbackInfo ci) {
        PauseScreen self = (PauseScreen) (Object) this;
        if (!self.showsPauseMenu()) {
            return;
        }

        this.addRenderableWidget(
                Button.builder(
                                Component.literal("Цвет мира"),
                                button -> ColorCorrection.openWorldColorMenu()
                        )
                        .bounds(this.width - 86, 10, 76, 20)
                        .build()
        );
    }
}
