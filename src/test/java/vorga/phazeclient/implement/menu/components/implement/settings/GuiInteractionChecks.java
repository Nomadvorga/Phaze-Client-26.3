package vorga.phazeclient.implement.menu.components.implement.settings;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

public final class GuiInteractionChecks {
    private static final String SETTINGS = "vorga/phazeclient/implement/menu/components/implement/settings/";
    private static final String OVERLAY = SETTINGS + "ScaleSnapOverlay";
    private static int checks;

    public static void main(String[] args) throws Exception {
        checks = 0;
        dragAndCursorContracts();
        sidebarConfigScrollPriority();
        settingsHeaderHidesBackButton();
        readoutContracts();
        messengerContracts();
        messengerCardBounds();
        System.out.println("GUI interaction checks passed: " + checks);
    }

    private static void dragAndCursorContracts() throws Exception {
        ClassNode slider = readClass(SETTINGS + "ValueComponent");
        for (String event : List.of("mouseClicked", "mouseReleased")) {
            MethodNode handler = method(slider, event);
            boolean starts = false, clears = false;
            for (AbstractInsnNode instruction : handler.instructions) {
                if (instruction instanceof FieldInsnNode field && field.getOpcode() == Opcodes.PUTFIELD
                        && field.name.equals("dragging")) {
                    starts |= field.getPrevious().getOpcode() == Opcodes.ICONST_1;
                    clears |= field.getPrevious().getOpcode() == Opcodes.ICONST_0;
                }
            }
            check(starts == event.equals("mouseClicked"), "only a slider click starts dragging");
            check(clears, "a missed click or release clears dragging");
            String adjustment = starts ? "beginGuiScaleAdjustment" : "endGuiScaleAdjustment";
            check(calls(handler).stream().anyMatch(call -> call.name.equals(adjustment)),
                    event + " manages the GUI scale adjustment lifetime");
        }
        check(calls(method(slider, "mouseClicked")).stream().anyMatch(call -> call.name.equals("beginDrag")),
                "slider press pins the dynamic cursor");
        check(calls(method(slider, "mouseReleased")).stream().anyMatch(call -> call.name.equals("endDrag")),
                "slider release clears the pin");
        for (ClassNode node : List.of(slider, readClass("vorga/phazeclient/implement/menu/MenuScreen"))) {
            for (MethodNode method : node.methods) {
                check(calls(method).stream().noneMatch(call -> call.name.equals("SDL_SetCursor")
                                || call.name.equals("glfwSetCursor") || call.name.equals("glfwCreateStandardCursor")),
                        node.name + "." + method.name + " leaves native cursor ownership to Minecraft");
            }
        }
    }

    private static void readoutContracts() throws Exception {
        ClassNode value = readClass(SETTINGS + "ValueComponent");
        ClassNode menu = readClass("vorga/phazeclient/implement/menu/MenuScreen");
        for (ClassNode gui : List.of(value, menu)) {
            check(gui.methods.stream().flatMap(method -> calls(method).stream()).noneMatch(call -> call.owner.equals(OVERLAY)),
                    "GUI sliders and menu neither announce nor render nor hide the chat-only readout");
        }
        check(calls(method(value, "changeValue")).stream().anyMatch(call -> call.name.equals("applySnap")),
                "removing the popup preserves slider magnetic snapping");
        check(calls(method(value, "render")).stream().anyMatch(call -> call.owner.endsWith("/MsdfRenderer")
                        && call.name.equals("renderText")), "ordinary inline slider values remain visible");

        ClassNode hud = readClass("vorga/phazeclient/implement/hud/CustomHudRenderer");
        check(calls(method(hud, "snapAndAnnounceHudScale")).stream().anyMatch(call -> call.owner.equals(OVERLAY)
                        && call.name.equals("show")), "active chat HUD resizing still updates the scale readout");
        int renderCalls = 0;
        for (MethodNode method : hud.methods) {
            for (AbstractInsnNode instruction : method.instructions) {
                if (!(instruction instanceof MethodInsnNode call) || !call.owner.equals(OVERLAY)
                        || !call.name.equals("render")) continue;
                renderCalls++;
                boolean chatGuard = false;
                int renderIndex = method.instructions.indexOf(instruction);
                for (AbstractInsnNode guard : method.instructions) {
                    if (method.instructions.indexOf(guard) >= renderIndex) break;
                    if (guard instanceof TypeInsnNode type && type.getOpcode() == Opcodes.INSTANCEOF
                            && type.desc.equals("net/minecraft/client/gui/screens/ChatScreen")) {
                        AbstractInsnNode branch = guard.getNext();
                        while (branch != null && branch.getOpcode() < 0) branch = branch.getNext();
                        chatGuard |= branch instanceof JumpInsnNode jump && jump.getOpcode() == Opcodes.IFEQ
                                && method.instructions.indexOf(jump.label) > renderIndex;
                    }
                }
                check(chatGuard, "the HUD readout draw is guarded by an active ChatScreen");
            }
        }
        check(renderCalls == 1, "the chat scale readout is drawn exactly once outside the GUI");
    }

    private static void sidebarConfigScrollPriority() throws Exception {
        MethodNode scroll = method(readClass("vorga/phazeclient/implement/menu/MenuScreen"), "mouseScrolled");
        List<MethodInsnNode> scrollCalls = calls(scroll);
        int sidebar = -1;
        int detail = -1;
        for (int i = 0; i < scrollCalls.size(); i++) {
            MethodInsnNode call = scrollCalls.get(i);
            if (!call.name.equals("mouseScrolled")) continue;
            if (call.owner.equals("vorga/phazeclient/implement/menu/components/implement/other/BackgroundComponent")) {
                sidebar = i;
            } else if (call.owner.equals("vorga/phazeclient/implement/menu/components/implement/other/ModuleDetailComponent")) {
                detail = i;
            }
        }
        check(sidebar >= 0 && detail > sidebar,
                "sidebar config list receives the scroll wheel before Settings detail consumes it");
    }

    private static void settingsHeaderHidesBackButton() throws Exception {
        String owner = "vorga/phazeclient/implement/menu/components/implement/other/ModuleDetailComponent";
        ClassNode detail = readClass(owner);
        check(calls(method(detail, "hasBackButton")).stream().anyMatch(call ->
                        call.owner.equals("vorga/phazeclient/implement/features/modules/client/Settings")
                                && call.name.equals("getInstance")),
                "the settings module is identified as the one detail page without a back button");
        for (String methodName : List.of("renderHeader", "isInteractiveHover", "mouseClicked")) {
            check(calls(method(detail, methodName)).stream().anyMatch(call ->
                            call.owner.equals(owner) && call.name.equals("hasBackButton")),
                    "hidden settings back button is consistently handled by " + methodName);
        }
    }

    private static void messengerContracts() throws Exception {
        String owner = "vorga/phazeclient/implement/menu/components/implement/other/MessengerViewComponent";
        ClassNode messenger = readClass(owner);
        for (String name : List.of("renderNavigation", "renderCompactFriend", "renderConversationHeader",
                "renderConversationCard", "renderFriendRequestCard", "renderSelectableUser",
                "renderMessage", "renderInput", "renderActionButton", "renderRequestActionButton")) {
            check(calls(method(messenger, name)).stream().anyMatch(call -> call.owner.equals(owner)
                            && call.name.equals("animatedHover")),
                    "messenger interactive control has an independent smooth hover: " + name);
        }
        check(constant(messenger, "HOVER_MS") == 170.0F,
                "messenger hover uses the same 170 ms duration as module-setting rows");
        check(calls(method(messenger, "animatedHover")).stream().anyMatch(call -> call.name.equals("getOutputFloat")),
                "messenger samples hover without allocating boxed animation output");
        check(messenger.methods.stream().filter(method -> method.name.startsWith("lambda$animatedHover"))
                        .flatMap(method -> calls(method).stream()).anyMatch(call -> call.name.equals("setDirectionAndFinish")),
                "new hover states start at a finished idle state instead of flashing on first render");

        MethodNode conversationHeader = method(messenger, "renderConversationHeader");
        MethodNode moduleHeader = method(readClass(
                "vorga/phazeclient/implement/menu/components/implement/other/ModuleDetailComponent"), "renderHeader");
        for (MethodNode header : List.of(conversationHeader, moduleHeader)) {
            boolean usesMissingGlyph = false;
            for (AbstractInsnNode instruction : header.instructions) {
                usesMissingGlyph |= instruction instanceof LdcInsnNode literal && "‹".equals(literal.cst);
            }
            check(!usesMissingGlyph && calls(header).stream().anyMatch(call -> call.owner.equals(
                            "vorga/phazeclient/implement/menu/UiMsdfIconAtlas") && call.name.equals("renderBackArrow")),
                    "conversation and module headers draw the same MSDF back arrow, not a missing font glyph");
        }
        try (InputStream manifest = GuiInteractionChecks.class.getClassLoader()
                .getResourceAsStream("assets/phaze/msdf/ui_icons.json")) {
            check(manifest != null && new String(manifest.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
                            .matches("(?s).*\"id\":\"minecraft:textures/back_arrow.png\"[^}]*\\}[^}]*\"inkBounds\".*"),
                    "the back arrow is in the MSDF icon atlas with its visible stroke bounds");
        }

        String style = "vorga/phazeclient/implement/menu/MenuStyle";
        for (String paletteMethod : List.of("settingSurface", "settingOutline")) {
            check(messenger.methods.stream().filter(method -> method.name.equals("drawChatCard"))
                            .flatMap(method -> calls(method).stream()).anyMatch(call -> call.owner.equals(style)
                                    && call.name.equals(paletteMethod)),
                    "messenger cards reuse the shared setting palette: " + paletteMethod);
        }
        check(calls(method(messenger, "drawStatus")).stream().noneMatch(call -> call.owner.endsWith("/ShapeProperties")),
                "online and offline labels no longer draw status dots");
        check(calls(method(messenger, "drawStatus")).stream().anyMatch(call -> call.name.equals("drawText")),
                "removing status dots retains the localized status text");
        boolean dotSpacing = false;
        for (AbstractInsnNode instruction : method(messenger, "drawCenteredStatus").instructions) {
            if (instruction instanceof LdcInsnNode constant && Float.valueOf(7.0F).equals(constant.cst)) {
                dotSpacing = true;
            }
        }
        check(!dotSpacing, "centered status labels do not reserve the removed dot's horizontal space");
        for (String name : List.of("renderCenter", "mouseClicked")) {
            check(calls(method(messenger, name)).stream().anyMatch(call -> call.owner.equals(owner)
                            && call.name.equals("listBottom")),
                    "rendering and clicks share the same list viewport: " + name);
        }
        MethodNode center = method(messenger, "renderCenter");
        int onlineReads = 0;
        for (AbstractInsnNode instruction : center.instructions) {
            if (!(instruction instanceof MethodInsnNode call) || !call.name.equals("getOnlineCount")) continue;
            onlineReads++;
            int readIndex = center.instructions.indexOf(instruction);
            boolean globalGuard = false;
            for (AbstractInsnNode guard : center.instructions) {
                if (center.instructions.indexOf(guard) >= readIndex) break;
                if (!(guard instanceof FieldInsnNode field) || field.getOpcode() != Opcodes.GETSTATIC
                        || !field.owner.equals(owner + "$Section") || !field.name.equals("GLOBAL")) continue;
                AbstractInsnNode branch = guard.getNext();
                while (branch != null && branch.getOpcode() < 0) branch = branch.getNext();
                globalGuard |= branch instanceof JumpInsnNode jump && jump.getOpcode() == Opcodes.IF_ACMPNE
                        && center.instructions.indexOf(jump.label) > readIndex;
            }
            check(globalGuard, "the header online counter is guarded by the Global Chat section");
        }
        check(onlineReads > 0, "Global Chat retains its online counter");
    }

    private static void messengerCardBounds() throws Exception {
        ClassNode messenger = readClass("vorga/phazeclient/implement/menu/components/implement/other/MessengerViewComponent");
        check(constant(messenger, "DIRECT_CARD_HEIGHT") == constant(messenger, "FRIEND_CARD_HEIGHT")
                        && constant(messenger, "DIRECT_CARD_HEIGHT") < 44.0F,
                "direct-message cards are compact and match friend-card height");
        float cardHeight = constant(messenger, "FRIEND_CARD_HEIGHT");
        check(cardHeight == AbstractSettingComponent.ROW_HEIGHT,
                "friend and direct-message cards match the module-setting row height");
        float avatarSize = constant(messenger, "CARD_AVATAR_SIZE");
        float avatarInset = constant(messenger, "CARD_AVATAR_INSET");
        check(avatarSize > 0.0F && avatarSize < cardHeight,
                "compact friend-card avatars fit inside the setting-height row");
        check(Math.abs(avatarInset - (cardHeight - avatarInset - avatarSize)) < 0.0001F,
                "friend-card avatars have equal top, bottom and left padding");
        check(constant(messenger, "CARD_TEXT_INSET") > avatarInset + avatarSize,
                "compact friend-card text remains separated from the avatar");
        float lineStep = constant(messenger, "CARD_TEXT_LINE_STEP");
        check(lineStep == 10.0F, "friend-card names and statuses retain their existing line spacing");
        for (float[] textLayout : new float[][]{
                {constant(messenger, "DIRECT_CARD_NAME_OFFSET"), 5.2F}
        }) {
            float textTop = textLayout[0];
            float textBottom = textTop + lineStep + textLayout[1];
            check(textTop > 0.0F && textBottom < cardHeight,
                    "both lines fit inside compact friend and direct-message cards");
            check(Math.abs(textTop - (cardHeight - textBottom)) < 0.0001F,
                    "friend-card names and their second line remain vertically centered");
        }
        float nameOffset = constant(messenger, "COMPACT_FRIEND_NAME_OFFSET");
        float statusOffset = constant(messenger, "COMPACT_FRIEND_STATUS_OFFSET");
        check(Math.abs(statusOffset - nameOffset - 7.0F) < 0.0001F,
                "sidebar friend names and statuses retain their existing line spacing");
        check(Math.abs(nameOffset - (18.0F - statusOffset - 4.8F)) < 0.0001F,
                "sidebar friend text has equal top and bottom card padding");
        check(nameOffset > 1.0F && statusOffset > 8.0F,
                "sidebar friend names and statuses move down together");
        float backSize = constant(messenger, "DIRECT_BACK_SIZE");
        float backInset = constant(messenger, "DIRECT_BACK_INSET");
        float backHeight = constant(messenger, "DIRECT_HEADER_HEIGHT");
        float backIconSize = constant(messenger, "DIRECT_BACK_ICON_SIZE");
        check(backHeight == 27.0F && Math.abs(backSize - (backHeight - backInset * 2.0F)) < 0.0001F,
                "the conversation back button is a square with equal header insets");
        check(backIconSize == 10.0F && backIconSize > 7.5F,
                "the conversation back arrow is slightly larger than the module-settings arrow");
        check(backIconSize < backSize,
                "the back arrow stays within its square hover surface");
        float[][] layouts = {
                {constant(messenger, "BLOCKED_ROW_HEIGHT"), constant(messenger, "BLOCKED_ROW_STEP")},
                {constant(messenger, "DIRECT_CARD_HEIGHT"), constant(messenger, "DIRECT_ROW_STEP")},
                {constant(messenger, "REQUEST_CARD_HEIGHT"), constant(messenger, "REQUEST_ROW_STEP")}
        };
        float headerInset = constant(messenger, "HEADER_TEXT_INSET");
        messenger.superName = "java/lang/Object";
        messenger.fields.clear();
        messenger.methods.removeIf(method -> !List.of("inside", "cardIndex", "listBottom", "headerRightTextX").contains(method.name));
        Class<?> bounds = new OfflineClasses().define(messenger);
        Method card = bounds.getDeclaredMethod("cardIndex", double.class, double.class,
                float.class, float.class, float.class, float.class, float.class, float.class, int.class);
        Method bottom = bounds.getDeclaredMethod("listBottom", float.class, float.class, boolean.class);
        Method headerRight = bounds.getDeclaredMethod("headerRightTextX", float.class, float.class, float.class);
        card.setAccessible(true);
        bottom.setAccessible(true);
        headerRight.setAccessible(true);
        for (float width : new float[]{120.0F, 240.0F, 360.0F}) {
            float textWidth = 30.5F;
            float textX = (float) headerRight.invoke(null, 100.0F, width, textWidth);
            check(Math.abs(100.0F + width - textX - textWidth - headerInset) < 0.0001F,
                    "header online text has the same right padding as the title's left padding");
        }
        check((float) bottom.invoke(null, 50.0F, 240.0F, false) == 288.0F,
                "lists without a composer use the full content height");
        check((float) bottom.invoke(null, 50.0F, 240.0F, true) == 267.0F,
                "message lists leave the same composer height and gap in rendering and hit tests");
        for (float[] layout : layouts) {
            float height = layout[0];
            float step = layout[1];
            float listBottom = 50.0F + step * 2.0F + height;
            for (int index = 0; index < 3; index++) {
                double rowY = 50.0F + index * step;
                check((int) card.invoke(null, 110.0D, rowY + height / 2.0F,
                                100.0F, 50.0F, 240.0F, height, step, listBottom, 3) == index,
                        "each compact card selects its own row");
                check((int) card.invoke(null, 110.0D, rowY + height + 2.0F,
                                100.0F, 50.0F, 240.0F, height, step, listBottom, 3) == -1,
                        "card gaps are not clickable");
            }
            check((int) card.invoke(null, 110.0D, 50.0D + step * 2.0F + height / 2.0F,
                            100.0F, 50.0F, 240.0F, height, step, listBottom - 1.0F, 3) == -1,
                    "a last card that cannot be rendered fully cannot be clicked invisibly");
            check((int) card.invoke(null, 99.0D, 51.0D,
                            100.0F, 50.0F, 240.0F, height, step, listBottom, 3) == -1,
                    "clicking outside the card's horizontal bounds does not select it");
        }
    }

    private static float constant(ClassNode node, String name) {
        return ((Number) node.fields.stream().filter(field -> field.name.equals(name))
                .findFirst().orElseThrow().value).floatValue();
    }

    private static final class OfflineClasses extends ClassLoader {
        OfflineClasses() {
            super(GuiInteractionChecks.class.getClassLoader());
        }

        Class<?> define(ClassNode node) {
            ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            byte[] bytes = writer.toByteArray();
            return defineClass(node.name.replace('/', '.'), bytes, 0, bytes.length);
        }
    }

    private static ClassNode readClass(String name) throws Exception {
        try (InputStream input = GuiInteractionChecks.class.getClassLoader().getResourceAsStream(name + ".class")) {
            if (input == null) throw new AssertionError("Missing class: " + name);
            ClassNode node = new ClassNode(Opcodes.ASM9);
            new ClassReader(input).accept(node, ClassReader.SKIP_DEBUG);
            return node;
        }
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(method -> method.name.equals(name)).findFirst().orElseThrow();
    }

    private static List<MethodInsnNode> calls(MethodNode method) {
        List<MethodInsnNode> calls = new ArrayList<>();
        for (AbstractInsnNode instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call) calls.add(call);
        }
        return calls;
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
