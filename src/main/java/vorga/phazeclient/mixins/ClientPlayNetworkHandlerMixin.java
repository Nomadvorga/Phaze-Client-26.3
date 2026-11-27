package vorga.phazeclient.mixins;

import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.other.ChatHelper;
import vorga.phazeclient.implement.features.modules.other.ChunkAnimator;
import vorga.phazeclient.implement.features.modules.other.FTHelper;
import vorga.phazeclient.implement.features.modules.other.ItemPickupLogger;
import vorga.phazeclient.implement.features.modules.other.MentionHighlight;
import vorga.phazeclient.implement.features.modules.other.Predictions;
import vorga.phazeclient.implement.features.modules.other.TotemTracker;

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
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball;

/**
 * Consolidated mixin for {@link ClientPacketListener}, merging the
 * previous seven sibling mixins (ChunkAnimatorReset, AntiCaps, TotemTracker,
 * SnowballTracker, ProjectileTrail, MentionSelfSkip, ItemPickup). Each
 * original injector is preserved with a unique {@code phaze$} method name.
 * Shadow fields and unique state are merged at the top of the class.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPlayNetworkHandlerMixin {

    // ---------------------------------------------------------------
    // Shared shadow / unique state
    // ---------------------------------------------------------------

    @Shadow private ClientLevel level;

    @Unique private static final long PHAZE_DUP_WINDOW_MS = 2000L;
    @Unique private final Int2LongOpenHashMap phaze$recentEntityIds = new Int2LongOpenHashMap();

    // ---------------------------------------------------------------
    // ChunkAnimatorReset
    // ---------------------------------------------------------------

    @Inject(method = "handleLogin", at = @At("HEAD"))
    private void phaze$chunkAnimatorOnGameJoin(ClientboundLoginPacket packet, CallbackInfo ci) {
        ChunkAnimator.getInstance().resetTracker();
    }

    @Inject(method = "handleRespawn", at = @At("HEAD"))
    private void phaze$chunkAnimatorOnPlayerRespawn(ClientboundRespawnPacket packet, CallbackInfo ci) {
        ChunkAnimator.getInstance().resetTracker();
    }

    // ---------------------------------------------------------------
    // AntiCaps (outgoing chat)
    // ---------------------------------------------------------------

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

    // ---------------------------------------------------------------
    // MentionSelfSkip (arm latch on outgoing)
    // ---------------------------------------------------------------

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

    // ---------------------------------------------------------------
    // TotemTracker
    // ---------------------------------------------------------------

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
        // Filter to the client thread to avoid the double-fire that
        // NetworkThreadUtils.forceMainThread induces at HEAD.
        if (!mc.isSameThread()) {
            return;
        }
        ClientLevel w = this.level;
        if (w == null) {
            return;
        }
        Entity entity = packet.getEntity(w);
        if (entity instanceof LivingEntity living) {
            tracker.recordTotemUse(living);
        }
    }

    // ---------------------------------------------------------------
    // SnowballTracker / ProjectileTrail (share onEntitySpawn TAIL)
    // ---------------------------------------------------------------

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

    // ---------------------------------------------------------------
    // ItemPickupLogger
    // ---------------------------------------------------------------

    @Inject(method = "handleTakeItemEntity", at = @At("HEAD"))
    private void phaze$logPickup(ClientboundTakeItemEntityPacket packet, CallbackInfo ci) {
        ItemPickupLogger logger = ItemPickupLogger.getInstance();
        if (logger == null || !logger.isEnabled()) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.level == null) {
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
