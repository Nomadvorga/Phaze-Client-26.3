package vorga.phazeclient.implement.features.modules.appearance;

import vorga.phazeclient.implement.features.modules.inventory.ShulkerPreview;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import com.mojang.blaze3d.vertex.VertexConsumer;
import vorga.phazeclient.api.system.render.OverlayVertexConsumers;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.DynamicTexture;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.network.chat.Component;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

public final class ModuleRenderParityClientTest implements FabricClientGameTest {
    private static int checks;
    private static final Identifier SKIN = Identifier.fromNamespaceAndPath("phaze", "tests/voxel-parity");

    @Override public void runTest(ClientGameTestContext context) {
        context.waitFor(client -> client.gui.overlay() == null);
        context.runOnClient(client -> {
            checkPreview(client);
            checkSkins();
            ThreeDSkinsGpuParity.run();
        });
        System.out.println("Module render parity client checks passed: " + checks);
    }

    private static void checkPreview(Minecraft client) {
        Screen previous = client.gui.screen();
        try {
            client.gui.setScreen(new Screen(Component.literal("Shulker render-state checks")) {});
            ItemStack diamonds = new ItemStack(Items.DIAMOND, 12);
            ItemStack named = diamonds.copy();
            named.set(DataComponents.CUSTOM_NAME, Component.literal("Separate model input"));
            ItemContainerContents container = ItemContainerContents.fromItems(List.of(diamonds, diamonds.copy(), named,
                    new ItemStack(Items.CLOCK), new ItemStack(Items.CLOCK)));
            ItemStack hovered = new ItemStack(Items.SHULKER_BOX);
            List<GuiItemRenderState> first = preview(client, container, hovered);
            check(first.size() == 5, "Native compositor receives every preview item");
            check(first.get(0).itemStackRenderState() == first.get(1).itemStackRenderState(), "Equal stacks share one resolved keyed state");
            check(first.get(0).itemStackRenderState() != first.get(2).itemStackRenderState(), "Different components have distinct model inputs");
            check(first.get(3).itemStackRenderState() == first.get(4).itemStackRenderState(), "Animated equal stacks also share within the submission");
            Object firstKey = first.get(0).itemStackRenderState().getModelIdentity();
            List<?> firstKeySnapshot = List.copyOf((List<?>) firstKey);
            List<GuiItemRenderState> second = preview(client, container, hovered);
            check(first.get(0).itemStackRenderState() != second.get(0).itemStackRenderState(), "Queued states are never reused in a later submission");
            check(first.get(3).itemStackRenderState() != second.get(3).itemStackRenderState(), "Clocks resolve a fresh live state each invocation");
            check(first.get(0).itemStackRenderState().getModelIdentity() == firstKey && firstKey.equals(firstKeySnapshot),
                    "Later submissions cannot mutate keys already owned by the compositor");
            check(second.get(0).itemStackRenderState().getModelIdentity().equals(firstKeySnapshot),
                    "Fresh keyed states do not accumulate model keys between frames");
            ItemContainerContents changed = ItemContainerContents.fromItems(List.of(new ItemStack(Items.STONE)));
            List<GuiItemRenderState> replacement = preview(client, changed, hovered);
            check(replacement.size() == 1 && replacement.getFirst().itemStackRenderState() != second.getFirst().itemStackRenderState(),
                    "Changing a container drops old per-slot states immediately");
            check(first.get(0).itemStackRenderState().getModelIdentity().equals(firstKeySnapshot),
                    "A changed container cannot clear a previously queued model");
            check(preview(client, ItemContainerContents.EMPTY, hovered).isEmpty(), "An empty shulker submits no item states");
            List<GuiItemRenderState> sparse = preview(client,
                    ItemContainerContents.fromItems(List.of(diamonds, ItemStack.EMPTY, diamonds.copy())), hovered);
            check(sparse.size() == 2 && sparse.get(1).x() - sparse.get(0).x() == 36,
                    "Empty slots retain their place in the shulker grid");
            List<ItemStack> normal = new ArrayList<>();
            List<ItemStack> enchanted = new ArrayList<>();
            List<ItemStack> distinct = new ArrayList<>();
            for (int slot = 0; slot < 27; slot++) {
                normal.add(new ItemStack(Items.DIAMOND, 64));
                ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
                sword.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
                sword.setDamageValue(73);
                enchanted.add(sword);
                ItemStack uniqueSword = sword.copy();
                uniqueSword.setDamageValue(74 + slot);
                distinct.add(uniqueSword);
            }
            List<GuiItemRenderState> fullNormal = preview(client, ItemContainerContents.fromItems(normal), hovered);
            check(fullNormal.size() == 27 && distinctStates(fullNormal) == 1,
                    "Full normal27 uses one live resolution while submitting all 27 item icons/counts");
            ItemContainerContents glintContainer = ItemContainerContents.fromItems(enchanted);
            List<GuiItemRenderState> fullEnchanted = preview(client, glintContainer, hovered);
            check(fullEnchanted.size() == 27 && distinctStates(fullEnchanted) == 1,
                    "Full enchanted27 shares one live native state without merging slots");
            check(fullEnchanted.stream().allMatch(item -> item.itemStackRenderState().isAnimated()),
                    "Native glint retains its animated atlas path for every enchanted slot");
            List<GuiItemRenderState> enchantedAgain = preview(client, glintContainer, hovered);
            check(fullEnchanted.getFirst().itemStackRenderState() != enchantedAgain.getFirst().itemStackRenderState()
                            && enchantedAgain.stream().allMatch(item -> item.itemStackRenderState().isAnimated()),
                    "The next invocation retains live animated glint on a fresh deferred state");
            check(distinctStates(preview(client, ItemContainerContents.fromItems(distinct), hovered)) == 27,
                    "Different damage components receive all 27 distinct native model inputs");
        } finally {
            client.gui.setScreen(previous);
        }
    }

    private static net.minecraft.util.FormattedCharSequence nativeText(net.minecraft.client.renderer.state.gui.GuiTextRenderState state) {
        try { var field=net.minecraft.client.renderer.state.gui.GuiTextRenderState.class.getDeclaredField("text");field.setAccessible(true);return (net.minecraft.util.FormattedCharSequence)field.get(state); }
        catch (ReflectiveOperationException failure) {throw new AssertionError(failure);}
    }
    private static int distinctStates(List<GuiItemRenderState> items) {
        Map<Object, Boolean> states = new IdentityHashMap<>();
        for (GuiItemRenderState item : items) states.put(item.itemStackRenderState(), true);
        return states.size();
    }

    private static List<GuiItemRenderState> preview(Minecraft client, ItemContainerContents container,
                                                           ItemStack hovered) {
        GuiRenderState gui = new GuiRenderState();
        ShulkerPreview.getInstance().renderPreview(PhazeGraphics.of(new net.minecraft.client.gui.GuiGraphicsExtractor(client,gui,20,40)), 20, 40, container, hovered);
        List<GuiItemRenderState> items = itemsInSlotOrder(gui, container);
        List<ItemStack> expected = container.nonEmptyItemCopyStream().limit(27).toList();
        check(items.size() == expected.size(), "Every non-empty preview slot is submitted exactly once");
        List<String> countTexts = new ArrayList<>();
        gui.forEachText(text -> {
            StringBuilder label = new StringBuilder();
            nativeText(text).accept((index, style, codepoint) -> { label.appendCodePoint(codepoint); return true; });
            countTexts.add(label.toString());
        });
        check(countTexts.remove(hovered.getHoverName().getString()), "The shulker title is drawn once");
        countTexts.sort(Comparator.naturalOrder());
        check(countTexts.equals(expected.stream().filter(stack -> stack.getCount() != 1)
                        .map(stack -> Integer.toString(stack.getCount())).sorted().toList()),
                "Every stack count retains its own native text overlay");
        for (int slot = 0; slot < items.size(); slot++) {
            var expectedState = new net.minecraft.client.renderer.item.TrackingItemStackRenderState();
            client.getItemModelResolver().updateForTopItem(expectedState, expected.get(slot), net.minecraft.world.item.ItemDisplayContext.GUI, client.level, client.player, 0);
            check(!items.get(slot).itemStackRenderState().isEmpty() && java.util.Objects.equals(items.get(slot).itemStackRenderState().getModelIdentity(), expectedState.getModelIdentity()),
                    "Slot " + slot + " contains the expected item");
            for (int previous = 0; previous < slot; previous++) {
                check((items.get(slot).itemStackRenderState() == items.get(previous).itemStackRenderState())
                                == ItemStack.matches(expected.get(slot), expected.get(previous)),
                        "Slots " + previous + " and " + slot + " share a state exactly when their stacks are equal");
            }
        }
        return items;
    }

    private static List<GuiItemRenderState> itemsInSlotOrder(GuiRenderState gui, ItemContainerContents container) {
        List<GuiItemRenderState> items = new ArrayList<>();
        gui.forEachItem(items::add);
        items.sort(Comparator.comparingInt(GuiItemRenderState::y)
                .thenComparingInt(GuiItemRenderState::x));
        List<ItemStack> slots = container.itemCopies().limit(27).toList();
        int originX = 0, originY = 0, drawn = 0;
        for (int slot = 0; slot < slots.size(); slot++) {
            if (slots.get(slot).isEmpty()) continue;
            check(drawn < items.size(), "Missing preview item at slot " + slot);
            GuiItemRenderState item = items.get(drawn++);
            int dx = slot % 9 * 18, dy = slot / 9 * 18;
            if (drawn == 1) {
                originX = item.x() - dx;
                originY = item.y() - dy;
            }
            check(item.x() == originX + dx && item.y() == originY + dy,
                    "Preview slot " + slot + " has a unique grid position");
        }
        check(items.size() == drawn, "No preview items outside occupied slots");
        return items;
    }

    private static void checkSkins() {
        ThreeDSkins module = ThreeDSkins.getInstance();
        boolean enabled = module.isState(), others = module.showOthers.isValue();
        boolean hat = module.hat3D.isValue(), jacket = module.jacket3D.isValue();
        boolean sleeves = module.sleeves3D.isValue(), pants = module.pants3D.isValue();
        try {
            module.setStateSilent(true);
            check(module.isEnabled(), "3D Skins fixture enables the module without requiring a world");
            module.showOthers.setValue(true);
            module.hat3D.setValue(true);
            module.jacket3D.setValue(true);
            module.sleeves3D.setValue(true);
            module.pants3D.setValue(true);
            checkSkinCache(module);
            try (NativeImage image = new NativeImage(64, 64, true)) {
                image.fillRect(0, 0, 64, 64, 0xFFFFFFFF);
                ThreeDSkinsVoxelizer.capture(SKIN, image);
            }
            var baked = ThreeDSkinsVoxelizer.get(SKIN);
            check(baked != null && !baked.hat.isEmpty() && !baked.jacket.isEmpty()
                            && !baked.leftSleeveWide.isEmpty() && !baked.rightSleeveWide.isEmpty()
                            && !baked.leftPants.isEmpty() && !baked.rightPants.isEmpty(),
                    "Fixture captures every voxel layer before closing the native image");
            PlayerModel model = new PlayerModel(LayerDefinition.create(
                    PlayerModel.createMesh(CubeDeformation.NONE, false), 64, 64).bakeRoot(), false);
            ProbeProvider normal = render(model, state(false, false, false, 0));
            ProbeConsumer cutout = normal.buffers.get(RenderTypes.entityTranslucent(SKIN));
            check(normal.buffers.size() == 1 && cutout != null && cutout.vertices > 0,
                    "Ordinary 3D skins retain the reference translucent pipeline");
            check(cutout.colors.stream().allMatch(color -> color == 0xFFFFFFFF), "Normal skin vertices remain opaque");
            check(!RenderTypes.entityTranslucent(SKIN).pipeline().isCull(),
                    "Ordinary overlays retain native two-sided faces");

            ProbeProvider ghost = render(model, state(true, false, false, 0));
            ProbeConsumer translucent = ghost.buffers.get(RenderTypes.entityTranslucentCull(SKIN));
            check(ghost.buffers.size() == 1 && translucent != null && translucent.vertices == cutout.vertices,
                    "Visible invisible players keep all voxels in the native translucent layer");
            check(translucent.colors.stream().allMatch(color -> color == 0x26FFFFFF), "Ghost alpha matches vanilla");
            check(RenderTypes.entityTranslucentCull(SKIN).pipeline().isCull(),
                    "Ghost overlays retain the original native translucent culling rule");
            check(render(model, state(true, true, false, 0)).buffers.isEmpty(), "Fully hidden players emit no voxel vertices");

            AvatarRenderState spectator = state(false, false, true, 0);
            ProbeProvider headOnly = render(model, spectator);
            int headVertices = headOnly.buffers.get(RenderTypes.entityTranslucent(SKIN)).vertices;
            check(headVertices == ThreeDSkinsVoxelizer.get(SKIN).hat.size() * 4,
                    "Spectators draw exactly the voxel hat, without torso or limbs");
            check(spectator.showJacket && spectator.showLeftSleeve && spectator.showRightSleeve
                            && spectator.showLeftPants && spectator.showRightPants,
                    "Spectator body flags are not unnecessarily changed");

            int outlineColor = 0xFF26A3E8;
            ProbeProvider outlinedInvisible = render(model, state(true, true, false, outlineColor));
            ProbeConsumer outline = outlinedInvisible.buffers.get(RenderTypes.outline(SKIN));
            // Native26 suppresses the primary model pass when its render type is itself an outline.
            // Derive the contract from the actual native collector, rather than a1.21.11 queue assumption.
            var nativeInvisible = nativeModelPasses(model, state(true, true, false, outlineColor), RenderTypes.outline(SKIN));
            check(nativeInvisible.size() == 1 && nativeInvisible.getFirst().renderType() == RenderTypes.outline(SKIN)
                            && nativeInvisible.getFirst().tintedColor() == outlineColor
                            && nativeInvisible.getFirst().lightCoords() == 15728880
                            && nativeInvisible.getFirst().overlayCoords() == OverlayTexture.NO_OVERLAY,
                    "Actual native invisible model emits exactly its fullbright team-color outline without a white primary pass");
            check(outlinedInvisible.buffers.size() == nativeInvisible.size() && outline != null
                            && outline.vertices == cutout.vertices * nativeInvisible.size(),
                    "Invisible glowing players retain every voxel in exactly the native outline passes");
            check(outline.colors.size() == outline.vertices
                            && outline.colors.stream().allMatch(color -> color == nativeInvisible.getFirst().tintedColor()),
                    "Every invisible outline vertex retains the exact native team color with no white duplicate");
            check(!RenderTypes.outline(SKIN).pipeline().isCull(), "Outlines retain native two-sided coverage");
            ProbeProvider outlinedVisible = render(model, state(false, false, false, outlineColor));
            check(outlinedVisible.buffers.size() == 2
                            && outlinedVisible.buffers.get(RenderTypes.outline(SKIN)).vertices == cutout.vertices,
                    "Visible glowing players submit the extra outline required by deferred custom rendering");
            ProbeProvider outlinedGhost = render(model, state(true, false, false, outlineColor));
            check(outlinedGhost.buffers.containsKey(RenderTypes.entityTranslucentCull(SKIN))
                            && outlinedGhost.buffers.containsKey(RenderTypes.entityTranslucentCull(SKIN).outline().orElseThrow()),
                    "Ghost outline inherits the native translucent layer's culling");
            checkDeferredSkins(model);
            for (boolean slim : new boolean[]{false, true}) {
                PlayerModel posedModel = new PlayerModel(LayerDefinition.create(
                        PlayerModel.createMesh(CubeDeformation.NONE, slim), 64, 64).bakeRoot(), slim);
                for (int pose = 0; pose < 4; pose++) {
                    AvatarRenderState posed = state(false, false, false, 0);
                    posed.skin = new PlayerSkin(posed.skin.body(), null, null,
                            slim ? PlayerModelType.SLIM : PlayerModelType.WIDE, false);
                    posed.isCrouching = pose == 1;
                    posed.isVisuallySwimming = pose == 2;
                    posed.isFallFlying = pose == 3;
                    posed.swimAmount = pose == 2 ? 1f : 0f;
                    ProbeProvider posedOutput = render(posedModel, posed);
                    var geometry = ThreeDSkinsVoxelizer.get(SKIN);
                    int expected = 4 * (geometry.hat.size() + geometry.jacket.size() + geometry.leftPants.size()
                            + geometry.rightPants.size() + (slim ? geometry.leftSleeveSlim.size() + geometry.rightSleeveSlim.size()
                            : geometry.leftSleeveWide.size() + geometry.rightSleeveWide.size()));
                    check(posedOutput.buffers.get(RenderTypes.entityTranslucent(SKIN)).vertices == expected,
                            "Every voxel survives wide/slim standing/crouch/swim/glide poses");
                }
            }
            AvatarRenderState toggled = state(false, false, false, 0);
            toggled.showHat = false;
            toggled.showLeftSleeve = false;
            toggled.showRightPants = false;
            int toggledVertices = render(model, toggled).buffers.get(RenderTypes.entityTranslucent(SKIN)).vertices;
            check(toggledVertices == cutout.vertices - 4 * (baked.hat.size() + baked.leftSleeveWide.size() + baked.rightPants.size()),
                    "Player skin-part choices remove only their selected voxel layers");
            module.hat3D.setValue(false);
            AvatarRenderState flatHat = state(false, false, false, 0);
            check(render(model, flatHat).buffers.get(RenderTypes.entityTranslucent(SKIN)).vertices
                            == cutout.vertices - baked.hat.size() * 4 && flatHat.showHat,
                    "Disabled part settings preserve the vanilla flat layer and all other voxels");
            module.hat3D.setValue(true);
        } finally {
            module.hat3D.setValue(hat);
            module.jacket3D.setValue(jacket);
            module.sleeves3D.setValue(sleeves);
            module.pants3D.setValue(pants);
            module.showOthers.setValue(others);
            module.setStateSilent(enabled);
        }
    }

    private static void checkSkinCache(ThreeDSkins module) {
        float depth = module.voxelThickness.getValue();
        Identifier cacheSkin = Identifier.fromNamespaceAndPath("phaze", "tests/voxel-cache");
        try (NativeImage image = new NativeImage(64, 64, true)) {
            image.fillRect(0, 0, 64, 64, 0xFF103060);
            ThreeDSkinsVoxelizer.capture(cacheSkin, image);
            var first = ThreeDSkinsVoxelizer.get(cacheSkin);
            image.fillRect(0, 0, 64, 64, 0x7FEEA010);
            ThreeDSkinsVoxelizer.capture(cacheSkin, image);
            check(ThreeDSkinsVoxelizer.get(cacheSkin) != first,
                    "Opaque-to-partial alpha changes invalidate the wall-culling source");
            first = ThreeDSkinsVoxelizer.get(cacheSkin);
            image.fillRect(0, 0, 64, 64, 0x01AA0010);
            ThreeDSkinsVoxelizer.capture(cacheSkin, image);
            check(ThreeDSkinsVoxelizer.get(cacheSkin) == first, "RGB and partial-alpha changes reuse equivalent geometry");
            for (int skin = 0; skin < 256; skin++) {
                Identifier id = Identifier.fromNamespaceAndPath("phaze", "tests/crowd-cache-" + skin);
                ThreeDSkinsVoxelizer.capture(id, image);
                check(ThreeDSkinsVoxelizer.get(id) == first, "Equal alpha masks share immutable geometry across skin IDs");
            }
            check(ThreeDSkinsVoxelizer.get(cacheSkin) == first,
                    "A crowd exceeding the old 128-source limit retains downloaded alpha masks");
            ThreeDSkinsVoxelizer.BakedSkinLayers firstUnique = null;
            for (int skin = 0; skin < 256; skin++) {
                image.fillRect(0, 0, 64, 64, 0);
                image.setPixel(32 + skin % 32, 8 + skin / 32, 0xFFFFFFFF);
                Identifier id = Identifier.fromNamespaceAndPath("phaze", "tests/unique-crowd-cache-" + skin);
                ThreeDSkinsVoxelizer.capture(id, image);
                var unique = ThreeDSkinsVoxelizer.get(id);
                if (skin == 0) firstUnique = unique;
                check(unique.hasAny(), "Every distinct crowd skin keeps its real overlay geometry");
            }
            check(ThreeDSkinsVoxelizer.get(Identifier.fromNamespaceAndPath("phaze", "tests/unique-crowd-cache-0")) == firstUnique,
                    "A 256-shape crowd under the mesh memory budget does not rebake every frame");
            image.fillRect(0, 0, 64, 64, 0x0EFFFFFF);
            ThreeDSkinsVoxelizer.capture(cacheSkin, image);
            var empty = ThreeDSkinsVoxelizer.get(cacheSkin);
            check(empty.hasAny() && empty == first, "Alpha 14 retains reference voxel geometry and shares partial-alpha masks");
            image.fillRect(0, 0, 64, 64, 0);
            ThreeDSkinsVoxelizer.capture(cacheSkin, image);
            var transparent = ThreeDSkinsVoxelizer.get(cacheSkin);
            check(!transparent.hasAny() && ThreeDSkinsVoxelizer.get(cacheSkin) == transparent, "Fully transparent sources have cached empty visibility");
            image.fillRect(0, 0, 64, 64, 0x0FFFFFFF);
            ThreeDSkinsVoxelizer.capture(cacheSkin, image);
            check(ThreeDSkinsVoxelizer.get(cacheSkin) == first, "Alpha 15 restores the exact occupancy geometry");
            PoseStack beforeDepth = new PoseStack();
            SkinLayerPose.apply(beforeDepth, SkinLayerPose.HEAD, false, false);
            ProbeConsumer before = new ProbeConsumer();
            first.hat.render(beforeDepth.last(), before, 15728880, 655360, -1);
            module.voxelThickness.setValue(depth < .8f ? 1.1f : .3f);
            var changed = ThreeDSkinsVoxelizer.get(cacheSkin);
            check(changed == first, "Changing depth reuses topology without rebaking any geometry");
            PoseStack afterDepth = new PoseStack();
            SkinLayerPose.apply(afterDepth, SkinLayerPose.HEAD, false, false);
            ProbeConsumer after = new ProbeConsumer();
            changed.hat.render(afterDepth.last(), after, 15728880, 655360, -1);
            check(before.signature != after.signature, "Depth changes the submitted coordinates through the captured pose");
            check(ThreeDSkinsVoxelizer.get(Identifier.fromNamespaceAndPath("phaze", "tests/crowd-cache-0")) == changed,
                    "All skin IDs resolve the updated depth consistently");
        } finally {
            module.voxelThickness.setValue(depth);
        }
        try (NativeImage rgb = new NativeImage(NativeImage.Format.RGB, 64, 64, true);
             NativeImage valid = new NativeImage(64, 64, true)) {
            ThreeDSkinsVoxelizer.capture(cacheSkin, rgb);
            check(ThreeDSkinsVoxelizer.get(cacheSkin) == null, "RGB-only replacements invalidate stale alpha masks");
            ThreeDSkinsVoxelizer.capture(cacheSkin, valid);
            check(ThreeDSkinsVoxelizer.get(cacheSkin) != null, "a new RGBA capture immediately recovers from a bad source");
        }
        try (NativeImage unsupported = new NativeImage(32, 32, true)) {
            ThreeDSkinsVoxelizer.capture(cacheSkin, unsupported);
            check(ThreeDSkinsVoxelizer.get(cacheSkin) == null, "An unsupported replacement cannot retain stale geometry");
        }
        Identifier lateSkin = Identifier.fromNamespaceAndPath("phaze", "tests/voxel-late-dynamic");
        check(ThreeDSkinsVoxelizer.get(lateSkin) == null, "A missing skin enters resource retry throttling");
        NativeImage lateImage = new NativeImage(64, 64, true);
        lateImage.fillRect(0, 0, 64, 64, 0xFFFFFFFF);
        var textures = Minecraft.getInstance().getTextureManager();
        textures.register(lateSkin, new DynamicTexture(() -> "3D Skins late image fixture", lateImage));
        try {
            var late = ThreeDSkinsVoxelizer.get(lateSkin);
            check(late != null && late.hasAny(), "New client-owned images render immediately despite an earlier miss");
            check(lateImage.getWidth() == 64 && lateImage.getPixel(0, 0) == 0xFFFFFFFF,
                    "Voxel capture preserves texture-manager ownership of the live native image");
        } finally {
            textures.release(lateSkin);
        }
    }

    private static void checkDeferredSkins(PlayerModel model) {
        int outlineColor = 0xFF26A3E8;
        ProbeProvider expected = render(model, state(true, false, false, outlineColor));
        ThreeDSkinsReference.Queue queue = new ThreeDSkinsReference.Queue();
        PoseStack matrices = new PoseStack();
        AvatarRenderState submitted = state(true, false, false, outlineColor);
        ThreeDSkinsHelper.preRender(model,submitted);
        model.setupAnim(submitted);
        ThreeDSkinsHelper.postRender(model, submitted, matrices, queue.api, 15728880, OverlayTexture.NO_OVERLAY);
        check(queue.layerCount() == 2, "A deferred ghost with glow submits exactly its two native layers");
        matrices.translate(100, 100, 100);
        model.head.xRot = 1.2f;
        model.body.yRot = -.7f;
        submitted.outlineColor = 0xFFFF0000;
        ThreeDSkinsVoxelizer.clearCache();
        render(model, state(false, false, true, 0));
        ProbeProvider actual = new ProbeProvider();
        queue.replay(actual);
        check(actual.buffers.size() == expected.buffers.size(), "Deferred render retains its original layer selection");
        expected.buffers.forEach((layer, before) -> {
            ProbeConsumer after = actual.buffers.get(layer);
            check(after != null && after.vertices == before.vertices && after.signature == before.signature,
                    "Queued mesh/pose/color/light/overlay/normal/UV output survives cache, model and state mutations");
        });
    }

    private static List<net.minecraft.client.renderer.feature.ModelFeatureRenderer.Submit<?>> nativeModelPasses(
            PlayerModel model, AvatarRenderState state, RenderType type) {
        var storage = new net.minecraft.client.renderer.SubmitNodeStorage();
        storage.submitModel(model, state, new PoseStack(), type, 15728880, OverlayTexture.NO_OVERLAY,
                -1, null, state.outlineColor);
        var passes = new ArrayList<net.minecraft.client.renderer.feature.ModelFeatureRenderer.Submit<?>>();
        storage.drainPhases(phase -> phase.sortInto((node, translucent) -> {
            if (!(node instanceof net.minecraft.client.renderer.feature.ModelFeatureRenderer.Submit<?> draw))
                throw new AssertionError("Unexpected vanilla model feature: " + node.getClass().getName());
            passes.add(draw);
        }));
        return passes;
    }

    private static AvatarRenderState state(boolean invisible, boolean hidden, boolean spectator, int outline) {
        AvatarRenderState state = new AvatarRenderState();
        var player = Minecraft.getInstance().player;
        if (player != null) state.id = player.getId();
        ClientAsset.Texture asset = new ClientAsset.Texture() {
            @Override public Identifier id() { return SKIN; }
            @Override public Identifier texturePath() { return SKIN; }
        };
        state.skin = new PlayerSkin(asset, null, null, PlayerModelType.WIDE, false);
        state.pose = Pose.STANDING;
        state.scale = state.ageScale = 1.0F;
        state.isInvisible = invisible;
        state.isInvisibleToPlayer = hidden;
        state.isSpectator = spectator;
        state.outlineColor = outline;
        state.showHat = state.showJacket = state.showLeftSleeve = state.showRightSleeve = true;
        state.showLeftPants = state.showRightPants = true;
        return state;
    }

    private static ProbeProvider render(PlayerModel model, AvatarRenderState state) {
        ProbeProvider provider = new ProbeProvider();
        ThreeDSkinsHelper.preRender(model,state);
        model.setupAnim(state);
        ThreeDSkinsReference.Queue queue=new ThreeDSkinsReference.Queue();
        ThreeDSkinsHelper.postRender(model,state,new PoseStack(),queue.api,15728880,OverlayTexture.NO_OVERLAY);queue.replay(provider);
        return provider;
    }

    private static final class ProbeProvider implements OverlayVertexConsumers {
        private final Map<RenderType, ProbeConsumer> buffers = new IdentityHashMap<>();
        @Override public VertexConsumer getBuffer(RenderType layer) {
            return buffers.computeIfAbsent(layer, ignored -> new ProbeConsumer());
        }
    }

    private static final class ProbeConsumer implements VertexConsumer {
        private int vertices;
        private long signature = 0xcbf29ce484222325L;
        private final List<Integer> colors = new ArrayList<>();
        @Override public VertexConsumer addVertex(float x, float y, float z) {
            vertices++; mix(Float.floatToRawIntBits(x)); mix(Float.floatToRawIntBits(y)); mix(Float.floatToRawIntBits(z)); return this;
        }
        @Override public VertexConsumer setColor(int red, int green, int blue, int alpha) {
            return setColor(alpha << 24 | red << 16 | green << 8 | blue);
        }
        @Override public VertexConsumer setColor(int argb) { colors.add(argb); mix(argb); return this; }
        @Override public VertexConsumer setUv(float u, float v) { mix(Float.floatToRawIntBits(u)); mix(Float.floatToRawIntBits(v)); return this; }
        @Override public VertexConsumer setUv1(int u, int v) { mix(u); mix(v); return this; }
        @Override public VertexConsumer setUv2(int u, int v) { mix(u); mix(v); return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) {
            mix(Float.floatToRawIntBits(x)); mix(Float.floatToRawIntBits(y)); mix(Float.floatToRawIntBits(z)); return this;
        }
        @Override public VertexConsumer setLineWidth(float width) { return this; }
        @Override public VertexConsumer setUv3(float u,float v){mix(Float.floatToRawIntBits(u));mix(Float.floatToRawIntBits(v));return this;}
        private void mix(int value) { signature = (signature ^ value) * 0x100000001b3L; }
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
