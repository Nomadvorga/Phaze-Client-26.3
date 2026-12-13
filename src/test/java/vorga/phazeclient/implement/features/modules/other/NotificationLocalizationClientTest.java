package vorga.phazeclient.implement.features.modules.other;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.server.packs.PackType;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.server.network.Filterable;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.ChatFormatting;
import net.minecraft.locale.Language;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.Difficulty;
import vorga.phazeclient.base.util.Lang;
import vorga.phazeclient.implement.features.modules.client.Settings;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Actual client translations, native Component components, emitted chat, and warmed resource reloads. */
public final class NotificationLocalizationClientTest implements FabricClientGameTest {
    private static final String HELMET_KEY = "item.minecraft.golden_helmet";
    private static final String EN_HELMET = "Golden Helmet";
    private static final String RU_HELMET = "Золотой шлем";
    private static int checks;

    @Override public void runTest(ClientGameTestContext context) {
        context.waitFor(client -> client.gui.overlay() == null);
        LocaleState previous = context.computeOnClient(client -> {
            Path run = client.gameDirectory.toPath().toAbsolutePath().normalize();
            check(System.getProperty("fabric.client.gametest") != null
                            && run.getParent() != null && run.getParent().getFileName().equals(Path.of("build")),
                    "notification tests run in an isolated build directory");
            return new LocaleState(Settings.getInstance().language.getSelected(), Lang.getActive(),
                    client.getLanguageManager().getSelected(), client.options.languageCode,
                    List.copyOf(client.getResourcePackRepository().getSelectedIds()));
        });
        Path[] fixture = {null};
        try {
            try (var world = context.worldBuilder().adjustSettings(creator -> {
                creator.setName("Phaze Notification Localization Test");
                creator.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
                creator.setDifficulty(Difficulty.PEACEFUL);
            }).create()) {
                context.waitFor(client -> client.player != null && client.level != null);
                context.runOnClient(client -> client.gui.setScreen(null));
                context.waitFor(client -> !client.isPaused());
                for (String minecraftLocale : new String[]{"en_us", "ru_ru"}) {
                    setMinecraftLanguage(context, minecraftLocale);
                    context.runOnClient(client -> {
                        String phazeLocale = minecraftLocale.equals("en_us") ? Lang.RU : Lang.EN;
                        selectPhazeLanguage(phazeLocale);
                        String expected = phazeLocale.equals(Lang.RU) ? RU_HELMET : EN_HELMET;
                        helperNames(client, expected);
                        emittedMessages(client, expected);
                        // Switching Phaze alone must not reuse the previous locale's cached name.
                        selectPhazeLanguage(phazeLocale.equals(Lang.RU) ? Lang.EN : Lang.RU);
                        equal(Lang.itemName(new ItemStack(Items.GOLDEN_HELMET)).getString(),
                                phazeLocale.equals(Lang.RU) ? EN_HELMET : RU_HELMET,
                                "Phaze language switches immediately without changing Minecraft");
                        selectPhazeLanguage(phazeLocale);
                        equal(Lang.itemName(new ItemStack(Items.GOLDEN_HELMET)).getString(), expected,
                                "switching back does not leave the other Phaze locale cached");
                    });
                }
            }
            fixture[0] = context.computeOnClient(client -> createPack(client.getResourcePackDirectory()));
            warmedResourceReload(context, fixture[0], previous.enabledPacks());
        } finally {
            try {
                context.runOnClient(client -> {
                    client.getResourcePackRepository().setSelected(previous.enabledPacks());
                    client.getLanguageManager().setSelected(previous.minecraftLocale());
                    client.options.languageCode = previous.optionLocale();
                    Settings.getInstance().language.setSelected(previous.phazeLocale());
                    Settings.getInstance().syncLanguage();
                });
                reloadResources(context);
                context.runOnClient(client -> Lang.setActive(previous.activeLocale()));
            } finally {
                if (fixture[0] != null) {
                    deletePack(fixture[0]);
                    context.runOnClient(client -> client.getResourcePackRepository().reload());
                }
            }
        }
        System.out.println("Notification localization client checks passed: " + checks);
    }

    private static void helperNames(Minecraft client, String expectedHelmet) {
        Language minecraftLanguage = Language.getInstance();
        String nativeHelmet = new ItemStack(Items.GOLDEN_HELMET).getHoverName().getString();
        String minecraftLocale = client.getLanguageManager().getSelected();
        equal(nativeHelmet, minecraftLocale.equals("en_us") ? EN_HELMET : RU_HELMET,
                "the real Minecraft translation is loaded for " + minecraftLocale);
        check(!nativeHelmet.equals(expectedHelmet), "the helper is tested against an opposite Minecraft locale");

        ItemStack helmet = new ItemStack(Items.GOLDEN_HELMET);
        ItemStack before = helmet.copy();
        Component name = Lang.itemName(helmet);
        equal(name.getString(), expectedHelmet, "vanilla golden helmet follows Phaze");
        colors(name, expectedHelmet, helmet.getRarity().color(), "ordinary name retains its native color");
        plainStyle(name, expectedHelmet, "ordinary name has no chat-prefix bold or custom-name italics");
        unchanged(helmet, before, "translating an ordinary name leaves the item unchanged");

        ItemStack rareHelmet = helmet.copy();
        rareHelmet.set(DataComponents.RARITY, Rarity.EPIC);
        Component rareName = Lang.itemName(rareHelmet);
        equal(rareName.getString(), expectedHelmet, "rarity does not change localization");
        colors(rareName, expectedHelmet, Rarity.EPIC.color(), "rarity color survives localization");

        Component custom = customName();
        ItemStack renamed = helmet.copy();
        renamed.set(DataComponents.CUSTOM_NAME, custom);
        before = renamed.copy();
        Component customBefore = snapshotText(custom), nativeBefore = snapshotText(renamed.getStyledHoverName());
        Component result = Lang.itemName(renamed);
        customText(result, customBefore, nativeBefore, "custom item helper");
        unchanged(renamed, before, "custom Component and all item components remain unchanged");
        // A server/anvil name identical to a vanilla label still belongs to the user.
        for (String literal : new String[]{EN_HELMET, RU_HELMET, "Phaze Client", "[Phaze]"}) {
            renamed.set(DataComponents.CUSTOM_NAME, Component.literal(literal));
            equal(Lang.itemName(renamed).getString(), literal, "literal custom name is never translated: " + literal);
        }
        Component itemComponentName = Component.literal("Серверный шлем / Server Helmet")
                .setStyle(Style.EMPTY.withColor(0x35D7A1).withItalic(false))
                .append(Component.literal(" ★").withStyle(ChatFormatting.GOLD));
        ItemStack serverNamed = helmet.copy();
        serverNamed.set(DataComponents.ITEM_NAME, itemComponentName);
        customBefore = snapshotText(itemComponentName);
        nativeBefore = snapshotText(serverNamed.getStyledHoverName());
        customText(Lang.itemName(serverNamed), customBefore, nativeBefore,
                "server-provided ITEM_NAME");

        Component translatableCustom = Component.translatable(HELMET_KEY)
                .setStyle(Style.EMPTY.withColor(0x4499EE).withItalic(false))
                .append(Component.literal(" / custom").withStyle(ChatFormatting.GREEN));
        renamed.set(DataComponents.CUSTOM_NAME, translatableCustom);
        customBefore = snapshotText(translatableCustom);
        nativeBefore = snapshotText(renamed.getStyledHoverName());
        customText(Lang.itemName(renamed), customBefore, nativeBefore,
                "translatable CUSTOM_NAME stays in Minecraft's native language");
        equal(Lang.itemName(renamed).getString(), nativeHelmet + " / custom",
                "a translatable custom name bypasses the Phaze vanilla-name translation");
        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        String title = "Phaze Client / Север";
        book.set(DataComponents.WRITTEN_BOOK_CONTENT,
                new WrittenBookContent(Filterable.passThrough(title), "Notification Test", 0, List.of(), true));
        ItemStack bookBefore = book.copy();
        Component bookName = Lang.itemName(book);
        equal(bookName.getString(), title, "a written-book title is not replaced by the vanilla book label");
        equal(glyphs(bookName), glyphs(book.getStyledHoverName()), "a written-book title retains native rarity and styling");
        unchanged(book, bookBefore, "resolving a written-book title preserves its content");

        equal(Lang.translate("Phaze Client"), "Phaze Client", "the full brand stays unchanged");
        equal(Lang.translate("[Phaze]"), "[Phaze]", "the chat brand stays unchanged");
        check(Language.getInstance() == minecraftLanguage, "item lookup does not replace Minecraft's global Language");
        equal(new ItemStack(Items.GOLDEN_HELMET).getHoverName().getString(), nativeHelmet,
                "item lookup leaves vanilla Component localization unchanged");
        equal(I18n.get(HELMET_KEY), nativeHelmet, "item lookup leaves Minecraft I18n unchanged");
        equal(client.getLanguageManager().getSelected(), minecraftLocale, "item lookup does not change Minecraft's selection");
        equal(client.options.languageCode, minecraftLocale, "item lookup does not change Minecraft's saved option");
    }

    private static void emittedMessages(Minecraft client, String expectedHelmet) {
        ArmorNotifier armor = ArmorNotifier.getInstance();
        PickaxeNotifier pickaxe = PickaxeNotifier.getInstance();
        boolean armorEnabled = armor.isState(), pickaxeEnabled = pickaxe.isState();
        boolean chatNotify = armor.chatNotify.isValue(), repeat = armor.repeat.isValue();
        boolean sound = pickaxe.playSound.isValue(), pauseOnLostFocus = client.options.pauseOnLostFocus;
        float threshold = armor.threshold.getValue(), repetitions = armor.repetitions.getValue();
        float delay = armor.repeatDelay.getValue(), pickaxeThreshold = pickaxe.durabilityThreshold.getValue();
        long lastAlert = ((Number) field(ArmorNotifier.class, "lastAlertMs", armor)).longValue();
        var inventory = client.player.getInventory();
        int selectedSlot = inventory.getSelectedSlot();
        List<ItemStack> contents = new ArrayList<>();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) contents.add(inventory.getItem(slot).copy());
        var previousScreen = client.gui.screen();
        ChatComponent chat = client.gui.hud.getChat();
        ChatComponent.State chatState = chat.storeState();
        try {
            client.gui.setScreen(null);
            client.options.pauseOnLostFocus = false;
            check(!client.isPaused(), "the live notification fixture is not paused");
            armor.setStateSilent(true);
            armor.chatNotify.setValue(true);
            armor.repeat.setValue(true);
            armor.threshold.setValue(5);
            armor.repetitions.setValue(2);
            armor.repeatDelay.setValue(3);
            check(armor.isEnabled(), "Armor Notifier is enabled in the isolated world");

            ItemStack helmet = new ItemStack(Items.GOLDEN_HELMET);
            armorSequence(client, armor, helmet, expectedHelmet, null, true);
            helmet = new ItemStack(Items.GOLDEN_HELMET);
            Component custom = customName();
            helmet.set(DataComponents.CUSTOM_NAME, custom);
            armorSequence(client, armor, helmet, custom.getString(), custom, true);
            helmet = new ItemStack(Items.GOLDEN_HELMET);
            helmet.set(DataComponents.RARITY, Rarity.EPIC);
            armorSequence(client, armor, helmet, expectedHelmet, null, false);

            armor.setStateSilent(false);
            armor.deactivate();
            inventory.clearContent();
            pickaxe.setStateSilent(true);
            pickaxe.deactivate();
            pickaxe.playSound.setValue(false);
            pickaxe.durabilityThreshold.setValue(50);
            check(pickaxe.isEnabled(), "Pickaxe Notifier is enabled in the isolated world");
            for (boolean named : new boolean[]{false, true}) {
                ItemStack tool = new ItemStack(Items.WOODEN_PICKAXE);
                tool.setDamageValue(tool.getMaxDamage() - 7);
                if (named) tool.set(DataComponents.CUSTOM_NAME, customName());
                ItemStack toolBefore = tool.copy();
                Component customBefore = named ? snapshotText(tool.getHoverName()) : null;
                Component nativeBefore = snapshotText(tool.getStyledHoverName());
                inventory.setItem(0, tool);
                inventory.setItem(1, new ItemStack(Items.DIAMOND_PICKAXE));
                inventory.setSelectedSlot(0);
                pickaxe.deactivate();
                chat.clearMessages(false);
                pickaxe.onAttackBlock();
                check(messages(chat).size() == 1, "one low-durability chat message is emitted");
                Component line = messages(chat).getFirst().content();
                String body = brandedBody(line);
                boolean russian = Lang.RU.equals(Lang.getActive());
                String toolName = named ? tool.getHoverName().getString() : russian ? "Деревянная кирка" : "Wooden Pickaxe";
                check(body.startsWith(toolName), "the pickaxe's complete native/custom name is included");
                String warning = body.substring(toolName.length());
                check(warning.contains("7"), "the remaining-use count survives localization");
                check(hasCyrillic(warning) == russian, "pickaxe warning follows Phaze, not Minecraft: " + warning);
                if (russian) {
                    check(!warning.contains("durability") && !warning.contains(" left"), "the complete pickaxe warning is Russian");
                } else {
                    check(warning.contains("durability") && warning.contains("left"), "the complete pickaxe warning is English");
                }
                colors(line, russian ? "низкая прочность" : "durability is low", ChatFormatting.RED, "pickaxe warning keeps its red color");
                colors(line, russian ? "(\u043e\u0441\u0442\u0430\u043b\u043e\u0441\u044c \u0438\u0441\u043f\u043e\u043b\u044c\u0437\u043e\u0432\u0430\u043d\u0438\u0439: 7)" : "(7 uses left)", ChatFormatting.GOLD, "remaining uses keep their gold color");
                plainStyle(line, warning, "pickaxe suffix never inherits a custom item's font emphasis");
                if (named) customText(line, customBefore, nativeBefore, "pickaxe custom name");
                else {
                    colors(line, toolName, tool.getRarity().color(), "pickaxe name does not inherit the gold prefix");
                    plainStyle(line, toolName, "pickaxe name does not inherit prefix emphasis");
                }
                pickaxe.onAttackBlock();
                check(messages(chat).size() == 1, "localization preserves the same-stack warning latch");
                check(inventory.getSelectedSlot() == 0 && inventory.getItem(0) == tool
                                && inventory.getItem(1).is(Items.DIAMOND_PICKAXE),
                        "warning does not switch slots or replace either pickaxe");
                unchanged(tool, toolBefore, "warning does not repair or alter the pickaxe");
            }
            pickupMessages(client, expectedHelmet);
        } finally {
            armor.setStateSilent(false);
            armor.deactivate();
            pickaxe.setStateSilent(false);
            pickaxe.deactivate();
            for (int slot = 0; slot < contents.size(); slot++) inventory.setItem(slot, contents.get(slot));
            inventory.setSelectedSlot(selectedSlot);
            armor.chatNotify.setValue(chatNotify);
            armor.repeat.setValue(repeat);
            armor.threshold.setValue(threshold);
            armor.repetitions.setValue(repetitions);
            armor.repeatDelay.setValue(delay);
            setField(ArmorNotifier.class, "lastAlertMs", armor, lastAlert);
            pickaxe.playSound.setValue(sound);
            pickaxe.durabilityThreshold.setValue(pickaxeThreshold);
            armor.setStateSilent(armorEnabled);
            pickaxe.setStateSilent(pickaxeEnabled);
            client.options.pauseOnLostFocus = pauseOnLostFocus;
            chat.restoreState(chatState);
            client.gui.setScreen(previousScreen);
        }
    }

    private static void armorSequence(Minecraft client, ArmorNotifier armor, ItemStack helmet,
                                      String expectedName, Component custom, boolean switchBeforeBreak) {
        String originalLocale = Lang.getActive();
        armor.deactivate();
        setField(ArmorNotifier.class, "lastAlertMs", armor, 0L);
        client.player.getInventory().clearContent();
        helmet.setDamageValue(helmet.getMaxDamage() - 1);
        client.player.setItemSlot(EquipmentSlot.HEAD, helmet);
        Component nativeName = snapshotText(helmet.getStyledHoverName());
        custom = custom == null ? null : snapshotText(custom);
        ItemStack before = helmet.copy();
        ChatComponent chat = client.gui.hud.getChat();
        chat.clearMessages(false);
        armorTick(armor, client);
        check(messages(chat).size() == 1, "armor threshold emits exactly one warning");
        Component first = messages(chat).getFirst().content();
        armorMessage(first, expectedName, helmet, custom, nativeName, false);
        unchanged(helmet, before, "threshold warning leaves the helmet unchanged");

        setField(ArmorNotifier.class, "nextRepeatMs", armor, 0L);
        armorTick(armor, client);
        check(messages(chat).size() == 2, "the scheduled armor reminder still fires");
        Component reminder = messages(chat).getFirst().content();
        armorMessage(reminder, expectedName, helmet, custom, nativeName, false);
        equal(reminder.getString(), first.getString(), "repeat retains the complete localized warning");

        // The break tick has no equipped stack. The retained item must honor the current Phaze language.
        if (switchBeforeBreak) selectPhazeLanguage(originalLocale.equals(Lang.RU) ? Lang.EN : Lang.RU);
        client.player.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
        setField(ArmorNotifier.class, "nextRepeatMs", armor, 0L);
        armorTick(armor, client);
        check(messages(chat).size() == 3, "break emits once without an extra pending reminder");
        String breakName = custom == null ? Lang.RU.equals(Lang.getActive()) ? RU_HELMET : EN_HELMET : expectedName;
        armorMessage(messages(chat).getFirst().content(), breakName, helmet, custom, nativeName, true);
        setField(ArmorNotifier.class, "nextRepeatMs", armor, 0L);
        armorTick(armor, client);
        check(messages(chat).size() == 3, "an already-broken item is not announced or reminded again");
        unchanged(helmet, before, "notification composition never mutates the removed item");
        armor.deactivate();
        selectPhazeLanguage(originalLocale);
    }

    private static void armorMessage(Component line, String name, ItemStack stack, Component custom, Component nativeName, boolean broken) {
        String body = brandedBody(line);

        check(body.startsWith(name), "armor warning retains the exact item name: " + body);
        String suffix = body.substring(name.length()).strip();
        if (Lang.RU.equals(Lang.getActive())) {
            equal(suffix, broken ? "сломался!" : "почти сломался!", "the helmet warning/break verb follows Russian Phaze");
        } else {
            equal(suffix, broken ? "broke!" : "is about to break!", "the armor verb follows English Phaze");
        }
        colors(line, suffix, broken ? ChatFormatting.RED : ChatFormatting.WHITE, "the existing warning/break color is retained");
        plainStyle(line, suffix, "the armor suffix does not inherit prefix/custom bold, italics or underline");
        if (custom == null) {
            colors(line, name, stack.getRarity().color(), "native item color survives the chat prefix and break suffix");
            plainStyle(line, name, "the vanilla armor name does not inherit the aqua prefix's bold style");
        } else {
            customText(line, custom, nativeName, broken ? "cached break name" : "live/repeated armor name");
        }
    }

    private static void pickupMessages(Minecraft client, String expectedHelmet) {
        ItemPickupLogger pickup = ItemPickupLogger.getInstance();
        boolean enabled = pickup.isState(), onlyRare = pickup.onlyRare.isValue();
        ChatComponent chat = client.gui.hud.getChat();
        try {
            pickup.setStateSilent(true);
            pickup.onlyRare.setValue(false);
            check(pickup.isEnabled(), "Item Pickup Logger is enabled in the isolated world");
            for (boolean named : new boolean[]{false, true}) {
                ItemStack helmet = new ItemStack(Items.GOLDEN_HELMET);
                if (named) helmet.set(DataComponents.CUSTOM_NAME, customName());
                ItemStack before = helmet.copy();
                Component customBefore = named ? snapshotText(helmet.getHoverName()) : null;
                Component nativeBefore = snapshotText(helmet.getStyledHoverName());
                chat.clearMessages(false);
                pickup.onPickup(helmet, 11);
                check(messages(chat).size() == 1, "the actual pickup callback emits one chat line");
                Component line = messages(chat).getFirst().content();
                String prefix = Lang.t("alert.pickup");
                String name = named ? helmet.getHoverName().getString() : expectedHelmet;
                equal(brandedBody(line), prefix + name + " x11", "pickup phrase, item name and count follow their respective sources");
                colors(line, prefix, ChatFormatting.GRAY, "pickup prefix is gray");
                colors(line, " x11", ChatFormatting.GRAY, "pickup count keeps its gray color");
                plainStyle(line, " x11", "pickup count does not inherit custom name emphasis");
                if (named) customText(line, customBefore, nativeBefore, "pickup custom name");
                else {
                    colors(line, name, helmet.getRarity().color(), "pickup item name does not inherit the gold prefix");
                    plainStyle(line, name, "pickup vanilla name keeps its native emphasis");
                }
                unchanged(helmet, before, "pickup logging leaves the stack and all custom components unchanged");
            }
            pickup.onlyRare.setValue(true);
            chat.clearMessages(false);
            pickup.onPickup(new ItemStack(Items.GOLDEN_HELMET), 11);
            check(messages(chat).isEmpty(), "localization preserves the common-item rarity filter");
            ItemStack rare = new ItemStack(Items.GOLDEN_HELMET);
            rare.set(DataComponents.RARITY, Rarity.EPIC);
            pickup.onPickup(rare, 11);
            check(messages(chat).size() == 1, "the rarity filter still allows epic items");
            colors(messages(chat).getFirst().content(), expectedHelmet, Rarity.EPIC.color(), "pickup retains native epic item color");
        } finally {
            pickup.onlyRare.setValue(onlyRare);
            pickup.setStateSilent(enabled);
        }
    }

    private static Component customName() {
        return Component.literal("Phaze Client ").setStyle(Style.EMPTY.withColor(0x35D7A1)
                        .withBold(false).withItalic(false).withUnderlined(false).withStrikethrough(false)
                        .withObfuscated(false).withFont(Style.EMPTY.getFont()).withShadowColor(0xFF102030)
                        .withInsertion("native-item-name"))
                .append(Component.literal("Север").setStyle(Style.EMPTY.withColor(0xEFA532).withBold(true)
                        .withClickEvent(new ClickEvent.SuggestCommand("/native-name"))))
                .append(Component.empty().append(Component.literal(" / ").withStyle(ChatFormatting.GRAY))
                        .append(Component.translatable(HELMET_KEY).withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.UNDERLINE))
                        .append(Component.literal(" ✦").withStyle(ChatFormatting.BLUE, ChatFormatting.ITALIC)));
    }

    /** ItemStack.copy and Component.copy retain child Component references; expected styles must be independent. */
    private static Component snapshotText(Component text) {
        var copy = text.plainCopy().setStyle(text.getStyle());
        for (Component sibling : text.getSiblings()) copy.append(snapshotText(sibling));
        return copy;
    }

    private static void customText(Component actual, Component custom, Component nativeName, String message) {
        check(containsNativeTree(actual, custom), message + ": original content, sibling tree, and direct styles are preserved");
        List<Glyph> actualGlyphs = glyphs(actual), expectedGlyphs = glyphs(nativeName);
        String plain = actual.getString(), name = nativeName.getString();
        int offset = plain.indexOf(name);
        check(offset >= 0, message + ": literal and native translatable custom parts remain intact");
        int start = plain.codePointCount(0, offset);
        equal(actualGlyphs.subList(start, start + expectedGlyphs.size()), expectedGlyphs,
                message + ": rendered colors, inherited styles, font, insertion and click event remain native");
    }

    private static boolean containsNativeTree(Component actual, Component expected) {
        if (actual.getContents().equals(expected.getContents()) && actual.getStyle().equals(expected.getStyle())
                && actual.getSiblings().size() >= expected.getSiblings().size()) {
            boolean same = true;
            for (int index = 0; index < expected.getSiblings().size(); index++) {
                same &= actual.getSiblings().get(index).equals(expected.getSiblings().get(index));
            }
            if (same) return true;
        }
        return actual.getSiblings().stream().anyMatch(sibling -> containsNativeTree(sibling, expected));
    }

    private static String brandedBody(Component line) {
        String plain = line.getString();
        String prefix = "Phaze Client \u00b7 ";
        check(plain.startsWith(prefix), "notification brand: " + plain);
        var brand = glyphs(line).subList(0, "Phaze Client".length());
        check(brand.stream().allMatch(g -> g.style().isBold()), "bold brand");
        check(brand.getFirst().style().getColor().getValue() == 0x6EF7A5
                && brand.getLast().style().getColor().getValue() == 0x0FA968
                && brand.stream().map(g -> g.style().getColor()).distinct().count() == brand.size(), "emerald gradient");
        return plain.substring(prefix.length());
    }

    private static void colors(Component text, String fragment, ChatFormatting color, String message) {
        String plain = text.getString();
        int offset = plain.indexOf(fragment);
        check(offset >= 0 && !fragment.isEmpty(), message + ": expected text exists");
        int start = plain.codePointCount(0, offset), length = fragment.codePointCount(0, fragment.length());
        List<Glyph> glyphs = glyphs(text);
        TextColor expected = TextColor.fromLegacyFormat(color);
        check(glyphs.subList(start, start + length).stream().allMatch(glyph -> Objects.equals(glyph.style().getColor(), expected)),
                message + ": expected " + color + " for " + fragment);
    }

    private static void plainStyle(Component text, String fragment, String message) {
        String plain = text.getString();
        int offset = plain.indexOf(fragment);
        check(offset >= 0 && !fragment.isEmpty(), message + ": expected text exists");
        int start = plain.codePointCount(0, offset), length = fragment.codePointCount(0, fragment.length());
        check(glyphs(text).subList(start, start + length).stream().allMatch(glyph ->
                        !glyph.style().isBold() && !glyph.style().isItalic() && !glyph.style().isUnderlined()
                                && !glyph.style().isStrikethrough() && !glyph.style().isObfuscated()
                                && glyph.style().getFont().equals(Style.EMPTY.getFont())
                                && glyph.style().getClickEvent() == null && glyph.style().getInsertion() == null), message);
    }

    private static List<Glyph> glyphs(Component text) {
        List<Glyph> result = new ArrayList<>();
        text.visit((style, fragment) -> {
            fragment.codePoints().forEach(codePoint -> result.add(new Glyph(codePoint, style)));
            return Optional.empty();
        }, Style.EMPTY);
        return result;
    }

    private static void setMinecraftLanguage(ClientGameTestContext context, String locale) {
        context.runOnClient(client -> {
            client.getLanguageManager().setSelected(locale);
            client.options.languageCode = locale;
            client.getLanguageManager().onResourceManagerReload(client.getResourceManager());
            equal(I18n.get(HELMET_KEY), locale.equals("en_us") ? EN_HELMET : RU_HELMET,
                    "Minecraft's real language resources switch to " + locale);
        });
    }

    private static void selectPhazeLanguage(String locale) {
        Settings.getInstance().language.setSelected(locale);
        equal(Lang.getActive(), locale, "changing the actual Phaze setting applies without a menu render or manual sync");
    }

    private static void warmedResourceReload(ClientGameTestContext context, Path pack, List<String> previousPacks) {
        context.runOnClient(client -> {
            client.getResourcePackRepository().reload();
            List<String> enabled = new ArrayList<>(previousPacks);
            String id = "file/" + pack.getFileName();
            check(client.getResourcePackRepository().getAvailableIds().contains(id), "the temporary language pack is discovered");
            enabled.add(id);
            client.getResourcePackRepository().setSelected(enabled);
        });
        for (String revision : new String[]{"A", "B"}) {
            writePackLanguages(pack, revision);
            reloadResources(context);
            context.runOnClient(client -> {
                // Both helper tables were already used before the pack was enabled; B also changes the same pack in place.
                for (String locale : new String[]{Lang.EN, Lang.RU, Lang.EN}) {
                    selectPhazeLanguage(locale);
                    String expected = locale.equals(Lang.RU) ? "Тестовый шлем " + revision : "Reload Helmet " + revision;
                    equal(Lang.itemName(new ItemStack(Items.GOLDEN_HELMET)).getString(), expected,
                            "warmed item-name tables reflect resource-pack revision " + revision + " in " + locale);
                    ItemStack custom = new ItemStack(Items.GOLDEN_HELMET);
                    custom.set(DataComponents.CUSTOM_NAME, Component.literal("Phaze Client [Phaze]"));
                    equal(Lang.itemName(custom).getString(), "Phaze Client [Phaze]", "resource reload cannot replace a custom name or brand");
                }
            });
        }
    }

    private static void reloadResources(ClientGameTestContext context) {
        var reload = context.computeOnClient(Minecraft::reloadResourcePacks);
        context.waitFor(client -> reload.isDone() && client.gui.overlay() == null);
        reload.join();
    }

    private static Path createPack(Path directory) {
        try {
            Files.createDirectories(directory);
            Path pack = Files.createTempDirectory(directory, "phaze-notification-localization-");
            int format = SharedConstants.getCurrentVersion().packVersion(PackType.CLIENT_RESOURCES).major();
            Files.writeString(pack.resolve("pack.mcmeta"), "{\"pack\":{\"min_format\":" + format + ",\"max_format\":" + format
                    + ",\"description\":\"Temporary notification localization regression fixture\"}}", StandardCharsets.UTF_8);
            writePackLanguages(pack, "A");
            return pack;
        } catch (IOException exception) {
            throw new AssertionError("Cannot create the isolated language-pack fixture", exception);
        }
    }

    private static void writePackLanguages(Path pack, String revision) {
        try {
            Path language = pack.resolve("assets/minecraft/lang");
            Files.createDirectories(language);
            Files.writeString(language.resolve("en_us.json"), "{\"" + HELMET_KEY + "\":\"Reload Helmet " + revision + "\"}", StandardCharsets.UTF_8);
            Files.writeString(language.resolve("ru_ru.json"), "{\"" + HELMET_KEY + "\":\"Тестовый шлем " + revision + "\"}", StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new AssertionError("Cannot update the isolated language-pack fixture", exception);
        }
    }

    private static void deletePack(Path pack) {
        try {
            for (String child : new String[]{"assets/minecraft/lang/en_us.json", "assets/minecraft/lang/ru_ru.json",
                    "assets/minecraft/lang", "assets/minecraft", "assets", "pack.mcmeta"}) {
                Files.deleteIfExists(pack.resolve(child));
            }
            Files.deleteIfExists(pack);
        } catch (IOException exception) {
            throw new AssertionError("Cannot remove the owned notification language-pack fixture", exception);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<GuiMessage> messages(ChatComponent chat) {
        return List.copyOf((List<GuiMessage>) field(ChatComponent.class, "allMessages", chat));
    }

    private static Object field(Class<?> owner, String name, Object target) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError("Cannot inspect the real " + owner.getSimpleName() + "." + name, exception);
        }
    }

    private static void setField(Class<?> owner, String name, Object target, Object value) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError("Cannot advance the real " + owner.getSimpleName() + "." + name, exception);
        }
    }

    private static void armorTick(ArmorNotifier armor, Minecraft client) {
        try {
            var tick = ArmorNotifier.class.getDeclaredMethod("tick", Minecraft.class);
            tick.setAccessible(true);
            tick.invoke(armor, client);
        } catch (InvocationTargetException exception) {
            throw new AssertionError("The real armor notification tick failed", exception.getCause());
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError("Cannot invoke the real armor notification tick", exception);
        }
    }

    private static boolean hasCyrillic(String text) {
        return text.codePoints().anyMatch(codePoint -> Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.CYRILLIC);
    }

    private static void unchanged(ItemStack actual, ItemStack expected, String message) {
        check(ItemStack.matches(actual, expected), message);
    }

    private static void equal(Object actual, Object expected, String message) {
        check(Objects.equals(actual, expected), message + ": expected " + expected + ", got " + actual);
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private record Glyph(int codePoint, Style style) {}
    private record LocaleState(String phazeLocale, String activeLocale, String minecraftLocale,
                               String optionLocale, List<String> enabledPacks) {}
}
