package vorga.phazeclient.test;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

import java.util.*;

import static vorga.phazeclient.test.MixinTargetChecks.list;
import static vorga.phazeclient.test.MixinTargetChecks.value;

/** Static sites in the pinned, untransformed 26.3 classes. Counts precede ordinal selection. */
final class InjectionPoints {
    private record Site(String kind, int count, int ordinal) {
        Site(String kind, int count) { this(kind, count, -1); }
    }

    // Single, unnumbered sites are the default. Pin the ordinal too: a different, still valid
    // ordinal can affect a different box, nametag, or arm pose without changing the count.
    private static final Map<String, Site> REVIEWED = Map.ofEntries(
            // Native default-item branch: other equip/swing sites are crossbow/use/spin.
            Map.entry("HeldItemRendererMixin.phaze$oldDefaultPose:submitArmWithItem", new Site("INVOKE", 5, 4)),
            Map.entry("EntityHitboxDebugRendererMixin.phaze$hideVanillaLookLine:showHitboxes", new Site("INVOKE", 2, 0)),
            Map.entry("EntityHitboxDebugRendererMixin.phaze$hideVanillaEyeLineBox:showHitboxes", new Site("INVOKE", 4, 2)),
            // Native extraction graph: both GUI draw ranges, label depth/normal passes,
            // scoreboard fills and title/header/row/footer extraction are independently pinned.
            Map.entry("GuiRendererPhazeMixin.phaze$replaySegments:draw", new Site("INVOKE", 2)),
            Map.entry("EntityRendererMixin.phaze$decorateNametag:submitNameDisplay", new Site("INVOKE", 2)),
            Map.entry("SubmitNodeCollectionNametagMixin.phaze$drawNametagOverBackdrop:submitNameTag", new Site("INVOKE", 2)),
            Map.entry("PlayerListHudMixin.phaze$headerColor:extractRenderState", new Site("CONSTANT", 3, 0)),
            Map.entry("PlayerListHudMixin.phaze$backgroundColor:extractRenderState", new Site("CONSTANT", 3, 1)),
            Map.entry("PlayerListHudMixin.phaze$footerColor:extractRenderState", new Site("CONSTANT", 3, 2)),
            Map.entry("PlayerListHudMixin.phaze$rowColor:extractRenderState", new Site("INVOKE", 4, 2)),
            Map.entry("WorldRendererMixin.phaze$tintOutline:submitBlockOutline", new Site("INVOKE", 2)),
            Map.entry("WorldRendererMixin.phaze$bufferBlockOutline:submitBlockOutline", new Site("INVOKE", 2)),
            Map.entry("ChatScreenInputFieldMixin.phaze$armChatDrag:mouseClicked", new Site("RETURN", 3)),
            Map.entry("HeldItemRendererMixin.phaze$suppressShieldUsing:submitArmWithItem", new Site("FIELD", 2)),
            Map.entry("ResourcePackEntryPreviewMixin.phaze$renderPackPreview:extractContent", new Site("FIELD", 6, 0)),
            Map.entry("InactivityFpsLimiterMixin.phaze$applyCustomGuiFpsLimit:getFramerateLimit", new Site("CONSTANT", 1)),
            Map.entry("EntityHitboxDebugRendererMixin.phaze$customHitbox:showHitboxes", new Site("INVOKE", 4, 0)),
            Map.entry("InjectionPointFixture.ordinalProbe:drawHitbox", new Site("INVOKE", 4, 2)),
            Map.entry("FullLoggingCrosshairMixin.phaze$fullLogTarget:pick", new Site("RETURN", 3)),
            Map.entry("FullLoggingHudMixin.phaze$fullLogHudTransform:setHudPositionRatio", new Site("RETURN", 2)),
            Map.entry("FullLoggingInteractionMixin.phaze$fullLogMineReturn:startDestroyBlock", new Site("RETURN", 3)),
            Map.entry("FullLoggingInteractionMixin.phaze$fullLogMineReturn:continueDestroyBlock", new Site("RETURN", 5)),
            Map.entry("FullLoggingInteractionMixin.phaze$fullLogBreak:destroyBlock", new Site("RETURN", 5)),
            Map.entry("FullLoggingInteractionMixin.phaze$fullLogUseBlockReturn:useItemOn", new Site("RETURN", 2)),
            Map.entry("FullLoggingInteractionMixin.phaze$fullLogUseItemReturn:useItem", new Site("RETURN", 2)),
            Map.entry("VanillaOverlayMixin.phaze$rememberSidebarEdge:displayScoreboardSidebar", new Site("INVOKE", 2, 0)),
            Map.entry("VanillaOverlayMixin.phaze$hideOwnNickInSidebar:displayScoreboardSidebar", new Site("INVOKE", 3)),
            Map.entry("InGameHudMixin.phaze$slideSelection:extractItemHotbar", new Site("INVOKE", 5, 1)),
            Map.entry("PvpSwingMixin.phaze$observeSwing:startAttack", new Site("INVOKE", 1)),
            Map.entry("BossBarHudMixin.phaze$tintProgress:extractBar", new Site("INVOKE", 2)),
            Map.entry("PlayerEntityRendererMixin.phaze$decoratePlayerNametagText:submitNameDisplay", new Site("INVOKE", 2, 1)),
            Map.entry("PlayerListHudMixin.phaze$disableHeader:extractRenderState", new Site("FIELD", 2)),
            Map.entry("PlayerListHudMixin.phaze$disableFooter:extractRenderState", new Site("FIELD", 2)),
            Map.entry("PlayerListHudMixin.phaze$pingSlotWidth:extractRenderState", new Site("CONSTANT", 1)),
            Map.entry("PlayerListHudMixin.phaze$pushTabSlide:extractRenderState", new Site("FIELD", 2, 0)),
            Map.entry("PlayerListHudMixin.phaze$editTabName:getNameForDisplay", new Site("RETURN", 2)),
            Map.entry("PlayerListHudMixin.phaze$fadeTabFill:extractRenderState", new Site("INVOKE", 4)),
            Map.entry("PlayerListHudMixin.phaze$fadeTabOrderedText:extractRenderState", new Site("INVOKE", 2)),
            Map.entry("PlayerListHudMixin.phaze$fadeTabGuiTexture:extractTablistHearts", new Site("INVOKE", 6)),
            Map.entry("EquipmentRendererMixin.phaze$applyOverlayToArmor:renderLayers", new Site("INVOKE", 3)),
            Map.entry("ChatHudMixin.phaze$expandHistoryLimit:addMessageToDisplayQueue", new Site("CONSTANT", 1)),
            Map.entry("ChatHudMixin.phaze$expandHistoryLimit:addMessageToQueue", new Site("CONSTANT", 1)),
            Map.entry("ChatHudMixin.phaze$expandHistoryLimit:addRecentChat", new Site("CONSTANT", 1)),
            Map.entry("ScreenOpenMixin.phaze$replaceGeneratedTitleScreen:setScreen", new Site("STORE", 3)),
            Map.entry("CameraMixin.phaze$smoothCameraRotation:alignWithEntity", new Site("INVOKE", 4)),
            Map.entry("CameraMixin.phaze$freeLookRotation:alignWithEntity", new Site("INVOKE", 4)),
            Map.entry("CameraMixin.phaze$rewriteSubmersionType:getFluidInCamera", new Site("RETURN", 5)),
            Map.entry("ScrollableWidgetSmoothScrollMixin.phaze$dragTail:mouseDragged", new Site("RETURN", 2)),
            Map.entry("LightmapTextureManagerBrightMixin.phaze$injectFullBright:extract", new Site("INVOKE", 3)),
            Map.entry("LivingEntityMixin.phaze$modifySwingDuration:getModifiedSwingDuration", new Site("RETURN", 3)),
            Map.entry("ExordiumBufferInstanceMixin.phaze$afterRenderBuffer:renderBuffer", new Site("RETURN", 5)),
            Map.entry("ExordiumBufferInstanceMixin.phaze$afterPostRender:postRender", new Site("RETURN", 2)),
            Map.entry("ExordiumBufferInstanceMixin.phaze$beforeRenderBuffer:renderBuffer", new Site("HEAD", 1)),
            Map.entry("ExordiumHudBufferMixin.phaze$refreshBossBar:prepare", new Site("HEAD", 1)),
            Map.entry("ExordiumHudBufferMixin.phaze$suppressCachedBossBar:drawCached", new Site("HEAD", 1)),
            Map.entry("ExordiumBufferedComponentMixin.phaze$deferAnimatedTexture:renderBuffer", new Site("HEAD", 1)),
            Map.entry("ExordiumDelayedRenderCallManagerMixin.phaze$renderAnimatedCachedTextures:renderComponents", new Site("HEAD", 1)),
            Map.entry("ExordiumMainBufferMixin.phaze$prepareFreshHud:skipGuiRendering", new Site("INVOKE", 1)),
            Map.entry("ExordiumMainBufferMixin.phaze$captureFreshHud:renderBuffer", new Site("INVOKE", 1)),
            Map.entry("HeldItemRendererMixin.phaze$applyHandOffset:submitArmWithItem", new Site("INVOKE", 1, 0)),
            Map.entry("HeldItemRendererMixin.phaze$applyHandTweaks:submitArmWithItem", new Site("INVOKE", 2)),
            
            Map.entry("HeldItemRendererMixin.phaze$skipHandSway:submitHandsWithItems", new Site("INVOKE", 2)),
            Map.entry("IrisSkyColorUniformMixin.phaze$tintIrisSkyColor:getSkyColor", new Site("RETURN", 2)));

    // Test probes deliberately observe every exit, including early null/cache-miss returns.
    // Counts pin the actual native control flow; numbered invokes pin the real operation.
    private static final Map<String, Site> TEST_REVIEWED = Map.ofEntries(
            Map.entry("BossBarTestMixins$ForeignHooks.foreignTexture:extractBar", new Site("INVOKE", 2, 0)),
            Map.entry("BossBarTestMixins$Buffers.observeCapture:afterBufferRender", new Site("RETURN", 4)),
            Map.entry("BossBarTestMixins$Buffers.observeCache:deferBufferedComponent", new Site("RETURN", 5)),
            Map.entry("HudCallbackTestMixins$Poll.phazeTest$button:sampleFrame", new Site("INVOKE", 2)),
            Map.entry("HudEditorTestMixins$Batch.capture:openCapture", new Site("RETURN", 2)),
            Map.entry("HudEditorTestMixins$Child.capture:openCapture", new Site("RETURN", 3)),
            Map.entry("HudEffectsBenchmarkMixins$Batch.phaze$benchmarkBatch:openCapture", new Site("RETURN", 2)),
            Map.entry("HudEffectsBenchmarkMixins$Child.phaze$benchmarkChild:openCapture", new Site("RETURN", 3)),
            Map.entry("HudEffectsBenchmarkMixins$Commit.phaze$benchmarkCommit:close", new Site("RETURN", 2)),
            Map.entry("HudEffectsBenchmarkMixins$WorldSnapshot.phaze$benchmarkBlurEnd:captureBaseFrameForBlur", new Site("RETURN", 2)),
            Map.entry("HudEffectsBenchmarkMixins$Text.phaze$end:layout", new Site("RETURN", 4)),
            Map.entry("HudEffectsBenchmarkMixins$Geometry.phaze$end:drawSolid", new Site("RETURN", 2)),
            Map.entry("LowHealthOverlayTestMixins$Warning.end:render", new Site("RETURN", 4)),
            Map.entry("WorldRenderBenchmarkTestMixins$ClientLoop.frameEnd:renderFrame", new Site("RETURN", 2)),
            Map.entry("WorldRenderBenchmarkTestMixins$Predictions.leave:render", new Site("RETURN", 4)),
            Map.entry("WorldRenderBenchmarkTestMixins$PredictionOutputs.emittedPackedLine:emitSegment", new Site("RETURN", 2)),
            Map.entry("WorldRenderBenchmarkTestMixins$PredictionOutputs.trail:trail", new Site("RETURN", 2)),
            Map.entry("WorldRenderBenchmarkTestMixins$PredictionOutputs.marker:sphere", new Site("RETURN", 2)),
            Map.entry("WorldRenderBenchmarkTestMixins$Circles.circle:drawCircle", new Site("RETURN", 3)),
            Map.entry("WorldRenderBenchmarkTestMixins$Hitboxes.hitbox:showHitboxes", new Site("INVOKE", 4, 0)),
            Map.entry("WorldRenderBenchmarkTestMixins$Inventory.leave:renderInventoryHud", new Site("RETURN", 4)),
            Map.entry("WorldRenderBenchmarkTestMixins$InventoryDisplay.displayed:drawRegions", new Site("RETURN", 3)),
            Map.entry("WorldRenderBenchmarkTestMixins$Shulker.leave:renderPreview", new Site("RETURN", 4)));

    private final Set<String> inspected = new HashSet<>();
    private final List<String> report = new ArrayList<>();

    List<String> report() { return report; }

    void finish(Set<String> absent, List<String> errors) {
        for (String site : new TreeSet<>(REVIEWED.keySet())) {
            if (!site.startsWith("InjectionPointFixture.") && !inspected.contains(site) && !absent.contains(site.substring(0, site.indexOf('.')))) {
                errors.add("Stale injection point contract " + site);
            }
        }
    }

    void finishSelected(Set<String> mixins, List<String> errors) {
        for (String site : TEST_REVIEWED.keySet()) {
            if (mixins.contains(site.substring(0, site.indexOf('.'))) && !inspected.contains(site))
                errors.add("Stale test injection point contract " + site);
        }
    }

    List<Integer> select(String mixin, MethodNode handler, AnnotationNode injector, MethodNode host,
                         AnnotationNode at, String owner) {
        String site = mixin + "." + handler.name + ":" + host.name;
        String id = Objects.toString(value(at, "slice"), "");
        int start = 0, end = host.instructions.size() - 1;
        boolean sliced = false;
        for (Object item : list(value(injector, "slice"))) {
            var slice = (AnnotationNode) item;
            if (!id.equals(Objects.toString(value(slice, "id"), ""))) continue;
            if (sliced) throw new IllegalArgumentException("duplicate @Slice " + id);
            sliced = true;
            start = boundary(site, "from", host, slice, start);
            end = boundary(site, "to", host, slice, end);
        }
        if (!sliced && !id.isEmpty()) throw new IllegalArgumentException("missing @Slice " + id);
        if (end < start) throw new IllegalArgumentException("empty or reversed slice [" + start + ", " + end + "]");
        int slot = -1, storeOpcode = -1;
        if ("STORE".equals(value(at, "value"))) {
            Type type = Type.getReturnType(handler.desc);
            slot = ArgumentSelectors.selectedSlot(host, injector, type);
            if (slot < 0) throw new IllegalArgumentException("STORE requires a unique argument slot");
            storeOpcode = type.getOpcode(Opcodes.ISTORE);
        }
        var candidates = candidates(host, at, start, end, slot, storeOpcode);
        var selected = reviewed(site, host, at, candidates);
        report.add(site + host.desc + " in " + owner + " @" + value(at, "value") + " "
                + Objects.toString(value(at, "target"), Objects.toString(value(at, "args"), ""))
                + " candidates=" + candidates.size() + " ordinal=" + ordinal(at) + " selected=" + selected.size());
        return selected;
    }

    private int boundary(String site, String key, MethodNode host, AnnotationNode slice, int fallback) {
        if (!(value(slice, key) instanceof AnnotationNode at)) return fallback;
        var found = candidates(host, at, 0, host.instructions.size() - 1, -1, -1);
        var selected = reviewed(site + "/" + key, host, at, found);
        if (selected.size() != 1) throw new IllegalArgumentException("ambiguous slice " + key);
        return selected.getFirst();
    }

    private List<Integer> reviewed(String site, MethodNode host, AnnotationNode at, List<Integer> candidates) {
        String kind = Objects.toString(value(at, "value"));
        int ordinal = ordinal(at);
        Map<String, Site> contracts = System.getProperty("phaze.port.testConfigs") != null && !site.startsWith("InjectionPointFixture.") ? TEST_REVIEWED : REVIEWED;
        Site expected = contracts.getOrDefault(site, new Site(kind, 1));
        inspected.add(site);
        // Each GUI component has independent early returns. Check the declarations separately.
        boolean guiReturns = site.startsWith("FullLoggingGuiMixin.") && kind.equals("RETURN");
        if (!kind.equals(expected.kind) || ordinal != expected.ordinal || candidates.isEmpty()
                || (!guiReturns && candidates.size() != expected.count)) {
            throw new IllegalArgumentException(site + " got " + new Site(kind, candidates.size(), ordinal)
                    + " before ordinal, expected " + expected);
        }
        if (kind.equals("CONSTANT")) {
            int expectedValue = switch (site) {
                case "PlayerListHudMixin.phaze$pingSlotWidth:extractRenderState" -> 13;
                case "PlayerListHudMixin.phaze$headerColor:extractRenderState", "PlayerListHudMixin.phaze$backgroundColor:extractRenderState", "PlayerListHudMixin.phaze$footerColor:extractRenderState" -> Integer.MIN_VALUE;
                case "InactivityFpsLimiterMixin.phaze$applyCustomGuiFpsLimit:getFramerateLimit" -> 60;
                case "ChatHudMixin.phaze$expandHistoryLimit:addMessageToDisplayQueue",
                     "ChatHudMixin.phaze$expandHistoryLimit:addMessageToQueue",
                     "ChatHudMixin.phaze$expandHistoryLimit:addRecentChat" -> 100;
                default -> throw new IllegalArgumentException("unreviewed CONSTANT " + site);
            };
            if (intConstant(at) != expectedValue) throw new IllegalArgumentException(site + " expected intValue=" + expectedValue);
        }
        if (ordinal >= candidates.size()) throw new IllegalArgumentException(site + " invalid ordinal " + ordinal);
        var selected = ordinal < 0 ? candidates : List.of(candidates.get(ordinal));
        String shift = value(at, "shift") instanceof String[] pair ? pair[1] : "NONE";
        int offset = switch (shift) {
            case "NONE" -> 0;
            case "BEFORE" -> -1;
            case "AFTER" -> 1;
            default -> throw new IllegalArgumentException("unsupported shift " + shift);
        };
        if (offset == 0) return selected;
        if (selected.getFirst() + offset < 0 || selected.getLast() + offset >= host.instructions.size()) {
            throw new IllegalArgumentException("shift " + shift + " outside method");
        }
        return selected.stream().map(index -> index + offset).toList();
    }

    static boolean withinBounds(int count, int require, int allow) {
        // Even require=0 must be present in the pinned jar. Only a missing optional target class
        // or a component without a declared GUI override is handled outside this check.
        int minimum = Math.max(1, require);
        return count >= minimum && count <= Math.max(minimum, allow);
    }

    private static int ordinal(AnnotationNode at) {
        return value(at, "ordinal") instanceof Integer index ? index : -1;
    }

    private static int intConstant(AnnotationNode at) {
        var args = list(value(at, "args"));
        if (args.size() == 1 && args.getFirst() instanceof String text && text.startsWith("intValue=")) {
            return Integer.parseInt(text.substring("intValue=".length()));
        }
        throw new IllegalArgumentException("unsupported CONSTANT " + args);
    }

    static List<Integer> candidates(MethodNode host, AnnotationNode at, int first, int last, int slot, int storeOpcode) {
        String selector = Objects.toString(value(at, "target"), "");
        String kind = Objects.toString(value(at, "value"), "");
        int opcode = value(at, "opcode") instanceof Integer number ? number : -1;
        int constant = kind.equals("CONSTANT") ? intConstant(at) : 0;
        int returnOpcode = Type.getReturnType(host.desc).getOpcode(Opcodes.IRETURN);
        var found = new ArrayList<Integer>();
        for (int i = first; i <= last; i++) {
            var insn = host.instructions.get(i);
            if (opcode >= 0 && insn.getOpcode() != opcode) continue;
            boolean match = switch (kind) {
                case "HEAD" -> i == first;
                case "RETURN", "TAIL" -> insn.getOpcode() == returnOpcode;
                case "INVOKE" -> insn instanceof MethodInsnNode call
                        && selector.equals("L" + call.owner + ";" + call.name + call.desc);
                case "FIELD" -> insn instanceof FieldInsnNode field
                        && selector.equals("L" + field.owner + ";" + field.name + ":" + field.desc);
                case "NEW" -> insn instanceof TypeInsnNode type && type.getOpcode() == Opcodes.NEW
                        && (selector.equals(type.desc) || selector.equals("L" + type.desc + ";"));
                case "CONSTANT" -> Integer.valueOf(constant).equals(integerValue(insn));
                case "STORE" -> insn instanceof VarInsnNode var && var.var == slot && var.getOpcode() == storeOpcode;
                default -> throw new IllegalArgumentException("unsupported @At(" + kind + ")");
            };
            if (match) found.add(i);
        }
        return kind.equals("TAIL") && !found.isEmpty() ? List.of(found.getLast()) : found;
    }

    private static Integer integerValue(AbstractInsnNode instruction) {
        int opcode = instruction.getOpcode();
        if (opcode >= Opcodes.ICONST_M1 && opcode <= Opcodes.ICONST_5) return opcode - Opcodes.ICONST_0;
        if (opcode == Opcodes.BIPUSH || opcode == Opcodes.SIPUSH) return ((IntInsnNode) instruction).operand;
        if (instruction instanceof LdcInsnNode ldc && ldc.cst instanceof Integer number) return number;
        return null;
    }
}
