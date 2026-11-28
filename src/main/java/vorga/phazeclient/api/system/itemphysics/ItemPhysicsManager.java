package vorga.phazeclient.api.system.itemphysics;

import org.joml.Vector3f;
import vorga.phazeclient.implement.features.modules.other.ItemPhysics;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.item.ItemEntity;

public class ItemPhysicsManager {
    private static final ItemPhysicsManager INSTANCE = new ItemPhysicsManager();
    private static final float BASE_MULTIPLIER = 0.25f;

    private final Int2ObjectOpenHashMap<ItemPhysicsData> itemDataMap = new Int2ObjectOpenHashMap<>();

    public static ItemPhysicsManager getInstance() {
        return INSTANCE;
    }

    public void updateRotation(ItemEntity entity, boolean isBlock) {
        ItemPhysics module = ItemPhysics.getInstance();
        if (!module.isEnabled()) return;

        Minecraft mc = Minecraft.getInstance();
        float rotateBy = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true) * BASE_MULTIPLIER * module.getRotationSpeed();
        if (mc.isPaused()) rotateBy = 0;

        int id = entity.getId();
        ItemPhysicsData data = itemDataMap.get(id);
        if (data == null) {
            data = new ItemPhysicsData();
            itemDataMap.put(id, data);
        }

        if (entity.onGround()) {
            data.onGround = true;
            float xRot = data.xRot;
            float target;
            if (isBlock) {
                target = Math.round(xRot / 90.0f) * 90.0f;
            } else {
                target = Math.round(xRot / 180.0f) * 180.0f;
            }
            // Instant snap to target
            data.xRot = target;
        } else {
            data.onGround = false;
            // Spin in air
            data.xRot += rotateBy * 2.0f;
        }

        data.yRot = entity.getYRot();
    }

    public void removeItem(int id) {
        itemDataMap.remove(id);
    }

    public ItemPhysicsData getItemData(int id) {
        return itemDataMap.get(id);
    }

    public static class ItemPhysicsData {
        public float xRot = 0;
        public float yRot = 0;
        public boolean onGround = false;
    }
}
