package vorga.phazeclient.implement.menu.components.implement.settings;

import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import vorga.phazeclient.api.feature.module.setting.BraceCompletion;
import vorga.phazeclient.base.util.input.KeyCodes;
import vorga.phazeclient.api.feature.module.setting.implement.TextSetting;
import vorga.phazeclient.api.system.font.FontRenderer;
import vorga.phazeclient.implement.menu.font.GuiFonts;
import vorga.phazeclient.api.system.shape.ShapeProperties;
import vorga.phazeclient.base.util.math.MathUtil;
import vorga.phazeclient.base.util.render.ScissorManager;
import vorga.phazeclient.core.Main;
import vorga.phazeclient.implement.menu.MenuStyle;

import static vorga.phazeclient.api.system.font.Fonts.Type.INTER_BOLD;

import com.mojang.blaze3d.vertex.PoseStack;

@FieldDefaults(level = AccessLevel.PRIVATE)
public class TextComponent extends AbstractSettingComponent {
    /** Globally-incrementing activation counter. Each click on a
     *  TextComponent bumps {@link #ACTIVE_TEXT_COMPONENT_ID} and
     *  records the new value into {@link #myActivationId}. The
     *  render path then drops focus when our id no longer matches
     *  the latest, which gives the "only one input typing at a time"
     *  contract without an explicit sibling list. */
    static int ACTIVE_TEXT_COMPONENT_ID = 0;
    int myActivationId = -1;

    boolean typing;
    final TextSetting setting;
    float rectX, rectY, rectWidth, rectHeight;
    boolean dragging;
    int cursorPosition = 0;
    int selectionStart = -1;
    int selectionEnd = -1;
    long lastClickTime = 0;
    float xOffset = 0;
    String text = "";
    final BraceCompletion completion = new BraceCompletion();

    public TextComponent(TextSetting setting) {
        super(setting);
        this.setting = setting;
        this.text = setting.getText() != null ? setting.getText() : "";
        this.cursorPosition = text.length();
    }

    @Override
    public void render(PhazeGraphics context, int mouseX, int mouseY, float delta) {
        updateVisibilityAnimation();

        // Drop focus if a different TextComponent has been clicked
        // since we last claimed focus. Single global counter, so
        // the most recently clicked input is always the one whose
        // myActivationId == ACTIVE_TEXT_COMPONENT_ID.
        if (typing && !isTyping()) clearFocus();
        if (!typing && (setting.isNameOverride() || !setting.getTabCompletions().isEmpty())) {
            String stored = setting.getText() == null ? "" : setting.getText();
            if (!stored.equals(text)) {
                text = stored;
                cursorPosition = Math.min(cursorPosition, text.length());
                clearSelection();
                completion.reset();
            }
        }

        var labelFont = GuiFonts.getSize(14, INTER_BOLD);

        boolean isModified = setting.isModified();
        float textOffset = animatedTextOffset(isModified);

        PoseStack matrix = context.pose();
        var font = GuiFonts.getSize(12);

        height = ROW_HEIGHT;
        float hoverProgress = animatedCardHover(MathUtil.isHovered(mouseX, mouseY, x, y, width, height));

        renderSettingCard(context, typing ? 1.0f : 0.0f, hoverProgress);

        this.rectWidth = setting.isNameOverride() ? Math.clamp(width * 0.35F, 53F, 108F) : 53F;
        this.rectX = x + width - rectWidth - 8.5F;
        this.rectY = y + height / 2 - 6.0F;
        this.rectHeight = 12.0F;

        rectangle.render(ShapeProperties.create(matrix, rectX, rectY, rectWidth, rectHeight)
                .round(2).thickness(1.1F)
                .outlineColor(MenuStyle.withAlpha(typing ? MenuStyle.CHIP_ACTIVE : MenuStyle.BORDER, currentAlpha))
                .color(MenuStyle.withAlpha(MenuStyle.PANEL_CHIP, currentAlpha))
                .build());

        resetIcon.position(x, y, height).alpha(currentAlpha).modified(isModified).render(matrix);

        float textX = x + 10 + textOffset;
        String labelText = label.singleLine(setting.getLocalizedName());
        label.render(context.pose(), labelFont, labelText, textX, centeredTextY(labelFont, labelText),
                rectX - 8.0F, y, height, primaryText());
        updateLabelHover(mouseX, mouseY);

        // Drag-to-move-cursor: ONLY the component that was clicked
        // first holds the {@link #dragging} flag (set inside
        // mouseClicked + mouseDragged). Other components reset their
        // own flag to false in mouseDragged when they didn't
        // actually receive the press, so a single drag gesture only
        // ever updates one input's cursor. Mouse-released clears
        // the flag.
        if (dragging && mouseX != INACTIVE_MOUSE) {
            cursorPosition = getCursorIndexAt(mouseX);
            if (selectionStart == -1) selectionStart = cursorPosition;
            selectionEnd = cursorPosition;
        }

        boolean previewName = setting.isNameOverride() && !typing;
        if (previewName) xOffset = 0;
        else updateXOffset(font, cursorPosition);

        String displayText = text.isEmpty() ? (setting.getText() == null ? "" : setting.getText()) : text;
        if (previewName && !displayText.isEmpty()) {
            displayText = Character.toUpperCase(displayText.charAt(0)) + displayText.substring(1);
        }
        float inputTextY = centeredTextY(font, displayText.isEmpty() ? "I" : displayText, rectY, rectHeight);
        float cursorTop = inputTextY - 2.5F;
        float cursorHeight = Math.max(7.0F, renderedTextHeight(font, "I"));

        // Scissor-clip everything we draw inside the input box so
        // text + cursor + selection never bleed outside the rect
        // when the cursor walks past the right edge. Use the
        // stack-based {@link ScissorManager} (push/pop) instead of
        // {@code DrawContext.enableScissor} - the DrawContext API
        // calls {@code RenderSystem.disableScissor()} on disable
        // which would clobber the parent panel's clip and let
        // sibling rows render past the panel boundary. Stack
        // intersection guarantees the input box never escapes the
        // already-clipped panel band.
        ScissorManager scissorManager = Main.getInstance().getScissorManager();
        scissorManager.push(matrix.last().pose(),
                rectX + 1, rectY + 1, rectWidth - 2, rectHeight - 2);

        if (typing && selectionStart != -1 && selectionEnd != -1 && selectionStart != selectionEnd) {
            int start = Math.max(0, Math.min(getStartOfSelection(), text.length()));
            int end = Math.max(0, Math.min(getEndOfSelection(), text.length()));
            if (start < end) {
                var selection = MenuStyle.selection(font.msdfFont(), font.msdfSize(), text, start, end);

                // Center the highlight on the rect itself; using
                // the baseline-shifted {@code cursorTop} pinned the
                // band low because baselines aren't symmetric in
                // the rect's line box.
                float selSelH = Math.max(8.0F, cursorHeight + 2.0F);
                float selSelY = rectY + (rectHeight - selSelH) * 0.5F;
                rectangle.render(ShapeProperties.create(matrix, rectX + 3 - xOffset + selection.x(), selSelY, selection.width(), selSelH)
                        .color(MenuStyle.withAlpha(MenuStyle.CHIP_ACTIVE, currentAlpha))
                        .build());
            }
        }

        font.drawString(context.pose(), typing ? text : displayText, rectX + 3 - xOffset, inputTextY,
                MenuStyle.withAlpha(typing ? MenuStyle.TEXT_PRIMARY : MenuStyle.TEXT_MUTED, currentAlpha));

        long currentTime = System.currentTimeMillis();
        boolean focused = typing && (currentTime % 1000 < 500);

        if (focused && (selectionStart == -1 || selectionStart == selectionEnd)) {
            float cursorX = font.getStringWidth(text.substring(0, cursorPosition));
            rectangle.render(ShapeProperties.create(matrix, rectX + 3 - xOffset + cursorX, cursorTop, 0.5F, cursorHeight)
                    .color(MenuStyle.withAlpha(0xFFFFFFFF, currentAlpha))
                    .build());
        }

        scissorManager.pop();
    }


    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        // Only continue drag if THIS component is the one whose
        // input rect originally received the mousedown. Without
        // this every visible TextComponent would treat every
        // dragged mouse motion as an in-progress text selection,
        // so dragging text in one input would also slide cursor
        // in every other input on the same module.
        if (!dragging) {
            return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
        }
        return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
    }

    
    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        completion.reset();
        if (button == 0 && resetIcon.isHovered(mouseX, mouseY)) {
            playButtonClickSound();
            setting.reset();
            text = setting.getText() != null ? setting.getText() : "";
            cursorPosition = text.length();
            clearSelection();
            xOffset = 0;
            return true;
        }

        boolean insideRect = MathUtil.isHovered(mouseX, mouseY, rectX, rectY, rectWidth, rectHeight);
        if (insideRect && button == 0) {
            playButtonClickSound();
            // Tell every OTHER text component to drop focus before
            // we claim it. Otherwise a fresh click on input B while
            // input A is still {@code typing} leaves both flagged
            // typing=true and char input goes into both at once.
            // Implemented as a static notification because
            // AbstractSettingComponent doesn't expose a sibling-
            // iteration API.
            ACTIVE_TEXT_COMPONENT_ID++;
            myActivationId = ACTIVE_TEXT_COMPONENT_ID;
            typing = true;
            long currentTime = System.currentTimeMillis();
            if (currentTime - lastClickTime < 250) {
                selectionStart = 0;
                selectionEnd = text.length();
            } else {
                dragging = true;
                lastClickTime = currentTime;
                cursorPosition = getCursorIndexAt(mouseX);
                selectionStart = cursorPosition;
                selectionEnd = cursorPosition;
            }
            return true;
        } else {
            // Click landed outside our input rect. Drop focus AND
            // any selection so the next char-typed event doesn't
            // hit a stale typing=true.
            clearFocus();
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean isHover(double mouseX, double mouseY) {
        if (!setting.isVisible()) {
            return false;
        }
        if (MathUtil.isHovered(mouseX, mouseY, rectX, rectY, rectWidth, rectHeight)) {
            return true;
        }
        return MathUtil.isHovered(mouseX, mouseY, x + 9, y + 6, width - rectWidth - 18, height - 12);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        dragging = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        if (isTyping() && !Character.isISOControl(chr) && (text.length() < setting.getMax() || hasSelection())) {
            completion.reset();
            replaceText(hasSelection() ? getStartOfSelection() : cursorPosition,
                    hasSelection() ? getEndOfSelection() : cursorPosition, String.valueOf(chr));
            if (!setting.getTabCompletions().isEmpty()) return true;
        }
        return super.charTyped(chr, modifiers);
    }

    
    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (isTyping()) {
            if (keyCode == KeyCodes.KEY_TAB && !hasSelection()
                    && (modifiers & (KeyCodes.MOD_CONTROL | KeyCodes.MOD_ALT | KeyCodes.MOD_SUPER)) == 0) {
                BraceCompletion.Result result = completion.complete(text, cursorPosition,
                        (modifiers & KeyCodes.MOD_SHIFT) != 0, setting.getTabCompletions(), setting.getMax());
                if (result != null) {
                    text = result.text();
                    cursorPosition = result.cursor();
                    clearSelection();
                    persistCompletionText();
                    return true;
                }
            } else if (keyCode != KeyCodes.KEY_LEFT_SHIFT && keyCode != KeyCodes.KEY_RIGHT_SHIFT) {
                completion.reset();
            }
            if (keyCode == KeyCodes.KEY_ESCAPE && !setting.getTabCompletions().isEmpty()) {
                clearFocus();
                return true;
            }
            if (KeyCodes.hasControlDown()) switch (keyCode) {
                case KeyCodes.KEY_A -> selectAllText();
                case KeyCodes.KEY_V -> pasteFromClipboard();
                case KeyCodes.KEY_C -> copyToClipboard();
            }
            else switch (keyCode) {
                case KeyCodes.KEY_BACKSPACE, KeyCodes.KEY_ENTER -> handleTextModification(keyCode);
                case KeyCodes.KEY_LEFT, KeyCodes.KEY_RIGHT -> moveCursor(keyCode);
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }


    public boolean isTyping() {
        return typing && myActivationId == ACTIVE_TEXT_COMPONENT_ID && setting.isVisible();
    }

    public void clearFocus() {
        typing = false;
        dragging = false;
        lastClickTime = 0;
        clearSelection();
        completion.reset();
    }

    public void clearFocusIfOutside(double mouseX, double mouseY) {
        if (!MathUtil.isHovered(mouseX, mouseY, rectX, rectY, rectWidth, rectHeight)) clearFocus();
    }

    private void persistCompletionText() {
        if (!setting.getTabCompletions().isEmpty() && text.length() <= setting.getMax()
                && !text.equals(setting.getText())) setting.setText(text);
    }

    private void pasteFromClipboard() {
        String clipboardText = net.minecraft.client.Minecraft.getInstance().keyboardHandler.getClipboard();
        if (clipboardText != null) {
            replaceText(cursorPosition, cursorPosition, clipboardText);
        }
    }


    private void copyToClipboard() {
        if (hasSelection()) {
            net.minecraft.client.Minecraft.getInstance().keyboardHandler.setClipboard(getSelectedText());
        }
    }


    private void selectAllText() {
        selectionStart = 0;
        selectionEnd = text.length();
    }

    
    private void handleTextModification(int keyCode) {
        if (keyCode == KeyCodes.KEY_BACKSPACE) {
            if (hasSelection()) {
                replaceText(getStartOfSelection(), getEndOfSelection(), "");
            } else if (cursorPosition > 0) {
                replaceText(cursorPosition - 1, cursorPosition, "");
            }
        } else if (keyCode == KeyCodes.KEY_ENTER) {
            if (text.length() >= setting.getMin() && text.length() <= setting.getMax()) {
                setting.setText(text);
                clearFocus();
            }
        }
    }

    
    private void moveCursor(int keyCode) {
        if (keyCode == KeyCodes.KEY_LEFT && cursorPosition > 0) {
            cursorPosition--;
        } else if (keyCode == KeyCodes.KEY_RIGHT && cursorPosition < text.length()) {
            cursorPosition++;
        }
        updateSelectionAfterCursorMove();
    }

    
    private void updateSelectionAfterCursorMove() {
        if (KeyCodes.hasShiftDown()) {
            if (selectionStart == -1) selectionStart = cursorPosition;
            selectionEnd = cursorPosition;
        } else {
            clearSelection();
        }
    }

    
    private void replaceText(int start, int end, String replacement) {
        if (start < 0) start = 0;
        if (end > text.length()) end = text.length();
        if (start > end) start = end;

        text = text.substring(0, start) + replacement + text.substring(end);
        cursorPosition = start + replacement.length();
        clearSelection();
        persistCompletionText();
    }

    
    private boolean hasSelection() {
        return selectionStart != -1 && selectionEnd != -1 && selectionStart != selectionEnd;
    }


    private String getSelectedText() {
        return text.substring(getStartOfSelection(), getEndOfSelection());
    }


    private int getStartOfSelection() {
        return Math.min(selectionStart, selectionEnd);
    }


    private int getEndOfSelection() {
        return Math.max(selectionStart, selectionEnd);
    }


    private void clearSelection() {
        selectionStart = -1;
        selectionEnd = -1;
    }

    
    private int getCursorIndexAt(double mouseX) {
        FontRenderer font = GuiFonts.getSize(12, INTER_BOLD);
        float relativeX = (float) mouseX - rectX - 3 + xOffset;
        int position = 0;
        while (position < text.length()) {
            float textWidth = font.getStringWidth(text.substring(0, position + 1));
            if (textWidth > relativeX) {
                break;
            }
            position++;
        }
        return position;
    }

    
    private void updateXOffset(FontRenderer font, int cursorPosition) {
        xOffset = Math.min(xOffset, Math.max(0, font.getStringWidth(text) - (rectWidth - 7)));
        float cursorX = font.getStringWidth(text.substring(0, cursorPosition));
        if (cursorX < xOffset) {
            xOffset = cursorX;
        } else if (cursorX - xOffset > rectWidth - 7) {
            xOffset = cursorX - (rectWidth - 7);
        }
    }

}
