package vorga.phazeclient.base.util;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.ClientLanguage;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.locale.Language;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ItemNameLocalization {
    private static final Pattern ARG_FORMAT = Pattern.compile("%(?:(\\d+)\\$)?([A-Za-z%]|$)");
    private static volatile LocaleCache english;
    private static volatile LocaleCache russian;

    private ItemNameLocalization() {
    }

    static Component getName(ItemStack stack, boolean useRussian) {
        if (stack == null) return Component.empty();

        Component name = stack.getStyledHoverName();
        if (stack.getCustomName() != null || stack.hasNonDefault(DataComponents.ITEM_NAME)) {
            return name;
        }

        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getResourceManager() == null) return name;
        return localize(name, translations(client.getResourceManager(), useRussian));
    }

    private static Language translations(ResourceManager resources, boolean useRussian) {
        Language generation = Language.getInstance();
        LocaleCache cached = useRussian ? russian : english;
        if (cached != null && cached.matches(resources, generation)) return cached.translations();

        synchronized (ItemNameLocalization.class) {
            cached = useRussian ? russian : english;
            if (cached == null || !cached.matches(resources, generation)) {
                ClientLanguage storage = ClientLanguage.loadFrom(resources,
                        useRussian ? List.of("en_us", "ru_ru") : List.of("en_us"), false);
                cached = new LocaleCache(resources, generation, storage);
                if (useRussian) russian = cached;
                else english = cached;
            }
        }
        return cached.translations();
    }

    private static MutableComponent localize(Component source, Language translations) {
        MutableComponent result;
        if (source.getContents() instanceof TranslatableContents content
                && translations.has(content.getKey())) {
            result = expand(content, translations);
        } else {
            result = source.plainCopy();
        }
        result.setStyle(source.getStyle());
        for (Component sibling : source.getSiblings()) {
            result.append(localize(sibling, translations));
        }
        return result;
    }

    private static MutableComponent expand(TranslatableContents content, Language translations) {
        String template = translations.getOrDefault(content.getKey());
        MutableComponent result = Component.empty();
        Matcher matcher = ARG_FORMAT.matcher(template);
        Object[] arguments = content.getArgs();
        int nextArgument = 0;
        int end = 0;

        try {
            while (matcher.find(end)) {
                appendLiteral(result, template.substring(end, matcher.start()));
                String type = matcher.group(2);
                if ("%".equals(type) && "%%".equals(matcher.group())) {
                    result.append("%");
                } else {
                    if (!"s".equals(type)) throw new IllegalArgumentException("Unsupported translation format");
                    String explicitIndex = matcher.group(1);
                    int index = explicitIndex == null ? nextArgument++ : Integer.parseInt(explicitIndex) - 1;
                    if (index < 0 || index >= arguments.length) {
                        throw new IllegalArgumentException("Missing translation argument");
                    }
                    Object argument = arguments[index];
                    result.append(argument instanceof Component text
                            ? localize(text, translations)
                            : Component.literal(String.valueOf(argument)));
                }
                end = matcher.end();
            }
            appendLiteral(result, template.substring(end));
            return result;
        } catch (IllegalArgumentException ignored) {
            return Component.literal(template);
        }
    }

    private static void appendLiteral(MutableComponent result, String part) {
        if (part.indexOf('%') >= 0) throw new IllegalArgumentException("Invalid translation format");
        result.append(part);
    }

    private record LocaleCache(ResourceManager resources, Language generation, ClientLanguage translations) {
        private boolean matches(ResourceManager resources, Language generation) {
            return this.resources == resources && this.generation == generation;
        }
    }
}
