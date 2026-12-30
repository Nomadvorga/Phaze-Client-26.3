package vorga.phazeclient.mixins;

import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.chat.ChatHelper;
import vorga.phazeclient.implement.features.modules.hud.TotemCounterHud;
import vorga.phazeclient.implement.features.modules.world.ChunkAnimator;
import vorga.phazeclient.implement.features.modules.integration.FTHelper;
import vorga.phazeclient.implement.features.modules.chat.ItemPickupLogger;
import vorga.phazeclient.implement.features.modules.chat.MentionHighlight;
import vorga.phazeclient.implement.features.modules.trajectory.Predictions;
import vorga.phazeclient.implement.features.modules.overlay.TotemTracker;

import java.util.Iterator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball;

@Mixin(ClientPacketListener.class)
public abstract class ClientPlayNetworkHandlerMixin {


    @Shadow private ClientLevel level;

    @Unique private static final long PHAZE_DUP_WINDOW_MS = 2000L;
    @Unique private final Int2LongOpenHashMap phaze$recentEntityIds = new Int2LongOpenHashMap();


    @Inject(method = "handleLogin", at = @At("TAIL"))
    private void phaze$startSession(ClientboundLoginPacket packet, CallbackInfo ci) {
        ChunkAnimator.getInstance().resetTracker();
        phaze$recentEntityIds.clear();
        TotemCounterHud.getInstance().clearCounters();
    }

    @Inject(method = "handleRespawn", at = @At("TAIL"))
    private void phaze$chunkAnimatorOnPlayerRespawn(ClientboundRespawnPacket packet, CallbackInfo ci) {
        ChunkAnimator.getInstance().resetTracker();
        phaze$recentEntityIds.clear();
    }


    @ModifyVariable(
            method = "sendChat(Ljava/lang/String;)V",
            at = @At("HEAD"),
            argsOnly = true,
            ordinal = 0
    )
    private String phaze$lowercaseOutgoing(String content) {
        ChatHelper helper = ChatHelper.getInstance();
        if (helper == null) {
            return content;
        }
        return helper.maybeAntiCaps(content);
    }


    @Inject(
            method = "sendChat(Ljava/lang/String;)V",
            at = @At("HEAD")
    )
    private void phaze$markOutgoingChat(String content, CallbackInfo ci) {
        MentionHighlight.getInstance().markOutgoing(content);
    }

    @Inject(
            method = "sendCommand(Ljava/lang/String;)V",
            at = @At("HEAD"),
            require = 0
    )
    private void phaze$markOutgoingCommand(String command, CallbackInfo ci) {
        MentionHighlight.getInstance().markOutgoing();
    }


    @Inject(method = "handleEntityEvent", at = @At("HEAD"))
    private void phaze$captureTotemPop(ClientboundEntityEventPacket packet, CallbackInfo ci) {
        if (packet.getEventId() != TotemTracker.STATUS_USE_TOTEM) {
            return;
        }
        TotemTracker tracker = TotemTracker.getInstance();
        if (tracker == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return;
        }
        if (!mc.isSameThread()) {
            return;
        }
        if (this.level == null) {
            return;
        }
        Entity entity = packet.getEntity(this.level);
        if (entity instanceof Player player) {
            TotemCounterHud.getInstance().recordPop(mc, player.getUUID());
            tracker.recordTotemUse(player);
        }
    }


    @Inject(method = "handleAddEntity", at = @At("TAIL"))
    private void phaze$captureSnowballSpawn(ClientboundAddEntityPacket packet, CallbackInfo ci) {
        FTHelper module = FTHelper.getInstance();
        if (module == null || !module.isEnabled()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || !mc.isSameThread()) {
            return;
        }
        Entity entity = mc.level.getEntity(packet.getId());
        if (entity instanceof Snowball snowball) {
            module.trackSnowball(snowball);
        }
    }

    @Inject(method = "handleAddEntity", at = @At("TAIL"))
    private void phaze$captureProjectileSpawn(ClientboundAddEntityPacket packet, CallbackInfo ci) {
        Predictions module = Predictions.getInstance();
        if (module == null || !module.isEnabled()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || !mc.isSameThread()) {
            return;
        }
        Entity entity = mc.level.getEntity(packet.getId());
        if (entity instanceof Projectile projectile) {
            module.trackProjectile(projectile);
        }
    }


    @Inject(method = "handleTakeItemEntity", at = @At("HEAD"))
    private void phaze$logPickup(ClientboundTakeItemEntityPacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || !mc.isSameThread() || mc.player == null || mc.level == null) {
            return;
        }
        ItemPickupLogger logger = ItemPickupLogger.getInstance();
        if (logger == null || !logger.isEnabled()) {
            return;
        }

        if (packet.getPlayerId() != mc.player.getId()) {
            return;
        }

        int entityId = packet.getItemId();
        long now = System.currentTimeMillis();
        long lastSeen = phaze$recentEntityIds.getOrDefault(entityId, 0L);
        if (lastSeen != 0L && now - lastSeen < PHAZE_DUP_WINDOW_MS) {
            return;
        }
        phaze$recentEntityIds.put(entityId, now);

        if (phaze$recentEntityIds.size() > 64) {
            Iterator<it.unimi.dsi.fastutil.ints.Int2LongMap.Entry> it = phaze$recentEntityIds.int2LongEntrySet().iterator();
            while (it.hasNext()) {
                if (now - it.next().getLongValue() > PHAZE_DUP_WINDOW_MS) {
                    it.remove();
                }
            }
        }

        Entity entity = mc.level.getEntity(entityId);
        if (entity instanceof ItemEntity itemEntity) {
            logger.onPickup(itemEntity.getItem(), packet.getAmount());
        }
    }
}
