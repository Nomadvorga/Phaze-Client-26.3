package vorga.phazeclient.implement.features.modules.other;

import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import net.minecraft.world.item.ItemDisplayContext;
import org.joml.Matrix3x2f;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import vorga.phazeclient.base.util.input.KeyCodes;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.ModuleCategory;
import vorga.phazeclient.api.feature.module.setting.implement.BindSetting;
import vorga.phazeclient.api.feature.module.setting.implement.BooleanSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SectionSetting;

public final class ShulkerPreview extends Module {
    private static final ShulkerPreview INSTANCE = new ShulkerPreview();

    private static final Identifier PANEL_SPRITE =
            Identifier.fromNamespaceAndPath("phaze", "shulker_box_tooltip");

    private static final int UNCOLORED_SHULKER_RGB = 9922455;

    private static final Identifier SLOT_HIGHLIGHT_BACK =
            Identifier.withDefaultNamespace("container/slot_highlight_back");
    private static final Identifier SLOT_HIGHLIGHT_FRONT =
            Identifier.withDefaultNamespace("container/slot_highlight_front");

    private static final int SLOT_SIZE = 18;
    private static final int GRID_COLS = 9;
    private static final int GRID_ROWS = 3;
    private static final int SLOT_OFFSET_X = 8;
    private static final int SLOT_OFFSET_Y = 8;

    private static final int PREVIEW_W = 14 + GRID_COLS * SLOT_SIZE;
    private static final int PREVIEW_H = 14 + GRID_ROWS * SLOT_SIZE;

    private static final int HIGHLIGHT_SIZE = 24;
    private static final int HIGHLIGHT_OFFSET = 4;

    private static final int CURSOR_OFFSET = 14;

    private static final ItemStack[] CACHED_STACKS = new ItemStack[GRID_COLS * GRID_ROWS];
    private static final boolean[] CACHED_OVERLAYS = new boolean[GRID_COLS * GRID_ROWS];
    private static final int[] MODEL_SLOTS = new int[CACHED_STACKS.length];
    private static int cachedSlotsToDraw = 0;
    private static ItemStack lastHoveredStack = null;
    private static ItemContainerContents lastContainer = null;
    private static int lastTick = Integer.MIN_VALUE;

    public final SectionSetting generalSection = new SectionSetting("General");
    public final BooleanSetting alwaysShow = new BooleanSetting(
            "Always Show",
            "Always show shulker contents while hovering, without holding a key"
    ).setValue(false);
    public final BindSetting showBind = new BindSetting(
            "Show Bind",
            "Hold this key to show the preview while Always Show is off"
    );
    public final BooleanSetting colorByShulker = new BooleanSetting(
            "Color By Shulker",
            "Tint the chest preview background with the shulker box's dye colour"
    ).setValue(true);

    private ShulkerPreview() {
        super("shulker_preview", "Shulker Preview", ModuleCategory.UTILITIES);
        alwaysShow.setFullWidth(true);
        showBind.setFullWidth(true);
        showBind.visible(() -> !alwaysShow.isValue());
        colorByShulker.setFullWidth(true);
        setup(generalSection, alwaysShow, showBind, colorByShulker);
    }

    public static ShulkerPreview getInstance() {
        return INSTANCE;
    }

    @Override
    public String getDescription() {
        return "Shows shulker box contents in a tooltip while hovering it in any inventory";
    }

    @Override
    public String getIcon() {
        return "shulker_preview.png";
    }

    @Override
    public float getIconSize() {
        return 21.0F;
    }

    public boolean shouldShow() {
        if (alwaysShow.isValue()) {
            return true;
        }
        int key = showBind.getKey();
        if (key == KeyCodes.KEY_UNKNOWN) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getWindow() == null) {
            return false;
        }
        return KeyCodes.isKeyDown(key);
    }

    public ItemContainerContents extractContainer(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        if (!(stack.getItem() instanceof BlockItem blockItem)) {
            return null;
        }
        Block block = blockItem.getBlock();
        if (!(block instanceof ShulkerBoxBlock)) {
            return null;
        }
        return stack.get(DataComponents.CONTAINER);
    }

    private static DyeColor resolveShulkerColor(ItemStack stack) {
        if (stack == null || !(stack.getItem() instanceof BlockItem blockItem)) {
            return null;
        }
        if (blockItem.getBlock() instanceof ShulkerBoxBlock shulker) {
            return shulker.getColor();
        }
        return null;
    }

    private static boolean isShulkerBox(ItemStack stack) {
        return stack != null
                && stack.getItem() instanceof BlockItem blockItem
                && blockItem.getBlock() instanceof ShulkerBoxBlock;
    }

    private static int clampDyeChannel(int channel) {
        return channel < 38 ? 38 : channel;
    }

    public void renderPreview(PhazeGraphics context, int mouseX, int mouseY, ItemContainerContents container) {
        renderPreview(context, mouseX, mouseY, container, null);
    }

    public void renderPreview(PhazeGraphics context, int mouseX, int mouseY,
                              ItemContainerContents container, ItemStack hoveredStack) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.gui.screen() == null) {
            return;
        }

        int screenW = mc.gui.screen().width;
        int screenH = mc.gui.screen().height;

        int x = mouseX + CURSOR_OFFSET;
        if (x + PREVIEW_W > screenW) {
            x = mouseX - CURSOR_OFFSET - PREVIEW_W;
        }
        int y = mouseY - PREVIEW_H / 2;
        if (y < 4) y = 4;
        if (y + PREVIEW_H > screenH - 4) y = screenH - 4 - PREVIEW_H;

        context.vanilla().nextStratum();

        int tintArgb = -1;
        if (colorByShulker.isValue()) {
            DyeColor dye = resolveShulkerColor(hoveredStack);
            if (dye != null) {
                int rgb = dye.getTextureDiffuseColor();
                int rr = clampDyeChannel((rgb >> 16) & 0xFF);
                int gg = clampDyeChannel((rgb >> 8) & 0xFF);
                int bb = clampDyeChannel(rgb & 0xFF);
                tintArgb = 0xFF000000 | (rr << 16) | (gg << 8) | bb;
            } else if (isShulkerBox(hoveredStack)) {
                tintArgb = 0xFF000000 | UNCOLORED_SHULKER_RGB;
            }
        }

        context.blitSprite(PhazeGraphics.Layer.TEXTURED, PANEL_SPRITE,
                x, y, PREVIEW_W, PREVIEW_H, tintArgb);

        int tick = mc.gui != null ? mc.gui.hud.getGuiTicks() : 0;
        if (hoveredStack != lastHoveredStack || container != lastContainer || tick != lastTick) {
            lastHoveredStack = hoveredStack;
            lastContainer = container;
            lastTick = tick;
            int idx = 0;
            int cap = GRID_COLS * GRID_ROWS;
            java.util.Iterator<ItemStack> iter = container.nonEmptyItemCopyStream().iterator();
            while (iter.hasNext() && idx < cap) {
                ItemStack stack = iter.next();
                CACHED_STACKS[idx] = stack;
                CACHED_OVERLAYS[idx] = computeOverlayFlag(stack, mc);
                MODEL_SLOTS[idx] = idx;
                for (int previous = 0; previous < idx; previous++) {
                    if (ItemStack.matches(stack, CACHED_STACKS[previous])) {
                        MODEL_SLOTS[idx] = previous;
                        break;
                    }
                }
                idx++;
            }
            cachedSlotsToDraw = idx;
            for (int i = idx; i < cap; i++) {
                CACHED_STACKS[i] = null;
                CACHED_OVERLAYS[i] = false;
            }
        }

        int gridOriginX = x + SLOT_OFFSET_X;
        int gridOriginY = y + SLOT_OFFSET_Y;

        int hoveredSlot = -1;
        int relX = mouseX + 1 - x - SLOT_OFFSET_X;
        int relY = mouseY + 1 - y - SLOT_OFFSET_Y;
        if (relX >= 0 && relY >= 0) {
            int sx = relX / SLOT_SIZE;
            int sy = relY / SLOT_SIZE;
            if (sx >= 0 && sx < GRID_COLS && sy >= 0 && sy < GRID_ROWS) {
                hoveredSlot = sy * GRID_COLS + sx;
            }
        }

        var models = new TrackingItemStackRenderState[cachedSlotsToDraw];
        var gui = context.vanilla();
        var clip = PhazeGraphics.clipArea();
        if (clip == null) clip = gui.scissorStack.peek();
        else if (gui.scissorStack.peek() != null) {
            clip = clip.intersection(gui.scissorStack.peek());
            if (clip == null) return;
        }
        for (int i = 0; i < cachedSlotsToDraw; i++) {
            ItemStack stack = CACHED_STACKS[i];
            if (stack == null || stack.isEmpty()) continue;
            int row = i / GRID_COLS;
            int col = i % GRID_COLS;
            int slotX = gridOriginX + col * SLOT_SIZE;
            int slotY = gridOriginY + row * SLOT_SIZE;
            boolean highlighted = i == hoveredSlot;

            if (highlighted) {
                context.blitSprite(PhazeGraphics.Layer.TEXTURED_OVERLAY,
                        SLOT_HIGHLIGHT_BACK,
                        slotX - HIGHLIGHT_OFFSET, slotY - HIGHLIGHT_OFFSET,
                        HIGHLIGHT_SIZE, HIGHLIGHT_SIZE);
            }

            int modelSlot = MODEL_SLOTS[i];
            if (modelSlot == i) {
                models[i] = new TrackingItemStackRenderState();
                mc.getItemModelResolver().updateForTopItem(models[i], stack, ItemDisplayContext.GUI,
                        mc.level, mc.player, 0);
            }
            gui.guiRenderState.addItem(new GuiItemRenderState(new Matrix3x2f(gui.pose()),
                    models[modelSlot], slotX, slotY, clip));
            if (CACHED_OVERLAYS[i]) {
                context.renderItemDecorations(mc.font, stack, slotX, slotY);
            }

            if (highlighted) {
                context.blitSprite(PhazeGraphics.Layer.TEXTURED,
                        SLOT_HIGHLIGHT_FRONT,
                        slotX - HIGHLIGHT_OFFSET, slotY - HIGHLIGHT_OFFSET,
                        HIGHLIGHT_SIZE, HIGHLIGHT_SIZE);
            }
        }
    }

    private static boolean computeOverlayFlag(ItemStack stack, Minecraft mc) {
        if (stack == null || stack.isEmpty()) return false;
        if (stack.getCount() != 1) return true;
        if (stack.isBarVisible()) return true;
        if (mc != null && mc.player != null
                && mc.player.getCooldowns().getCooldownPercent(stack, 0.0F) > 0.0F) {
            return true;
        }
        return false;
    }
}
