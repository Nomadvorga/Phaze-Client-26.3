package vorga.phazeclient.implement.menu;

import java.util.function.IntPredicate;

/** Legacy screens receive UTF-16 units; components own complete Unicode code points. */
final class MenuUnicodeInput {
    private char high;
    boolean accept(char unit, IntPredicate input) {
        if (Character.isHighSurrogate(unit)) { high = unit; return true; }
        char previous = high;
        high = 0;
        if (Character.isLowSurrogate(unit)) return previous != 0 && input.test(Character.toCodePoint(previous, unit));
        return input.test(unit);
    }
}
