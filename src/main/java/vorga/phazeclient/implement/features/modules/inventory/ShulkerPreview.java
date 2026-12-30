package vorga.phazeclient.implement.features.modules.inventory;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.DyeColor;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;
import vorga.phazeclient.base.util.input.KeyCodes;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.ModuleCategory;
import vorga.phazeclient.api.feature.module.setting.implement.BindSetting;
import vorga.phazeclient.api.feature.module.setting.implement.BooleanSetting;
import vorga.phazeclient.api.feature.module.setting.implement.ColorSetting;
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
    private static final int SLOT_OFFSET_Y = 18;
    private static final int PREVIEW_W = 14 + GRID_COLS * SLOT_SIZE;
    private static final int PREVIEW_H = SLOT_OFFSET_Y + GRID_ROWS * SLOT_SIZE + 8;
    private static final int HIGHLIGHT_SIZE = 24;
    private static final int HIGHLIGHT_OFFSET = 4;
    private static final int CURSOR_OFFSET = 8;
    private static final ItemStack[] CACHED_STACKS = new ItemStack[GRID_COLS * GRID_ROWS];
    private static final boolean[] CACHED_OVERLAYS = new boolean[GRID_COLS * GRID_ROWS];
    private static final int[] CACHED_MODEL_SLOTS = new int[GRID_COLS * GRID_ROWS];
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
    ).setKey(KeyCodes.KEY_TAB);
    public final BooleanSetting colorByShulker = new BooleanSetting(
            "Color By Shulker",
            "Tint the chest preview background with the shulker box's dye colour"
    ).setValue(true);
    public final BooleanSetting textShadow = new BooleanSetting("Text Shadow", "Add a shadow to the box name").setValue(true);
    public final ColorSetting textColor = new ColorSetting("Text Color", "Color of the box name").value(0xFFFFFFFF).noAlpha();

    private ShulkerPreview() {
        super("shulker_preview", "Shulker Preview", ModuleCategory.UTILITIES);
        showBind.visible(() -> !alwaysShow.isValue());
        textColor.visible(() -> !colorByShulker.isValue());
        setup(generalSection, alwaysShow, showBind,
                new SectionSetting("Style"), colorByShulker, textColor, textShadow);
        pair(alwaysShow, showBind);
        pair(colorByShulker, textColor);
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
        return InputConstants.isKeyDown(key);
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
        return stack.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY);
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
        x = Math.max(0, Math.min(x, screenW - PREVIEW_W));
        int y = Math.max(0, Math.min(mouseY - CURSOR_OFFSET, screenH - PREVIEW_H - 4));
        context.vanilla().nextStratum();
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
        // Extend the Phaze slot sprite with a flat header, keeping the 18px slot tiles intact.
        int panel = net.minecraft.util.ARGB.multiply(tintArgb, 0xFFC6C6C6);
        int right = x + PREVIEW_W;
        context.fill(x + 1, y, right - 1, y + PREVIEW_H, 0xFF000000);
        context.fill(x, y + 1, right, y + PREVIEW_H - 1, 0xFF000000);
        context.fill(x + 1, y + 1, right - 1, y + PREVIEW_H - 1, tintArgb);
        context.fill(x + 1, y + 3, right - 1, y + PREVIEW_H - 1,
                net.minecraft.util.ARGB.multiply(tintArgb, 0xFF555555));
        context.fill(x + 1, y + 1, x + 3, y + PREVIEW_H - 3, tintArgb);
        context.fill(x + 3, y + 3, right - 3, y + PREVIEW_H - 3, panel);
        context.enableScissor(x + 7, y + 17, right - 7, y + 17 + GRID_ROWS * SLOT_SIZE);
        try {
            context.blitSprite(PhazeGraphics.Layer.TEXTURED, PANEL_SPRITE,
                    x, y + 10, PREVIEW_W, GRID_ROWS * SLOT_SIZE + 14, tintArgb);
        } finally {
            context.disableScissor();
        }
        if (hoveredStack != null) {
            String title = mc.font.plainSubstrByWidth(hoveredStack.getHoverName().getString(), PREVIEW_W - 16);
            context.drawString(mc.font, title, x + 8, y + 6, textColor.getColor(), textShadow.isValue());
        }
        int tick = mc.gui != null ? mc.gui.hud.getGuiTicks() : 0;
        boolean contentsChanged = refreshContents(container, hoveredStack);
        if (contentsChanged || tick != lastTick) {
            lastTick = tick;
            for (int i = 0; i < cachedSlotsToDraw; i++) {
                int modelSlot = CACHED_MODEL_SLOTS[i];
                CACHED_OVERLAYS[i] = modelSlot == i
                        ? computeOverlayFlag(CACHED_STACKS[i], mc) : CACHED_OVERLAYS[modelSlot];
            }
        }
        if (cachedSlotsToDraw == 0) return;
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
        TrackingItemStackRenderState[] models = resolveItemModels(mc);
        var clip = PhazeGraphics.clipArea();
        var nativeClip = context.vanilla().scissorStack.peek();
        if (clip == null) clip = nativeClip;
        else if (nativeClip != null) {
            clip = clip.intersection(nativeClip);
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
                context.blitSprite(PhazeGraphics.Layer.TEXTURED,
                        SLOT_HIGHLIGHT_BACK,
                        slotX - HIGHLIGHT_OFFSET, slotY - HIGHLIGHT_OFFSET,
                        HIGHLIGHT_SIZE, HIGHLIGHT_SIZE);
            }
            context.vanilla().guiRenderState.addItem(new GuiItemRenderState(
                    new Matrix3x2f(context.vanilla().pose()), models[CACHED_MODEL_SLOTS[i]], slotX, slotY, clip));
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
    private static boolean refreshContents(ItemContainerContents container, ItemStack hoveredStack) {
        if (hoveredStack == lastHoveredStack && container == lastContainer) return false;
        int idx = 0;
        int cap = GRID_COLS * GRID_ROWS;
        java.util.Iterator<ItemStack> iter = container.itemCopies().iterator();
        while (idx < cap && iter.hasNext()) {
            ItemStack stack = iter.next();
            CACHED_STACKS[idx] = stack;
            int modelSlot = idx;
            for (int previous = 0; previous < idx; previous++) {
                if (ItemStack.matches(stack, CACHED_STACKS[previous])) {
                    modelSlot = CACHED_MODEL_SLOTS[previous];
                    break;
                }
            }
            CACHED_MODEL_SLOTS[idx] = modelSlot;
            idx++;
        }
        cachedSlotsToDraw = idx;
        for (int i = idx; i < cap; i++) {
            CACHED_STACKS[i] = null;
            CACHED_OVERLAYS[i] = false;
        }
        lastHoveredStack = hoveredStack;
        lastContainer = container;
        return true;
    }
    private static TrackingItemStackRenderState[] resolveItemModels(Minecraft mc) {
        TrackingItemStackRenderState[] models = new TrackingItemStackRenderState[cachedSlotsToDraw];
        for (int i = 0; i < cachedSlotsToDraw; i++) {
            if (CACHED_MODEL_SLOTS[i] != i || CACHED_STACKS[i].isEmpty()) continue;
            TrackingItemStackRenderState model = new TrackingItemStackRenderState();
            mc.getItemModelResolver().updateForTopItem(model, CACHED_STACKS[i], ItemDisplayContext.GUI,
                    mc.level, mc.player, 0);
            models[i] = model;
        }
        return models;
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
