package vorga.phazeclient.benchmark.world;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.InactivityFpsLimit;
import net.minecraft.client.CameraType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import vorga.phazeclient.implement.features.modules.hud.NametagHud;
import vorga.phazeclient.implement.features.modules.overlay.TntCountdown;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.core.NonNullList;
import net.minecraft.world.phys.Vec3;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.setting.Setting;
import vorga.phazeclient.api.feature.module.setting.implement.BooleanSetting;
import vorga.phazeclient.api.feature.module.setting.implement.ColorSetting;
import vorga.phazeclient.api.feature.module.setting.implement.GroupSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SelectSetting;
import vorga.phazeclient.api.feature.module.setting.implement.ValueSetting;
import net.minecraft.client.OptionInstance;
import vorga.phazeclient.implement.features.modules.hud.RectHudModule;
import vorga.phazeclient.core.Main;
import vorga.phazeclient.implement.features.modules.hud.InventoryHud;
import vorga.phazeclient.implement.features.modules.hud.InventoryHudTestWorkloads;
import vorga.phazeclient.implement.features.modules.hud.PaperDoll;
import vorga.phazeclient.implement.features.modules.overlay.HitRange;
import vorga.phazeclient.implement.features.modules.overlay.HitboxCustomizer;
import vorga.phazeclient.implement.features.modules.trajectory.Predictions;
import vorga.phazeclient.implement.features.modules.inventory.ShulkerPreview;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class WorldRenderBenchmarkScenes implements AutoCloseable {
    public enum Feature { PREDICTIONS, HIT_RANGE, HITBOXES, NAMETAGS, TNT, PLAYERS_OFF, ARROWS_OFF, TNT_OFF, PAPER_DOLL, INVENTORY_HUD, INVENTORY_SCREEN, SHULKER }
    public enum Quality { DEFAULT, OFF, LOW, MEDIUM, HIGH }
    public record Case(String id, Feature feature, int entities, boolean full, boolean enchanted, Quality quality) {
        public Case(String id, Feature feature, int entities, boolean full, boolean enchanted) {
            this(id, feature, entities, full, enchanted, Quality.DEFAULT);
        }
        public boolean matrixCase() { return quality != Quality.DEFAULT; }
    }

    public static List<Case> matrix() {
        List<Case> result = new ArrayList<>();
        for (int count : new int[]{1, 10, 25, 50, 100}) {
            for (Feature feature : new Feature[]{Feature.PLAYERS_OFF, Feature.HITBOXES, Feature.HIT_RANGE,
                    Feature.NAMETAGS, Feature.TNT_OFF, Feature.TNT, Feature.ARROWS_OFF, Feature.PREDICTIONS}) {
                String id = feature.name().toLowerCase(java.util.Locale.ROOT) + "-" + count;
                if (feature == Feature.PLAYERS_OFF || feature == Feature.TNT_OFF || feature == Feature.ARROWS_OFF) {
                    result.add(new Case(id, feature, count, false, false, Quality.OFF));
                } else {
                    for (Quality preset : List.of(Quality.LOW, Quality.MEDIUM, Quality.HIGH)) {
                        result.add(new Case(id + "-" + preset.name().toLowerCase(java.util.Locale.ROOT), feature,
                                count, false, false, preset));
                    }
                }
            }
        }
        return List.copyOf(result);
    }
    private static final class Contents {
        private static final Item[] ITEMS = {
            Items.STONE, Items.GRANITE, Items.DIORITE, Items.ANDESITE, Items.DEEPSLATE,
            Items.COBBLESTONE, Items.DIRT, Items.COARSE_DIRT, Items.SAND, Items.RED_SAND,
            Items.GRAVEL, Items.OAK_LOG, Items.SPRUCE_LOG, Items.BIRCH_LOG, Items.JUNGLE_LOG,
            Items.ACACIA_LOG, Items.DARK_OAK_LOG, Items.OAK_PLANKS, Items.GLASS, Items.BRICKS,
            Items.IRON_INGOT, Items.GOLD_INGOT, Items.DIAMOND, Items.EMERALD, Items.REDSTONE,
            Items.LAPIS_LAZULI, Items.COAL
        };
    }
    private final Minecraft client;
    private final Map<Module, Boolean> savedModules = new LinkedHashMap<>();
    private final List<Entity> fixtures = new ArrayList<>(50);
    private final List<Vec3> origins = new ArrayList<>(50);
    private final List<Runnable> restore = new ArrayList<>();
    private final DebugScreenEntryStatus savedHitboxVisibility;
    private final boolean savedF3;
    private Case current;
    private long fixtureTicks;

    public WorldRenderBenchmarkScenes(Minecraft client) {
        this.client = client;
        savedHitboxVisibility = client.debugEntries.getStatus(DebugScreenEntries.ENTITY_HITBOXES);
        savedF3 = client.debugEntries.isOverlayVisible();
        boolean pause = client.options.pauseOnLostFocus, hidden = client.gui.hud.isHidden();
        CameraType perspective = client.options.getCameraType();
        restore.add(() -> { client.options.pauseOnLostFocus = pause; setHidden(hidden); client.options.setCameraType(perspective); });
        preserve(client.options.renderDistance()); preserve(client.options.simulationDistance());
        preserve(client.options.guiScale()); preserve(client.options.enableVsync()); preserve(client.options.framerateLimit());
        preserve(client.options.inactivityFpsLimit()); preserve(client.options.fov()); preserve(client.options.fovEffectScale());
        for (Module module : new Module[]{Predictions.getInstance(), HitRange.getInstance(), HitboxCustomizer.getInstance(),
                NametagHud.getInstance(), TntCountdown.getInstance(), PaperDoll.getInstance(), InventoryHud.getInstance(), ShulkerPreview.getInstance()}) {
            for (Setting setting : module.settings()) preserveSetting(setting);
            if (module instanceof RectHudModule rect) {
                float x = rect.getHudX(), y = rect.getHudY(), scale = rect.getHudScale();
                restore.add(() -> { rect.setHudX(x); rect.setHudY(y); rect.setHudScale(scale); });
            }
        }
        for (Module module : Main.getInstance().getModuleProvider().getModules()) {
            savedModules.put(module, module.isEnabled());
            module.setStateSilent(false);
        }
        configureOptions();
        client.debugEntries.setOverlayVisible(false);
        WorldRenderBenchmarkProbe.initializePublicHitboxProof();
        WorldRenderBenchmarkProbe.initializeInventoryProof();
    }

    public static List<Case> cases() {
        List<Case> result = new ArrayList<>();
        for (Feature feature : new Feature[]{Feature.PREDICTIONS, Feature.HIT_RANGE, Feature.HITBOXES}) {
            for (int count : new int[]{1, 10, 50}) {
                result.add(new Case(feature.name().toLowerCase(java.util.Locale.ROOT) + "-" + count, feature, count, false, false));
            }
        }
        result.add(new Case("paper-doll-diamond-standing", Feature.PAPER_DOLL, 0, false, false));
        for (Feature feature : new Feature[]{Feature.INVENTORY_HUD, Feature.INVENTORY_SCREEN}) {
            for (boolean full : new boolean[]{false, true}) result.add(new Case(
                    feature.name().toLowerCase(java.util.Locale.ROOT) + (full ? "-full" : "-empty"), feature, 0, full, false));
        }
        result.add(new Case("shulker-empty-27", Feature.SHULKER, 0, false, false));
        result.add(new Case("shulker-distinct-27", Feature.SHULKER, 0, true, false));
        result.add(new Case("shulker-enchanted-27", Feature.SHULKER, 0, true, true));
        return List.copyOf(result);
    }

    public void configureOptions() {
        client.options.pauseOnLostFocus = false;
        setHidden(false);
        client.options.renderDistance().set(2);
        client.options.simulationDistance().set(5);
        client.options.guiScale().set(2);
        client.options.enableVsync().set(false);
        client.options.framerateLimit().set(260);
        client.options.inactivityFpsLimit().set(InactivityFpsLimit.MINIMIZED);
        client.options.fov().set(70);
        client.options.fovEffectScale().set(0.0);
        client.options.setCameraType(CameraType.FIRST_PERSON);
        client.gui.toastManager().clear();
    }

    public void setup(Case scene) {
        cleanupScene();
        current = scene;
        fixtureTicks = 0;
        configureOptions();
        equipPlayer();
        Module target = switch (scene.feature()) {
            case PREDICTIONS -> Predictions.getInstance();
            case HIT_RANGE -> HitRange.getInstance();
            case HITBOXES -> HitboxCustomizer.getInstance();
            case PAPER_DOLL -> PaperDoll.getInstance();
            case INVENTORY_HUD -> InventoryHud.getInstance();
            case SHULKER -> ShulkerPreview.getInstance();
            case NAMETAGS -> NametagHud.getInstance();
            case TNT -> TntCountdown.getInstance();
            case PLAYERS_OFF, ARROWS_OFF, TNT_OFF, INVENTORY_SCREEN -> null;
        };
        if (target != null) target.setStateSilent(true);
        boolean low = scene.quality() == Quality.LOW, high = scene.quality() == Quality.HIGH;
        switch (scene.feature()) {
            case PLAYERS_OFF, TNT_OFF, ARROWS_OFF -> {
                TntCountdown.getInstance().showText.setValue(false);
                spawnFixtures(scene.entities(), scene.feature() == Feature.ARROWS_OFF);
            }
            case NAMETAGS -> {
                NametagHud module = NametagHud.getInstance();
                module.background.setValue(!low);
                module.backgroundBlurRadius.setValue(low ? 0 : high ? 32 : 8);
                module.backgroundColor.setColor(high ? 0x40000000 : 0x26000000);
                module.nametagTextShadow.setValue(high);
                spawnFixtures(scene.entities(), false);
            }
            case TNT -> {
                TntCountdown module = TntCountdown.getInstance();
                module.showText.setValue(true);
                module.showBackground.setValue(!low);
                module.dynamicColor.setValue(!low);
                module.timeFormat.setSelected(low ? "Ticks" : high ? "0.00s" : "0.0s");
                module.scale.setValue(low ? 1 : high ? 2.5f : 1.5f);
                spawnFixtures(scene.entities(), false);
            }
            case PREDICTIONS -> {
                Predictions module = Predictions.getInstance();
                module.predictHeld.setValue(false);
                module.showImpactSphere.setValue(true);
                module.impactMarkerStyle.setSelected("Sphere");
                module.glowPulsate.setValue(false);
                module.showGlow.setValue(true);
                module.lineWidth.setValue(2); module.fadeTrail.setValue(true); module.fadeDistance.setValue(2);
                module.impactSphereRadius.setValue(.35F); module.sphereOpacity.setValue(100);
                module.sphereYOffset.setValue(-.1F); module.glowStrength.setValue(1.5F);
                module.useThemeColor.setValue(false);
                module.colorPreset.setSelected("Blue");
                if (scene.matrixCase()) {
                    module.lineWidth.setValue(low ? 1 : high ? 6 : 3);
                    module.fadeTrail.setValue(!low);
                    module.showImpactSphere.setValue(!low);
                    module.showGlow.setValue(high);
                    module.sphereOpacity.setValue(high ? 100 : 50);
                    module.impactSphereRadius.setValue(high ? 1.5f : .35f);
                    module.glowStrength.setValue(high ? 4 : 1.5f);
                }
                spawnFixtures(scene.entities(), true);
            }
            case HIT_RANGE -> {
                HitRange module = HitRange.getInstance();
                module.nearestOnly.setValue(false); module.showSelf.setValue(false);
                module.renderMode.setSelected("Thick"); module.radius.setValue(.85F);
                module.thickness.setValue(.12F); module.height.setValue(.04F);
                module.circleSegments.setValue(60); module.maxDistance.setValue(100);
                module.randomColors.setValue(false); module.colorWhenInRange.setValue(false);
                module.color.setColor(0xFF44DDFF); module.outlineOpacity.setValue(.5F);
                if (scene.matrixCase()) {
                    module.renderMode.setSelected(low ? "Line" : "Filled");
                    module.circleSegments.setValue(low ? 60 : high ? 180 : 120);
                    module.color.setColor(scene.quality() == Quality.MEDIUM ? 0x8044DDFF : 0xFF44DDFF);
                    module.outlineOpacity.setValue(high ? 1 : .5f);
                }
                WorldRenderBenchmarkProbe.hitRangeCase = true;
                spawnFixtures(scene.entities(), false);
            }
            case HITBOXES -> {
                HitboxCustomizer module = HitboxCustomizer.getInstance();
                module.fill.setValue(false); module.fillOpacity.setValue(.30F);
                module.showLookLine.setValue(true); module.outlineThickness.setValue(1.0F);
                module.redInReach.setValue(false); module.hitboxColor.setColor(0xFFFFFFFF);
                if (scene.matrixCase()) {
                    module.fill.setValue(!low);
                    module.fillOpacity.setValue(high ? 1 : .5f);
                    module.outlineThickness.setValue(low ? 1 : high ? 6 : 3.5f);
                    module.showLookLine.setValue(!low);
                }
                client.debugEntries.setStatus(DebugScreenEntries.ENTITY_HITBOXES, DebugScreenEntryStatus.ALWAYS_ON);
                check(module.isEnabled() && client.debugEntries.isCurrentlyEnabled(DebugScreenEntries.ENTITY_HITBOXES), "native hitbox module/debug flag inactive");
                WorldRenderBenchmarkProbe.hitboxCase = true;
                spawnFixtures(scene.entities(), false);
            }
            case PAPER_DOLL -> {
                PaperDoll module = PaperDoll.getInstance();
                module.setHudX(24); module.setHudY(24); module.setHudScale(1.5F);
                module.autoHide.setValue(false); module.hideDuringScreens.setValue(false);
                module.headMode.setSelected(PaperDoll.HEAD_STATIC);
            }
            case INVENTORY_HUD -> {
                InventoryHud module = InventoryHud.getInstance();
                module.setHudX(22); module.setHudY(22); module.setHudScale(1.5F);
                module.drawCounts.setValue(true);
                WorldRenderBenchmarkProbe.inventoryCase = true;
            }
            case SHULKER -> {
                ShulkerPreview.getInstance().alwaysShow.setValue(true);
                ShulkerPreview.getInstance().colorByShulker.setValue(true);
                openInventory();
            }
            case INVENTORY_SCREEN -> openInventory();
        }
        WorldRenderBenchmarkProbe.beforeTick = this::tick;
    }

    private static ItemStack stack(int index, boolean enchanted, HolderLookup.Provider registries) {
        ItemStack stack = new ItemStack(Contents.ITEMS[index], 32 + index);
        if (enchanted) {
            stack.enchant(registries.lookupOrThrow(Registries.ENCHANTMENT)
                    .getOrThrow(Enchantments.UNBREAKING), 3);
        }
        return stack;
    }

    private void setHidden(boolean hidden) {
        if (client.gui.hud.isHidden() != hidden) client.gui.hud.toggle();
    }
    private void equipPlayer() {
        equipInventory(client.player, current);
        client.player.getAbilities().flying = true;
        client.player.setDeltaMovement(Vec3.ZERO);
        client.player.snapTo(.5, 206, -18.5, 0, 14);
        client.player.setOldPosAndRot(new Vec3(.5, 206, -18.5), 0, 14);
    }

    public static void prepareServerPlayer(ServerPlayer player, Case scene) {
        player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        player.getAbilities().mayfly = true;
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        player.setDeltaMovement(Vec3.ZERO);
        player.teleportTo(player.level(), .5, 206, -18.5, java.util.Set.of(), 0, 14, false);
        equipInventory(player, scene);
        player.containerMenu.broadcastChanges();
    }

    private static void equipInventory(Player player, Case scene) {
        player.getInventory().clearContent();
        player.getInventory().setSelectedSlot(0);
        player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.DIAMOND_HELMET));
        player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
        player.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.DIAMOND_LEGGINGS));
        player.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.DIAMOND_BOOTS));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
        player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        if (scene.feature() == Feature.INVENTORY_HUD || scene.feature() == Feature.INVENTORY_SCREEN) {
            if (scene.full()) InventoryHudTestWorkloads.fullMain(player.getInventory(), player.level().registryAccess());
            else InventoryHudTestWorkloads.emptyMain(player.getInventory());
        } else if (scene.feature() == Feature.SHULKER) {
            NonNullList<ItemStack> contents = NonNullList.withSize(27, ItemStack.EMPTY);
            if (scene.full()) for (int i = 0; i < 27; i++) contents.set(i, stack(i, scene.enchanted(), player.level().registryAccess()));
            ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
            shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(contents));
            player.getInventory().setItem(9, shulker);
        }
    }

    private void spawnFixtures(int count, boolean arrows) {
        int columns = count >= 50 ? 10 : count >= 10 ? 5 : 1;
        boolean compact = current.matrixCase();
        for (int i = 0; i < count; i++) {
            Vec3 origin = new Vec3(.5 + (i % columns - (columns - 1) / 2.0) * (compact ? 1.85 : 2.4),
                    arrows ? 202.7 : 201, (compact ? -10 + (i / columns) * 1.35 : (i / columns) * 3.0) + (i % 2) * .25);
            Entity entity;
            if (arrows) {
                Arrow arrow = new Arrow(client.level, origin.x, origin.y, origin.z,
                        new ItemStack(Items.ARROW), new ItemStack(Items.BOW));
                arrow.setOwner(client.player);
                arrow.setDeltaMovement(0, .12, .20);
                entity = arrow;
            } else if (current.feature() == Feature.TNT || current.feature() == Feature.TNT_OFF) {
                PrimedTnt tnt = new PrimedTnt(client.level, origin.x, origin.y, origin.z, client.player);
                tnt.setDeltaMovement(Vec3.ZERO);
                tnt.setFuse(80 + i % 20);
                entity = tnt;
            } else {
                RemotePlayer player = new RemotePlayer(client.level,
                        new GameProfile(new UUID(0x7068617A65000000L, i + 1), "Bench" + i));
                player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.DIAMOND_HELMET));
                player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
                player.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.DIAMOND_LEGGINGS));
                player.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.DIAMOND_BOOTS));
                player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
                player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
                entity = player;
            }
            entity.setId(-700_000 - i);
            entity.snapTo(origin.x, origin.y, origin.z, 180, 0);
            entity.setOldPosAndRot(origin, 180, 0);
            entity.setSilent(true);
            client.level.addEntity(entity);
            fixtures.add(entity); origins.add(origin);
            if (entity instanceof Arrow arrow && current.feature() == Feature.PREDICTIONS) Predictions.getInstance().trackProjectile(arrow);
        }
    }

    private void tick() {
        if (current == null || client.level == null) return;
        fixtureTicks++;
        for (int i = 0; i < fixtures.size(); i++) {
            Entity entity = fixtures.get(i);
            Vec3 origin = origins.get(i);
            if (entity instanceof Arrow) {
                entity.snapTo(origin.x, origin.y, origin.z, 0, -31);
                entity.setOldPosAndRot(origin, 0, -31);
                entity.setDeltaMovement(0, .12, .20);
            } else {
                if (entity instanceof PrimedTnt tnt) {
                    tnt.setFuse(80 + i % 20 - (int) (fixtureTicks % 75));
                    tnt.snapTo(origin.x, origin.y, origin.z, 180, 0);
                    tnt.setOldPosAndRot(origin, 180, 0);
                }
                entity.setDeltaMovement(Vec3.ZERO);
            }
        }
    }

    private void openInventory() {
        WorldRenderBenchmarkProbe.forceVanillaInventory = true;
        client.gui.setScreen(new InventoryScreen(client.player));
    }

    public double[] hoverPosition() {
        if (!(client.gui.screen() instanceof AbstractContainerScreen<?> screen)) throw new AssertionError("inventory not open");
        Slot slot = screen.getMenu().slots.stream().filter(value -> value.container == client.player.getInventory()
                && value.getContainerSlot() == 9).findFirst().orElseThrow();
        return new double[]{(intField(screen, "leftPos") + slot.x + 8) * client.getWindow().getGuiScale(),
                (intField(screen, "topPos") + slot.y + 8) * client.getWindow().getGuiScale()};
    }

    public void requireShulkerHover() {
        if (!(client.gui.screen() instanceof AbstractContainerScreen<?> screen)) throw new AssertionError("inventory not open");
        try {
            Field field = AbstractContainerScreen.class.getDeclaredField("hoveredSlot");
            field.setAccessible(true);
            Slot slot = (Slot) field.get(screen);
            boolean ready = slot != null && slot.container == client.player.getInventory() && slot.getContainerSlot() == 9
                    && ShulkerPreview.getInstance().extractContainer(slot.getItem()) != null;
            check(ready, "shulker hover not established before measurement: cursor="
                    + client.mouseHandler.getScaledXPos(client.getWindow()) + "," + client.mouseHandler.getScaledYPos(client.getWindow())
                    + "; slot=" + (slot == null ? "none" : slot.getContainerSlot())
                    + "; stack=" + (slot == null ? "none" : slot.getItem())
                    + "; container=" + (slot == null ? "none" : slot.getItem().get(DataComponents.CONTAINER)));
        } catch (ReflectiveOperationException e) { throw new AssertionError("named test environment focusedSlot", e); }
    }

    private static int intField(Object owner, String name) {
        try {
            Field field = AbstractContainerScreen.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.getInt(owner);
        } catch (ReflectiveOperationException e) { throw new AssertionError("named test environment field " + name, e); }
    }

    public int[] entityIds() { return fixtures.stream().mapToInt(Entity::getId).toArray(); }

    public void validate() {
        check(client.level != null && client.player != null && client.isLocalServer(), "local world missing");
        check(client.getWindow().getWidth() == 1920 && client.getWindow().getHeight() == 1080, "framebuffer must be 1920x1080");
        check(client.options.guiScale().get() == 2, "GUI scale drift");
        check(client.options.renderDistance().get() == 2 && client.options.simulationDistance().get() == 5, "distance drift");
        check(!client.options.enableVsync().get() && client.options.framerateLimit().get() == 260, "VSync/cap drift");
        check(client.getFramerateLimitTracker().getFramerateLimit() >= 260, "native FPS limiter is active");
        check(client.gameRenderer.gameRenderState().shouldRenderLevel && client.gui.overlay() == null && !client.isPaused(), "game rendering skipped/covered/paused");
        check(client.player.isCreative() && client.level.getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL, "creative/peaceful drift");
        check(client.level.getOverworldClockTime() == 6000 && !client.level.isRaining(), "time/weather drift");
        check(client.player.distanceToSqr(.5, 206, -18.5) < .02, "camera position drift");
        check(Math.abs(client.player.getYRot()) < .01 && Math.abs(client.player.getXRot() - 14) < .01, "camera angles drift");
        check(fixtures.size() == current.entities(), "fixture count mismatch");
        for (Entity entity : fixtures) {
            check(!entity.isRemoved() && entity.isAlive() && client.level.getEntity(entity.getId()) == entity, "fixture despawn");
            check(!entity.isPassenger(), "mounted fixture changes native hitbox workload");
            if (entity instanceof Player player) check(!player.isSleeping() && !player.isInvisible() && player != client.player, "remote fixture visibility/type drift");
        }
        if (current.feature() == Feature.INVENTORY_HUD || current.feature() == Feature.INVENTORY_SCREEN) {
            for (int slot = 0; slot < 36; slot++) check(client.player.getInventory().getItem(slot).isEmpty() != current.full(), "main inventory occupancy drift");
        }
        if (current.entities() > 0) check(WorldRenderBenchmarkProbe.rendered() == current.entities(), "not every fixture entered normal entity render path");
        switch (current.feature()) {
            case NAMETAGS -> {
                check(WorldRenderBenchmarkProbe.names == current.entities(), "nametag count " + WorldRenderBenchmarkProbe.names);
                int draws = current.quality() == Quality.LOW ? 0 : 1;
                check(WorldRenderBenchmarkProbe.backdropDraws == draws
                        && WorldRenderBenchmarkProbe.backdropVertices == 4 * draws * current.entities(),
                        "nametag blur submissions " + WorldRenderBenchmarkProbe.backdropDraws + " vertices " + WorldRenderBenchmarkProbe.backdropVertices);
            }
            case TNT -> check(WorldRenderBenchmarkProbe.timers == current.entities(), "timer count " + WorldRenderBenchmarkProbe.timers);
            case ARROWS_OFF, PLAYERS_OFF, TNT_OFF -> check(WorldRenderBenchmarkProbe.timers == 0
                    && WorldRenderBenchmarkProbe.predictionTrails == 0 && WorldRenderBenchmarkProbe.circles() == 0
                    && WorldRenderBenchmarkProbe.hitboxes() == 0, "unexpected overlay in control");
            case PREDICTIONS -> {
                check(Predictions.getInstance().getTrails().size() == current.entities(), "live trail shortage");
                for (var trail : Predictions.getInstance().getTrails()) check(trail.result != null && trail.result.path().size() >= 2, "empty real trajectory");
                check(WorldRenderBenchmarkProbe.predictionBuffers > 0 && WorldRenderBenchmarkProbe.predictionVertices > 0, "no prediction geometry");
                check(WorldRenderBenchmarkProbe.predictionTrails == current.entities()
                        && WorldRenderBenchmarkProbe.predictionMarkers == (current.quality() == Quality.LOW ? 0 : current.entities()), "actual trail/impact marker output count mismatch");
            }
            case HIT_RANGE -> {
                WorldRenderBenchmarkProbe.requireExactCircleIds();
                int vertices = switch (current.quality()) {
                    case LOW -> 2 * 60;
                    case MEDIUM -> 5 * 120;
                    case HIGH -> 5 * 180;
                    default -> 4 * 60;
                };
                check(WorldRenderBenchmarkProbe.circleVertices == vertices * current.entities()
                        && WorldRenderBenchmarkProbe.circleBuffers == (vertices >= 600 ? 2 : 1), "unexpected circle geometry "
                        + WorldRenderBenchmarkProbe.circleVertices + " vertices in " + WorldRenderBenchmarkProbe.circleBuffers + " buffers");
            }
            case HITBOXES -> {
                check(HitboxCustomizer.getInstance().isEnabled() && client.debugEntries.isCurrentlyEnabled(DebugScreenEntries.ENTITY_HITBOXES), "native debug hitbox activation drift");
                WorldRenderBenchmarkProbe.requireExactHitboxIds();
            }
            case PAPER_DOLL -> check(WorldRenderBenchmarkProbe.dollElements > 0, "PaperDoll native element missing");
            case INVENTORY_HUD -> {
                check(InventoryHud.getInstance().isEnabled() && !client.gui.hud.isHidden() && InventoryHud.getInstance().drawCounts.isValue(), "InventoryHud inactive");
                WorldRenderBenchmarkProbe.requireInventoryFrame(current.full());
            }
            case INVENTORY_SCREEN -> {
                check(client.gui.screen() instanceof InventoryScreen, "vanilla InventoryScreen missing");
                if (current.full()) check(WorldRenderBenchmarkProbe.guiItems >= 36, "full inventory GUI items missing");
            }
            case SHULKER -> {
                check(client.gui.screen() instanceof InventoryScreen, "shulker inventory screen missing");
                check(WorldRenderBenchmarkProbe.shulkerCalls == 1, "real hovered shulker preview missing");
                check(WorldRenderBenchmarkProbe.shulkerItems == (current.full() ? 27 : 0), "shulker item submissions mismatch");
            }
        }
    }

    public Map<String, Object> sceneDetails() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("case", current); details.put("fixtureTicks", fixtureTicks);
        details.put("fixtureOrigins", origins.stream().map(p -> List.of(p.x, p.y, p.z)).toList());
        details.put("fixtureKind", current.feature() == Feature.TNT || current.feature() == Feature.TNT_OFF ? "PrimedTnt with cycling fuse"
                : current.feature() == Feature.PREDICTIONS || current.feature() == Feature.ARROWS_OFF ? "real local-player-owned Arrow; fixed launch reset before each vanilla client tick"
                : "visible RemotePlayer grid in disposable ClientWorld");
        details.put("storageSlots", 27); details.put("storageOccupied", current.full() && current.feature() != Feature.SHULKER ? 27 : 0);
        details.put("inventoryEmptyMeaning", "36 main slots empty; diamond armor and offhand shield preserved; selected mainhand is necessarily empty");
        details.put("inventoryWorkload", current.feature() == Feature.INVENTORY_HUD || current.feature() == Feature.INVENTORY_SCREEN
                ? "InventoryHudTestWorkloads: 36 main slots, 27 visible storage slots, 9 repeated model signatures; damaged/enchanted tools, shield, clock, compass" : "standard diamond armor, sword and shield");
        details.put("remotePlayerCount", fixtures.stream().filter(Player.class::isInstance).count());
        details.put("localViewerCount", 1);
        details.put("shulkerLogicalSlots", current.feature() == Feature.SHULKER ? 27 : 0);
        details.put("shulkerOccupied", current.feature() == Feature.SHULKER && current.full() ? 27 : 0);
        details.put("enchantment", current.enchanted() ? "minecraft:unbreaking level 3 on each of 27 distinct stacks" : "none");
        details.put("enabledModules", savedModules.keySet().stream().filter(Module::isEnabled).map(Module::getIdentifier).toList());
        Map<String, Object> settings = new LinkedHashMap<>();
        for (Module module : savedModules.keySet()) if (module.isEnabled()) {
            Map<String, Object> values = new LinkedHashMap<>();
            for (Setting setting : module.settings()) describeSetting(setting, values);
            if (module instanceof RectHudModule rect) values.put("hudLayout", List.of(rect.getHudX(), rect.getHudY(), rect.getHudScale()));
            settings.put(module.getIdentifier(), values);
        }
        details.put("actualFeatureSettings", settings);
        details.put("nativeLimiterReason", client.getFramerateLimitTracker().getThrottleReason().toString());
        details.put("nativeHitboxesVisible", client.debugEntries.isCurrentlyEnabled(DebugScreenEntries.ENTITY_HITBOXES));
        return details;
    }

    private void cleanupScene() {
        WorldRenderBenchmarkProbe.beforeTick = null;
        client.gui.setScreen(null);
        WorldRenderBenchmarkProbe.forceVanillaInventory = false;
        WorldRenderBenchmarkProbe.hitboxCase = false;
        WorldRenderBenchmarkProbe.hitRangeCase = WorldRenderBenchmarkProbe.inventoryCase = false;
        client.debugEntries.setStatus(DebugScreenEntries.ENTITY_HITBOXES, DebugScreenEntryStatus.NEVER);
        for (Entity entity : fixtures) client.level.removeEntity(entity.getId(), Entity.RemovalReason.DISCARDED);
        fixtures.clear(); origins.clear();
        Predictions.getInstance().getTrails().clear();
        for (Module module : savedModules.keySet()) module.setStateSilent(false);
        current = null;
    }

    @Override public void close() {
        cleanupScene();
        restore.forEach(Runnable::run);
        client.debugEntries.setStatus(DebugScreenEntries.ENTITY_HITBOXES, savedHitboxVisibility);
        client.debugEntries.setOverlayVisible(savedF3);
        savedModules.forEach(Module::setStateSilent);
    }
    private <T> void preserve(OptionInstance<T> option) {
        T value = option.get(); restore.add(() -> option.set(value));
    }
    private void preserveSetting(Setting setting) {
        if (setting instanceof BooleanSetting b) { boolean value = b.isValue(); restore.add(() -> b.setValue(value)); }
        else if (setting instanceof ValueSetting v) { float value = v.getValue(); restore.add(() -> v.setValue(value)); }
        else if (setting instanceof SelectSetting s) { String value = s.getSelected(); restore.add(() -> s.setSelected(value)); }
        else if (setting instanceof ColorSetting c) { int value = c.getColor(); restore.add(() -> c.setColor(value)); }
        else if (setting instanceof GroupSetting group) for (Setting child : group.getSubSettings()) preserveSetting(child);
    }
    private static void describeSetting(Setting setting, Map<String, Object> values) {
        if (setting instanceof BooleanSetting b) values.put(b.getRawName(), b.isValue());
        else if (setting instanceof ValueSetting v) values.put(v.getRawName(), v.getValue());
        else if (setting instanceof SelectSetting s) values.put(s.getRawName(), s.getSelected());
        else if (setting instanceof ColorSetting c) values.put(c.getRawName(), String.format(java.util.Locale.ROOT, "%08X", c.getColor()));
        else if (setting instanceof GroupSetting group) {
            Map<String, Object> children = new LinkedHashMap<>();
            for (Setting child : group.getSubSettings()) describeSetting(child, children);
            values.put(group.getRawName(), children);
        }
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
