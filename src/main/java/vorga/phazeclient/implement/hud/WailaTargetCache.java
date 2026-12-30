package vorga.phazeclient.implement.hud;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.core.BlockPos;
import vorga.phazeclient.implement.features.modules.hud.WailaHud;
import vorga.phazeclient.implement.features.modules.chat.StreamerMode;

import java.lang.ref.WeakReference;
import java.util.Locale;
import java.util.Objects;

/** Text and icon always belong to the same hit. Only dynamic details can wait until the next tick. */
final class WailaTargetCache {
    record Snapshot(String text, ItemStack icon) { }
    private static final Snapshot EMPTY = new Snapshot("", null);
    private static final long REFRESH_NS = 50_000_000L;
    private WeakReference<ClientLevel> lastWorld;
    private BlockPos lastPos;
    private BlockState lastState;
    private int lastEntityId;
    private HitResult.Type lastType;
    private boolean lastHideCoordinates, lastShowIcon, lastAlwaysShow;
    private long sampledAt;
    private Snapshot snapshot;

    void clear() {
        lastWorld = null;
        lastPos = null;
        lastState = null;
        snapshot = null;
    }

    Snapshot read(Minecraft client, WailaHud module) {
        if (client.player == null || client.level == null) return EMPTY;
        HitResult hit = client.hitResult;
        BlockState state = hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK
                ? client.level.getBlockState(block.getBlockPos()) : null;
        return sample(module, hit, state, client.level, client.player,
                StreamerMode.getInstance().isHideCoordinatesEnabled(), System.nanoTime());
    }

    Snapshot sample(WailaHud module, HitResult hit, BlockState state, ClientLevel world, Player player,
                    boolean hideCoordinates, long now) {
        HitResult.Type type = hit == null ? HitResult.Type.MISS : hit.getType();
        BlockPos position = state == null ? null : ((BlockHitResult) hit).getBlockPos();
        Entity entity = hit instanceof EntityHitResult target && module.showEntities.isValue()
                && !target.getEntity().isInvisibleTo(player) ? target.getEntity() : null;
        int entityId = entity == null ? -1 : entity.getId();
        boolean showIcon = module.showIcon.isValue(), alwaysShow = module.alwaysShow.isValue();
        hideCoordinates |= !module.showCoordinates.isValue();
        boolean sameWorld = lastWorld != null && lastWorld.get() == world;
        if (sameWorld && type == lastType && state == lastState && Objects.equals(position, lastPos)
                && entityId == lastEntityId && hideCoordinates == lastHideCoordinates
                && showIcon == lastShowIcon && alwaysShow == lastAlwaysShow && now - sampledAt < REFRESH_NS) {
            return snapshot;
        }

        StringBuilder result = new StringBuilder();
        ItemStack icon = null;
        if (state != null) {
            if (showIcon && state.getBlock().asItem() != Items.AIR) icon = new ItemStack(state.getBlock());
            result.append(state.getBlock().getName().getString());
            if (module.showCoordinates.isValue() && !hideCoordinates) {
                result.append("\n(").append(position.getX()).append(", ").append(position.getY()).append(", ").append(position.getZ()).append(')');
            }
            if (module.showCorrectTool.isValue()) result.append("\nCorrect Tool: ").append(resolveCorrectTool(state));
            if (module.showBreakTime.isValue()) {
                float hardness = state.getDestroySpeed(world, position), speed = player.getDestroySpeed(state);
                if (hardness < 0) result.append("\nBreak Time: Never");
                else if (player.isCreative() || hardness == 0) result.append("\nBreak Time: Instant");
                else if (speed <= 0) result.append("\nBreak Time: Never");
                else {
                    float time = hardness / speed * (player.hasCorrectToolForDrops(state) ? 30 : 100) / 20;
                    result.append(time < 0.05F ? "\nBreak Time: Instant" : String.format(Locale.US, "\nBreak Time: %.2fs", time));
                }
            }
            if (module.showLightLevel.isValue()) {
                BlockPos above = position.above();
                result.append("\nLight: ").append(Math.max(world.getBrightness(net.minecraft.world.level.LightLayer.SKY, above),
                        world.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, above)));
            }
        } else if (entity != null) {
            result.append(entity.getName().getString()).append("\nType: ").append(entity.getType().getDescription().getString());
            if (entity instanceof Player targetPlayer) module.appendCosmetics(result, targetPlayer);
            if (showIcon) icon = entityIcon(entity);
        } else if (showIcon && type == HitResult.Type.MISS) {
            icon = new ItemStack(Items.BARRIER);
        }

        if (!sameWorld) lastWorld = new WeakReference<>(world);
        lastType = type;
        lastState = state;
        lastPos = position == null ? null : position.immutable();
        lastEntityId = entityId;
        lastHideCoordinates = hideCoordinates;
        lastShowIcon = showIcon;
        lastAlwaysShow = alwaysShow;
        sampledAt = now;
        snapshot = new Snapshot(result.isEmpty() && alwaysShow ? "No target" : result.toString(), icon);
        return snapshot;
    }

    private static ItemStack entityIcon(Entity entity) {
        if (entity instanceof ItemFrame frame) {
            // The live stack holds its frame, which would keep the world alive through this cache.
            ItemStack held = frame.getItem();
            if (!held.isEmpty()) return held.copy();
        }
        Identifier typeId = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        Item egg = BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath(typeId.getNamespace(), typeId.getPath() + "_spawn_egg"));
        return new ItemStack(egg != null && egg != Items.AIR ? egg : Items.BARRIER);
    }

    private static String resolveCorrectTool(BlockState state) {
        String tier = state.is(BlockTags.NEEDS_DIAMOND_TOOL) ? "Diamond " : state.is(BlockTags.NEEDS_IRON_TOOL) ? "Iron "
                : state.is(BlockTags.NEEDS_STONE_TOOL) ? "Stone " : "";
        if (state.is(BlockTags.MINEABLE_WITH_PICKAXE)) return tier + "Pickaxe";
        if (state.is(BlockTags.MINEABLE_WITH_AXE)) return tier + "Axe";
        if (state.is(BlockTags.MINEABLE_WITH_SHOVEL)) return tier + "Shovel";
        if (state.is(BlockTags.MINEABLE_WITH_HOE)) return tier + "Hoe";
        if (state.is(BlockTags.SWORD_EFFICIENT)) return "Sword";
        return "Hand";
    }
}
