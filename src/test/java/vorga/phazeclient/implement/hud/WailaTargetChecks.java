package vorga.phazeclient.implement.hud;

import net.minecraft.world.entity.EntityTypes;
import net.minecraft.server.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import vorga.phazeclient.implement.features.modules.hud.WailaHud;

public final class WailaTargetChecks {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        vorga.phazeclient.api.system.hud.HudTestBootstrap.bindDefaultComponents();
        WailaHud module = WailaHud.getInstance();
        module.infoItems.selected("Show Icon", "Show Coordinates", "Always Show");
        var cache = new WailaTargetCache();
        var hit = new BlockHitResult(Vec3.ZERO, Direction.UP, new BlockPos(1, 2, 3), false);
        var stone = Blocks.STONE.defaultBlockState();
        var wood = Blocks.OAK_LOG.defaultBlockState();
        var first = cache.sample(module, hit, stone, null, null, false, 0);
        check(first.icon().is(Items.STONE) && first.text().endsWith("(1, 2, 3)"), "first block details");
        check(first == cache.sample(module, hit, stone, null, null, false, 9_000_000), "stable hit reuses both values");
        cache.clear();
        cache.clear();
        check(first != cache.sample(module, hit, stone, null, null, false, 9_000_001),
                "disconnect discards the text and icon before the sampling deadline");
        var changed = cache.sample(module, hit, wood, null, null, false, 10_000_000);
        check(changed.icon().is(Items.OAK_LOG) && changed.text().startsWith(Blocks.OAK_LOG.getName().getString()),
                "same coordinates but new block before 50 ms");
        var other = new BlockHitResult(Vec3.ZERO, Direction.UP, new BlockPos(4, 5, 6), false);
        check(cache.sample(module, other, wood, null, null, false, 11_000_000).text().endsWith("(4, 5, 6)"),
                "adjacent identical block changed coordinates");
        var hidden = cache.sample(module, other, wood, null, null, true, 12_000_000);
        check(!hidden.text().contains("(4, 5, 6)"), "streamer mode takes effect immediately");
        check(hidden != cache.sample(module, other, wood, null, null, true, 62_000_000), "dynamic fields expire");
        var miss = BlockHitResult.miss(Vec3.ZERO, Direction.UP, BlockPos.ZERO);
        var empty = cache.sample(module, miss, null, null, null, true, 63_000_000);
        check(empty.text().equals("No target") && empty.icon().is(Items.BARRIER), "miss uses a matching text and icon");
        module.infoItems.selected();
        var disabled = cache.sample(module, miss, null, null, null, true, 64_000_000);
        check(disabled.text().isEmpty() && disabled.icon() == null, "settings invalidate both values");
        frameIconIsDetached(module, cache);
    }

    private static void frameIconIsDetached(WailaHud module, WailaTargetCache cache) throws Exception {
        module.infoItems.selected("Show Icon", "Show Entities");
        var frame = new ItemFrame(EntityTypes.ITEM_FRAME, detachedEntityLevel()) {
            @Override public boolean isInvisibleTo(Player player) { return false; }
        };
        frame.setId(1); // Native client worlds receive entity IDs from the spawn packet.
        frame.setSilent(true);
        frame.setItem(new ItemStack(Items.STONE), false);
        ItemStack held = frame.getItem();
        var hit = new EntityHitResult(frame);
        var snapshot = cache.sample(module, hit, null, null, null, false, 65_000_000);
        check(frame.getItem() == held, "live stack still belongs to the frame");
        check(snapshot.icon().is(Items.STONE) && snapshot.icon() != held
                        && java.util.Arrays.stream(ItemStack.class.getDeclaredFields()).noneMatch(f -> net.minecraft.world.entity.Entity.class.isAssignableFrom(f.getType())),
                "snapshot must not retain the frame through the stack holder");
        held.setCount(0);
        check(cache.sample(module, hit, null, null, null, false, 66_000_000).icon().getCount() == 1,
                "live stack mutation cannot change a cached icon");
    }

    /** The detached entity only needs Level's native ID allocator; no world data is accessed. */
    private static net.minecraft.client.multiplayer.ClientLevel detachedEntityLevel() throws Exception {
        Class<?> unsafeType = Class.forName("sun.misc.Unsafe");
        var field = unsafeType.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (net.minecraft.client.multiplayer.ClientLevel) unsafeType
                .getMethod("allocateInstance", Class.class)
                .invoke(field.get(null), net.minecraft.client.multiplayer.ClientLevel.class);
    }

    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
    }
}
