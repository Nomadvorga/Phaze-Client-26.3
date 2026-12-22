package vorga.phazeclient.implement.features.modules.other;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.ModuleCategory;
import vorga.phazeclient.api.feature.module.setting.implement.SectionSetting;
import vorga.phazeclient.api.feature.module.setting.implement.TextSetting;

public final class NickHider extends Module {
    private static final NickHider INSTANCE = new NickHider();

    public final SectionSetting generalSection = new SectionSetting("General");
    public final TextSetting replacement = new TextSetting(
            "Replacement",
            "Text shown in place of your username"
    ).setText("Phaze").setMax(16);

    private NickHider() {
        super("nick_hider", "Nick Hider", ModuleCategory.UTILITIES);
        replacement.setFullWidth(true);
        setup(generalSection, replacement);
    }

    public static NickHider getInstance() {
        return INSTANCE;
    }

    @Override
    public String getDescription() {
        return "Replaces your own username in chat with a custom string";
    }

    @Override
    public String getIcon() {
        return "nick_hider.png";
    }

    @Override
    public float getIconSize() {
        return 21.0F;
    }

    private static String selfName() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getUser() == null) {
            return null;
        }
        String name = mc.getUser().getName();
        return (name == null || name.isEmpty()) ? null : name;
    }

    public Component rewrite(Component original) {
        if (!isEnabled() || original == null) {
            return original;
        }
        String name = selfName();
        if (name == null) {
            return original;
        }
        String full = original.getString();
        if (!full.contains(name)) {
            return original;
        }
        java.util.List<Integer> matches = findExactMatches(full, name);
        if (matches.isEmpty()) {
            return original;
        }

        String repl = replacement.getText();
        if (repl == null) {
            repl = "";
        }
        final String replFinal = repl;
        final int nameLen = name.length();
        final java.util.HashSet<Integer> matchStarts = new java.util.HashSet<>(matches);
        MutableComponent rebuilt = Component.empty();
        final int[] globalPos = new int[] { 0 };
        final int[] skipRemaining = new int[] { 0 };
        original.visit((style, fragment) -> {
            if (fragment == null || fragment.isEmpty()) {
                return java.util.Optional.empty();
            }
            StringBuilder out = new StringBuilder(fragment.length());
            for (int i = 0; i < fragment.length(); i++) {
                int pos = globalPos[0];
                if (skipRemaining[0] > 0) {
                    skipRemaining[0]--;
                    globalPos[0]++;
                    continue;
                }
                if (matchStarts.contains(pos)) {
                    out.append(replFinal);
                    skipRemaining[0] = nameLen - 1;
                    globalPos[0]++;
                    continue;
                }
                out.append(fragment.charAt(i));
                globalPos[0]++;
            }
            rebuilt.append(Component.literal(out.toString()).setStyle(style));
            return java.util.Optional.empty();
        }, original.getStyle());
        return rebuilt;
    }

    private static java.util.List<Integer> findExactMatches(String text, String name) {
        java.util.ArrayList<Integer> out = new java.util.ArrayList<>();
        int from = 0;
        int len = name.length();
        while (true) {
            int idx = text.indexOf(name, from);
            if (idx < 0) {
                return out;
            }
            int end = idx + len;
            if (isNameBoundary(text, idx - 1) && isNameBoundary(text, end)) {
                out.add(idx);
            }
            from = end;
        }
    }

    private static boolean isNameBoundary(String s, int index) {
        if (index < 0 || index >= s.length()) {
            return true;
        }
        char c = s.charAt(index);
        return !(c == '_' || Character.isLetterOrDigit(c));
    }
}
