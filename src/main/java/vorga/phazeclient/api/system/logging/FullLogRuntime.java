package vorga.phazeclient.api.system.logging;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.core.BlockPos;
import org.apache.logging.log4j.LogManager;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.setting.Setting;
import vorga.phazeclient.api.feature.module.setting.implement.*;
import vorga.phazeclient.core.Main;

import java.io.IOException;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** Minecraft-aware side of full diagnostics; never loaded by the mixin plugin. */
public final class FullLogRuntime {
    private static final Map<Setting, String> SETTING_VALUES = new IdentityHashMap<>();
    private static boolean active;
    private static Object lastWorld;
    private static long tick;
    private static long nextPlayerSample;
    private static long nextCrosshairSample;

    private FullLogRuntime() {}

    public static synchronized void setEnabled(boolean enabled) {
        if (!enabled) {
            FullLog.stopAsync();
            FullLogConsole.detach();
            active = false;
            SETTING_VALUES.clear();
            return;
        }
        if (active && FullLog.isEnabled()) return;
        try {
            refreshFeatures();
            FullLog.start(FabricLoader.getInstance().getGameDir().resolve("Phaze").resolve("logs"));
            FullLogConsole.attach();
            active = true;
            tick = 0;
            nextPlayerSample = nextCrosshairSample = 0;
            lastWorld = null;
            FullLog.event("ENVIRONMENT", "minecraft=" + FabricLoader.getInstance().getModContainer("minecraft")
                    .map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse("unknown")
                    + " phaze=" + FabricLoader.getInstance().getModContainer("phaze")
                    .map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse("unknown"));
            for (Module module : Main.getInstance().getModuleProvider().getModules()) {
                for (Setting setting : module.settings()) snapshotSetting(setting);
            }
            FullLog.event("LOG_MODE", "One summary per second; repeated mixin/feature/input/packet events are counted, not written individually");
        } catch (IOException | RuntimeException error) {
            FullLog.error("LOGGER_START", error);
            FullLog.stopAsync();
            FullLogConsole.detach();
            active = false;
            LogManager.getLogger("Phaze").error("Could not enable full logs in Phaze/logs", error);
        }
    }

    public static void refreshFeatures() {
        Map<String, Boolean> states = new LinkedHashMap<>();
        for (Module module : Main.getInstance().getModuleProvider().getModules()) {
            states.put(module.getClass().getName().replace('.', '/'), module.isEnabled());
        }
        FullLog.setFeatureStates(states);
    }

    public static void moduleChanged(Module module) {
        if (!FullLog.isEnabled()) return;
        boolean enabled = module.isEnabled();
        FullLog.setFeatureState(module.getClass().getName().replace('.', '/'), enabled);
        FullLog.event("MODULE", "module:" + module.getIdentifier(), "id=" + module.getIdentifier() + " name=" + module.getVisibleName()
                + " requested=" + module.isState() + " effective=" + enabled + " bind=" + module.getKey());
    }

    public static synchronized void settingChanged(Setting setting) {
        if (!FullLog.isEnabled()) return;
        String value = settingValue(setting);
        String previous = SETTING_VALUES.put(setting, value);
        FullLog.event("SETTING", "setting:" + setting.getModuleContext() + '/' + setting.getRawName(), "module=" + setting.getModuleContext() + " name=" + setting.getRawName()
                + " old=" + previous + " new=" + value);
    }

    private static synchronized void snapshotSetting(Setting setting) {
        String value = settingValue(setting);
        SETTING_VALUES.put(setting, value);
        if (setting instanceof GroupSetting group) {
            for (Setting child : group.getSubSettings()) snapshotSetting(child);
        } else if (setting instanceof MultiColorSetting colors) {
            for (ColorSetting child : colors.getColors()) snapshotSetting(child);
        }
    }

    static String settingValue(Setting setting) {
        return switch (setting) {
            case BooleanSetting value -> "value=" + value.isValue() + ",bind=" + value.getKey();
            case GroupSetting value -> "value=" + value.isValue();
            case ValueSetting value -> Float.toString(value.getValue());
            case SelectSetting value -> value.getSelected();
            case MultiSelectSetting value -> String.valueOf(value.getSelected());
            case ColorSetting value -> String.format(java.util.Locale.ROOT, "#%08X", value.getColor());
            case MultiColorSetting value -> java.util.Arrays.toString(value.getColorValues());
            case ItemPickerSetting value -> "active=" + value.isActive() + ",enabled=" + value.isEnabled()
                    + ",item=" + value.getItemId() + ",partialMatch=" + value.isPartialMatch()
                    + ",color=" + String.format(java.util.Locale.ROOT, "#%08X", value.getHighlightColor());
            case BindSetting value -> Integer.toString(value.getKey());
            case TextSetting value -> "[redacted]";
            default -> setting.getClass().getSimpleName();
        };
    }

    public static boolean isGameplayInput(long window) {
        Minecraft client = Minecraft.getInstance();
        return client.player != null && client.getWindow().handle() == window && client.isWindowActive()
                && client.gui.screen() == null && client.gui.overlay() == null;
    }

    public static void tick(Minecraft client) {
        if (!FullLog.isEnabled()) return;
        long now = System.nanoTime();
        if (now < nextPlayerSample) return;
        nextPlayerSample = now + 1_000_000_000L;
        try {
            refreshFeatures();
            if (lastWorld != client.level) {
                lastWorld = client.level;
                FullLog.event("WORLD", client.level == null ? "LEAVE" : "JOIN dimension="
                        + client.level.dimension().identifier() + " singleplayer=" + client.hasSingleplayerServer());
            }
            tick++;
            if (client.player == null) return;
            var player = client.player;
            FullLog.event("PLAYER_TICK", "tick=" + tick + " pos=" + player.position()
                    + " velocity=" + player.getDeltaMovement() + " yaw=" + player.getYRot() + " pitch=" + player.getXRot()
                    + " pose=" + player.getPose() + " onGround=" + player.onGround()
                    + " sprinting=" + player.isSprinting() + " sneaking=" + player.isShiftKeyDown()
                    + " swimming=" + player.isSwimming() + " flying=" + player.getAbilities().flying
                    + " usingItem=" + player.isUsingItem() + " health=" + player.getHealth()
                    + " hunger=" + player.getFoodData().getFoodLevel()
                    + " selectedSlot=" + player.getInventory().getSelectedSlot()
                    + " mainHand=" + item(player.getMainHandItem()) + " offHand=" + item(player.getOffhandItem()));
            crosshair(client);
        } catch (RuntimeException error) {
            FullLog.error("PLAYER_DIAGNOSTICS", error);
        }
    }

    public static void crosshair(Minecraft client) {
        if (!FullLog.isEnabled() || client.player == null || client.gui.screen() != null) return;
        long now = System.nanoTime();
        if (now < nextCrosshairSample) return;
        nextCrosshairSample = now + 1_000_000_000L;
        FullLog.event("CROSSHAIR", target(client.hitResult));
    }

    public static String target(HitResult hit) {
        if (hit == null) return "target=null";
        if (hit instanceof BlockHitResult block) {
            return "target=BLOCK " + block(block.getBlockPos()) + " side=" + block.getDirection()
                    + " hit=" + block.getLocation() + " inside=" + block.isInside();
        }
        if (hit instanceof EntityHitResult entity) return "target=ENTITY " + entity(entity.getEntity()) + " hit=" + hit.getLocation();
        return "target=" + hit.getType() + " hit=" + hit.getLocation();
    }

    public static String block(BlockPos pos) {
        Minecraft client = Minecraft.getInstance();
        return "pos=" + pos.toShortString() + " state=" + (client.level == null ? "no_world" : client.level.getBlockState(pos));
    }

    public static String entity(Entity entity) {
        return entity == null ? "entity=null" : "entity=" + BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType())
                + " id=" + entity.getId() + " uuid=" + entity.getStringUUID() + " pos=" + entity.position();
    }

    public static String item(ItemStack stack) {
        return stack.isEmpty() ? "empty" : BuiltInRegistries.ITEM.getKey(stack.getItem()) + " x" + stack.getCount()
                + " damage=" + stack.getDamageValue() + "/" + stack.getMaxDamage();
    }
}
