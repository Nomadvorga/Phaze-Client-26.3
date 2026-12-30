package vorga.phazeclient.base.util;

import vorga.phazeclient.api.system.logging.FailureNotice;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.ClientLanguage;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.locale.Language;
import net.minecraft.world.item.Rarity;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ClientItemNames {
    private static final Pattern ARGUMENT = Pattern.compile("%(?:(\\d+)\\$)?([A-Za-z%]|$)");
    private static volatile Dictionaries dictionaries;

    private ClientItemNames() { }

    public static synchronized void reload(ResourceManager manager) {
        dictionaries = new Dictionaries(
                ClientLanguage.loadFrom(manager, List.of("en_us"), false),
                ClientLanguage.loadFrom(manager, List.of("ru_ru"), false));
    }

    private static Dictionaries dictionaries() {
        Dictionaries current = dictionaries;
        if (current == null) {
            synchronized (ClientItemNames.class) {
                current = dictionaries;
                if (current == null) {
                    reload(Minecraft.getInstance().getResourceManager());
                    current = dictionaries;
                }
            }
        }
        return current;
    }

    public static Name capture(ItemStack stack) {
        return new Name(stack);
    }

    public static MutableComponent displayName(ItemStack stack) {
        return capture(stack).text();
    }

    public static final class Name {
        private final Item item;
        private final Component raw;
        private final Component formatted;
        private final boolean userNamed;
        private final Rarity rarity;

        private Name(ItemStack stack) {
            item = stack.getItem();
            raw = stack.getHoverName().copy();
            formatted = stack.getStyledHoverName().copy();
            userNamed = isUserNamed(stack);
            rarity = stack.getRarity();
        }

        public boolean matches(ItemStack stack) {
            return item == stack.getItem() && rarity == stack.getRarity()
                    && userNamed == isUserNamed(stack) && raw.equals(stack.getHoverName());
        }

        public boolean isOf(Item expected) {
            return item == expected;
        }

        public MutableComponent text() {
            if (userNamed) return formatted.copy();
            return localize(formatted, dictionaries(), Lang.RU.equals(Lang.getActive()));
        }
    }

    private static boolean isUserNamed(ItemStack stack) {
        return stack.getCustomName() != null || stack.hasNonDefault(DataComponents.ITEM_NAME);
    }

    private static MutableComponent localize(Component source, Dictionaries tables, boolean russian) {
        MutableComponent result;
        if (source.getContents() instanceof TranslatableContents translated) {
            String pattern = lookup(translated.getKey(), translated.getFallback(), tables, russian);
            result = format(pattern, translated.getArgs(), tables, russian);
        } else {
            result = source.plainCopy();
        }
        result.setStyle(source.getStyle());
        for (Component sibling : source.getSiblings()) {
            result.append(localize(sibling, tables, russian));
        }
        return result;
    }

    private static String lookup(String key, String fallback, Dictionaries tables, boolean russian) {
        Language selected = russian ? tables.russian : tables.english;
        if (selected.has(key)) return selected.getOrDefault(key);
        String armorFallback = Lang.t(key);
        if (!armorFallback.equals(key)) return armorFallback;
        if (tables.english.has(key)) return tables.english.getOrDefault(key);
        String builtIn = DefaultEnglish.VALUES.get(key);
        return builtIn != null ? builtIn : fallback != null ? fallback : key;
    }

    private static MutableComponent format(String pattern, Object[] args, Dictionaries tables, boolean russian) {
        MutableComponent result = Component.empty();
        Matcher matcher = ARGUMENT.matcher(pattern);
        int cursor = 0;
        int nextArgument = 0;
        while (matcher.find()) {
            if (matcher.start() > cursor) result.append(Component.literal(pattern.substring(cursor, matcher.start())));
            String type = matcher.group(2);
            if ("%".equals(type) && matcher.group(1) == null) {
                result.append(Component.literal("%"));
            } else if ("s".equals(type)) {
                int index;
                try {
                    index = matcher.group(1) == null ? nextArgument++ : Integer.parseInt(matcher.group(1)) - 1;
                } catch (NumberFormatException invalid) {
                    return Component.literal(pattern);
                }
                if (index < 0 || index >= args.length) return Component.literal(pattern);
                Object argument = args[index];
                result.append(argument instanceof Component text
                        ? localize(text, tables, russian) : Component.literal(String.valueOf(argument)));
            } else {
                return Component.literal(pattern);
            }
            cursor = matcher.end();
        }
        if (cursor < pattern.length()) result.append(Component.literal(pattern.substring(cursor)));
        return result;
    }

    private record Dictionaries(Language english, Language russian) { }

    private static final class DefaultEnglish {
        private static final Map<String, String> VALUES = load();

        private static Map<String, String> load() {
            Map<String, String> values = new HashMap<>();
            try (InputStream input = Language.class.getResourceAsStream("/assets/minecraft/lang/en_us.json")) {
                if (input != null) Language.loadFromJson(input, values::put);
            } catch (IOException | com.google.gson.JsonParseException failure) {
                FailureNotice.ITEM_LANGUAGE.warnOnce(failure);
                return Map.of();
            }
            return Map.copyOf(values);
        }
    }
}
