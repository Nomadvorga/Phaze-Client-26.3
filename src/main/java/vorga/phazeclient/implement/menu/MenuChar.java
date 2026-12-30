package vorga.phazeclient.implement.menu;

public record MenuChar(int codepoint, int modifiers) {
    public boolean isValidChar() { return TextInput.printable(codepoint); }
    public String asString() { return Character.isValidCodePoint(codepoint) ? new String(Character.toChars(codepoint)) : ""; }
}
