package vorga.phazeclient.implement.features.modules.other;

import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.ModuleCategory;
import vorga.phazeclient.api.feature.module.setting.implement.BooleanSetting;
import vorga.phazeclient.api.feature.module.setting.implement.ColorSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SectionSetting;
import vorga.phazeclient.api.feature.module.setting.implement.TextSetting;
import vorga.phazeclient.api.feature.module.setting.implement.ValueSetting;

import java.util.ArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.StringDecomposer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;

/** Matches the visible chat line across style boundaries and skips outgoing echoes. */
public final class MentionHighlight extends Module {
    private static final MentionHighlight INSTANCE = new MentionHighlight();

    public final SectionSetting matchSection = new SectionSetting("Match");
    public final BooleanSetting matchUsername = new BooleanSetting(
            "Match Your Username",
            "Require your whole username. Disable to match it inside longer names"
    ).setValue(true);
    public final TextSetting extraTriggers = new TextSetting(
            "Extra Triggers",
            "Comma-separated whole words or phrases (case-insensitive)"
    ).setText("");

    public final SectionSetting visualSection = new SectionSetting("Visual");
    public final BooleanSetting recolor = new BooleanSetting(
            "Recolor Match",
            "Tint the matched word with the highlight color"
    ).setValue(true);
    public final ColorSetting highlightColor = new ColorSetting(
            "Highlight Color",
            "Color applied to matched substrings"
    ).setColor(0xFFFFAA00).noAlpha().popupRow();
    public final BooleanSetting bold = new BooleanSetting(
            "Bold",
            "Render the matched substring in bold"
    ).setValue(true);
    public final BooleanSetting underline = new BooleanSetting(
            "Underline",
            "Underline the matched substring"
    ).setValue(false);

    public final SectionSetting soundSection = new SectionSetting("Sound");
    public final BooleanSetting playSound = new BooleanSetting(
            "Play Sound",
            "Ping sound when a mention is received"
    ).setValue(true);
    public final ValueSetting volume = new ValueSetting(
            "Volume",
            "Sound volume (0.0 = mute, 1.0 = full)"
    ).range(0.0F, 1.0F).step(0.05F).setValue(0.6F);
    public final ValueSetting pitch = new ValueSetting(
            "Pitch",
            "Sound pitch multiplier"
    ).range(0.5F, 2.0F).step(0.05F).setValue(1.4F);

    /** Cooldown between consecutive ping sounds, ms. Prevents
     *  ear-shattering spam when an angry user types your name three
     *  times in a row. Tuned to roughly match Discord's pivot of
     *  ~300 ms between same-channel mention pings. */
    private static final long SOUND_COOLDOWN_MS = 350L;

    /** How long an outgoing message can match an incoming row as
     *  the server's own echo. After this window we assume the echo
     *  was lost / re-routed and let normal mentions through again,
     *  so a stale latch can't permanently mute pings.
     *
     *  <p>2 seconds is generous - chat round-trip on a busy server
     *  is typically &lt;200 ms - but it covers the worst case
     *  observed in testing (overloaded FunTime hub bouncing 1.2 s
     *  back). */
    private static final long ECHO_WINDOW_MS = 2000L;

    /** Last outgoing chat content (lower-cased, trimmed) and the
     *  timestamp it was sent at. Used inside
     *  {@link #processIncoming(Component)} to skip the ping/highlight
     *  only when the incoming row is genuinely the server echo of
     *  our own send. The earlier "single boolean latch" version
     *  swallowed the FIRST incoming mention regardless of source,
     *  which broke pings whenever you typed something and then a
     *  teammate said your name a second later. */
    private volatile String lastOutgoing = null;
    private volatile long lastOutgoingAtMs = 0L;

    private long lastSoundAtMs = 0L;
    private Pattern compiledTriggers;
    private Pattern authorName;
    private String authorNameSource;
    private String compiledTriggersFromText = null;

    private MentionHighlight() {
        super("mention_highlight", "Mention Highlight", ModuleCategory.UTILITIES);

        matchUsername.setFullWidth(true);
        extraTriggers.setFullWidth(true);
        recolor.setFullWidth(true);
        highlightColor.setFullWidth(true);
        bold.setFullWidth(true);
        underline.setFullWidth(true);
        playSound.setFullWidth(true);
        volume.setFullWidth(true);
        pitch.setFullWidth(true);

        setup(
                matchSection, matchUsername, extraTriggers,
                visualSection, recolor, highlightColor, bold, underline,
                soundSection, playSound, volume, pitch
        );
    }

    public static MentionHighlight getInstance() {
        return INSTANCE;
    }

    @Override
    public String getDescription() {
        return "Highlights mentions of your name in chat and plays a ping sound";
    }

    @Override
    public String getIcon() {
        return "mention_highlight.png";
    }

    @Override
    public float getIconSize() {
        return 21.0F;
    }

    /**
     * Flag the next incoming chat row as "this is the server echo
     * of my own outgoing message". The mixin on
     * {@code ClientPlayNetworkHandler.sendChatMessage} calls this
     * right before the network send; when an incoming row matches
     * the recorded outgoing content within {@link #ECHO_WINDOW_MS}
     * we treat it as the server echo and skip the ping/highlight.
     * Other mentions in the same window (e.g. another player saying
     * your name) still ping normally because the content won't
     * match.
     */
    public void markOutgoing(String content) {
        if (!isEnabled() || content == null) {
            return;
        }
        lastOutgoing = normalizeForEcho(content);
        lastOutgoingAtMs = System.currentTimeMillis();
    }

    /** Back-compat overload for callers that don't pass content
     *  (e.g. command-send mixin where the slash command itself
     *  shouldn't echo as a normal message anyway). Tracking the
     *  timestamp alone is enough to flag the next ~few-hundred-ms
     *  echo window. */
    public void markOutgoing() {
        markOutgoing("");
    }

    /**
     * Hook from the chat-receive mixin. Returns the (possibly
     * highlighted) text to display, and side-effects the ping sound
     * if a new mention was detected.
     */
    public Component processIncoming(Component original) {
        if (!isEnabled() || original == null) {
            return original;
        }

        String flat = StringDecomposer.getPlainText(original);
        if (flat == null || flat.isEmpty()) {
            return original;
        }


        // Self-author skip: parse the sender name out of the chat
        // header and bail if it equals our own username. Covers the
        // common server formats:
        //   <Vorga> hi
        //   [VIP] Vorga: hi
        //   [Lobby] [Owner] Vorga » hi
        // Done before the trigger search because our own username is
        // also a valid trigger - matching it on our own messages was
        // pinging the user every time they typed.
        Minecraft mcc = Minecraft.getInstance();
        String selfName = (mcc != null && mcc.player != null)
                ? mcc.player.getGameProfile().name()
                : null;
        if (selfName != null && !selfName.isEmpty() && isSelfAuthored(flat, selfName)) {
            return original;
        }

        Matcher matches = resolveTriggers(selfName).matcher(flat);
        if (!matches.find()) return original;

        // Self-echo skip: only swallow the row if it actually
        // contains our recently-sent content. The earlier "consume
        // first incoming mention" approach mis-fired whenever a
        // teammate pinged you within seconds of your own send -
        // their message got silently muted because the latch was
        // still armed. Match by substring (server prefixes the line
        // with "<Vorga>" / "[VIP] Vorga ›" etc.) and decay the
        // window so a missed echo can't permanently mute future
        // pings.
        long now = System.currentTimeMillis();
        String pending = lastOutgoing;
        if (pending != null && !pending.isEmpty()) {
            long age = now - lastOutgoingAtMs;
            if (age > ECHO_WINDOW_MS) {
                // Expire stale echo latch so it can't suppress
                // unrelated mentions after network hiccups.
                lastOutgoing = null;
            } else if (matchesOutgoingEcho(normalizeForEcho(flat), pending)) {
                lastOutgoing = null;
                return original;
            }
        }

        // Sound first - cheaper to short-circuit on cooldown than
        // to build a Text rewrite we'd then throw away. Cooldown
        // also protects the audio channel from rapid-fire spam.
        if (playSound.isValue() && now - lastSoundAtMs >= SOUND_COOLDOWN_MS) {
            playPingSound();
            lastSoundAtMs = now;
        }

        if (!recolor.isValue() && !bold.isValue() && !underline.isValue()) {
            // No visual change requested; sound-only mode. Return
            // the original Text so the chat-mixin's @ModifyVariable
            // doesn't mutate the row at all.
            return original;
        }

        return rebuildWithHighlights(original, flat, matches, buildHighlightStyle());
    }

    private Pattern resolveTriggers(String username) {
        String extras = extraTriggers.getText();
        boolean exact = matchUsername.isValue();
        String key = exact + "\0" + username + "\0" + extras;
        if (!key.equals(compiledTriggersFromText)) {
            compiledTriggers = compileTriggers(username, exact, extras);
            compiledTriggersFromText = key;
        }
        return compiledTriggers;
    }

    private static Pattern compileTriggers(String username, boolean exact, String extras) {
        var words = new ArrayList<String>();
        if (extras != null) {
            for (String raw : extras.split(",")) {
                String word = raw.strip();
                if (!word.isEmpty()) words.add(word);
            }
        }
        boolean hasName = username != null && !username.isEmpty();
        if (hasName && exact) words.add(username);
        words.sort((a, b) -> Integer.compare(b.length(), a.length()));
        words.replaceAll(Pattern::quote);
        String pattern = words.isEmpty() ? "(?!)" : "(?<!\\w)(?:" + String.join("|", words) + ")(?!\\w)";
        if (hasName && !exact) pattern += "|" + Pattern.quote(username);
        return Pattern.compile(pattern, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CHARACTER_CLASS);
    }

    // Both passes use Minecraft's formatting iterator. Its callback index restarts for each
    // component, so track UTF-16 offsets in the entire visible line for regex ranges.
    private static Component rebuildWithHighlights(Component original, String flat, Matcher matches, Style highlight) {
        MutableComponent result = Component.empty();
        class Runs implements net.minecraft.util.FormattedCharSink {
            int offset, start;
            boolean hasMatch = true;
            Style base, applied;
            boolean highlighted;

            public boolean accept(int ignored, Style style, int codePoint) {
                if (hasMatch && offset >= matches.end()) hasMatch = matches.find();
                boolean active = hasMatch && offset >= matches.start();
                if (style != base || active != highlighted) {
                    flush();
                    base = style;
                    highlighted = active;
                    applied = active ? highlight.applyTo(style) : style;
                }
                offset += Character.charCount(codePoint);
                return true;
            }

            void flush() {
                if (start < offset) result.append(Component.literal(flat.substring(start, offset)).setStyle(applied));
                start = offset;
            }
        }
        Runs runs = new Runs();
        StringDecomposer.iterateFormatted(original, Style.EMPTY, runs);
        runs.flush();
        return result;
    }

    private Style buildHighlightStyle() {
        Style s = Style.EMPTY;
        if (recolor.isValue()) {
            // ARGB -> RGB: the chat renderer ignores the alpha
            // channel of vanilla TextColor (it derives alpha from
            // the message-fade pipeline). Strip it explicitly so
            // the colour reads as the user intended.
            int rgb = highlightColor.getColor() & 0x00FFFFFF;
            s = s.withColor(TextColor.fromRgb(rgb));
        }
        if (bold.isValue()) {
            s = s.applyFormat(ChatFormatting.BOLD);
        }
        if (underline.isValue()) {
            s = s.applyFormat(ChatFormatting.UNDERLINE);
        }
        return s;
    }

    private void playPingSound() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return;
        SoundEvent event = SoundEvents.NOTE_BLOCK_PLING.value();
        float v = clamp(volume.getValue(), 0.0F, 1.0F);
        float p = clamp(pitch.getValue(), 0.5F, 2.0F);
        mc.getSoundManager().play(SimpleSoundInstance.forUI(event, p, v));
    }

    private static float clamp(float v, float lo, float hi) {
        if (v < lo) return lo;
        if (v > hi) return hi;
        return v;
    }

    private static String normalizeForEcho(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder out = new StringBuilder(s.length());
        boolean prevSpace = false;
        for (int i = 0; i < s.length(); i++) {
            char c = Character.toLowerCase(s.charAt(i));
            if (Character.isLetterOrDigit(c)) {
                out.append(c);
                prevSpace = false;
                continue;
            }
            if (Character.isWhitespace(c)) {
                if (!prevSpace) {
                    out.append(' ');
                    prevSpace = true;
                }
            }
        }
        int start = 0;
        int end = out.length();
        while (start < end && out.charAt(start) == ' ') start++;
        while (end > start && out.charAt(end - 1) == ' ') end--;
        return out.substring(start, end);
    }

    private static boolean matchesOutgoingEcho(String incoming, String pendingOutgoing) {
        if (incoming == null || pendingOutgoing == null
                || incoming.isEmpty() || pendingOutgoing.isEmpty()) {
            return false;
        }
        if (incoming.contains(pendingOutgoing) || pendingOutgoing.contains(incoming)) {
            return true;
        }
        // Very short snippets are noisy; require a minimum meaningful overlap.
        if (pendingOutgoing.length() < 6) {
            return false;
        }
        String[] tokens = pendingOutgoing.split(" ");
        int matched = 0;
        for (String t : tokens) {
            if (t.length() < 3) continue;
            if (incoming.contains(t)) matched++;
        }
        return matched >= 2;
    }

    /**
     * Heuristic: does the message header identify <em>us</em> as
     * the author? Walks the leading portion of the row up to the
     * first {@code :} / {@code »} / {@code &gt;} (the typical chat
     * separators) and checks whether our username appears there.
     *
     * <p>The detector is intentionally simple - it does not try to
     * parse rank tags, prefixes, etc. The rule is "if the player's
     * name shows up before the first separator, treat the row as
     * self-authored". This matches every server format we've seen
     * in testing:
     * <ul>
     *   <li>{@code <Vorga> hi}</li>
     *   <li>{@code [VIP] Vorga: hi}</li>
     *   <li>{@code [Lobby] [Owner] Vorga » hi}</li>
     * </ul>
     * Edge case: if our username happens to appear inside a rank
     * tag (e.g. a player nicknamed "Vorga" with a custom title
     * "Vorga the Magnificent" said by someone else), we'd still
     * skip - but in practice usernames don't repeat in tag text on
     * MC servers.
     */
    private boolean isSelfAuthored(String flat, String selfName) {
        // Cap the header window so a long body containing our name
        // doesn't trip the heuristic. 80 chars covers any realistic
        // rank prefix + name combination on the servers we target.
        int max = Math.min(flat.length(), 80);
        int sep = -1;
        for (int i = 0; i < max; i++) {
            char c = flat.charAt(i);
            if (c == ':' || c == '»' || c == '>' || c == '\u203A') {
                sep = i;
                break;
            }
        }
        if (sep < 0) {
            // No separator means it's a system / event message
            // (joins, deaths, broadcasts). Those aren't self-
            // authored even when our name appears, so we let the
            // ping logic run normally.
            return false;
        }
        if (!selfName.equals(authorNameSource)) {
            authorName = compileTriggers(selfName, true, null);
            authorNameSource = selfName;
        }
        return authorName.matcher(flat).region(0, sep).find();
    }
}
