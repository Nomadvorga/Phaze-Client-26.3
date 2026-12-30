package vorga.phazeclient.implement.features.modules.chat;

import vorga.phazeclient.api.feature.module.ConnectionScoped;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.chat.MessageSignature;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.ChatFormatting;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.ModuleCategory;
import vorga.phazeclient.api.feature.module.setting.implement.MultiSelectSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SectionSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SelectSetting;
import vorga.phazeclient.api.feature.module.setting.implement.TextSetting;
import vorga.phazeclient.api.feature.module.setting.implement.ValueSetting;
import vorga.phazeclient.implement.features.modules.chat.TranslationTransport.Result;
import vorga.phazeclient.mixins.ChatHudAccessor;
import vorga.phazeclient.base.util.Lang;
import vorga.phazeclient.base.util.WorkerShutdown;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
public final class Translator extends Module implements ConnectionScoped {
    @FunctionalInterface
    public interface BooleanLike {
        boolean isValue();
    }
    private static final Set<String> CLIENT_SYSTEM_KEY_PREFIXES = Set.of(
            "debug.",
            "screenshot.",
            "narrator.",
            "commands.",
            "key.",
            "options.",
            "chat.cannotSend",
            "chat.disabled"
    );
    private static final Map<String, String> LANGUAGE_NAME_TO_CODE = Map.ofEntries(
            Map.entry("Russian",     "ru"),
            Map.entry("English",     "en"),
            Map.entry("Ukrainian",   "uk"),
            Map.entry("Belarusian",  "be"),
            Map.entry("Spanish",     "es"),
            Map.entry("French",      "fr"),
            Map.entry("German",      "de"),
            Map.entry("Italian",     "it"),
            Map.entry("Portuguese",  "pt"),
            Map.entry("Polish",      "pl"),
            Map.entry("Turkish",     "tr"),
            Map.entry("Chinese",     "zh-CN"),
            Map.entry("Japanese",    "ja"),
            Map.entry("Korean",      "ko"),
            Map.entry("Arabic",      "ar"),
            Map.entry("Hindi",       "hi"),
            Map.entry("Vietnamese",  "vi"),
            Map.entry("Indonesian",  "id")
    );
    private static final String[] LANGUAGE_NAMES = {
            "Russian", "English", "Ukrainian", "Belarusian", "Spanish", "French",
            "German", "Italian", "Portuguese", "Polish", "Turkish", "Chinese",
            "Japanese", "Korean", "Arabic", "Hindi", "Vietnamese", "Indonesian"
    };
    private static final Map<String, String> SLANG_EXPANSIONS = Map.ofEntries(
            Map.entry("lol",     "haha"),
            Map.entry("lmao",    "haha"),
            Map.entry("lmfao",   "haha"),
            Map.entry("rofl",    "haha"),
            Map.entry("xd",      "haha"),
            Map.entry("kek",     "haha"),
            Map.entry("brb",     "be right back"),
            Map.entry("bbl",     "be back later"),
            Map.entry("afk",     "away from keyboard"),
            Map.entry("wtf",     "what the heck"),
            Map.entry("wth",     "what the heck"),
            Map.entry("omg",     "oh my god"),
            Map.entry("omw",     "on my way"),
            Map.entry("idk",     "I don't know"),
            Map.entry("dunno",   "I don't know"),
            Map.entry("idc",     "I don't care"),
            Map.entry("imo",     "in my opinion"),
            Map.entry("imho",    "in my opinion"),
            Map.entry("tbh",     "to be honest"),
            Map.entry("tbf",     "to be fair"),
            Map.entry("ngl",     "not gonna lie"),
            Map.entry("ikr",     "I know right"),
            Map.entry("afaik",   "as far as I know"),
            Map.entry("iirc",    "if I recall correctly"),
            Map.entry("smh",     "shaking my head"),
            Map.entry("fyi",     "for your information"),
            Map.entry("tldr",    "too long didn't read"),
            Map.entry("btw",     "by the way"),
            Map.entry("nvm",     "never mind"),
            Map.entry("asap",    "as soon as possible"),
            Map.entry("thx",     "thanks"),
            Map.entry("ty",      "thank you"),
            Map.entry("tysm",    "thank you so much"),
            Map.entry("np",      "no problem"),
            Map.entry("yw",      "you're welcome"),
            Map.entry("pls",     "please"),
            Map.entry("plz",     "please"),
            Map.entry("rly",     "really"),
            Map.entry("srsly",   "seriously"),
            Map.entry("ofc",     "of course"),
            Map.entry("bc",      "because"),
            Map.entry("cuz",     "because"),
            Map.entry("coz",     "because"),
            Map.entry("rn",      "right now"),
            Map.entry("fr",      "for real"),
            Map.entry("ig",      "I guess"),
            Map.entry("irl",     "in real life"),
            Map.entry("dm",      "direct message"),
            Map.entry("ily",     "I love you"),
            Map.entry("wbu",     "what about you"),
            Map.entry("hbu",     "how about you"),
            Map.entry("ur",      "your"),
            Map.entry("sup",     "what's up"),
            Map.entry("ppl",     "people"),
            Map.entry("smth",    "something"),
            Map.entry("smthn",   "something"),
            Map.entry("smb",     "somebody"),
            Map.entry("gonna",   "going to"),
            Map.entry("wanna",   "want to"),
            Map.entry("gotta",   "got to"),
            Map.entry("gimme",   "give me"),
            Map.entry("lemme",   "let me"),
            Map.entry("kinda",   "kind of"),
            Map.entry("sorta",   "sort of"),
            Map.entry("gg",      "good game"),
            Map.entry("ggs",     "good games"),
            Map.entry("ggwp",    "good game well played"),
            Map.entry("wp",      "well played"),
            Map.entry("ez",      "easy"),
            Map.entry("gl",      "good luck"),
            Map.entry("hf",      "have fun"),
            Map.entry("glhf",    "good luck have fun"),
            Map.entry("nt",      "nice try"),
            Map.entry("rip",     "rest in peace"),
            Map.entry("sus",     "suspicious"),
            Map.entry("bff",     "best friend"),
            Map.entry("bf",      "boyfriend"),
            Map.entry("gf",      "girlfriend"),
            Map.entry("op",      "overpowered"),
            Map.entry("noob",    "newbie"),
            Map.entry("tho",     "though"),
            Map.entry("thru",    "through"),
            Map.entry("yk",      "you know"),
            Map.entry("kk",      "okay"),
            Map.entry("tmrw",    "tomorrow"),
            Map.entry("jk",      "just kidding"),
            Map.entry("ffs",     "for fucks sake"),
            Map.entry("goat",    "greatest of all time"),
            Map.entry("hbd",     "happy birthday"),
            Map.entry("mend",    "Mending enchantment")
    );
    private static final Pattern SLANG_PATTERN = Pattern.compile(
            "\\b(" + SLANG_EXPANSIONS.keySet().stream()
                    .sorted((a, b) -> Integer.compare(b.length(), a.length()))
                    .map(Pattern::quote)
                    .reduce((a, b) -> a + "|" + b)
                    .orElse("") + ")\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern PLAYER_CHAT_HEURISTIC = Pattern.compile(
            "^.*?\\p{L}[\\p{L}\\p{N}_\\-]+\\s*[:\u00BB]\\s+.+$",
            Pattern.DOTALL
    );
    private static final Pattern HEADER_PATTERN = Pattern.compile("^(.*?[:>\u00BB])\\s+(.*)$", Pattern.DOTALL);
    private static final int CACHE_CAPACITY = 256;
    private static final int MAX_PENDING = 32;
    public final SectionSetting generalSection = new SectionSetting("General");
    public final SelectSetting targetLanguage = new SelectSetting(
            "Target Language",
            "Language to translate incoming chat into"
    ).value(LANGUAGE_NAMES).selected("Russian");
    public final MultiSelectSetting translationOptions = new MultiSelectSetting(
            "Translation Options",
            "Choose which translator behaviors stay enabled"
    ).value(
            "Auto-Detect Source",
            "Show Direction",
            "Show Original On Hover",
            "Skip Nicknames",
            "Skip Same Language",
            "Replace Message",
            "Only Players",
            "Expand Slang"
    ).selected(
            "Auto-Detect Source",
            "Show Direction",
            "Show Original On Hover",
            "Skip Nicknames",
            "Skip Same Language",
            "Expand Slang"
    );
    public final BooleanLike showSuffix = () -> translationOptions.isSelected("Show Direction");
    public final BooleanLike showOriginalOnHover = () -> translationOptions.isSelected("Show Original On Hover");
    public final BooleanLike skipNicknames = () -> translationOptions.isSelected("Skip Nicknames");
    public final BooleanLike skipSameLanguage = () -> translationOptions.isSelected("Skip Same Language");
    public final BooleanLike replaceOriginal = () -> translationOptions.isSelected("Replace Message");
    public final BooleanLike onlyPlayers = () -> translationOptions.isSelected("Only Players");
    public final BooleanLike autoDetectSource = () -> translationOptions.isSelected("Auto-Detect Source");
    public final SelectSetting sourceLanguage = new SelectSetting(
            "Source Language",
            "Source language (used only when Auto-Detect Source is off)"
    ).value(LANGUAGE_NAMES).selected("English")
     .visible(() -> !autoDetectSource.isValue());
    public final ValueSetting minLength = new ValueSetting(
            "Min Length",
            "Skip messages whose translatable body has fewer characters than this"
    ).range(1, 64).step(1).setValue(3);
    public final BooleanLike expandSlang = () -> translationOptions.isSelected("Expand Slang");
    public final SectionSetting providerSection = new SectionSetting("Provider");
    public final SelectSetting provider = new SelectSetting(
            "Provider",
            "Translation backend. Google = direct mobile endpoint (fast, free). Apify = run actor through Apify API (slower, uses your token)."
    ).value("Google", "Apify").selected("Google");
    public final TextSetting apifyToken = new TextSetting(
            "Apify Token",
            "Personal API token for api.apify.com (used only when Provider=Apify)"
    ).setText("")
     .visible(() -> provider.isSelected("Apify"));
    public final TextSetting apifyActor = new TextSetting(
            "Apify Actor",
            "Actor ID in username~actorname form"
    ).setText("web.harvester~google-translator")
     .visible(() -> provider.isSelected("Apify"));

    record Key(String source, String target, boolean apify, String actor, boolean slang, String body) {}

    // Only the client thread touches the cache and pending count. Workers check the epoch before I/O.
    private final LinkedHashMap<Key, Result> cache = new LinkedHashMap<>(64, 0.75f, true);
    private ExecutorService executor;
    private boolean stopped;
    private volatile long generation;
    private int pending;
    private boolean bypass;
    private static final Translator INSTANCE = new Translator();
    public static Translator getInstance() {
        return INSTANCE;
    }
    private Translator() {
        super("translator", "Translator", ModuleCategory.OTHER);
        targetLanguage.setFullWidth(true);
        translationOptions.setFullWidth(true);
        sourceLanguage.setFullWidth(true);
        minLength.setFullWidth(true);
        provider.setFullWidth(true);
        apifyToken.setFullWidth(true);
        apifyActor.setFullWidth(true);
        setup(generalSection, targetLanguage, translationOptions, sourceLanguage, minLength,
                providerSection, provider, apifyToken, apifyActor);
    }
    @Override
    public String getDescription() {
        return "Auto-translate incoming chat messages and post the translation as a new row below the original";
    }
    @Override
    public String getIcon() {
        return "translator.png";
    }
    @Override
    public float getIconSize() {
        return 21.0F;
    }

    @Override
    public void deactivate() {
        generation++;
        pending = 0;
        cache.clear();
        if (executor != null) WorkerShutdown.cancel(executor);
        executor = null;
    }

    public void shutdown() {
        stopped = true;
        ExecutorService current = executor;
        deactivate();
        if (current != null) WorkerShutdown.await(current);
    }

    public void onIncomingChat(Component message, GuiMessage line) {
        if (stopped || bypass || !isEnabled() || message == null || line == null) return;
        MessageSignature signature = line.signature();
        if (isClientSystemMessage(message)) {
            return;
        }
        if (onlyPlayers.isValue() && !isPlayerChat(message, signature)) {
            return;
        }
        String raw = message.getString();
        if (raw == null || raw.isEmpty()) {
            return;
        }
        String header;
        String body;
        if (skipNicknames.isValue()) {
            Matcher matcher = HEADER_PATTERN.matcher(raw);
            if (matcher.matches()) {
                header = matcher.group(1) + " ";
                body = matcher.group(2);
            } else {
                header = "";
                body = raw;
            }
        } else {
            header = "";
            body = raw;
        }
        if (body == null) {
            return;
        }
        body = body.trim();
        if (translationWeight(body) < (int) minLength.getValue()) {
            return;
        }
        if (isMostlySymbolic(body)) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.level == null) return;
        Key request = keyFor(body);
        Result cached = cache.get(request);
        if (cached != null) {
            display(client, line, message, header, request, cached);
            return;
        }
        if (pending >= MAX_PENDING) return;
        long epoch = generation;
        var world = new java.lang.ref.WeakReference<>(client.level);
        String token = request.apify() ? apifyToken.getText() : "";
        String prefix = header;
        if (executor == null) {
            // On Java 21, interrupting a virtual thread also closes its blocking socket.
            executor = Executors.newFixedThreadPool(2, Thread.ofVirtual().name("phaze-translator-", 1).factory());
        }
        pending++;
        executor.execute(() -> {
            Result result = null;
            try {
                if (generation != epoch) return;
                String input = request.slang() ? applySlangExpansion(request.body()) : request.body();
                result = TranslationTransport.translate(request, input, token);
            } finally {
                Result completed = result;
                if (generation == epoch) client.execute(() -> {
                    if (generation != epoch) return;
                    pending--;
                    if (completed == null || completed.text().isBlank() || client.level == null || client.level != world.get()
                            || !isEnabled() || !isCurrent(epoch, request, token)) return;
                    cache.put(request, completed);
                    if (cache.size() > CACHE_CAPACITY) cache.pollFirstEntry();
                    display(client, line, message, prefix, request, completed);
                });
            }
        });
    }

    Key keyFor(String body) {
        String source = autoDetectSource.isValue() ? "auto" : languageNameToCode(sourceLanguage.getSelected());
        boolean apify = provider.isSelected("Apify");
        return new Key(source, languageNameToCode(targetLanguage.getSelected()), apify,
                apify ? apifyActor.getText() : "", shouldExpandSlang(body, source), body);
    }

    boolean isCurrent(long epoch, Key key, String token) {
        return epoch == generation && key.equals(keyFor(key.body()))
                && (!key.apify() || java.util.Objects.equals(token, apifyToken.getText()));
    }

    private void display(Minecraft client, GuiMessage line, Component original, String header, Key key, Result result) {
        if (client.gui == null || result.text().trim().equalsIgnoreCase(key.body())) return;
        String source = "auto".equals(key.source()) ? result.detected() : key.source();
        if (skipSameLanguage.isValue() && key.target().equalsIgnoreCase(source)) return;
        ChatComponent chat = client.gui.hud.getChat();
        ChatHudAccessor access = (ChatHudAccessor) chat;
        int index = indexOfLine(access.phaze$getMessages(), line);
        if (index < 0) return; // cleared, deleted, collapsed, or evicted while the request was in flight
        String suffix = showSuffix.isValue() ? " (" + source + "2" + key.target() + ")" : null;
        MutableComponent row = buildStyledTranslationRow(original, header, result.text(), suffix);
        bypass = true;
        try {
            if (replaceOriginal.isValue()) {
                access.phaze$getMessages().remove(index);
                ChatHelper.removeWrappedLines(access.phaze$getVisibleMessages(), index);
            }
            chat.addClientSystemMessage(row);
        } finally {
            bypass = false;
        }
    }

    static int indexOfLine(List<GuiMessage> history, GuiMessage line) {
        for (int i = 0; i < history.size(); i++) if (history.get(i) == line) return i;
        return -1;
    }

    private MutableComponent buildStyledTranslationRow(Component original, String header, String translation, String suffix) {
        if (original == null) {
            MutableComponent row = Component.empty();
            if (header != null && !header.isEmpty()) {
                row.append(Component.literal(header));
            }
            row.append(Component.literal(translation));
            if (suffix != null) {
                row.append(Component.literal(suffix).withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
            }
            return row;
        }
        String raw = original.getString();
        int bodyStart = header == null ? 0 : header.length();
        if (bodyStart < 0 || bodyStart > raw.length()) {
            bodyStart = 0;
        }
        final int bodyStartF = bodyStart;
        final int bodyEndF = raw.length();
        final MutableComponent result = Component.empty();
        final int[] cursor = {0};
        final boolean[] translationInserted = {false};
        original.visit((FormattedText.StyledContentConsumer<Object>) (style, str) -> {
            int segStart = cursor[0];
            int segEnd = segStart + str.length();
            cursor[0] = segEnd;
            int prefixLen = Math.max(0, Math.min(str.length(), bodyStartF - segStart));
            int suffixStart = Math.min(str.length(), Math.max(0, bodyEndF - segStart));
            if (prefixLen > 0) {
                String prefix = str.substring(0, prefixLen);
                result.append(Component.literal(prefix).setStyle(style));
            }
            boolean bodyOverlaps = segStart < bodyEndF && segEnd > bodyStartF;
            if (bodyOverlaps && !translationInserted[0]) {
                result.append(Component.literal(translation).setStyle(style));
                translationInserted[0] = true;
            }
            if (suffixStart < str.length()) {
                String tail = str.substring(suffixStart);
                result.append(Component.literal(tail).setStyle(style));
            }
            return Optional.empty();
        }, Style.EMPTY);
        if (!translationInserted[0]) {
            result.append(Component.literal(translation));
        }
        if (suffix != null) {
            result.append(Component.literal(suffix).withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
        }
        if (showOriginalOnHover.isValue()) {
            HoverEvent hover = buildOriginalHover(original);
            if (hover != null) {
                MutableComponent wrapped = Component.empty().setStyle(Style.EMPTY.withHoverEvent(hover));
                wrapped.append(result);
                return wrapped;
            }
        }
        return result;
    }
    private static HoverEvent buildOriginalHover(Component original) {
        if (original == null) {
            return null;
        }
        String raw = original.getString();
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        MutableComponent tooltip = Component.empty()
                .append(Component.literal(Lang.t("alert.translator.original")).withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC))
                .append(Component.literal("\n"))
                .append(original);
        return new HoverEvent.ShowText(tooltip);
    }
    private static String languageNameToCode(String name) {
        if (name == null || name.isEmpty()) return "ru";
        String code = LANGUAGE_NAME_TO_CODE.get(name);
        if (code != null) return code;
        return name.trim().toLowerCase(java.util.Locale.ROOT);
    }
    private static boolean isPlayerChat(Component message, MessageSignature signature) {
        if (signature != null) return true;
        if (message == null) return false;
        String raw = message.getString();
        if (raw == null || raw.isEmpty()) return false;
        if (raw.startsWith("<")) {
            int close = raw.indexOf("> ");
            if (close > 1 && close < raw.length() - 2) {
                String name = raw.substring(1, close);
                if (!name.isEmpty() && name.indexOf('<') < 0 && containsLetter(name)) {
                    return true;
                }
            }
        }
        return PLAYER_CHAT_HEURISTIC.matcher(raw).matches();
    }
    private static boolean containsLetter(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isLetter(s.codePointAt(i))) return true;
        }
        return false;
    }
    private boolean shouldExpandSlang(String body, String source) {
        if (!expandSlang.isValue()) return false;
        if (body == null || body.isEmpty()) return false;
        if (!isAsciiLettersOnly(body)) return false;
        return "auto".equals(source) || "en".equalsIgnoreCase(source);
    }
    private static boolean isAsciiLettersOnly(String s) {
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            if (Character.isLetter(cp)) {
                boolean asciiLetter = (cp >= 'A' && cp <= 'Z') || (cp >= 'a' && cp <= 'z');
                if (!asciiLetter) return false;
            }
            i += Character.charCount(cp);
        }
        return true;
    }
    private static String applySlangExpansion(String input) {
        Matcher m = SLANG_PATTERN.matcher(input);
        StringBuilder out = new StringBuilder(input.length() + 16);
        while (m.find()) {
            String key = m.group(1).toLowerCase(java.util.Locale.ROOT);
            String replacement = SLANG_EXPANSIONS.getOrDefault(key, m.group(1));
            m.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(out);
        return out.toString();
    }
    private static boolean isClientSystemMessage(Component message) {
        if (message == null) {
            return false;
        }
        ComponentContents content = message.getContents();
        if (!(content instanceof TranslatableContents translatable)) {
            return false;
        }
        String key = translatable.getKey();
        if (key == null || key.isEmpty()) {
            return false;
        }
        for (String prefix : CLIENT_SYSTEM_KEY_PREFIXES) {
            if (key.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }
    private static boolean isMostlySymbolic(String text) {
        if (text == null || text.isEmpty()) return true;
        int letterWeight = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            if (Character.isLetter(cp)) {
                letterWeight += isCjkLike(cp) ? 2 : 1;
                if (letterWeight >= 2) {
                    return false;
                }
            }
            i += Character.charCount(cp);
        }
        return true;
    }
    private static int translationWeight(String s) {
        int total = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            total += isCjkLike(cp) ? 2 : 1;
            i += Character.charCount(cp);
        }
        return total;
    }
    private static boolean isCjkLike(int cp) {
        Character.UnicodeBlock b = Character.UnicodeBlock.of(cp);
        return b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS
                || b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A
                || b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_B
                || b == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS
                || b == Character.UnicodeBlock.HIRAGANA
                || b == Character.UnicodeBlock.KATAKANA
                || b == Character.UnicodeBlock.HANGUL_SYLLABLES;
    }

    @Override
    public void resetConnectionState() {
        deactivate();
    }
}
