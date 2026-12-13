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

/** Item-name translation without changing Minecraft's global Language. */
final class ItemNameLocalization {
    // Minecraft's translatable Component grammar: %s, %1$s and %%.
    private static final Pattern ARG_FORMAT = Pattern.compile("%(?:(\\d+)\\$)?([A-Za-z%]|$)");
    private static volatile LocaleCache english;
    private static volatile LocaleCache russian;

    private ItemNameLocalization() {
    }

    static Component getName(ItemStack stack, boolean useRussian) {
        if (stack == null) return Component.empty();

        // The wrapper supplies rarity color and vanilla custom-name italics;
        // explicit styles on the original name keep precedence over both.
        Component name = stack.getStyledHoverName();
        if (stack.getCustomName() != null || stack.hasNonDefault(DataComponents.ITEM_NAME)) {
            // Never resolve or flatten a server/anvil name, even when its
            // content is translatable rather than literal. getCustomName()
            // also covers the title of a written book.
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
                // Read the launcher's installed game assets and active resource
                // packs, using Minecraft's own fallback, pack priority and
                // translation migration rules. No copied assets or downloads.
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
            // Literal and non-translatable content keep their native semantics.
            // Unknown mod keys keep Minecraft's own fallback as well.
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
            // Match vanilla's behavior for malformed resource-pack formats:
            // render the whole template literally instead of failing a toast.
            return Component.literal(template);
        }
    }

    private static void appendLiteral(MutableComponent result, String part) {
        if (part.indexOf('%') >= 0) throw new IllegalArgumentException("Invalid translation format");
        result.append(part);
    }

    /**
     * LanguageManager installs a fresh Language on every successful resource
     * reload, including reloads that keep Minecraft's selected locale. Its
     * identity therefore invalidates both lazy locale caches after F3+T,
     * pack changes and language changes without a late-registered listener.
     * An early call cannot pin startup resources after the first reload.
     */
    private record LocaleCache(ResourceManager resources, Language generation, ClientLanguage translations) {
        private boolean matches(ResourceManager resources, Language generation) {
            return this.resources == resources && this.generation == generation;
        }
    }
}
