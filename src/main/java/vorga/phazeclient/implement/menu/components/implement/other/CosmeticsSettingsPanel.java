package vorga.phazeclient.implement.menu.components.implement.other;

import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.resources.Identifier;
import vorga.phazeclient.base.util.input.KeyCodes;
import vorga.phazeclient.api.system.animation.Animation;
import vorga.phazeclient.api.system.animation.Direction;
import vorga.phazeclient.api.system.animation.implement.DecelerateAnimation;
import vorga.phazeclient.api.system.font.msdf.MsdfFont;
import vorga.phazeclient.api.system.font.msdf.MsdfFonts;
import vorga.phazeclient.api.system.font.msdf.MsdfRenderer;
import vorga.phazeclient.api.system.shape.ShapeProperties;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.base.util.Lang;
import vorga.phazeclient.core.Main;
import vorga.phazeclient.implement.cosmetics.CosmeticsState;
import vorga.phazeclient.implement.menu.MenuStyle;
import vorga.phazeclient.implement.menu.UiMsdfIconAtlas;
import vorga.phazeclient.implement.menu.components.AbstractComponent;

import java.util.Locale;

/** A modal overlay positioned over the entire cosmetics page by its owner. */
public final class CosmeticsSettingsPanel extends AbstractComponent {
    private static final int EXTRA_SLIDER_COUNT = 4;
    private static final int FOCUS_COUNT = 10;
    private static final CosmeticsState.Visibility[] VISIBILITIES = CosmeticsState.Visibility.values();
    private final Animation animation = new DecelerateAnimation().setMs(160).setValue(1)
            .setDirectionAndFinish(Direction.BACKWARDS);
    private final CheckComponent hideToggle = new CheckComponent();
    // Deliberately UI-only: these values never enter CosmeticsState or the renderer.
    private final float[] extraSliderValues = {0.5F, 0.5F, 0.5F, 0.5F};
    private boolean open;
    private int draggingSlider = -1; // 0 = wing motion, 1..4 = additional controls.
    private int focusedControl = -1;
    private boolean draggingScrollbar;
    private float scrollbarGrabOffset;
    private static final float CONTENT_HEIGHT = 284.0F;

    public void open() {
        open = true;
        draggingSlider = -1;
        focusedControl = -1;
        scroll = 0.0D;
        draggingScrollbar = false;
        animation.setDirection(Direction.FORWARDS);
    }

    public void close() {
        open = false;
        draggingSlider = -1;
        focusedControl = -1;
        draggingScrollbar = false;
        animation.setDirection(Direction.BACKWARDS);
    }

    public boolean isOpen() {
        return open;
    }

    public boolean shouldRender() {
        return open || animation.getOutputFloat() > 0.002F;
    }

    /** Normalized UI-only slider value, retained while this panel instance exists. */
    public float getExtraSliderValue(int index) {
        return extraSliderValues[index];
    }

    @Override
    public void render(PhazeGraphics context, int mouseX, int mouseY, float delta) {
        if (!shouldRender()) return;
        float inheritedAlpha = globalAlpha;
        globalAlpha *= animation.getOutputFloat();
        try {
            Layout layout = layout();
            float scale = layout.scale;
            surface(context, layout.panel, MenuStyle.PANEL_CONTENT | 0xFF000000, MenuStyle.BORDER_LIGHT, 0.0F);
            fill(context, layout.header, 4.0F * scale, MenuStyle.PANEL_HEADER);
            text(context, MsdfFonts.bold(), tr("Cosmetic settings", "Настройки косметики"), 8.4F * scale,
                    layout.panel.x + 14.0F * scale, layout.header.y + 10.0F * scale,
                    MenuStyle.TEXT_PRIMARY);
            drawClose(context, layout, mouseX, mouseY);
            fill(context, layout.sidebar, 3.0F * scale, MenuStyle.PANEL_SIDEBAR);
            Rect category = new Rect(layout.sidebar.x + 6.0F * scale, layout.sidebar.y + 8.0F * scale,
                    layout.sidebar.width - 12.0F * scale, 24.0F * scale);
            fill(context, category, 3.0F * scale, MenuStyle.PANEL_ROW_ACTIVE);
            fill(context, new Rect(category.x, category.y + 5.0F * scale, 2.0F * scale,
                    category.height - 10.0F * scale), scale, MenuStyle.CHIP_ACTIVE);
            label(context, tr("Cosmetic", "Косметика"), 6.3F * scale, category,
                    category.x + 9.0F * scale, MenuStyle.TEXT_PRIMARY);
            fill(context, new Rect(layout.sidebar.right() + 6.0F, layout.sidebar.y,
                    0.6F, layout.sidebar.height), 0.0F, MenuStyle.BORDER);
            int contentMouseX = layout.viewport.contains(mouseX, mouseY) ? mouseX : INACTIVE_MOUSE;
            int contentMouseY = layout.viewport.contains(mouseX, mouseY) ? mouseY : INACTIVE_MOUSE;
            BatchedRectangle.flushIfBatching();
            Main.getInstance().getScissorManager().push(context.pose().last().pose(),
                    layout.viewport.x, layout.viewport.y, layout.viewport.width, layout.viewport.height);
            try {
                renderContent(context, layout, contentMouseX, contentMouseY, delta);
            } finally {
                BatchedRectangle.flushIfBatching();
                Main.getInstance().getScissorManager().pop();
            }
            if (layout.maxScroll > 0.0F) {
                fill(context, layout.scrollTrack(), 1.0F, MenuStyle.withAlpha(MenuStyle.BORDER, 0.6F));
                fill(context, layout.scrollThumb(), 1.0F, draggingScrollbar
                        || layout.scrollThumb().contains(mouseX, mouseY)
                        ? MenuStyle.TEXT_MUTED : MenuStyle.BORDER_LIGHT);
            }
        } finally {
            globalAlpha = inheritedAlpha;
        }
    }

    private void renderContent(PhazeGraphics context, Layout layout, int mouseX, int mouseY, float delta) {
        float scale = layout.scale;
        CosmeticsState state = CosmeticsState.getInstance();
        row(context, layout.hideRow, layout.hideRow.contains(mouseX, mouseY), focusedControl == 1, scale);
        label(context, tr("Hide elytra", "Скрыть элитры"), 6.2F * scale, layout.hideRow,
                layout.hideRow.x + 8.0F * scale, MenuStyle.TEXT_PRIMARY);
        hideToggle.position(layout.toggle.x, layout.toggle.y);
        hideToggle.setState(state.isHideElytra()).setAlpha(globalAlpha);
        hideToggle.render(context, mouseX, mouseY, delta);

        row(context, layout.motionRow, layout.motionRow.contains(mouseX, mouseY), focusedControl == 2, scale);
        String motion = tr("Wing motion", "Движение крыльев");
        text(context, MsdfFonts.medium(), motion, 6.0F * scale,
                layout.motionRow.x + 8.0F * scale, layout.motionRow.y + 5.0F * scale, MenuStyle.TEXT_PRIMARY);
        String degrees = String.format(Locale.ROOT, "%.1f°", state.getWingMotion());
        rightText(context, degrees, 5.5F * scale, layout.motionRow.right() - 8.0F * scale,
                layout.motionRow.y + 5.0F * scale, MenuStyle.TEXT_MUTED);
        drawSlider(context, layout.slider, state.getWingMotion() / 16.0F,
                draggingSlider == 0 || layout.slider.contains(mouseX, mouseY), scale);

        text(context, MsdfFonts.medium(), tr("Cosmetics visibility", "Видимость косметики"), 6.2F * scale,
                layout.visibilityRow.x + 8.0F * scale, layout.visibilityRow.y + 4.0F * scale,
                MenuStyle.TEXT_PRIMARY);
        for (int i = 0; i < VISIBILITIES.length; i++) {
            drawVisibility(context, layout, i, state.getVisibility() == VISIBILITIES[i], mouseX, mouseY);
        }

        divider(context, layout.motionRow.x + 8.0F, layout.motionRow.bottom() + 3.0F,
                layout.motionRow.width - 16.0F);
        divider(context, layout.visibilityRow.x + 8.0F, layout.visibilityRow.bottom() + 8.0F,
                layout.visibilityRow.width - 16.0F);
        text(context, MsdfFonts.medium(), tr("Parameters", "Параметры"),
                5.8F * scale, layout.extras.x + 8.0F * scale, layout.extras.y - 16.0F * scale,
                MenuStyle.TEXT_MUTED);
        for (int i = 0; i < EXTRA_SLIDER_COUNT; i++) {
            Rect bounds = layout.extraRowRect(i);
            Rect slider = layout.extraSliderRect(i);
            row(context, bounds, bounds.contains(mouseX, mouseY), focusedControl == 6 + i, scale);
            label(context, extraLabel(i), 5.8F * scale, bounds, bounds.x + 8.0F * scale,
                    MenuStyle.TEXT_MUTED);
            drawSlider(context, slider, extraSliderValues[i], draggingSlider == i + 1
                    || slider.contains(mouseX, mouseY), scale);
        }
    }

    private void drawClose(PhazeGraphics context, Layout layout, int mouseX, int mouseY) {
        boolean hovered = layout.close.contains(mouseX, mouseY);
        if (hovered || focusedControl == 0) {
            surface(context, layout.close, MenuStyle.PANEL_CHIP,
                    focusedControl == 0 ? MenuStyle.CHIP_ACTIVE : MenuStyle.BORDER_LIGHT, 3.0F * layout.scale);
        }
        UiMsdfIconAtlas.renderIconInkFitted(context, Identifier.fromNamespaceAndPath("phaze", "textures/menu/cross.png"),
                layout.close.centerX(), layout.close.centerY(), 7.0F, 7.0F, applyGlobalAlpha(MenuStyle.TEXT_MUTED));
    }

    private void drawVisibility(PhazeGraphics context, Layout layout, int index, boolean selected,
                                int mouseX, int mouseY) {
        Rect bounds = layout.visibilityRect(index);
        float scale = layout.scale;
        boolean hovered = bounds.contains(mouseX, mouseY);
        row(context, bounds, hovered, focusedControl == 3 + index, scale);
        Rect radio = new Rect(bounds.x + 6.0F * scale, bounds.centerY() - 3.5F * scale,
                7.0F * scale, 7.0F * scale);
        fill(context, radio, 3.5F * scale, selected ? MenuStyle.CHIP_ACTIVE : MenuStyle.TEXT_MUTED);
        fill(context, new Rect(radio.x + scale, radio.y + scale, 5.0F * scale, 5.0F * scale),
                2.5F * scale, MenuStyle.PANEL_CONTENT | 0xFF000000);
        if (selected) fill(context, new Rect(radio.x + 2.0F * scale, radio.y + 2.0F * scale,
                3.0F * scale, 3.0F * scale), 1.5F * scale, MenuStyle.CHIP_ACTIVE);
        label(context, visibilityLabel(index), 6.0F * scale, bounds, bounds.x + 20.0F * scale,
                selected || hovered ? MenuStyle.TEXT_PRIMARY : MenuStyle.TEXT_MUTED);
    }

    private void drawSlider(PhazeGraphics context, Rect bounds, float progress, boolean hovered, float scale) {
        progress = Math.max(0.0F, Math.min(1.0F, progress));
        float trackY = bounds.centerY() - scale;
        fill(context, new Rect(bounds.x, trackY, bounds.width, 2.0F * scale), scale, MenuStyle.BORDER_LIGHT);
        if (progress > 0.0F) fill(context, new Rect(bounds.x, trackY, bounds.width * progress,
                2.0F * scale), scale, MenuStyle.CHIP_ACTIVE);
        float knob = (hovered ? 7.0F : 6.0F) * scale;
        fill(context, new Rect(bounds.x + bounds.width * progress - knob / 2.0F,
                bounds.centerY() - knob / 2.0F, knob, knob), knob / 2.0F, MenuStyle.TEXT_PRIMARY);
    }

    private void row(PhazeGraphics context, Rect bounds, boolean hovered, boolean focused, float scale) {
        if (focused) fill(context, new Rect(bounds.x + 1.0F, bounds.y + 5.0F,
                1.5F, bounds.height - 10.0F), 0.75F, MenuStyle.CHIP_ACTIVE);
    }

    private void divider(PhazeGraphics context, float x, float y, float width) {
        fill(context, new Rect(x, y, width, 0.6F), 0.0F, MenuStyle.withAlpha(MenuStyle.BORDER, 0.65F));
    }

    private void fill(PhazeGraphics context, Rect bounds, float radius, int color) {
        rectangle.render(ShapeProperties.create(context.pose(), bounds.x, bounds.y, bounds.width, bounds.height)
                .round(radius).color(applyGlobalAlpha(color)).build());
    }

    private void surface(PhazeGraphics context, Rect bounds, int color, int outline, float radius) {
        rectangle.render(ShapeProperties.create(context.pose(), bounds.x, bounds.y, bounds.width, bounds.height)
                .round(radius).thickness(0.7F).outlineColor(applyGlobalAlpha(outline))
                .color(applyGlobalAlpha(color)).build());
    }

    private void text(PhazeGraphics context, MsdfFont font, String text, float size, float x, float y, int color) {
        MsdfRenderer.renderText(font, text, size, applyGlobalAlpha(color),
                context.pose().last().pose(), x, y, 0.0F);
    }

    private void label(PhazeGraphics context, String text, float size, Rect bounds, float x, int color) {
        text(context, MsdfFonts.medium(), text, size, x,
                MenuStyle.centerMsdfTextY(size, bounds.y, bounds.height), color);
    }

    private void rightText(PhazeGraphics context, String text, float size, float right, float y, int color) {
        text(context, MsdfFonts.medium(), text, size, right - MsdfFonts.medium().getWidth(text, size), y, color);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!open) return false;
        if (button != KeyCodes.MOUSE_BUTTON_LEFT) return true;
        Layout layout = layout();
        if (layout.close.contains(mouseX, mouseY)) {
            close();
            playButtonClickSound();
        } else if (layout.maxScroll > 0.0F && layout.scrollTrack().contains(mouseX, mouseY)) {
            draggingScrollbar = true;
            Rect thumb = layout.scrollThumb();
            scrollbarGrabOffset = thumb.contains(mouseX, mouseY) ? (float) mouseY - thumb.y : thumb.height / 2.0F;
            updateScrollbar(mouseY, layout);
        } else if (!layout.viewport.contains(mouseX, mouseY)) {
            return true;
        } else if (layout.hideRow.contains(mouseX, mouseY)) {
            focusedControl = 1;
            toggleHideElytra();
        } else if (layout.slider.contains(mouseX, mouseY)) {
            focusedControl = 2;
            draggingSlider = 0;
            updateSlider(mouseX, layout);
        } else {
            for (int i = 0; i < VISIBILITIES.length; i++) {
                if (layout.visibilityRect(i).contains(mouseX, mouseY)) {
                    focusedControl = 3 + i;
                    CosmeticsState.getInstance().setVisibility(VISIBILITIES[i]);
                    playButtonClickSound();
                    return true;
                }
            }
            for (int i = 0; i < EXTRA_SLIDER_COUNT; i++) {
                if (layout.extraSliderRect(i).contains(mouseX, mouseY)) {
                    focusedControl = 6 + i;
                    draggingSlider = i + 1;
                    updateSlider(mouseX, layout);
                    break;
                }
            }
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        if (!open) return false;
        if (button == KeyCodes.MOUSE_BUTTON_LEFT) {
            if (draggingScrollbar) updateScrollbar(mouseY, layout());
            else if (draggingSlider >= 0) updateSlider(mouseX, layout());
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (!open) return false;
        if (button == KeyCodes.MOUSE_BUTTON_LEFT) {
            draggingSlider = -1;
            draggingScrollbar = false;
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        if (!open) return false;
        Layout layout = layout();
        if (layout.panel.contains(mouseX, mouseY) && !draggingScrollbar && draggingSlider < 0) {
            scroll = Math.max(0.0D, Math.min(layout.maxScroll, scroll - amount * 24.0D));
        }
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!open) return false;
        if (keyCode == KeyCodes.KEY_ESCAPE) {
            close();
        } else if (keyCode == KeyCodes.KEY_TAB) {
            int direction = (modifiers & KeyCodes.MOD_SHIFT) == 0 ? 1 : -1;
            focusedControl = focusedControl < 0 ? (direction > 0 ? 0 : FOCUS_COUNT - 1)
                    : Math.floorMod(focusedControl + direction, FOCUS_COUNT);
            revealFocusedControl();
        } else if (keyCode == KeyCodes.KEY_PAGE_UP || keyCode == KeyCodes.KEY_PAGE_DOWN) {
            Layout layout = layout();
            scroll = Math.max(0.0D, Math.min(layout.maxScroll, scroll + layout.viewport.height * 0.8D
                    * (keyCode == KeyCodes.KEY_PAGE_UP ? -1.0D : 1.0D)));
        } else if (keyCode == KeyCodes.KEY_ENTER || keyCode == KeyCodes.KEY_KP_ENTER
                || keyCode == KeyCodes.KEY_SPACE) {
            if (focusedControl == 0) close();
            else if (focusedControl == 1) toggleHideElytra();
            else if (focusedControl >= 3 && focusedControl <= 5) {
                CosmeticsState.getInstance().setVisibility(VISIBILITIES[focusedControl - 3]);
            }
        } else if (keyCode == KeyCodes.KEY_LEFT || keyCode == KeyCodes.KEY_RIGHT
                || keyCode == KeyCodes.KEY_UP || keyCode == KeyCodes.KEY_DOWN
                || keyCode == KeyCodes.KEY_HOME || keyCode == KeyCodes.KEY_END) {
            adjustFocusedControl(keyCode);
            revealFocusedControl();
        }
        return true;
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        return open;
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        return open;
    }

    private void toggleHideElytra() {
        CosmeticsState state = CosmeticsState.getInstance();
        state.setHideElytra(!state.isHideElytra());
        playButtonClickSound();
    }

    private void adjustFocusedControl(int keyCode) {
        boolean home = keyCode == KeyCodes.KEY_HOME;
        boolean end = keyCode == KeyCodes.KEY_END;
        int direction = keyCode == KeyCodes.KEY_LEFT || keyCode == KeyCodes.KEY_UP ? -1 : 1;
        CosmeticsState state = CosmeticsState.getInstance();
        if (focusedControl == 2) {
            state.setWingMotion(home ? 0.0F : end ? 16.0F : state.getWingMotion() + direction * 0.5F);
        } else if (focusedControl >= 3 && focusedControl <= 5) {
            int index = home ? 0 : end ? 2 : Math.floorMod(focusedControl - 3 + direction, VISIBILITIES.length);
            focusedControl = 3 + index;
            state.setVisibility(VISIBILITIES[index]);
        } else if (focusedControl >= 6) {
            int index = focusedControl - 6;
            extraSliderValues[index] = home ? 0.0F : end ? 1.0F
                    : Math.max(0.0F, Math.min(1.0F, extraSliderValues[index] + direction * 0.05F));
        }
    }

    private void updateSlider(double mouseX, Layout layout) {
        Rect bounds = draggingSlider == 0 ? layout.slider : layout.extraSliderRect(draggingSlider - 1);
        float progress = (float) Math.max(0.0D, Math.min(1.0D, (mouseX - bounds.x) / bounds.width));
        if (draggingSlider == 0) CosmeticsState.getInstance().setWingMotion(Math.round(progress * 32.0F) / 2.0F);
        else extraSliderValues[draggingSlider - 1] = Math.round(progress * 100.0F) / 100.0F;
    }

    private void updateScrollbar(double mouseY, Layout layout) {
        Rect track = layout.scrollTrack();
        float travel = track.height - layout.scrollThumb().height;
        if (travel > 0.0F) scroll = Math.max(0.0D, Math.min(layout.maxScroll,
                (mouseY - track.y - scrollbarGrabOffset) / travel * layout.maxScroll));
    }

    private void revealFocusedControl() {
        if (focusedControl <= 0) return;
        Layout layout = layout();
        Rect control = focusedControl == 1 ? layout.hideRow : focusedControl == 2 ? layout.motionRow
                : focusedControl <= 5 ? layout.visibilityRect(focusedControl - 3)
                : layout.extraRowRect(focusedControl - 6);
        if (control.y < layout.viewport.y) scroll -= layout.viewport.y - control.y;
        else if (control.bottom() > layout.viewport.bottom()) scroll += control.bottom() - layout.viewport.bottom();
        scroll = Math.max(0.0D, Math.min(layout.maxScroll, scroll));
    }

    private static String tr(String english, String russian) {
        return Lang.RU.equals(Lang.getActive()) ? russian : english;
    }

    private static String visibilityLabel(int index) {
        return switch (index) {
            case 0 -> tr("Everyone", "Все");
            case 1 -> tr("Mine", "Моя");
            default -> tr("Friends", "Друзья");
        };
    }

    private static String extraLabel(int index) {
        return tr("Parameter ", "Параметр ") + (index + 1);
    }

    /** Geometry is shared by rendering, pointer handling and client tests. */
    public Layout layout() {
        Rect panel = new Rect(x, y, Math.max(1.0F, width), Math.max(1.0F, height));
        Rect header = new Rect(x + 1.0F, y + 1.0F, panel.width - 2.0F, 32.0F);
        Rect close = new Rect(panel.right() - 28.0F, y + 6.0F, 20.0F, 20.0F);
        Rect sidebar = new Rect(x + 8.0F, y + 40.0F, panel.width * 0.25F - 12.0F,
                Math.max(1.0F, panel.height - 48.0F));
        float contentX = sidebar.right() + 16.0F;
        Rect viewport = new Rect(contentX, y + 42.0F, Math.max(1.0F, panel.right() - 14.0F - contentX),
                Math.max(1.0F, panel.height - 54.0F));
        float maxScroll = Math.max(0.0F, CONTENT_HEIGHT - viewport.height);
        scroll = Math.max(0.0D, Math.min(maxScroll, scroll));
        float top = viewport.y - (float) scroll;
        float contentWidth = viewport.width;
        Rect hideRow = new Rect(contentX, top, contentWidth, 24.0F);
        Rect toggle = new Rect(hideRow.right() - 26.0F, top + 7.0F,
                CheckComponent.getToggleWidth(), CheckComponent.getToggleHeight());
        Rect motionRow = new Rect(contentX, top + 28.0F, contentWidth, 30.0F);
        Rect slider = new Rect(contentX + 8.0F, motionRow.y + 17.0F, contentWidth - 16.0F, 10.0F);
        Rect visibilityRow = new Rect(contentX, top + 64.0F, contentWidth, 72.0F);
        Rect extras = new Rect(contentX, top + 168.0F, contentWidth, 108.0F);
        return new Layout(panel, header, sidebar, close, hideRow, toggle, motionRow, slider, visibilityRow,
                extras, 1.0F, viewport, maxScroll, (float) scroll);
    }

    public record Rect(float x, float y, float width, float height) {
        public float right() { return x + width; }
        public float bottom() { return y + height; }
        public float centerX() { return x + width / 2.0F; }
        public float centerY() { return y + height / 2.0F; }
        public boolean contains(double mouseX, double mouseY) {
            return width > 0.0F && height > 0.0F && mouseX >= x && mouseX <= right()
                    && mouseY >= y && mouseY <= bottom();
        }
    }

    public record Layout(Rect panel, Rect header, Rect sidebar, Rect close, Rect hideRow, Rect toggle,
                         Rect motionRow, Rect slider, Rect visibilityRow, Rect extras, float scale,
                         Rect viewport, float maxScroll, float scrollOffset) {
        public Rect visibilityRect(int index) {
            if (index < 0 || index >= VISIBILITIES.length) throw new IndexOutOfBoundsException(index);
            return new Rect(visibilityRow.x, visibilityRow.y + 18.0F + index * 18.0F,
                    visibilityRow.width, 18.0F);
        }

        public Rect extraRowRect(int index) {
            if (index < 0 || index >= EXTRA_SLIDER_COUNT) throw new IndexOutOfBoundsException(index);
            return new Rect(extras.x, extras.y + index * 28.0F, extras.width, 24.0F);
        }

        public Rect extraSliderRect(int index) {
            Rect row = extraRowRect(index);
            float sliderWidth = row.width * 0.48F;
            return new Rect(row.right() - sliderWidth - 8.0F, row.y + 6.0F, sliderWidth, 12.0F);
        }

        public Rect scrollTrack() {
            return new Rect(viewport.right() + 4.0F, viewport.y, 3.0F, viewport.height);
        }

        public Rect scrollThumb() {
            Rect track = scrollTrack();
            float thumbHeight = Math.min(track.height, Math.max(20.0F, track.height * viewport.height / CONTENT_HEIGHT));
            float offset = maxScroll > 0.0F ? scrollOffset / maxScroll * (track.height - thumbHeight) : 0.0F;
            return new Rect(track.x, track.y + offset, track.width, thumbHeight);
        }
    }
}
