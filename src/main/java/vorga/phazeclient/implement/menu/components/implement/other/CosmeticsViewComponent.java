package vorga.phazeclient.implement.menu.components.implement.other;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import vorga.phazeclient.implement.cosmetics.CosmeticsPreviewPicture;
import vorga.phazeclient.api.system.animation.FrameRepaint;
import vorga.phazeclient.implement.menu.MenuFrameCache;
import vorga.phazeclient.base.util.input.KeyCodes;
import net.minecraft.resources.Identifier;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import vorga.phazeclient.api.system.animation.Animation;
import vorga.phazeclient.api.system.animation.Direction;
import vorga.phazeclient.api.system.animation.implement.DecelerateAnimation;
import vorga.phazeclient.api.system.font.msdf.MsdfFont;
import vorga.phazeclient.api.system.font.msdf.MsdfFonts;
import vorga.phazeclient.api.system.font.msdf.MsdfRenderer;
import vorga.phazeclient.api.system.shape.ShapeProperties;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.snapshot.CardSnapshotCache;
import vorga.phazeclient.base.util.Lang;
import vorga.phazeclient.base.util.math.MathUtil;
import vorga.phazeclient.core.Main;
import vorga.phazeclient.implement.cosmetics.CosmeticsCatalog;
import vorga.phazeclient.implement.cosmetics.CosmeticsRenderer;
import vorga.phazeclient.implement.cosmetics.CosmeticsState;
import vorga.phazeclient.implement.menu.MenuStyle;
import vorga.phazeclient.implement.menu.UiMsdfIconAtlas;
import vorga.phazeclient.implement.menu.components.AbstractComponent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.text.Collator;
import java.util.Comparator;

/**
 * Standalone COSMETICS top-tab. It owns selection, preview and cosmetic
 * settings without exposing cosmetics as a module in the Mods catalog.
 */
public final class CosmeticsViewComponent extends AbstractComponent {
    private static final int INACTIVE_MOUSE = Integer.MIN_VALUE / 4;
    // All page geometry uses the same four-unit rhythm. Layout owns both
    // drawing bounds and hit targets, including the compact minimum size.
    private static final float UNIT = 4.0F;
    private static final float GAP = UNIT * 2.0F;
    private static final float INSET = UNIT * 3.0F;
    private static final float HEADER_OFFSET = 44.0F;
    private static final float CATEGORY_HEIGHT = UNIT * 5.0F;
    private static final float ACTION_HEIGHT = UNIT * 5.0F;
    private static final String[] CATEGORIES = {"ALL", "WINGS", "HALOS", "BACK_WINGS", "PETS", "TAILS", "GLOVES", "HATS", "TRAILS", "ACCESSORIES", "HAND_EFFECTS", "BOOTS", "AURAS", "JACKETS"};
    private static final float TITLE_SIZE = 8.4F;
    private static final float LABEL_SIZE = 5.8F;
    private static final float CARD_LABEL_SIZE = 5.9F;
    private static final float CARD_GAP = 4.0F;
    private static final float CARD_CAPTION_HEIGHT = 16.0F;
    private static final float ITEM_PICKER_REDUCTION = 1.11F;
    private static final Identifier ICON_ALL = Identifier.fromNamespaceAndPath("phaze", "textures/cosmetics/category_all.png");
    private static final Identifier ICON_WINGS = Identifier.fromNamespaceAndPath("phaze", "textures/cosmetics/category_wings.png");
    private static final Identifier ICON_HATS = Identifier.fromNamespaceAndPath("phaze", "textures/cosmetics/category_hats.png");
    private static final Identifier ICON_SORT_ASC = Identifier.fromNamespaceAndPath("phaze", "textures/cosmetics/sort_ascending.png");
    private static final Identifier ICON_SORT_DESC = Identifier.fromNamespaceAndPath("phaze", "textures/cosmetics/sort_descending.png");
    private static final Identifier ICON_EYE = Identifier.fromNamespaceAndPath("phaze", "textures/cosmetics/eye.png");
    private static final Identifier ICON_EYE_SLASH = Identifier.fromNamespaceAndPath("phaze", "textures/cosmetics/eye_slash.png");
    private static final float DEFAULT_PREVIEW_YAW = -35.0F;
    private static final float DEFAULT_PREVIEW_PITCH = 18.0F;

    private boolean open;
    private String category = "ALL";
    private String previewSelection = CosmeticsState.NONE;
    private float previewYaw = DEFAULT_PREVIEW_YAW;
    private float previewPitch = DEFAULT_PREVIEW_PITCH;
    private double catalogScroll;
    private double smoothedCatalogScroll;
    private boolean draggingPreview;
    private double previewDragX;
    private double previewDragY;
    private boolean draggingCatalogScrollbar;
    private float scrollbarGrabOffset;
    private final Animation pageAnimation = new DecelerateAnimation().setMs(180).setValue(1);
    private final Animation[] categoryHoverAnimations = java.util.stream.IntStream.range(0, CATEGORIES.length)
            .mapToObj(index -> new DecelerateAnimation().setMs(160).setValue(1).setDirectionAndFinish(Direction.BACKWARDS))
            .toArray(Animation[]::new);
    private final Animation actionHoverAnimation = new DecelerateAnimation()
            .setMs(170).setValue(1).setDirectionAndFinish(Direction.BACKWARDS);
    private final Map<String, CardAnimations> cardAnimations = new HashMap<>();
    private final Map<String, Object> catalogPreviewCacheKeys = new HashMap<>();
    private final Map<String, Long> catalogPreviewCaptureTimes = new HashMap<>();
    private static final long CATALOG_IDLE_REFRESH_NS = 1_000_000_000L / 15L;
    private final Set<String> awaitingVisibility = new HashSet<>();
    private final Set<String> livePreviewFallback = new HashSet<>();
    /** First-time snapshot captures allowed per frame; spreads scroll spikes. */
    private int catalogCaptureBudget;
    private static final float PREVIEW_SUPERSAMPLE = 1.5F;
    private static final float PREVIEW_MAX_EDGE = 1024.0F;
    private static final float PREVIEW_MAX_PIXELS = 524_288.0F;
    private final CosmeticsSettingsPanel settingsPanel = new CosmeticsSettingsPanel();
    private String searchQuery = "";
    private boolean searchFocused;
    private boolean searchSelectAll;
    private boolean sortDescending;
    private boolean sortOpen;
    private final Animation sortAnimation = new DecelerateAnimation().setMs(250).setValue(1)
            .setDirectionAndFinish(Direction.BACKWARDS);
    private final Map<String, Animation> controlHoverAnimations = new HashMap<>();
    private boolean hideEquippedCosmetics;
    private boolean itemPickerOpen;
    private boolean materialPickerOpen;
    private int selectedItemType;
    private int selectedMaterial = 4;
    private ItemStack selectedPreviewItem = ItemStack.EMPTY;
    private final Animation itemPickerAnimation = new DecelerateAnimation().setMs(140).setValue(1)
            .setDirectionAndFinish(Direction.BACKWARDS);
    private final Animation materialPickerAnimation = new DecelerateAnimation().setMs(140).setValue(1)
            .setDirectionAndFinish(Direction.BACKWARDS);
    private static final Item[][] PREVIEW_ITEMS = {
            {Items.WOODEN_SWORD, Items.STONE_SWORD, Items.IRON_SWORD, Items.GOLDEN_SWORD, Items.DIAMOND_SWORD, Items.NETHERITE_SWORD},
            {Items.WOODEN_PICKAXE, Items.STONE_PICKAXE, Items.IRON_PICKAXE, Items.GOLDEN_PICKAXE, Items.DIAMOND_PICKAXE, Items.NETHERITE_PICKAXE},
            {Items.WOODEN_AXE, Items.STONE_AXE, Items.IRON_AXE, Items.GOLDEN_AXE, Items.DIAMOND_AXE, Items.NETHERITE_AXE},
            {Items.WOODEN_SHOVEL, Items.STONE_SHOVEL, Items.IRON_SHOVEL, Items.GOLDEN_SHOVEL, Items.DIAMOND_SHOVEL, Items.NETHERITE_SHOVEL},
            {Items.WOODEN_HOE, Items.STONE_HOE, Items.IRON_HOE, Items.GOLDEN_HOE, Items.DIAMOND_HOE, Items.NETHERITE_HOE}
    };

    public CosmeticsViewComponent() {
        pageAnimation.setDirectionAndFinish(Direction.BACKWARDS);
    }

    public void open() {
        open = true;
        // Top-level pages switch instantly, like Mods/Settings/Configs.
        pageAnimation.setDirectionAndFinish(Direction.FORWARDS);
        CosmeticsState.getInstance().refreshCatalog();
        // Decode/parse catalog assets off the render thread so scrolling
        // never waits on a first-time model load or GIF decode.
        List<String> prewarmIds = new ArrayList<>();
        for (CosmeticsState.CosmeticEntry entry : CosmeticsState.getInstance().getCatalog()) {
            prewarmIds.add(entry.name());
        }
        CosmeticsRenderer.prewarmCatalog(prewarmIds);
        catalogScroll = 0.0D;
        smoothedCatalogScroll = 0.0D;
        livePreviewFallback.clear();
        previewSelection = CosmeticsState.NONE;
        previewYaw = DEFAULT_PREVIEW_YAW;
        previewPitch = DEFAULT_PREVIEW_PITCH;
    }

    public void close() {
        open = false;
        pageAnimation.setDirectionAndFinish(Direction.BACKWARDS);
        draggingPreview = false;
        draggingCatalogScrollbar = false;
        settingsPanel.close();
        sortOpen = false;
        sortAnimation.setDirectionAndFinish(Direction.BACKWARDS);
        searchFocused = false;
        itemPickerOpen = false;
        materialPickerOpen = false;
        CosmeticsRenderer.discardPrewarmed();
    }

    public boolean isOpen() {
        return open;
    }

    public boolean shouldRender() {
        return open || pageAnimation.getOutputFloat() > 0.002F;
    }

    /** Service the upload budget even on frames that only replay the catalog. */
    public void prepareFrame() {
        if (shouldRender() && CosmeticsRenderer.uploadPrewarmed(2) > 0) FrameRepaint.invalidate();
    }

    @Override
    public void render(PhazeGraphics context, int mouseX, int mouseY, float delta) {
        if (!shouldRender()) return;

        float inheritedAlpha = globalAlpha;
        globalAlpha *= pageAnimation.getOutputFloat();
        Layout layout = layout();
        try {
            boolean modal = settingsPanel.shouldRender();
            int pointerX = modal || sortOpen ? INACTIVE_MOUSE : mouseX;
            int pointerY = modal || sortOpen ? INACTIVE_MOUSE : mouseY;
            renderTitle(context, layout);
            renderCategories(context, layout, pointerX, pointerY);
            renderCatalog(context, layout, pointerX, pointerY);
            renderPreview(context, layout, pointerX, pointerY);
            renderItemPicker(context, layout, pointerX, pointerY);
            renderToolbar(context, layout, modal ? INACTIVE_MOUSE : mouseX, modal ? INACTIVE_MOUSE : mouseY);
            if (settingsPanel.shouldRender()) {
                positionSettingsPanel();
                settingsPanel.globalAlpha = globalAlpha;
                BatchedRectangle.flushIfBatching();
                context.pose().pushPose();
                try {
                    // Vanilla held-item icons and equipped badges use positive GUI depth.
                    context.pose().translate(0, 0, 1000);
                    settingsPanel.render(context, mouseX, mouseY, delta);
                    BatchedRectangle.flushIfBatching();
                } finally {
                    context.pose().popPose();
                }
            }
        } finally {
            globalAlpha = inheritedAlpha;
        }
    }

    private void renderTitle(PhazeGraphics context, Layout layout) {
        PoseStack matrices = context.pose();
        MsdfRenderer.renderText(
                MsdfFonts.bold(), tr("Гардероб", "Locker"), TITLE_SIZE, applyGlobalAlpha(MenuStyle.TEXT_PRIMARY),
                matrices.last().pose(), layout.heading.x, layout.heading.y, 0.0F
        );
        boolean hasPlayer = Minecraft.getInstance().player != null;
        if (hasPlayer) renderLoadoutHead(context, layout.previewPanel.x, layout.heading.y);
        text(context, tr("Ваш образ", "Your loadout"), 7.2F,
                layout.previewPanel.x + (hasPlayer ? 13 : 0), layout.heading.y + 1, MenuStyle.TEXT_PRIMARY);
    }

    private void renderLoadoutHead(PhazeGraphics context, float x, float y) {
        Minecraft client = Minecraft.getInstance();
        Identifier skin = client.player.getSkin().body().texturePath();
        BatchedRectangle.flushIfBatching();
        context.pose().pushPose();
        try {
            context.pose().translate(x, y, 0);
            context.pose().scale(1.125F, 1.125F, 1);
            int tint = applyGlobalAlpha(0xFFFFFFFF);
            context.blit(PhazeGraphics.Layer.TEXTURED, skin, 0, 0, 8, 8, 8, 8, 64, 64, tint);
            context.blit(PhazeGraphics.Layer.TEXTURED, skin, 0, 0, 40, 8, 8, 8, 64, 64, tint);
        } finally {
            context.pose().popPose();
        }
    }

    private void renderCategories(PhazeGraphics context, Layout layout, int mouseX, int mouseY) {
        for (int i = 0; i < CATEGORIES.length; i++) {
            String label = CATEGORIES[i];
            Rect tab = layout.categoryRect(i);
            boolean selected = label.equals(category);
            boolean hovered = tab.contains(mouseX, mouseY);
            Animation hoverAnimation = categoryHoverAnimations[i];
            hoverAnimation.setDirection(hovered ? Direction.FORWARDS : Direction.BACKWARDS);
            float hoverProgress = hoverAnimation.getOutputFloat();
            if (selected || hoverProgress > 0.01F) {
                int fill = selected
                        ? MenuStyle.mix(MenuStyle.PANEL_CHIP | 0xFF000000, MenuStyle.TEXT_PRIMARY, 0.09F)
                        : MenuStyle.withAlpha(MenuStyle.TEXT_PRIMARY, hoverProgress * 0.055F);
                fill(context, tab, fill, UNIT / 2.0F);
            }
            int textColor = selected ? MenuStyle.TEXT_PRIMARY : MenuStyle.TEXT_MUTED;
            drawCategoryGlyph(context, label, tab.x + UNIT, tab.centerY() - UNIT, textColor);
            String count = " (" + categoryCount(label) + ")";
            float countWidth = MsdfFonts.medium().getWidth(count, 5.6F);
            String caption = fitText(MsdfFonts.medium(), categoryLabel(label), 5.6F,
                    tab.width - 18 - countWidth) + count;
            text(context, caption, 5.6F,
                    tab.x + 16, MenuStyle.centerMsdfTextY(5.6F, tab.y, tab.height), textColor);
        }
    }

    private static int categoryCount(String category) {
        return (int) CosmeticsState.getInstance().getCatalog().stream().filter(entry -> switch (category) {
            case "WINGS" -> entry.category() == CosmeticsCatalog.Category.WINGS;
            case "HATS" -> entry.category() == CosmeticsCatalog.Category.HATS;
            case "ACCESSORIES" -> entry.category() == CosmeticsCatalog.Category.ACCESSORIES;
            case "GLOVES" -> entry.category() == CosmeticsCatalog.Category.GLOVES;
            case "HAND_EFFECTS" -> entry.category() == CosmeticsCatalog.Category.HAND_EFFECTS;
            case "BOOTS" -> entry.category() == CosmeticsCatalog.Category.BOOTS;
            case "HALOS" -> entry.category() == CosmeticsCatalog.Category.HALOS;
            case "BACK_WINGS" -> entry.category() == CosmeticsCatalog.Category.BACK_WINGS;
            case "PETS" -> entry.category() == CosmeticsCatalog.Category.PETS;
            case "TAILS" -> entry.category() == CosmeticsCatalog.Category.TAILS;
            case "TRAILS" -> entry.category() == CosmeticsCatalog.Category.TRAILS;
            case "AURAS" -> entry.category() == CosmeticsCatalog.Category.AURAS;
            case "JACKETS" -> entry.category() == CosmeticsCatalog.Category.JACKETS;
            default -> true;
        }).count();
    }

    private void drawCategoryGlyph(PhazeGraphics context, String label, float x, float y, int color) {
        Identifier icon = switch (label) {
            case "WINGS" -> ICON_WINGS;
            case "HATS" -> ICON_HATS;
            case "ACCESSORIES" -> ICON_HATS;
            default -> ICON_ALL;
        };
        UiMsdfIconAtlas.renderIcon(context, icon, x, y, GAP, GAP,
                applyGlobalAlpha(color), true);
    }

    private static String categoryLabel(String category) {
        return switch (category) {
            case "WINGS" -> Lang.t("cosmetics.category.wings");
            case "HATS" -> Lang.t("cosmetics.category.hats");
            case "ACCESSORIES" -> Lang.t("cosmetics.category.accessories");
            case "GLOVES" -> Lang.t("cosmetics.category.gloves");
            case "HAND_EFFECTS" -> Lang.t("cosmetics.category.hand_effects");
            case "BOOTS" -> Lang.t("cosmetics.category.boots");
            case "HALOS" -> Lang.t("cosmetics.category.halos");
            case "BACK_WINGS" -> Lang.t("cosmetics.category.back_wings");
            case "PETS" -> Lang.t("cosmetics.category.pets");
            case "TAILS" -> Lang.t("cosmetics.category.tails");
            case "TRAILS" -> Lang.t("cosmetics.category.trails");
            case "AURAS" -> Lang.t("cosmetics.category.auras");
            case "JACKETS" -> Lang.t("cosmetics.category.jackets");
            default -> Lang.t("cosmetics.title");
        };
    }

    private void renderCatalog(PhazeGraphics context, Layout layout, int mouseX, int mouseY) {
        List<CatalogItem> items = allCatalogItems();
        List<VisibleCard> visibleCards = new ArrayList<>(12);
        Rect viewport = layout.catalog;
        double maxScroll = catalogMaxScroll(layout, items.size());
        catalogScroll = Math.max(-maxScroll, Math.min(0.0D, catalogScroll));
        smoothedCatalogScroll = Math.max(-maxScroll, Math.min(0.0D, smoothedCatalogScroll));
        smoothedCatalogScroll = MathUtil.interpolateSmooth(
                3.2D, smoothedCatalogScroll, catalogScroll
        );
        if (Math.abs(smoothedCatalogScroll - catalogScroll) < 0.01D) {
            smoothedCatalogScroll = catalogScroll;
        } else {
            FrameRepaint.now();
        }

        Main.getInstance().getScissorManager().push(
                context.pose().last().pose(),
                viewport.x, viewport.y, viewport.width, viewport.height
        );
        try {
            if (items.isEmpty()) {
                String empty = fitText(MsdfFonts.medium(), Lang.t("cosmetics.empty"), LABEL_SIZE,
                        viewport.width - INSET * 2.0F);
                MsdfRenderer.renderText(
                        MsdfFonts.medium(), empty, LABEL_SIZE, applyGlobalAlpha(MenuStyle.TEXT_MUTED),
                        context.pose().last().pose(),
                        MenuStyle.centerMsdfTextX(MsdfFonts.medium(), empty, LABEL_SIZE, viewport.x, viewport.width),
                        MenuStyle.centerMsdfTextY(LABEL_SIZE, viewport.y, viewport.height), 0.0F
                );
            }
            for (int i = 0; i < items.size(); i++) {
                CatalogItem item = items.get(i);
                Rect bounds = layout.cardRect(i, smoothedCatalogScroll);
                float cardX = bounds.x;
                float cardY = bounds.y;
                float cardW = bounds.width;
                float cardH = bounds.height;
                if (bounds.bottom() < viewport.y || bounds.y > viewport.bottom()) {
                    continue;
                }
                boolean available = CosmeticsState.getInstance().isAvailable(item.id);
                boolean selected = item.id.equalsIgnoreCase(previewSelection);
                boolean equipped = CosmeticsState.getInstance().isEquipped(item.id);
                boolean hovered = viewport.contains(mouseX, mouseY)
                        && layout.cardVisualRect(i, smoothedCatalogScroll).contains(mouseX, mouseY);
                CardAnimations animations = cardAnimations.computeIfAbsent(
                        item.id.toLowerCase(Locale.ROOT), ignored -> new CardAnimations(hovered, selected)
                );
                animations.hover.setDirection(hovered ? Direction.FORWARDS : Direction.BACKWARDS);
                animations.selection.setDirection(selected ? Direction.FORWARDS : Direction.BACKWARDS);
                float hoverProgress = animations.hover.getOutputFloat();
                float selectionProgress = animations.selection.getOutputFloat();

                int fill = !available ? MenuStyle.CARD_DISABLED : equipped ? 0xFF10301A : MenuStyle.CARD_INNER;
                fill = MenuStyle.mix(fill, MenuStyle.TEXT_PRIMARY, hoverProgress * 0.07F);
                fill = MenuStyle.mix(fill, MenuStyle.CHIP_ACTIVE, selectionProgress * 0.06F);
                fill(context, new Rect(cardX, cardY, cardW, cardH - CARD_CAPTION_HEIGHT),
                        fill | 0xFF000000, UNIT);

                String label = catalogItemLabel(item);
                int textColor = !available ? MenuStyle.TEXT_MUTED : MenuStyle.TEXT_PRIMARY;
                visibleCards.add(new VisibleCard(
                        item, cardX, cardY, cardW, cardH,
                        available, selected, equipped, hoverProgress, selectionProgress, label, textColor
                ));
            }

            // Retain the two-capture budget and reusable per-cosmetic snapshots.
            BatchedRectangle.flushIfBatching();
            catalogCaptureBudget = 2;
            // Oldest visible snapshots go first, so lower rows cannot starve.
            visibleCards.sort(Comparator.comparingLong(card -> catalogPreviewCaptureTimes.getOrDefault(
                    card.item.id.toLowerCase(Locale.ROOT), 0L)));
            for (VisibleCard card : visibleCards) {
                if (!card.available) continue;
                Rect thumbnail = layout.thumbnailRect(new Rect(card.x, card.y, card.width, card.height));
                Main.getInstance().getScissorManager().push(context.pose().last().pose(),
                        card.x, card.y, card.width, card.height - CARD_CAPTION_HEIGHT);
                try {
                    renderCatalogModelPreview(context, card.item.id,
                            thumbnail.x, thumbnail.y, thumbnail.width, thumbnail.height);
                } finally {
                    BatchedRectangle.flushIfBatching();
                    Main.getInstance().getScissorManager().pop();
                }
            }

            // Submit text and markers after models so thumbnails cannot cover UI.
            for (VisibleCard card : visibleCards) {
                drawWrappedText(context, card.label, MsdfFonts.medium(), CARD_LABEL_SIZE,
                        card.x + UNIT, card.y + card.height - CARD_CAPTION_HEIGHT + UNIT,
                        card.width - GAP, card.textColor);

                if (!card.equipped && !card.available) {
                    String missing = fitText(MsdfFonts.bold(), Lang.t("cosmetics.missing_suffix"),
                            4.2F, card.width - GAP * 2.0F);
                    MsdfRenderer.renderText(
                            MsdfFonts.bold(), missing, 4.2F, applyGlobalAlpha(MenuStyle.TEXT_MUTED),
                            context.pose().last().pose(),
                            card.x + card.width - MsdfFonts.bold().getWidth(missing, 4.2F) - GAP,
                            card.y + UNIT, 0.0F
                    );
                }
            }

            BatchedRectangle.flushIfBatching();
            context.pose().pushPose();
            try {
                context.pose().translate(0.0F, 0.0F, 600.0F);
                for (VisibleCard card : visibleCards) {
                    if (card.equipped) {
                        renderEquippedBadge(context, card.x, card.y, card.width, card.height - CARD_CAPTION_HEIGHT);
                    }
                    if (card.hoverProgress > 0.002F) {
                        // Draw after the model's scissor is removed and inside the card edge.
                        // The SDF needs its AA band in addition to the visible 0.6-pixel stroke.
                        rectangle.render(ShapeProperties.create(context.pose(), card.x + 0.5F, card.y + 0.5F,
                                        card.width - 1, card.height - CARD_CAPTION_HEIGHT - 1)
                                .round(UNIT - 0.5F).color(0).thickness(1.6F)
                                .outlineColor(applyGlobalAlpha(MenuStyle.withAlpha(MenuStyle.TEXT_MUTED,
                                        card.hoverProgress * 0.75F))).build());
                    }
                }
                BatchedRectangle.flushIfBatching();
            } finally {
                context.pose().popPose();
            }
        } finally {
            BatchedRectangle.flushIfBatching();
            Main.getInstance().getScissorManager().pop();
        }
        renderCatalogScrollbar(context, layout, maxScroll);
    }

    private void renderEquippedBadge(PhazeGraphics context, float cardX, float cardY, float cardW, float cardH) {
        String worn = Lang.t("cosmetics.equipped");
        Rect bar = new Rect(cardX, cardY + cardH - 12, cardW, 12);
        fill(context, bar, 0xFF075912, UNIT);
        fill(context, new Rect(bar.x, bar.y, bar.width, UNIT), 0xFF075912, 0);
        float textWidth = MsdfFonts.medium().getWidth(worn, 5.2F);
        float checkX = bar.centerX() - (textWidth + 10) * 0.5F + 3;
        fill(context, new Rect(checkX - 3, bar.centerY() - 3, 6, 6), 0xFF00DF60, 3);
        stroke(context, checkX - 1.5F, bar.centerY(), checkX - 0.3F, bar.centerY() + 1.2F, 0xFF075912);
        stroke(context, checkX - 0.3F, bar.centerY() + 1.2F, checkX + 1.7F, bar.centerY() - 1.4F, 0xFF075912);
        text(context, worn, 5.2F, checkX + 6,
                MenuStyle.centerMsdfTextY(5.2F, bar.y, bar.height), 0xFF00DF60);
    }

    private void renderCatalogScrollbar(PhazeGraphics context, Layout layout, double maxScroll) {
        if (maxScroll <= 0.0D) return;
        Rect thumb = layout.catalogScrollThumb(maxScroll, smoothedCatalogScroll);
        fill(context, new Rect(thumb.x + 3, thumb.y, 2, thumb.height),
                draggingCatalogScrollbar ? MenuStyle.TEXT_MUTED : MenuStyle.BORDER_LIGHT, 1);
    }

    private static String catalogItemLabel(CatalogItem item) {
        return item.label;
    }

    private void renderCatalogModelPreview(PhazeGraphics context, String selection,
                                           float previewX, float previewY, float previewW, float previewH) {
        if (globalAlpha < 0.02F) return;
        String normalizedSelection = selection.toLowerCase(Locale.ROOT);

        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null) {
            CosmeticsRenderer.renderCatalogModel(
                    context, selection,
                    previewX, previewY, previewW, previewH,
                    globalAlpha
            );
            return;
        }
        if (!CosmeticsRenderer.isCatalogModelReady(selection)) {
            FrameRepaint.now();
            return;
        }
        if (livePreviewFallback.contains(normalizedSelection)) {
            FrameRepaint.at(System.nanoTime() + CATALOG_IDLE_REFRESH_NS);
            CosmeticsRenderer.renderCatalogModel(
                    context, selection,
                    previewX, previewY, previewW, previewH,
                    globalAlpha
            );
            return;
        }

        float framebufferScale = previewRasterScale(context, previewW, previewH);
        Object cacheKey = catalogPreviewCacheKeys.computeIfAbsent(
                normalizedSelection, ignored -> new Object()
        );
        CardSnapshotCache.Snapshot snapshot = CardSnapshotCache.getOrCreate(
                cacheKey,
                Math.max(1, Math.round(previewW * framebufferScale)),
                Math.max(1, Math.round(previewH * framebufferScale)),
                true
        );
        int visualHash = 31 * normalizedSelection.hashCode()
                + CosmeticsState.typeOf(selection).ordinal();
        if (!awaitingVisibility.isEmpty() && awaitingVisibility.contains(normalizedSelection)) {
            if (!snapshot.populated || snapshot.hash != visualHash) {
                awaitingVisibility.remove(normalizedSelection);
            } else {
                boolean pending = CardSnapshotCache.visibilityPending(snapshot);
                if (!pending) {
                    awaitingVisibility.remove(normalizedSelection);
                    if (!CardSnapshotCache.hasVisiblePixels(snapshot)) {
                        snapshot.populated = false;
                        livePreviewFallback.add(normalizedSelection);
                    }
                }
                if (pending || !snapshot.populated) {
                    FrameRepaint.now();
                    CosmeticsRenderer.renderCatalogModel(
                            context, selection,
                            previewX, previewY, previewW, previewH,
                            globalAlpha
                    );
                    return;
                }
            }
        }
        long now = System.nanoTime();
        boolean needsCapture = !snapshot.populated || snapshot.hash != visualHash;
        if (needsCapture) FrameRepaint.now();
        if (!settingsPanel.shouldRender()) FrameRepaint.at(now + CATALOG_IDLE_REFRESH_NS);
        boolean idleRefresh = !settingsPanel.shouldRender()
                && now - catalogPreviewCaptureTimes.getOrDefault(normalizedSelection, 0L) >= CATALOG_IDLE_REFRESH_NS;
        if ((needsCapture || idleRefresh) && catalogCaptureBudget > 0) {
            // Several synchronous captures + GPU readbacks in a single frame
            // is what stuttered while scrolling; defer the rest to next frame.
            catalogCaptureBudget--;
            boolean rendered = false;
            boolean captureCompleted = false;
            CardSnapshotCache.beginCapture(snapshot, previewW, previewH);
            try {
                PoseStack capturePose = context.pose();
                capturePose.pushPose();
                capturePose.setIdentity();
                try {
                    rendered = CosmeticsRenderer.renderCatalogModel(
                            context, selection,
                            0.0F, 0.0F, previewW, previewH,
                            1.0F
                    );
                } finally {
                    capturePose.popPose();
                }
                captureCompleted = true;
            } finally {
                CardSnapshotCache.endCapture(captureCompleted && rendered);
            }
            // A model may still be loading/invalid on the first catalog
            // frame. Do not permanently cache that transparent attempt.
            if (rendered && (!needsCapture || CardSnapshotCache.hasVisiblePixels(snapshot))) {
                snapshot.hash = visualHash;
                catalogPreviewCaptureTimes.put(normalizedSelection, now);
            } else if (rendered && snapshot.populated && CardSnapshotCache.visibilityPending(snapshot)) {
                snapshot.hash = visualHash;
                catalogPreviewCaptureTimes.put(normalizedSelection, now);
                awaitingVisibility.add(normalizedSelection);
                return;
            } else {
                snapshot.populated = false;
                livePreviewFallback.add(normalizedSelection);
            }
        }
        CardSnapshotCache.blit(
                context, snapshot,
                previewX, previewY, previewW, previewH,
                globalAlpha
        );
    }

    private void renderPreview(PhazeGraphics context, Layout layout, int mouseX, int mouseY) {
        Rect panel = layout.previewPanel;
        fill(context, panel, MenuStyle.PANEL_SIDEBAR, UNIT);
        fill(context, layout.outfit, MenuStyle.PANEL_CHIP, UNIT);
        centeredText(context, tr("Образ #1", "Outfit #1"), 6.2F, layout.outfit, MenuStyle.TEXT_MUTED);
        float previewAlpha = globalAlpha;
        MenuFrameCache.island(context, live -> {
            float outerAlpha = globalAlpha;
            try {
                globalAlpha = previewAlpha;
                renderPlayerPreview(live, layout);
            } finally {
                globalAlpha = outerAlpha;
            }
        });
        iconButton(context, layout.hideEquipped, hideEquippedCosmetics ? "eye_slash" : "eye",
                hideEquippedCosmetics, mouseX, mouseY);
        if (!CosmeticsState.NONE.equals(previewSelection)) {
            centeredText(context, tr("Примерка", "Previewing"), 4.8F,
                    new Rect(layout.name.x, layout.name.y - 12, layout.name.width, 8), MenuStyle.TEXT_MUTED);
            String name = CosmeticsState.displayNameFor(previewSelection);
            drawCenteredWrappedText(context, name, 6.2F,
                    layout.name.x, layout.name.y, layout.name.width, MenuStyle.TEXT_PRIMARY);
        }
        CosmeticsState state = CosmeticsState.getInstance();
        boolean equipped = state.isEquipped(previewSelection);
        boolean selected = !CosmeticsState.NONE.equals(previewSelection);
        boolean enabled = selected && (equipped || state.isAvailable(previewSelection));
        Rect actionBounds = layout.action;
        boolean hovered = enabled && actionBounds.contains(mouseX, mouseY);
        actionHoverAnimation.setDirection(hovered ? Direction.FORWARDS : Direction.BACKWARDS);
        float hoverProgress = actionHoverAnimation.getOutputFloat();
        int buttonColor = !enabled ? MenuStyle.PANEL_SIDEBAR
                : equipped ? MenuStyle.PANEL_CHIP : 0xFF12351B;
        fill(context, actionBounds, MenuStyle.mix(buttonColor, MenuStyle.TEXT_PRIMARY, hoverProgress * 0.07F), UNIT);
        String action = !selected ? tr("Выберите косметику для примерки", "Select a cosmetic to preview it")
                : Lang.t(!enabled ? "cosmetics.unavailable" : equipped ? "cosmetics.remove" : "cosmetics.equip");
        centeredText(context, fitText(MsdfFonts.medium(), action, selected ? 6.2F : 4.8F, actionBounds.width - GAP),
                selected ? 6.2F : 4.8F, actionBounds,
                enabled && !equipped ? 0xFF00DF60 : MenuStyle.TEXT_MUTED);
        tooltip(context, layout.hideEquipped, tr(hideEquippedCosmetics ? "Показать надетую косметику" : "Скрыть надетую косметику",
                hideEquippedCosmetics ? "Show equipped cosmetics" : "Hide equipped cosmetics"), mouseX, mouseY);
    }

    private void renderPlayerPreview(PhazeGraphics context, Layout layout) {
        Minecraft client = Minecraft.getInstance();
        LocalPlayer player = client.player;
        Rect viewport = layout.playerViewport;
        if (player == null || (!CosmeticsState.NONE.equals(previewSelection)
                && !CosmeticsState.getInstance().isAvailable(previewSelection))) {
            String unavailable = fitText(MsdfFonts.medium(), Lang.t(player == null
                    ? "cosmetics.enter_world" : "cosmetics.model_missing"), 4.8F, viewport.width - GAP * 2.0F);
            MsdfRenderer.renderText(
                    MsdfFonts.medium(), unavailable, 4.8F, applyGlobalAlpha(MenuStyle.TEXT_MUTED),
                    context.pose().last().pose(),
                    MenuStyle.centerMsdfTextX(MsdfFonts.medium(), unavailable, 4.8F,
                            viewport.x, viewport.width),
                    MenuStyle.centerMsdfTextY(4.8F, viewport.y, viewport.height), 0.0F
            );
            return;
        }

        BatchedRectangle.flushIfBatching();
        int x0 = Mth.floor(viewport.x);
        int x1 = Mth.ceil(viewport.right());
        int y0 = Mth.floor(viewport.y);
        int y1 = Mth.ceil(viewport.bottom());
        float scale = layout.previewScale;
        Quaternionf rotation = new Quaternionf()
                .rotateZ((float) Math.PI)
                .rotateX((float) Math.toRadians(previewPitch))
                .rotateY((float) Math.toRadians(previewYaw));
        // Keep the torso fixed when pitching the model about its midpoint.
        Vector3f offset = rotation.transform(new Vector3f(0, -0.9F, 0));
        float feetX = (viewport.centerX() - (x0 + x1) * 0.5F) / scale + offset.x;
        float feetY = (layout.previewBottom - y1) / scale - 0.9F + offset.y;
        context.pictureInPicture((pose, scissor) -> new CosmeticsPreviewPicture(
                player, previewSelection, previewYaw, globalAlpha, feetX, feetY, rotation,
                x0, y0, x1, y1, scale, pose, scissor,
                PictureInPictureRenderState.getBounds(x0, y0, x1, y1, pose, scissor),
                hideEquippedCosmetics, selectedPreviewItem));
    }

    private static float previewRasterScale(PhazeGraphics context, float width, float height) {
        var matrix = context.pose().last().pose();
        float displayScale = Math.max(Math.abs(matrix.m00()), Math.abs(matrix.m11()))
                * (float) Minecraft.getInstance().getWindow().getGuiScale();
        float desired = Math.max(1.0F, displayScale) * PREVIEW_SUPERSAMPLE;
        float edgeLimit = PREVIEW_MAX_EDGE / Math.max(width, height);
        float areaLimit = (float) Math.sqrt(PREVIEW_MAX_PIXELS / (width * height));
        return Math.min(desired, Math.min(edgeLimit, areaLimit));
    }

    private static String fitText(MsdfFont font, String text, float size, float maxWidth) {
        if (text == null || text.isEmpty() || maxWidth <= 0.0F) return "";
        if (font.getWidth(text, size) <= maxWidth) return text;
        String ellipsis = "…";
        if (font.getWidth(ellipsis, size) > maxWidth) return "";
        int end = text.length();
        while (end > 0) {
            end = text.offsetByCodePoints(end, -1);
            String clipped = text.substring(0, end).stripTrailing() + ellipsis;
            if (font.getWidth(clipped, size) <= maxWidth) return clipped;
        }
        return ellipsis;
    }

    private static String tr(String ru, String en) {
        return Lang.EN.equals(Lang.getActive()) ? en : ru;
    }

    private void text(PhazeGraphics context, String value, float size, float x, float y, int color) {
        MsdfRenderer.renderText(MsdfFonts.medium(), value, size, applyGlobalAlpha(color),
                context.pose().last().pose(), x, y, 0);
    }

    private void centeredText(PhazeGraphics context, String value, float size, Rect bounds, int color) {
        text(context, value, size,
                MenuStyle.centerMsdfTextX(MsdfFonts.medium(), value, size, bounds.x, bounds.width),
                MenuStyle.centerMsdfTextY(size, bounds.y, bounds.height), color);
    }

    private void fill(PhazeGraphics context, Rect bounds, int color, float radius) {
        rectangle.render(ShapeProperties.create(context.pose(), bounds.x, bounds.y, bounds.width, bounds.height)
                .round(radius).color(applyGlobalAlpha(color)).build());
    }

    private float hoverProgress(String key, boolean hovered) {
        Animation animation = controlHoverAnimations.computeIfAbsent(key, ignored ->
                new DecelerateAnimation().setMs(170).setValue(1).setDirectionAndFinish(Direction.BACKWARDS));
        animation.setDirection(hovered ? Direction.FORWARDS : Direction.BACKWARDS);
        return animation.getOutputFloat();
    }

    private static int darkControlSurface(float emphasis) {
        return MenuStyle.mix(MenuStyle.PANEL_BG | 0xFF000000, 0xFF000000, 0.22F + emphasis);
    }

    private void stroke(PhazeGraphics context, float x1, float y1, float x2, float y2, int color) {
        BatchedRectangle.flushIfBatching();
        PoseStack matrices = context.pose();
        matrices.pushPose();
        try {
            matrices.translate(x1, y1, 0);
            matrices.rotate(new Quaternionf().rotateZ((float) Math.atan2(y2 - y1, x2 - x1)));
            matrices.translate(0, -0.4F, 0);
            matrices.scale((float) Math.hypot(x2 - x1, y2 - y1), 0.8F, 1);
            context.fill(0, 0, 1, 1, applyGlobalAlpha(color));
        } finally {
            matrices.popPose();
        }
    }

    private void iconButton(PhazeGraphics context, Rect bounds, String icon, boolean active, int mouseX, int mouseY) {
        int color = active ? MenuStyle.TEXT_PRIMARY : MenuStyle.TEXT_MUTED;
        float hover = hoverProgress("button:" + bounds.x + ":" + bounds.y, bounds.contains(mouseX, mouseY));
        fill(context, bounds, MenuStyle.mix(MenuStyle.PANEL_CHIP | 0xFF000000,
                MenuStyle.TEXT_PRIMARY, (active ? 0.035F : 0) + hover * 0.07F), 3);
        float cx = bounds.centerX(), cy = bounds.centerY();
        switch (icon) {
            case "cross" -> {
                stroke(context, cx - 2, cy - 2, cx + 2, cy + 2, color);
                stroke(context, cx - 2, cy + 2, cx + 2, cy - 2, color);
            }
            case "eye", "eye_slash" -> UiMsdfIconAtlas.renderIconInkFitted(context,
                    "eye".equals(icon) ? ICON_EYE : ICON_EYE_SLASH, cx, cy, 8, 8, applyGlobalAlpha(color));
        }
    }

    private void tooltip(PhazeGraphics context, Rect bounds, String label, int mouseX, int mouseY) {
        if (!bounds.contains(mouseX, mouseY)) return;
        float w = MsdfFonts.medium().getWidth(label, 5.6F) + INSET;
        Rect tip = new Rect(Math.max(x + UNIT, bounds.x - w - UNIT), bounds.centerY() - 9, w, 18);
        BatchedRectangle.flushIfBatching();
        context.pose().pushPose();
        try {
            context.pose().translate(0, 0, 800);
            fill(context, tip, darkControlSurface(0.1F), 3);
            centeredText(context, label, 5.6F, tip, MenuStyle.TEXT_PRIMARY);
            BatchedRectangle.flushIfBatching();
        } finally {
            context.pose().popPose();
        }
    }

    private void positionSettingsPanel() {
        settingsPanel.position(x + INSET, y + HEADER_OFFSET);
        settingsPanel.size(width - INSET * 2, height - HEADER_OFFSET - INSET);
    }

    private void renderToolbar(PhazeGraphics context, Layout layout, int mouseX, int mouseY) {
        fill(context, layout.search, MenuStyle.PANEL_CHIP, UNIT);
        String query = searchQuery.isEmpty() ? tr("Поиск...", "Search...") : searchQuery;
        text(context, fitText(MsdfFonts.medium(), query, 5.4F, layout.search.width - 16), 5.4F,
                layout.search.x + GAP, MenuStyle.centerMsdfTextY(5.4F, layout.search.y, layout.search.height),
                searchQuery.isEmpty() ? MenuStyle.TEXT_MUTED : MenuStyle.TEXT_PRIMARY);
        if (searchFocused && searchSelectAll && !searchQuery.isEmpty()) {
            fill(context, new Rect(layout.search.x + GAP, layout.search.y + 4,
                    Math.min(layout.search.width - 16, MsdfFonts.medium().getWidth(searchQuery, 5.4F)), 9),
                    MenuStyle.withAlpha(MenuStyle.CHIP_ACTIVE, 0.25F), 1);
        }
        if (searchFocused && !searchSelectAll) FrameRepaint.blink(500L);
        if (searchFocused && !searchSelectAll && (System.currentTimeMillis() / 500) % 2 == 0) {
            float caret = Math.min(layout.search.right() - UNIT,
                    layout.search.x + GAP + MsdfFonts.medium().getWidth(searchQuery, 5.4F));
            fill(context, new Rect(caret, layout.search.y + 5, 0.6F, 8), MenuStyle.TEXT_PRIMARY, 0);
        }
        float sortHover = hoverProgress("sort", layout.sort.contains(mouseX, mouseY));
        fill(context, layout.sort, MenuStyle.mix(MenuStyle.PANEL_CHIP | 0xFF000000,
                MenuStyle.TEXT_PRIMARY, sortHover * 0.07F), UNIT);
        UiMsdfIconAtlas.renderIconInkFitted(context, sortDescending ? ICON_SORT_DESC : ICON_SORT_ASC,
                layout.sort.x + 9, layout.sort.centerY(), 8, 8, applyGlobalAlpha(MenuStyle.TEXT_MUTED));
        text(context, sortDescending ? "Z-A" : "A-Z", 5.4F, layout.sort.x + 17,
                MenuStyle.centerMsdfTextY(5.4F, layout.sort.y, layout.sort.height), MenuStyle.TEXT_PRIMARY);
        sortAnimation.setDirection(sortOpen ? Direction.FORWARDS : Direction.BACKWARDS);
        float progress = sortAnimation.getOutputFloat();
        context.pose().pushPose();
        try {
            context.pose().translate(layout.sort.right() - 7, layout.sort.centerY(), 0);
            context.pose().rotate(new Quaternionf().rotateZ((float) Math.PI * progress));
            stroke(context, -2, -1, 0, 1, MenuStyle.TEXT_MUTED);
            stroke(context, 0, 1, 2, -1, MenuStyle.TEXT_MUTED);
        } finally {
            context.pose().popPose();
        }
        if (progress > 0.002F) {
            renderSortPopup(context, layout, mouseX, mouseY, progress);
        }
    }

    private void renderSortPopup(PhazeGraphics context, Layout layout, int mouseX, int mouseY, float progress) {
        Rect menu = layout.sortMenu();
        String[] labels = {tr("По алфавиту (А-Я)", "Alphabetical (A-Z)"),
                tr("По алфавиту (Я-А)", "Alphabetical (Z-A)")};
        float[] hovers = new float[2];
        for (int i = 0; i < hovers.length; i++) {
            Rect option = layout.sortOption(i);
            hovers[i] = hoverProgress("sort-option:" + i, sortOpen && option.contains(mouseX, mouseY));
        }
        BatchedRectangle.flushIfBatching();
        float inheritedAlpha = globalAlpha;
        context.pose().pushPose();
        try {
            context.pose().translate(0, -UNIT * (1 - progress), 900);
            // One shared progress controls the whole popup, with no per-row reveal or cached text.
            globalAlpha *= progress;
            fill(context, menu, darkControlSurface(0), UNIT);
            for (int i = 0; i < 2; i++) {
                Rect option = layout.sortOption(i);
                fill(context, option, darkControlSurface(((i == 1) == sortDescending ? 0.07F : 0)
                        + hovers[i] * 0.1F), 3);
                UiMsdfIconAtlas.renderIconInkFitted(context, i == 0 ? ICON_SORT_ASC : ICON_SORT_DESC,
                        option.x + GAP, option.centerY(), 7, 7, applyGlobalAlpha(MenuStyle.TEXT_PRIMARY));
                text(context, labels[i], 5.2F, option.x + 16,
                        MenuStyle.centerMsdfTextY(5.2F, option.y, option.height), MenuStyle.TEXT_PRIMARY);
            }
            BatchedRectangle.flushIfBatching();
        } finally {
            globalAlpha = inheritedAlpha;
            context.pose().popPose();
        }
    }

    private void drawItem(PhazeGraphics context, ItemStack stack, Rect bounds) {
        drawItem(context, stack, bounds, 1.0F);
    }

    private void drawItem(PhazeGraphics context, ItemStack stack, Rect bounds, float brightness) {
        if (stack.isEmpty()) return;
        BatchedRectangle.flushIfBatching();
        float size = Math.min(bounds.width, bounds.height) - 4;
        context.pose().pushPose();
        try {
            context.pose().translate(bounds.centerX() - size / 2, bounds.centerY() - size / 2, 0);
            context.pose().scale(size / 16, size / 16, 1);
            context.renderItem(stack, 0, 0);
            if (brightness < 1) context.fill(0, 0, 16, 16,
                    applyGlobalAlpha(MenuStyle.withAlpha(0xFF141414, (1 - brightness) * 0.55F)));
        } finally {
            context.pose().popPose();
        }
    }

    private void renderItemPicker(PhazeGraphics context, Layout layout, int mouseX, int mouseY) {
        itemPickerAnimation.setDirection(itemPickerOpen ? Direction.FORWARDS : Direction.BACKWARDS);
        materialPickerAnimation.setDirection(materialPickerOpen && itemPickerOpen ? Direction.FORWARDS : Direction.BACKWARDS);
        if (selectedPreviewItem.isEmpty()) {
            iconButton(context, layout.itemPicker, "cross", itemPickerOpen, mouseX, mouseY);
        } else {
            iconButton(context, layout.itemPicker, "item", itemPickerOpen, mouseX, mouseY);
            drawItem(context, selectedPreviewItem, layout.itemPicker);
        }
        if (!itemPickerOpen) tooltip(context, layout.itemPicker, selectedPreviewItem.isEmpty()
                ? tr("Выбрать предмет для примерки", "Select item to preview") : selectedPreviewItem.getHoverName().getString(), mouseX, mouseY);
        float progress = itemPickerAnimation.getOutputFloat();
        if (progress < 0.002F) return;
        Rect rail = layout.itemRail();
        boolean overRail = itemPickerOpen && inViewport(mouseX, mouseY, rail.x, rail.y, rail.width * progress, rail.height);
        BatchedRectangle.flushIfBatching();
        Main.getInstance().getScissorManager().push(context.pose().last().pose(),
                rail.x, rail.y, rail.width * progress, rail.height);
        try {
            fill(context, rail, darkControlSurface(0), 3);
            for (int i = 0; i < PREVIEW_ITEMS.length; i++) {
                Rect slot = layout.itemTypeRect(i);
                float hover = hoverProgress("item-type:" + i, overRail && slot.contains(mouseX, mouseY));
                float selected = materialPickerOpen && i == selectedItemType ? 0.04F : 0;
                fill(context, slot, darkControlSurface(selected + hover * 0.1F), 3);
                drawItem(context, new ItemStack(PREVIEW_ITEMS[i][selectedMaterial]), slot, 0.15F + 0.85F * hover);
            }
            iconButton(context, layout.itemClear(), "cross", false, overRail ? mouseX : INACTIVE_MOUSE, mouseY);
        } finally {
            BatchedRectangle.flushIfBatching();
            Main.getInstance().getScissorManager().pop();
        }
        for (int i = 0; i < PREVIEW_ITEMS.length; i++) {
            if (overRail) tooltip(context, layout.itemTypeRect(i), new ItemStack(PREVIEW_ITEMS[i][selectedMaterial]).getHoverName().getString(), mouseX, mouseY);
        }
        if (overRail) tooltip(context, layout.itemClear(), tr("Убрать предмет", "No item selected"), mouseX, mouseY);
        float materialProgress = materialPickerAnimation.getOutputFloat();
        if (materialProgress > 0.002F) {
            Rect materialRail = layout.materialRail();
            boolean overMaterials = materialPickerOpen && itemPickerOpen && inViewport(mouseX, mouseY,
                    materialRail.x, materialRail.y, materialRail.width, materialRail.height * materialProgress);
            BatchedRectangle.flushIfBatching();
            Main.getInstance().getScissorManager().push(context.pose().last().pose(),
                    materialRail.x, materialRail.y, materialRail.width, materialRail.height * materialProgress);
            try {
                fill(context, materialRail, darkControlSurface(0), 3);
                for (int i = 0; i < PREVIEW_ITEMS[0].length; i++) {
                    Rect slot = layout.materialRect(i);
                    float hover = hoverProgress("item-material:" + i,
                            overMaterials && slot.contains(mouseX, mouseY));
                    fill(context, slot, darkControlSurface((i == selectedMaterial ? 0.04F : 0) + hover * 0.1F), 3);
                    drawItem(context, new ItemStack(PREVIEW_ITEMS[selectedItemType][i]), slot, 0.15F + 0.85F * hover);
                }
            } finally {
                BatchedRectangle.flushIfBatching();
                Main.getInstance().getScissorManager().pop();
            }
            for (int i = 0; i < PREVIEW_ITEMS[0].length; i++) {
                if (overMaterials) tooltip(context, layout.materialRect(i), new ItemStack(PREVIEW_ITEMS[selectedItemType][i]).getHoverName().getString(), mouseX, mouseY);
            }
        }
    }

    private void drawWrappedText(PhazeGraphics context, String text, MsdfFont font, float size,
                                 float x, float y, float maxWidth, int color) {
        if (font.getWidth(text, size) <= maxWidth) {
            MsdfRenderer.renderText(font, text, size, applyGlobalAlpha(color),
                    context.pose().last().pose(), x, y, 0.0F);
            return;
        }
        int split = text.lastIndexOf(' ');
        while (split > 0 && font.getWidth(text.substring(0, split), size) > maxWidth) {
            split = text.lastIndexOf(' ', split - 1);
        }
        String first = split > 0 ? text.substring(0, split) : fitText(font, text, size, maxWidth);
        MsdfRenderer.renderText(font, first, size, applyGlobalAlpha(color),
                context.pose().last().pose(), x, y, 0.0F);
        if (split > 0) {
            MsdfRenderer.renderText(font, fitText(font, text.substring(split + 1), size, maxWidth), size,
                    applyGlobalAlpha(color), context.pose().last().pose(),
                    x, y + size + 2.0F, 0.0F);
        }
    }

    private void drawCenteredWrappedText(PhazeGraphics context, String value, float size,
                                         float x, float y, float maxWidth, int color) {
        MsdfFont font = MsdfFonts.medium();
        int split = value.lastIndexOf(' ');
        while (split > 0 && font.getWidth(value.substring(0, split), size) > maxWidth) {
            split = value.lastIndexOf(' ', split - 1);
        }
        if (font.getWidth(value, size) <= maxWidth || split <= 0) {
            String line = fitText(font, value, size, maxWidth);
            text(context, line, size, MenuStyle.centerMsdfTextX(font, line, size, x, maxWidth), y, color);
            return;
        }
        String first = value.substring(0, split);
        String second = fitText(font, value.substring(split + 1), size, maxWidth);
        text(context, first, size, MenuStyle.centerMsdfTextX(font, first, size, x, maxWidth), y, color);
        text(context, second, size, MenuStyle.centerMsdfTextX(font, second, size, x, maxWidth), y + size + 2, color);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!open || button != 0) return false;
        if (settingsPanel.shouldRender()) {
            positionSettingsPanel();
            if (settingsPanel.isOpen()) settingsPanel.mouseClicked(mouseX, mouseY, button);
            return true;
        }
        Layout layout = layout();
        if (sortOpen) {
            if (layout.sort.contains(mouseX, mouseY)) {
                sortOpen = false;
                return true;
            }
            for (int i = 0; i < 2; i++) {
                if (layout.sortOption(i).contains(mouseX, mouseY)) {
                    sortDescending = i == 1;
                    sortOpen = false;
                    resetCatalogScroll();
                    return true;
                }
            }
            sortOpen = false;
            if (!layout.sort.contains(mouseX, mouseY)) return true;
        }
        if (layout.sort.contains(mouseX, mouseY)) {
            sortOpen = true;
            searchFocused = false;
            return true;
        }
        searchFocused = layout.search.contains(mouseX, mouseY);
        searchSelectAll = false;
        if (searchFocused) return true;
        if (layout.itemPicker.contains(mouseX, mouseY)) {
            itemPickerOpen = !itemPickerOpen;
            if (!itemPickerOpen) materialPickerOpen = false;
            return true;
        }
        if (itemPickerOpen) {
            if (materialPickerOpen) {
                for (int i = 0; i < PREVIEW_ITEMS[0].length; i++) {
                    if (layout.materialRect(i).contains(mouseX, mouseY)) {
                        selectedMaterial = i;
                        selectedPreviewItem = new ItemStack(PREVIEW_ITEMS[selectedItemType][i]);
                        return true;
                    }
                }
            }
            for (int i = 0; i < PREVIEW_ITEMS.length; i++) {
                if (layout.itemTypeRect(i).contains(mouseX, mouseY)) {
                    selectedItemType = i;
                    selectedPreviewItem = new ItemStack(PREVIEW_ITEMS[i][selectedMaterial]);
                    materialPickerOpen = true;
                    return true;
                }
            }
            if (layout.itemClear().contains(mouseX, mouseY)) {
                selectedPreviewItem = ItemStack.EMPTY;
                itemPickerOpen = false;
                materialPickerOpen = false;
                return true;
            }
        }
        if (layout.hideEquipped.contains(mouseX, mouseY)) {
            hideEquippedCosmetics = !hideEquippedCosmetics;
            return true;
        }
        itemPickerOpen = false;
        materialPickerOpen = false;
        double maxScroll = catalogMaxScroll(layout, allCatalogItems().size());
        if (maxScroll > 0 && layout.catalogScrollTrack().contains(mouseX, mouseY)) {
            Rect thumb = layout.catalogScrollThumb(maxScroll, smoothedCatalogScroll);
            scrollbarGrabOffset = thumb.contains(mouseX, mouseY) ? (float) mouseY - thumb.y : thumb.height / 2;
            draggingCatalogScrollbar = true;
            updateCatalogScrollbar(mouseY, layout, maxScroll);
            return true;
        }
        for (int i = 0; i < CATEGORIES.length; i++) {
            if (layout.categoryRect(i).contains(mouseX, mouseY)) {
                category = CATEGORIES[i];
                catalogScroll = 0.0D;
                smoothedCatalogScroll = 0.0D;
                playButtonClickSound();
                return true;
            }
        }

        List<CatalogItem> items = allCatalogItems();
        if (!layout.catalog.contains(mouseX, mouseY)) {
            items = List.of();
        }
        for (int i = 0; i < items.size(); i++) {
            CatalogItem item = items.get(i);
            if (layout.cardVisualRect(i, smoothedCatalogScroll).contains(mouseX, mouseY)) {
                if (CosmeticsState.getInstance().isAvailable(item.id)) {
                    previewSelection = item.id.equals(previewSelection) ? CosmeticsState.NONE : item.id;
                    draggingPreview = false;
                    playButtonClickSound();
                }
                return true;
            }
        }

        if (layout.playerViewport.contains(mouseX, mouseY)) {
            draggingPreview = true;
            previewDragX = mouseX;
            previewDragY = mouseY;
            return true;
        }

        if (layout.action.contains(mouseX, mouseY)) {
            if (CosmeticsState.NONE.equals(previewSelection)) return true;
            CosmeticsState state = CosmeticsState.getInstance();
            boolean alreadyEquipped = state.isEquipped(previewSelection);
            if (!alreadyEquipped && !state.isAvailable(previewSelection)) return true;
            if (alreadyEquipped) {
                state.setEquipped(previewSelection, false);
            } else {
                state.setSelected(previewSelection);
                state.setEquipped(previewSelection, true);
            }
            playButtonClickSound();
            return true;
        }

        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        if (!open || button != 0) return false;
        if (settingsPanel.shouldRender()) return settingsPanel.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
        if (draggingPreview) {
            previewYaw = (previewYaw - (float) (mouseX - previewDragX) * 2.2F) % 360.0F;
            previewPitch = (previewPitch - (float) (mouseY - previewDragY) * 2.2F) % 360.0F;
            previewDragX = mouseX;
            previewDragY = mouseY;
            return true;
        }
        if (draggingCatalogScrollbar) {
            Layout layout = layout();
            updateCatalogScrollbar(mouseY, layout, catalogMaxScroll(layout, allCatalogItems().size()));
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (settingsPanel.shouldRender()) return settingsPanel.mouseReleased(mouseX, mouseY, button);
        if (button == 0 && (draggingPreview || draggingCatalogScrollbar)) {
            draggingPreview = false;
            draggingCatalogScrollbar = false;
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        if (!open) return false;
        if (settingsPanel.shouldRender()) {
            settingsPanel.mouseScrolled(mouseX, mouseY, amount);
            return true;
        }
        Layout layout = layout();
        if (!layout.catalog.contains(mouseX, mouseY)) {
            return false;
        }
        double maxScroll = catalogMaxScroll(layout, allCatalogItems().size());
        if (maxScroll <= 0.0D) return false;
        catalogScroll = Math.max(
                -maxScroll,
                Math.min(0.0D, catalogScroll + amount * (GAP * 4.0D))
        );
        return true;
    }

    private void resetCatalogScroll() {
        catalogScroll = 0;
        smoothedCatalogScroll = 0;
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        if (!open) return false;
        if (settingsPanel.shouldRender()) {
            if (settingsPanel.isOpen()) settingsPanel.charTyped(chr, modifiers);
            return true;
        }
        if (!searchFocused) return false;
        if (!Character.isISOControl(chr) && (searchSelectAll || searchQuery.length() < 128)) {
            if (searchSelectAll) searchQuery = "";
            searchSelectAll = false;
            searchQuery += chr;
            resetCatalogScroll();
        }
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!open) return false;
        if (settingsPanel.shouldRender()) {
            if (settingsPanel.isOpen()) settingsPanel.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        if (keyCode == KeyCodes.KEY_ESCAPE) {
            if (sortOpen || itemPickerOpen || searchFocused) {
                sortOpen = false;
                itemPickerOpen = false;
                materialPickerOpen = false;
                searchFocused = false;
                return true;
            }
            return false;
        }
        if (keyCode == KeyCodes.KEY_F && (modifiers & KeyCodes.MOD_CONTROL) != 0) {
            searchFocused = true;
            return true;
        }
        if (!searchFocused) return false;
        if (keyCode == KeyCodes.KEY_A && (modifiers & KeyCodes.MOD_CONTROL) != 0) {
            searchSelectAll = true;
        } else if ((keyCode == KeyCodes.KEY_C || keyCode == KeyCodes.KEY_X)
                && (modifiers & KeyCodes.MOD_CONTROL) != 0 && searchSelectAll) {
            Minecraft.getInstance().keyboardHandler.setClipboard(searchQuery);
            if (keyCode == KeyCodes.KEY_X) { searchQuery = ""; resetCatalogScroll(); }
        } else if (keyCode == KeyCodes.KEY_BACKSPACE && !searchQuery.isEmpty()) {
            searchQuery = searchSelectAll ? "" : searchQuery.substring(0, searchQuery.offsetByCodePoints(searchQuery.length(), -1));
            searchSelectAll = false;
            resetCatalogScroll();
        } else if (keyCode == KeyCodes.KEY_V && (modifiers & KeyCodes.MOD_CONTROL) != 0) {
            String clipboard = Minecraft.getInstance().keyboardHandler.getClipboard().replaceAll("[\\p{Cntrl}]", "");
            String pasted = (searchSelectAll ? "" : searchQuery) + clipboard;
            searchQuery = pasted.substring(0, Math.min(128, pasted.length()));
            searchSelectAll = false;
            resetCatalogScroll();
        } else if (keyCode == KeyCodes.KEY_ENTER) searchFocused = false;
        return true;
    }

    private void updateCatalogScrollbar(double mouseY, Layout layout, double maxScroll) {
        Rect track = layout.catalogScrollTrack();
        float travel = track.height - layout.catalogScrollThumb(maxScroll, smoothedCatalogScroll).height;
        if (travel <= 0) return;
        double progress = Math.max(0, Math.min(1, (mouseY - track.y - scrollbarGrabOffset) / travel));
        catalogScroll = -maxScroll * progress;
        smoothedCatalogScroll = catalogScroll;
    }

    private static double catalogMaxScroll(Layout layout, int itemCount) {
        int rows = (itemCount + layout.columns - 1) / layout.columns;
        float contentHeight = rows <= 0
                ? 0.0F
                : rows * layout.cardHeight + (rows - 1) * CARD_GAP;
        return Math.max(0.0F, contentHeight - layout.catalog.height);
    }

    private List<CatalogItem> allCatalogItems() {
        List<CatalogItem> items = new java.util.ArrayList<>();
        for (CosmeticsState.CosmeticEntry entry : CosmeticsState.getInstance().getCatalog()) {
            if (!"ALL".equals(category) && !switch (category) {
                case "WINGS" -> entry.category() == CosmeticsCatalog.Category.WINGS;
                case "HATS" -> entry.category() == CosmeticsCatalog.Category.HATS;
                case "ACCESSORIES" -> entry.category() == CosmeticsCatalog.Category.ACCESSORIES;
                case "GLOVES" -> entry.category() == CosmeticsCatalog.Category.GLOVES;
                case "HAND_EFFECTS" -> entry.category() == CosmeticsCatalog.Category.HAND_EFFECTS;
                case "BOOTS" -> entry.category() == CosmeticsCatalog.Category.BOOTS;
                case "HALOS" -> entry.category() == CosmeticsCatalog.Category.HALOS;
                case "BACK_WINGS" -> entry.category() == CosmeticsCatalog.Category.BACK_WINGS;
                case "PETS" -> entry.category() == CosmeticsCatalog.Category.PETS;
                case "TAILS" -> entry.category() == CosmeticsCatalog.Category.TAILS;
                case "TRAILS" -> entry.category() == CosmeticsCatalog.Category.TRAILS;
                case "AURAS" -> entry.category() == CosmeticsCatalog.Category.AURAS;
                case "JACKETS" -> entry.category() == CosmeticsCatalog.Category.JACKETS;
                default -> false;
            }) continue;
            String label = CosmeticsState.displayNameFor(entry.name());
            String query = searchQuery.strip().toLowerCase(Locale.ROOT);
            if (!query.isEmpty() && !label.toLowerCase(Locale.ROOT).contains(query)
                    && !entry.name().toLowerCase(Locale.ROOT).contains(query)) continue;
            items.add(new CatalogItem(entry.name(), label));
        }
        Collator collator = Collator.getInstance(Lang.EN.equals(Lang.getActive()) ? Locale.ENGLISH : Locale.of("ru"));
        Comparator<CatalogItem> ordering = (a, b) -> collator.compare(a.label, b.label);
        ordering = ordering.thenComparing(CatalogItem::id);
        items.sort(sortDescending ? ordering.reversed() : ordering);
        return items;
    }

    private Layout layout() {
        float contentX = x + INSET;
        float contentWidth = width - INSET * 2.0F;
        Rect heading = new Rect(contentX, y + HEADER_OFFSET, contentWidth, INSET);
        float bodyTop = heading.bottom() + UNIT;
        float bodyHeight = y + height - INSET - bodyTop;
        float previewWidth = contentWidth * 0.285F;
        float categoryWidth = contentWidth * 0.185F;
        Rect categories = new Rect(contentX, bodyTop, categoryWidth, bodyHeight);
        Rect panel = new Rect(contentX + contentWidth - previewWidth, bodyTop, previewWidth, bodyHeight - ACTION_HEIGHT - GAP);
        float catalogX = categories.right() + GAP;
        float catalogWidth = panel.x - GAP - catalogX;
        Rect catalog = new Rect(catalogX, bodyTop, catalogWidth, bodyHeight);
        int columns = 2;
        float cardWidth = (catalogWidth - CARD_GAP * (columns - 1)) / columns;
        float controlsX = panel.x + INSET;
        float controlsWidth = panel.width - INSET * 2.0F;
        Rect outfit = new Rect(panel.x, panel.y, panel.width, 16);
        Rect name = new Rect(controlsX, panel.bottom() - 16, controlsWidth, 12);
        Rect action = new Rect(panel.x, panel.bottom() + GAP, panel.width, ACTION_HEIGHT);
        float playerTop = outfit.bottom() + 16;
        float playerBottom = name.y - 16;
        Rect playerViewport = new Rect(panel.x + UNIT, playerTop, panel.width - GAP, playerBottom - playerTop);
        float previewScale = Math.min(56.0F, Math.min((playerViewport.height - GAP) / 2.0F,
                (playerViewport.width - GAP) / 2.4F));
        float previewBottom = Math.min(
                playerViewport.centerY() + previewScale * 1.45F,
                playerViewport.bottom() - GAP
        );
        return new Layout(
                heading, panel, categories, catalog, name, playerViewport,
                action,
                columns, cardWidth, cardWidth * 0.78F + CARD_CAPTION_HEIGHT, previewScale, previewBottom,
                 new Rect(catalogX, heading.y - 2, catalogWidth - 56, 16),
                 new Rect(catalogX + catalogWidth - 52, heading.y - 2, 52, 16),
                 new Rect(panel.right() - 22, outfit.bottom() + 8, 14, 14),
                new Rect(panel.x + 8, outfit.bottom() + 8, 14, 14), outfit
        );
    }

    private record CatalogItem(String id, String label) {
    }

    private record VisibleCard(
            CatalogItem item,
            float x,
            float y,
            float width,
            float height,
            boolean available,
            boolean selected,
            boolean equipped,
            float hoverProgress,
            float selectionProgress,
            String label,
            int textColor
    ) {
    }

    private record Rect(float x, float y, float width, float height) {
        private float right() { return x + width; }
        private float bottom() { return y + height; }
        private float centerX() { return x + width / 2.0F; }
        private float centerY() { return y + height / 2.0F; }
        private boolean contains(double mouseX, double mouseY) {
            return width > 0.0F && height > 0.0F && MathUtil.isHovered(mouseX, mouseY, x, y, width, height);
        }
    }

    private record Layout(
            Rect heading,
            Rect previewPanel,
            Rect categories,
            Rect catalog,
            Rect name,
            Rect playerViewport,
            Rect action,
            int columns,
            float cardWidth,
            float cardHeight,
            float previewScale,
            float previewBottom,
            Rect search,
            Rect sort,
            Rect hideEquipped,
            Rect itemPicker,
            Rect outfit
    ) {
        private Rect categoryRect(int index) {
            float row = Math.min(CATEGORY_HEIGHT + UNIT, (categories.height - 6) / CATEGORIES.length);
            return new Rect(categories.x + 3, categories.y + 3 + index * row,
                    categories.width - 6, Math.min(CATEGORY_HEIGHT, row - 1));
        }

        private Rect cardRect(int index, double scroll) {
            return new Rect(catalog.x + (index % columns) * (cardWidth + CARD_GAP),
                    catalog.y + (index / columns) * (cardHeight + CARD_GAP) + (float) scroll,
                    cardWidth, cardHeight);
        }

        private Rect cardVisualRect(int index, double scroll) {
            Rect card = cardRect(index, scroll);
            return new Rect(card.x, card.y, card.width, card.height - CARD_CAPTION_HEIGHT);
        }

        private Rect thumbnailRect(Rect card) {
            return new Rect(card.x + 2, card.y + 2, card.width - 4, card.height - CARD_CAPTION_HEIGHT - 2);
        }

        private Rect catalogScrollTrack() { return new Rect(catalog.right(), catalog.y, GAP, catalog.height); }
        private Rect catalogScrollThumb(double maxScroll, double scroll) {
            float thumbHeight = Math.max(INSET, catalog.height * catalog.height / (catalog.height + (float) maxScroll));
            float progress = maxScroll > 0 ? (float) (-scroll / maxScroll) : 0;
            return new Rect(catalog.right(), catalog.y + (catalog.height - thumbHeight) * progress, GAP, thumbHeight);
        }

        private Rect sortMenu() { return new Rect(sort.centerX() - 58, sort.bottom() + UNIT, 116, 50); }
        private Rect sortOption(int index) { return new Rect(sortMenu().x + 4, sortMenu().y + 4 + index * 23, 108, 19); }
        private Rect itemRail() { return new Rect(itemPicker.right() + UNIT, itemPicker.y,
                Math.min(previewPanel.right() - 26 - itemPicker.right() - UNIT, 122) / ITEM_PICKER_REDUCTION,
                14 / ITEM_PICKER_REDUCTION); }
        private float itemSlotWidth() { return itemRail().width / 6; }
        private Rect itemTypeRect(int index) { return new Rect(itemRail().x + index * itemSlotWidth(), itemRail().y,
                itemSlotWidth(), itemRail().height); }
        private Rect itemClear() { return itemTypeRect(5); }
        private Rect materialRail() { return new Rect(itemPicker.x, itemPicker.bottom() + UNIT,
                14 / ITEM_PICKER_REDUCTION, 84 / ITEM_PICKER_REDUCTION); }
        private Rect materialRect(int index) { return new Rect(materialRail().x,
                materialRail().y + index * materialRail().width, materialRail().width, materialRail().width); }
    }

    private static final class CardAnimations {
        private final Animation hover = new DecelerateAnimation().setMs(150).setValue(1);
        private final Animation selection = new DecelerateAnimation().setMs(180).setValue(1);

        private CardAnimations(boolean hovered, boolean selected) {
            hover.setDirectionAndFinish(hovered ? Direction.FORWARDS : Direction.BACKWARDS);
            selection.setDirectionAndFinish(selected ? Direction.FORWARDS : Direction.BACKWARDS);
        }
    }
}
