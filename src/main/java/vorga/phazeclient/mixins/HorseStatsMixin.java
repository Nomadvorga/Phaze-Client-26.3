package vorga.phazeclient.mixins;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.HorseInventoryScreen;
import net.minecraft.client.gui.screens.inventory.AbstractMountInventoryScreen;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractMountInventoryMenu;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.hud.HorseStatsHud;

@Mixin(AbstractMountInventoryScreen.class)
public abstract class HorseStatsMixin extends AbstractContainerScreen<AbstractMountInventoryMenu> {
    @Shadow @Final protected LivingEntity mount;
    @Shadow @Final protected int inventoryColumns;

    protected HorseStatsMixin(AbstractMountInventoryMenu handler, Inventory inventory, Component title) {
        super(handler, inventory, title);
    }

    @Inject(method = "extractBackground", at = @At("TAIL"))
    private void phaze$drawHorseStats(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!((Object) this instanceof HorseInventoryScreen) || !(mount instanceof AbstractHorse horse)) return;
        HorseStatsHud stats = HorseStatsHud.getInstance();
        if (stats.isEnabled()) {
            stats.draw(vorga.phazeclient.api.system.gfx.PhazeGraphics.of(context), net.minecraft.client.Minecraft.getInstance().font, horse, inventoryColumns > 0, leftPos, topPos, titleLabelX + net.minecraft.client.Minecraft.getInstance().font.width(title));
        }
    }
}
