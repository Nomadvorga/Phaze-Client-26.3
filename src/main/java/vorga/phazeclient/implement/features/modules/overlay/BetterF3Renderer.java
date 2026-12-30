package vorga.phazeclient.implement.features.modules.overlay;

import vorga.phazeclient.implement.features.modules.chat.StreamerMode;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.SharedConstants;
import net.minecraft.client.ClientBrandRetriever;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.components.EditBox;

import vorga.phazeclient.implement.features.modules.overlay.BetterF3.Panel;
import vorga.phazeclient.implement.features.modules.overlay.BetterF3Layout.Box;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;

import java.time.LocalTime;
import java.util.*;

public final class BetterF3Renderer {
    private static final Map<String, ArrayDeque<Integer>> history = new HashMap<>();
    private static long sampleTime;
    private static java.lang.ref.WeakReference<Object> world = new java.lang.ref.WeakReference<>(null);
    private static Panel dragging;
    private static int grabX, grabY;
    private static boolean mouseWasDown;

    private record Row(String label, String value, int labelWidth, int width) {}
    private static final class Block {
        final Panel panel;
        final float progress;
        final List<Row> rows = new ArrayList<>();
        int width;
        boolean selected;

        Block(Panel panel, float progress) { this.panel = panel; this.progress = progress; }
    }

    private final Minecraft mc = Minecraft.getInstance();
    private final BetterF3 mod = BetterF3.getInstance();
    private final List<Block> blocks = new ArrayList<>();
    private Panel source;
    private float chartProgress;
    private boolean editing, down;
    private int mouseX, mouseY, maxWidth;

    public static void render(GuiGraphicsExtractor context) { render(PhazeGraphics.of(context)); }
    public static void outsideDebug(GuiGraphicsExtractor context, Minecraft client) { outsideDebug(PhazeGraphics.of(context), client); }
    public static void render(PhazeGraphics context) { draw(context, true); }

    public static void outsideDebug(PhazeGraphics context, Minecraft client) {
        if (client.gui.hud.isHidden() || client.debugEntries.isOverlayVisible()) return;
        BetterF3 mod = BetterF3.getInstance();
        if (!mod.isEnabled()) return;
        if (mod.alwaysShow.isValue() || (!mod.onlyMovers.isValue() && client.gui.screen() instanceof ChatScreen)) {
            draw(context, false);
            return;
        }
        for (Panel panel : mod.panels) {
            if (panel.slide.active() || (panel.settings.isValue() && panel.pinned.isValue())) {
                draw(context, false);
                return;
            }
        }
    }

    static void reset(BetterF3 mod) {
        for (Panel panel : mod.panels) panel.slide.reset();
        dragging = null;
        mouseWasDown = false;
        history.clear();
        sampleTime = 0;
        world.clear();
    }

    private static void draw(PhazeGraphics context, boolean debug) {
        BetterF3 m = BetterF3.getInstance();
        Minecraft client = Minecraft.getInstance();
        if (!m.isEnabled() || client.player == null || client.level == null) {
            reset(m);
            return;
        }
        if (world.get() != client.level) {
            reset(m);
            world = new java.lang.ref.WeakReference<>(client.level);
        }
        new BetterF3Renderer().frame(context, debug, System.nanoTime());
    }

    private void frame(PhazeGraphics ctx, boolean debug, long now) {
        editing = mc.gui.screen() instanceof ChatScreen chat
                && !(chat.getFocused() instanceof EditBox text && !text.getValue().isEmpty());
        if (editing) {
            mouseX = (int)mc.mouseHandler.getScaledXPos(mc.getWindow());
            mouseY = (int)mc.mouseHandler.getScaledYPos(mc.getWindow());
            down = mc.mouseHandler.isLeftPressed();
        }
        if (!down) dragging = null;
        boolean visible = debug || mod.alwaysShow.isValue() || (editing && !mod.onlyMovers.isValue());
        for (Panel panel : mod.panels) {
            if (!panel.settings.isValue()) {
                panel.slide.reset();
                continue;
            }
            float progress = panel.slide.update(visible || panel.pinned.isValue(), now, mod.enter.getValue(), mod.exit.getValue());
            if (progress <= 0) continue;
            if (panel == mod.graphs) chartProgress = progress;
            else blocks.add(new Block(panel, progress));
        }
        maxWidth = Math.max(1, ctx.guiWidth() / 2 - 6);
        if (!blocks.isEmpty() || chartProgress > 0) paint(ctx, now);
        mouseWasDown = down;
    }

    // Gather each reading once even if it is included in several sections.
    private boolean wants(String field) {
        boolean needed = false;
        for (Block block : blocks) {
            block.selected = block.panel.accepts(source, field);
            needed |= block.selected;
        }
        return needed;
    }

    private void line(String name, Object data) {
        var font = mc.font;
        String label = name.isEmpty() ? "" : font.plainSubstrByWidth(name + ": ", maxWidth);
        int labelWidth = font.width(label);
        String value = font.plainSubstrByWidth(String.valueOf(data), maxWidth - labelWidth);
        Row row = new Row(label, value, labelWidth, labelWidth + font.width(value));
        for (Block block : blocks) {
            if (!block.selected) continue;
            block.width = Math.max(block.width, row.width);
            block.rows.add(row);
        }
    }

    private void paint(PhazeGraphics ctx, long now) {
        var p = mc.player;
        var pos = p.blockPosition();
        var network = mc.getConnection();
        var entry = network == null ? null : network.getPlayerInfo(p.getUUID());
        int ping = entry == null ? -1 : entry.getLatency();
        var bytes = mc.getDebugOverlay().getBandwidthLogger();
        int bandwidth = bytes.size() == 0 ? -1 : (int) Math.min(Integer.MAX_VALUE, bytes.get(bytes.size()-1)*20L);
        boolean reduced = mc.showOnlyReducedInfo();
        boolean hidden = reduced || StreamerMode.getInstance().isHideCoordinatesEnabled();
        source = mod.game;
        if (wants("Version")) {
            line("Minecraft", SharedConstants.getCurrentVersion().name());
            if (mod.clientBrand.isValue()) line("Client", ClientBrandRetriever.getClientModName());
        }
        if (wants("FPS")) line("FPS", mc.getFps());
        if (wants("Server")) line("Server", mc.getCurrentServer() == null ? "Singleplayer" :
                mc.getCurrentServer().ip + (ping < 0 ? "" : " ("+ping+" ms)"));
        if (wants("Bandwidth")) line("Bandwidth", bandwidth < 0 ? "N/A" : bandwidth + " B/s");
        if (wants("Time")) line("Time", LocalTime.now().withNano(0));

        source = mod.player;
        if (!reduced && wants("Biome")) line("Biome", mc.level.getBiome(pos).unwrapKey().map(k -> k.identifier().toString()).orElse("?"));
        if (wants("Coordinates")) {
            if (hidden) line("XYZ", "hidden");
            else {
                line("XYZ", String.format(Locale.ROOT, "%.3f  %.5f  %.3f", p.getX(), p.getY(), p.getZ()));
                line("Block", pos.toShortString());
                if (mod.worldName.isValue() && mc.getSingleplayerServer() != null) line("World", mc.getSingleplayerServer().getWorldData().getLevelName());
            }
        }
        if (wants("Facing") && !reduced) line("Facing", String.format(Locale.ROOT, "%s (%.1f / %.1f)",
                p.getDirection().getSerializedName(), Mth.wrapDegrees(p.getYRot()), p.getXRot()));
        if (!reduced && wants("Light")) line("Light", mc.level.getBrightness(LightLayer.SKY, pos) + " sky, " + mc.level.getBrightness(LightLayer.BLOCK, pos) + " block");
        if (wants("Chunk") && !hidden) {
            int x = pos.getX() >> 4, z = pos.getZ() >> 4;
            line("Chunk", x+" "+(pos.getY()>>4)+" "+z+(mod.region.isValue()? " [r."+(x>>5)+"."+(z>>5)+".mca]":""));
            line("Section Relative", (pos.getX()&15)+" "+(pos.getY()&15)+" "+(pos.getZ()&15));
        }
        if (wants("Dimension") && !reduced) line("Dimension", mc.level.dimension().identifier());
        source = mod.world;
        if (wants("Entities")) line("Entities", mc.level.getEntityCount());
        if (!reduced && wants("Sounds")) {
            String sounds = mc.getSoundManager().getChannelDebugString();
            line("Sounds", sounds.startsWith("Sounds:") ? sounds.substring(7).stripLeading() : sounds);
            if (mod.mood.isValue()) line("Mood", Math.round(p.getCurrentMood()*100)+"%");
        }
        if (wants("Particles")) line("Particles", mc.particleEngine.countParticles());
        if (!reduced && wants("Day")) line("Day", mc.level.getOverworldClockTime()/24000L);
        if (wants("Render Distance")) {
            line("Render Distance", mc.options.renderDistance().get());
            if (mod.simulation.isValue()) line("Simulation Distance", mc.level.getServerSimulationDistance());
        }
        if (!reduced && wants("Post Effect")) line("Post Effect", Objects.toString(mc.gameRenderer.spectatedEntityPostEffect(), "None"));

        source = mod.system;
        int gpu = (int) Math.round(mc.getGpuUtilization());
        Runtime rt = Runtime.getRuntime();
        int used = (int) ((rt.totalMemory()-rt.freeMemory()) >> 20), max = (int)(rt.maxMemory() >> 20);
        if (wants("GPU")) line("GPU", gpu < 0 ? "N/A" : gpu+"%");
        if (wants("Memory")) line("Memory", used+" / "+max+" MB");
        if (wants("System")) {
            line("Java", System.getProperty("java.version"));
            line("OS", System.getProperty("os.name")+" "+System.getProperty("os.arch"));
            line("CPU", rt.availableProcessors()+" threads");
            line("Display", mc.getWindow().getWidth()+" x "+mc.getWindow().getHeight());
            line("Renderer", RenderSystem.getDevice().getDeviceInfo().name());
        }
        if (!hidden) targets();
        renderSections(ctx);
        if (chartProgress <= 0 || mod.charts.getSelected().isEmpty()) return;
        Panel panel = mod.graphs;
        int count = Math.min(mod.charts.getSelected().size(), (ctx.guiWidth() - 1) / 65);
        if (count == 0) return;
        Box area = position(ctx, panel, count * 65 - 3, 36, panel.y.getInt(), chartProgress);
        int x = area.x() + 1, bottom = area.y() + 35;
        for (String key : mod.charts.getSelected()) {
            int value = switch (key) {
                case "FPS" -> mc.getFps(); case "Ping" -> ping; case "RAM" -> used; case "GPU" -> gpu; default -> bandwidth;
            };
            if (value < 0 || x + 60 > area.x() + area.width()) continue;
            var values = history.computeIfAbsent(key, k -> new ArrayDeque<>());
            if (now - sampleTime >= 100000000L) {
                if (values.size() == 60) values.removeFirst();
                values.addLast(value);
            }
            int peak = key.equals("RAM") && mod.maxRam.isValue() ? max : values.stream().max(Integer::compareTo).orElse(1);

            if (panel.backgroundTint() != 0) ctx.fill(x-1,bottom-35,x+61,bottom+1,panel.backgroundTint());
            ctx.drawString(mc.font, key, x, bottom-34, panel.labelTint(), panel.hasShadow());
            int sx = x+60-values.size();
            for (int n : values) {
                int height = Math.round(24f * n / Math.max(peak,1));
                ctx.fill(sx,bottom-height,sx+1,bottom,panel.valueTint());
                sx++;
            }
            x += 65;
        }
        if (now - sampleTime >= 100000000L) sampleTime = now;
    }

    private void targets() {
        source = mod.target;
        if (mc.hitResult instanceof EntityHitResult hit && wants("Target Entity")) line("Entity", BuiltInRegistries.ENTITY_TYPE.getKey(hit.getEntity().getType()));
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK && wants("Target Block")) {
            var state = mc.level.getBlockState(hit.getBlockPos());
            line("Block", hit.getBlockPos().toShortString());
            line("", BuiltInRegistries.BLOCK.getKey(state.getBlock()));
            if (mod.properties.isValue()) state.getValues().forEach(value -> line(value.property().getName(), value.value()));
            if (mod.tags.isValue()) state.typeHolder().tags().forEach(tag -> line("", "#"+tag.location()));
        }
        if (wants("Target Fluid") && mc.player.pick(mc.player.blockInteractionRange(),1,true) instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            var fluid = mc.level.getFluidState(hit.getBlockPos());
            if (fluid.isEmpty() && !mod.emptyFluid.isValue()) return;
            line("Fluid", BuiltInRegistries.FLUID.getKey(fluid.getType()));
            if (mod.fluidProperties.isValue()) fluid.getValues().forEach(value -> line(value.property().getName(), value.value()));
            if (mod.fluidTags.isValue()) fluid.typeHolder().tags().forEach(tag -> line("", "#"+tag.location()));
        }
    }

    private Box position(PhazeGraphics ctx, Panel panel, int width, int height, int offset, float progress) {
        String edge = panel.anchor.getSelected();
        int screenWidth = ctx.guiWidth(), screenHeight = ctx.guiHeight();
        int inset = edge.endsWith("Center") ? 0 : 2;
        if (dragging == panel) {
            int left = Math.clamp(mouseX - grabX, 0, Math.max(0, screenWidth - width));
            int top = Math.clamp(mouseY - grabY, 0, Math.max(0, screenHeight - height));
            int dx = edge.endsWith("Right") ? screenWidth - width - left :
                    edge.endsWith("Center") ? left - (screenWidth - width) / 2 : left;
            int dy = edge.startsWith("Bottom") ? screenHeight - height - top : top;
            int x = Math.clamp(dx - inset, -2048, 2048);
            offset = Math.clamp(dy - 1, 0, 2048);
            if (panel.x.getInt() != x) panel.x.setValue(x);
            if (panel.y.getInt() != offset) panel.y.setValue(offset);
        }
        Box area = BetterF3Layout.place(edge, screenWidth, screenHeight, width, height,
                panel.x.getInt() + inset, offset + 1, progress);
        if (editing && area.contains(mouseX, mouseY) && dragging == null) {
            ctx.fill(area.x(), area.y(), area.x() + width, area.y() + height, 0x30FFFFFF);
            if (down && !mouseWasDown) {
                dragging = panel;
                grabX = mouseX - area.x();
                grabY = mouseY - area.y();
            }
        }
        return area;
    }

    private void renderSections(PhazeGraphics ctx) {
        var font = mc.font;
        Map<String, Integer> nextRow = new HashMap<>();
        for (Block block : blocks) {
            Panel panel = block.panel;
            if (block.rows.isEmpty() && editing) {
                String name = panel.settings.getName();
                block.width = font.width(name);
                block.rows.add(new Row(name, "", block.width, block.width));
            }
            if (block.rows.isEmpty()) continue;
            String edge = panel.anchor.getSelected();
            int height = block.rows.size() * font.lineHeight;
            int offset = panel.y.getInt();
            // Keep the automatic stack for the original columns, and respect manual placement.
            if (!panel.x.isModified() && !panel.y.isModified() && !panel.anchor.isModified() && dragging != panel) {
                offset = Math.max(nextRow.getOrDefault(edge, 0), mod.compactMode.isValue() ? 0 : offset);
                nextRow.put(edge, offset + height);
            }
            Box area = position(ctx, panel, block.width + 2, height, offset, block.progress);
            String alignment = panel.alignmentFor(edge);
            int background = panel.backgroundTint(), label = panel.labelTint(), value = panel.valueTint();
            boolean shadow = panel.hasShadow();
            int y = area.y() + 1;
            for (Row row : block.rows) {
                if (y + font.lineHeight > ctx.guiHeight()) break;
                int x = area.x() + 1 + switch (alignment) {
                    case "Right" -> block.width - row.width;
                    case "Center" -> (block.width - row.width) / 2;
                    default -> 0;
                };
                if (background != 0) ctx.fill(x - 1, y - 1, x + row.width + 1, y + font.lineHeight - 1, background);
                ctx.drawString(font, row.label, x, y, label, shadow);
                ctx.drawString(font, row.value, x + row.labelWidth, y, value, shadow);
                y += font.lineHeight;
            }
        }
    }
}
