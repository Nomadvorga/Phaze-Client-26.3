package vorga.phazeclient.implement.menu.components.implement.other;

import vorga.phazeclient.base.util.input.KeyCodes;
import vorga.phazeclient.implement.menu.TextInput;

import java.util.function.Consumer;
import java.util.function.Supplier;

/** Dispatches keystrokes once the view has routed focus to the composer. */
final class MessengerInput {
    private final MessageComposer composer;
    private final MessengerMentions mentions;
    private final Runnable submit;
    private final Supplier<String> paste;
    private final Consumer<String> copy;

    MessengerInput(MessageComposer composer, MessengerMentions mentions, Runnable submit,
                   Supplier<String> paste, Consumer<String> copy) {
        this.composer = composer;
        this.mentions = mentions;
        this.submit = submit;
        this.paste = paste;
        this.copy = copy;
    }

    boolean keyPressed(int keyCode, int modifiers) {
        boolean enter = keyCode == KeyCodes.KEY_ENTER || keyCode == KeyCodes.KEY_KP_ENTER;
        if (mentions.size() > 0) {
            if (keyCode == KeyCodes.KEY_UP || keyCode == KeyCodes.KEY_DOWN) {
                mentions.select(mentions.index() + (keyCode == KeyCodes.KEY_UP ? -1 : 1));
                return true;
            }
            if (keyCode == KeyCodes.KEY_TAB || enter) {
                mentions.apply(composer, mentions.index());
                return true;
            }
        }
        boolean control = (modifiers & KeyCodes.MOD_CONTROL) != 0;
        boolean extend = (modifiers & KeyCodes.MOD_SHIFT) != 0;
        switch (keyCode) {
            case KeyCodes.KEY_ENTER, KeyCodes.KEY_KP_ENTER -> submit.run();
            case KeyCodes.KEY_BACKSPACE -> composer.delete(true);
            case KeyCodes.KEY_DELETE -> composer.delete(false);
            case KeyCodes.KEY_LEFT -> composer.moveBy(-1, extend);
            case KeyCodes.KEY_RIGHT -> composer.moveBy(1, extend);
            case KeyCodes.KEY_HOME -> composer.moveTo(0, extend);
            case KeyCodes.KEY_END -> composer.moveTo(composer.text().length(), extend);
            default -> { return control && shortcut(keyCode); }
        }
        return true;
    }

    private boolean shortcut(int keyCode) {
        switch (keyCode) {
            case KeyCodes.KEY_A -> composer.selectAll();
            case KeyCodes.KEY_C -> {
                if (composer.hasSelection()) copy.accept(composer.selectedText());
            }
            case KeyCodes.KEY_X -> {
                if (!composer.pending() && composer.hasSelection()) {
                    copy.accept(composer.selectedText());
                    composer.delete(true);
                }
            }
            case KeyCodes.KEY_V -> {
                if (!composer.pending()) composer.replaceSelection(paste.get());
            }
            default -> { return false; }
        }
        return true;
    }

    boolean charTyped(int chr) {
        if (composer.pending() || !TextInput.printable(chr)) return false;
        composer.replaceSelection(Character.toString(chr));
        return true;
    }
}
