package vorga.phazeclient.implement.features.modules.graphics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import net.minecraft.client.renderer.state.gui.ColoredRectangleRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.network.chat.Component;
import vorga.phazeclient.base.util.PhazeBadgeUtil;
import org.joml.Matrix3x2f;

public final class TabSmoothScrollClientTest {
    private TabSmoothScrollClientTest() {}

    public static void run(Minecraft mc) {
        check(mc.isSameThread() && mc.level != null && mc.player != null, "Requires client thread in world");
        for (boolean code : new boolean[]{false, true}) {
            var badge = PhazeBadgeUtil.withWorldBadge(Component.empty(), code);
            check(mc.font.width(badge) == 8, "Missing world badge glyph, code=" + code + " width=" + mc.font.width(badge));
        }
        Animations a = Animations.getInstance();
        boolean fade = a.tabFade.isValue();
        boolean enabled = a.isEnabled(), tab = a.tabSlide.isValue(), smooth = a.listSmoothScroll.isValue();
        String style = a.tabAnimationType.getSelected(), open = a.tabInterpolationOpen.getSelected();
        float lines = a.listLinesPerScroll.getValue(), speed = a.listSpeed.getValue();
        try {
            a.setStateSilent(true);
            checkChat(mc, a);
            a.tabSlide.setValue(true);
            a.tabInterpolationOpen.setSelected("Default");
            for (String mode : new String[]{"Slide", "Scale", "Slide+Scale"}) {
                a.tabAnimationType.setSelected(mode);
                a.snapTabClosed();
                a.tickTabSlide(true);
                float progress = a.currentTabProgress();
                a.tabFade.setValue(true);
                float alpha = a.currentTabAlpha();
                check(alpha > 0 && alpha < 1, mode + " alpha " + alpha);
                a.tabFade.setValue(false);
                check(mode.equals("Slide") ? a.currentTabAlpha() == alpha : a.currentTabAlpha() > alpha, mode + " fade toggle");
                a.tabFade.setValue(true);
                check(progress > 0 && progress < 1, mode + " opening");
                GuiRenderState state = new GuiRenderState();
                GuiGraphicsExtractor g = new GuiGraphicsExtractor(mc, state, 0, 0);
                Matrix3x2f before = new Matrix3x2f(g.pose());
                new PlayerTabOverlay(mc, mc.gui.hud).extractRenderState(g, g.guiWidth(), mc.level.getScoreboard(), null);
                check(before.equals(g.pose(), 0.0001f), mode + " leaked transform");
                boolean[] found = {false, false};
                state.forEachElement(element -> {
                    if (element instanceof BlitRenderState icon && icon.x1() - icon.x0() == 8 && icon.u1() - icon.u0() == 1f) {
                        float scale = mode.equals("Slide") ? 1 : progress;
                        found[1] |= Math.abs(icon.pose().m00() - scale) < 0.001f
                                && (icon.color() >>> 24) == Math.round(255 * alpha);
                    }
                    if (element instanceof ColoredRectangleRenderState rect) {
                        check((rect.col1() >>> 24) <= Math.round(255 * alpha), mode + " background opacity " + (rect.col1() >>> 24));
                        found[0] |= mode.equals("Slide")
                                ? Math.abs(rect.pose().m21() - a.currentTabSlideOffset()) < 0.001f
                                : Math.abs(rect.pose().m00() - progress) < 0.001f;
                    }
                }, GuiRenderState.TraverseRange.ALL);
                check(found[0], mode + " missing TAB transform");
                check(found[1], mode + " missing scaled and faded badge");
                a.tickTabSlide(true);
                a.tickTabSlide(false);
                check(a.isTabSlideRendering(false), mode + " skipped closing");
            }
            a.listSmoothScroll.setValue(true);
            a.listLinesPerScroll.setValue(3);
            a.listSpeed.setValue(5);
            Rows rows = new Rows(mc);
            int start = rows.children().getFirst().getY();
            rows.mouseScrolled(10, 10, 0, -1);
            rows.mouseScrolled(10, 10, 0, -1);
            check(rows.scrollAmount() == 0, "Wheel jumped to target");
            rows.extractWidgetRenderState(new GuiGraphicsExtractor(mc, new GuiRenderState(), 0, 0), 0, 0, 0);
            double expected = 120 * (1 - Math.pow(a.smoothnessForSpeed(5), 1.0 / 60));
            check(Math.abs(rows.scrollAmount() - expected) < 0.01, "Wheel accumulation or decay");
            check(start - rows.children().getFirst().getY() == (int) rows.scrollAmount(), "Stale row coordinates");
            a.listSmoothScroll.setValue(false);
            rows.setScrollAmount(0);
            rows.mouseScrolled(10, 10, 0, -1);
            check(rows.scrollAmount() == 60, "Immediate wheel multiplier");
            a.setStateSilent(false);
            rows.mouseScrolled(10, 10, 0, -1);
            check(rows.scrollAmount() == 80, "Vanilla wheel delta");
        } finally {
            a.tabFade.setValue(fade);
            a.snapTabClosed();
            a.tabSlide.setValue(tab);
            a.tabAnimationType.setSelected(style);
            a.tabInterpolationOpen.setSelected(open);
            a.listSmoothScroll.setValue(smooth);
            a.listLinesPerScroll.setValue(lines);
            a.listSpeed.setValue(speed);
            a.setStateSilent(enabled);
        }
    }

    private static void checkChat(Minecraft mc, Animations a) {
        boolean enabled = a.isState();
        try {
            var color = GuiTextRenderState.class.getDeclaredField("color");
            color.setAccessible(true);
            for (var mode : new ChatComponent.DisplayMode[]{ChatComponent.DisplayMode.BACKGROUND, ChatComponent.DisplayMode.FOREGROUND}) {
                int[] opacity = new int[2];
                for (int i = 0; i < opacity.length; i++) {
                    a.setStateSilent(i == 1);
                    var chat = new ChatComponent(mc);
                    chat.addClientSystemMessage(Component.literal("First frame"));
                    var state = new GuiRenderState();
                    chat.extractRenderState(new GuiGraphicsExtractor(mc, state, 0, 0), mc.font, mc.gui.hud.getGuiTicks(), 0, 0, mode, false);
                    var texts = new java.util.ArrayList<GuiTextRenderState>();
                    state.forEachText(texts::add);
                    opacity[i] = texts.isEmpty() ? 0 : color.getInt(texts.getFirst()) >>> 24;
                }
                check(opacity[0] > 0 && opacity[0] == opacity[1], mode + " first frame " + java.util.Arrays.toString(opacity));
                System.out.println(mode + " first frame opacity off/on " + java.util.Arrays.toString(opacity));
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        } finally {
            a.setStateSilent(enabled);
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static final class Rows extends ObjectSelectionList<Row> {
        Rows(Minecraft mc) {
            super(mc, 300, 100, 0, 20);
            for (int i = 0; i < 30; i++) addEntry(new Row());
        }
        @Override protected double scrollRate() { return 20; }
    }

    private static final class Row extends ObjectSelectionList.Entry<Row> {
        @Override public Component getNarration() { return Component.empty(); }
        @Override public void extractContent(GuiGraphicsExtractor g, int x, int y, boolean hovered, float delta) {}
    }
}
