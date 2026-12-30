package vorga.phazeclient.implement.menu;
import com.mojang.blaze3d.platform.InputConstants;
import vorga.phazeclient.base.util.input.KeyCodes;
import java.util.ArrayList;
import java.util.List;
/** Exercises both legacy UTF-16 delivery and internal codepoint/modifier contracts. */
public final class MenuInputChecks {
 public static void main(String[] args) {
  var input = new MenuUnicodeInput(); var received = new ArrayList<Integer>();
  input.accept('A', cp -> received.add(cp));
  input.accept('\ud83d', cp -> received.add(cp));
  if (!received.equals(List.of(65))) throw new AssertionError("partial surrogate was delivered");
  input.accept('\udc09', cp -> received.add(cp));
  input.accept('\udc09', cp -> received.add(cp));
  input.accept('\ud83d', cp -> received.add(cp));
  input.accept('B', cp -> received.add(cp));
  if (!received.equals(List.of(65, 0x1f409, 66))) throw new AssertionError("Unicode delivery: " + received);
  var dragon = new MenuChar(0x1f409, 0);
  if (!dragon.isValidChar() || dragon.asString().codePointAt(0) != 0x1f409 || new MenuChar(0xd800, 0).isValidChar()
    || new MenuChar(10, 0).isValidChar()) throw new AssertionError("printable codepoints");
  if (!new MenuKey(65, 0, 2).hasCtrlOrCmd() || !new MenuKey(65, 0, 8).hasCtrlOrCmd()
    || new MenuKey(65, 0, 4).hasCtrlOrCmd() || !new MenuKey(65, 0, 1).hasShift()) throw new AssertionError("modifiers");
  String text = "A" + dragon.asString() + "B";
  if (TextInput.boundary(text, 2) != 1 || !TextInput.filter("\n" + text, 2).equals("A" + dragon.asString()))
    throw new AssertionError("UTF-16 cursor / codepoint limit");
  for (int modifiers = 0; modifiers < 64; modifiers++) {
   if (vorga.phazeclient.base.util.input.KeyCodes.fromModifiers(new MenuKey(65, 0, modifiers).nativeModifiers()) != modifiers)
    throw new AssertionError("native modifier roundtrip: " + modifiers);
  }
  for (int key : new int[]{32, 65, 90, 48, 57, 256, 257, 258, 259, 262, 263, 290, 313, 340, 347}) {
   if (vorga.phazeclient.base.util.input.KeyCodes.fromScancode(vorga.phazeclient.base.util.input.KeyCodes.toScancode(key)) != key)
    throw new AssertionError("native key roundtrip: " + key);
  }
  if (vorga.phazeclient.base.util.input.KeyCodes.toScancode(314) != 0)
   throw new AssertionError("SDL has no F25 scancode");
  if (KeyCodes.fromMouseButton(InputConstants.MOUSE_BUTTON_LEFT) != 0
    || KeyCodes.fromMouseButton(InputConstants.MOUSE_BUTTON_RIGHT) != 1
    || KeyCodes.fromMouseButton(InputConstants.MOUSE_BUTTON_MIDDLE) != 2)
   throw new AssertionError("native SDL mouse buttons preserve stable left/right/middle codes");
  for (int button = 0; button < 8; button++) {
   if (KeyCodes.fromMouseButton(KeyCodes.toMouseButton(button)) != button)
    throw new AssertionError("native mouse button roundtrip: " + button);
  }
  System.out.println("Menu input checks passed");
 }
}
