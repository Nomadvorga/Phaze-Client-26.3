package vorga.phazeclient.mixins;

import vorga.phazeclient.integration.render.WorldNametagText;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.entity.player.Player;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.base.util.NametagTextDecorator;
import vorga.phazeclient.implement.features.modules.hud.NametagHud;
import vorga.phazeclient.implement.features.modules.hud.PingHud;
import vorga.phazeclient.implement.features.modules.hud.TabEditor;
import vorga.phazeclient.implement.features.modules.hud.TotemCounterHud;
import vorga.phazeclient.implement.cosmetics.PreviewMarker;

@Mixin(net.minecraft.client.renderer.entity.EntityRenderer.class)
public class PlayerEntityRendererMixin {

    @Unique
    private static final int PHAZE_LINE_HEIGHT = 11;

    @Inject(
            method = "submitNameDisplay(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;I)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void phaze$preparePlayerNametag(net.minecraft.client.renderer.entity.state.EntityRenderState state, PoseStack matrices, SubmitNodeCollector queue, CameraRenderState cameraState, int offset, CallbackInfo ci) {

        if (!(state instanceof AvatarRenderState)) return;
        if ((state instanceof PreviewMarker marker && marker.phaze$previewSelection() != null)
                || NametagHud.getInstance().shouldHide(true)) {
            ci.cancel();
        }
    }

    // The first submitLabel is the optional server score. Only stack extra lines at the name.
    @WrapOperation(
            method = "submitNameDisplay(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;I)V",
            at = @At(
                    value = "INVOKE", ordinal = 1,
                    target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitNameTag(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/phys/Vec3;ILnet/minecraft/network/chat/Component;ZILnet/minecraft/client/renderer/state/level/CameraRenderState;)V"
            )
    )
    private void phaze$decoratePlayerNametagText(SubmitNodeCollector queue, PoseStack matrices, Vec3 pos,
            int offset, Component original, boolean seeThrough, int light, CameraRenderState camera,
            Operation<Void> op, @Local(argsOnly = true) net.minecraft.client.renderer.entity.state.EntityRenderState state) {
        if (!(state instanceof AvatarRenderState avatarState)) {
            op.call(queue, matrices, pos, offset, original, seeThrough, light, camera);
            return;
        }
        Minecraft client = Minecraft.getInstance();
        var ping = PingHud.getInstance();
        boolean showPing = ping.isEnabled() && ping.nametagPing.isValue();
        boolean self = client.player != null && client.player.getId() == avatarState.id;
        Player player = client.level != null && client.level.getEntity(avatarState.id) instanceof Player target
                ? target : null;
        Component pingLine = null;
        if (showPing && player != null && client.getConnection() != null) {
            var entry = client.getConnection().getPlayerInfo(player.getUUID());
            if (entry != null && (self || !TabEditor.isNpc(entry))) {
                if (entry.getLatency() >= 0 && !original.getStyle().isObfuscated()) {
                    pingLine = ping.nametagLine(entry.getLatency(), self);
                }
            }
        }
        var counter = TotemCounterHud.getInstance();
        Component pops = player == null ? null : counter.nametagCount(player.getUUID());
        Component name = WorldNametagText.glyphs(NametagTextDecorator.decoratePlayer(original, self, player, pops));
        if (pops != null && counter.separateNametag.isValue()) {
            int above = (pingLine == null ? 1 : 2) * PHAZE_LINE_HEIGHT;
            int popOffset = counter.renderFirst.isValue() ? offset - above : offset;
            op.call(queue, matrices, pos, popOffset, pops, seeThrough, light, camera);
            if (!counter.renderFirst.isValue()) offset -= PHAZE_LINE_HEIGHT;
        }
        if (pingLine != null) {
            int pingOffset = ping.pingAbove.isValue() ? offset - PHAZE_LINE_HEIGHT : offset;
            op.call(queue, matrices, pos, pingOffset, pingLine, seeThrough, light, camera);
            if (!ping.pingAbove.isValue()) offset -= PHAZE_LINE_HEIGHT;
        }
        op.call(queue, matrices, pos, offset, name, seeThrough, light, camera);

    }
}
