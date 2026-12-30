package vorga.phazeclient.implement.features.modules.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.client.input.MouseButtonEvent;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import vorga.phazeclient.api.system.hud.HudPlayerFaces;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import vorga.phazeclient.base.util.input.KeyCodes;
import vorga.phazeclient.api.feature.module.setting.implement.BindSetting;
import vorga.phazeclient.api.feature.module.setting.implement.BooleanSetting;
import vorga.phazeclient.api.feature.module.setting.implement.ColorSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SectionSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SelectSetting;
import vorga.phazeclient.api.feature.module.setting.implement.ValueSetting;
import vorga.phazeclient.implement.features.modules.hud.MinimapSurface.View;
import vorga.phazeclient.base.util.Lang;
import vorga.phazeclient.implement.features.modules.chat.StreamerMode;
import vorga.phazeclient.implement.features.modules.world.Waypoints;
import vorga.phazeclient.implement.menu.MenuScreen;
import vorga.phazeclient.implement.messenger.ChatWorld;
import vorga.phazeclient.implement.waypoints.Waypoint;
import vorga.phazeclient.implement.waypoints.WaypointStore;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class MinimapHud extends RectHudModule implements HudContent {
    private static final MinimapHud INSTANCE = new MinimapHud();
    private static final String[] CARDINALS = {"N", "E", "S", "W"};
    public final ValueSetting mapWidth = new ValueSetting("Map Width", "Width in chunks at normal zoom").range(1, 16).setValue(8);
    public final SelectSetting shape = new SelectSetting("Map Shape", "Outline of the map").value("Square", "Circle").selected("Square");
    public final ValueSetting mapHeight = new ValueSetting("Map Height", "Height in chunks at normal zoom").range(1, 16).setValue(8)
            .visible(() -> !shape.isSelected("Circle"));
    public final ValueSetting zoom = new ValueSetting("Map Zoom", "Magnify terrain inside the map").range(1f, 2f).step(.05f).setValue(1);
    public final BooleanSetting rotate = new BooleanSetting("Rotate With Player", "Keep the direction of travel at the top").setValue(true);
    public final BooleanSetting fitText = new BooleanSetting("Fit Text To Width", "Shrink long lines to the map width").setValue(true);
    public final BooleanSetting mapBorder = new BooleanSetting("Border", "Outline the terrain").setValue(true);
    public final ValueSetting rimWidth = new ValueSetting("Border Thickness", "Width of the map edge").range(1, 5).setValue(1).visible(mapBorder::isValue);
    public final BooleanSetting compass = new BooleanSetting("Compass", "Show cardinal directions").setValue(true);
    public final BooleanSetting compassShadow = new BooleanSetting("Compass Shadow", "Shadow under cardinal directions")
            .setValue(true).visible(compass::isValue);
    public final ColorSetting compassColor = new ColorSetting("Compass Color", "Cardinal directions").value(-1).visible(compass::isValue);
    public final BooleanSetting showCoordinates = new BooleanSetting("Show Coordinates", "Display the current position").setValue(true);
    public final BooleanSetting showBiome = new BooleanSetting("Show Biome", "Display the current biome").setValue(false);
    public final BooleanSetting presetBiomeColor = new BooleanSetting("Preset Biome Color", "Use the biome's natural grass color").setValue(true).visible(showBiome::isValue);
    public final BooleanSetting showClock = new BooleanSetting("Show Clock", "Show world day and time").setValue(false);
    public final BooleanSetting militaryTime = new BooleanSetting("24-Hour Time", "Display hours from 00 to 23").setValue(false).visible(showClock::isValue);
    public final BooleanSetting showAmPm = new BooleanSetting("Show AM/PM", "Include a time suffix").setValue(true)
            .visible(() -> showClock.isValue() && !militaryTime.isValue());
    public final BooleanSetting distant = new BooleanSetting("Show Distant Waypoints", "Pin distant saved waypoints to the map edge").setValue(true);
    public final SelectSetting playerMarker = new SelectSetting("Player Marker", "Your position on the map")
            .value("None", "Circle", "Triangle", "Cross", "Head").selected("Triangle");
    public final ValueSetting playerRadius = new ValueSetting("Player Marker Radius", "Radius of the position marker").range(1, 10).setValue(5)
            .visible(() -> !playerMarker.isSelected("None"));
    public final ColorSetting playerColor = new ColorSetting("Player Marker Color", "Color of your marker").value(0xFF0000FF)
            .visible(() -> !playerMarker.isSelected("None") && !playerMarker.isSelected("Head"));
    public final SelectSetting entityMarker = new SelectSetting("Entity Marker", "Visible creatures in singleplayer")
            .value("None", "Circle", "Triangle", "Head").selected("Head").visible(MinimapHud::showMobSettings);
    public final ValueSetting entityRadius = new ValueSetting("Entity Marker Radius", "Radius of creature symbols").range(1, 10).setValue(1)
            .visible(() -> showMobSettings() && !entityMarker.isSelected("None"));
    public final ValueSetting entityOpacity = new ValueSetting("Entity Marker Opacity", "Visibility of creature symbols").range(0f, 1f).step(.05f).setValue(1)
            .visible(this::showSymbolSettings);
    public final BooleanSetting entityShadow = new BooleanSetting("Entity Marker Shadow", "Shadow under creature symbols").setValue(true)
            .visible(this::showSymbolSettings);
    public final BindSetting fullView = new BindSetting("Full View", "Open or close the terrain map").setKey(KeyCodes.KEY_UNKNOWN);

    private final MinimapSurface surface = new MinimapSurface();
    private final MinimapFaces faces = new MinimapFaces();
    private final MinimapWaypoints pins = new MinimapWaypoints();
    private static final int MOB_HEIGHT_LIMIT = 20;
    private final List<LivingEntity> visible = new ArrayList<>();
    private List<Waypoint> waypoints = List.of();
    private boolean keyHeld;
    private String coordinates = "", clock = "", biome = "";
    private int biomeColor;

    private MinimapHud() {
        super("minimap_hud", "Minimap", 0, 0, 1);
        clearSettings();
        // The map has a masked rim of its own. No rectangular background behind the circle or the footer.
        background.setDefaultValue(false);
        background.reset();
        borderColor.setVisible(mapBorder::isValue);
        setup(mainSection, shape, mapWidth, mapHeight, zoom, rotate, fullView, mapBorder, rimWidth, borderColor,
                new SectionSetting("Compass Settings"), compass, compassShadow, compassColor,
                new SectionSetting("Info Display"), showCoordinates, fitText, showBiome, presetBiomeColor, textShadow, textColor,
                new SectionSetting("Time"), showClock, militaryTime, showAmPm,
                new SectionSetting("Map Markers"), distant, playerMarker, playerRadius, playerColor,
                new SectionSetting("Mob Markers"), entityMarker, entityRadius, entityOpacity, entityShadow);
        pair(mapWidth, mapHeight);
        pair(rotate, fullView);
        pair(rimWidth, borderColor);
        pair(compass, compassShadow);
        pair(showCoordinates, fitText);
        pair(showBiome, presetBiomeColor);
        pair(textShadow, textColor);
        pair(showClock, militaryTime);
        pair(playerRadius, playerColor);
        pair(entityRadius, entityOpacity);
    }

    public static MinimapHud getInstance() { return INSTANCE; }
    @Override public String getIcon() { return "minimap_hud.png"; }
    @Override public String getDescription() { return "Terrain, compass and saved waypoints around your position"; }

    private static boolean showMobSettings() {
        var client = Minecraft.getInstance();
        return client == null || client.level == null || client.isLocalServer();
    }

    private boolean showSymbolSettings() {
        return showMobSettings() && (entityMarker.isSelected("Triangle") || entityMarker.isSelected("Circle"));
    }

    private int widthPixels() { return Mth.clamp(mapWidth.getInt(), 1, 16) * 16; }
    private int heightPixels() { return Mth.clamp(mapHeight.getInt(), 1, 16) * 16; }

    private View view(Minecraft client, float delta) {
        boolean round = shape.isSelected("Circle");
        int w = widthPixels();
        int h = round ? w : heightPixels();
        double angle = rotate.isValue() ? Math.toRadians(180 - client.player.getViewYRot(delta)) : 0;
        int radius = Mth.clamp(client.options.renderDistance().get() * 2, 2, 14);
        double pixels = Mth.clamp(zoom.getValue(), 1, 2) + (14 - radius) * (4.5 / 14);
        var pos = client.player.getPosition(delta);
        return new View(w, h, pos.x, pos.z, pixels, Math.cos(angle), Math.sin(angle), round,
                mapBorder.isValue() ? rimWidth.getInt() : 0, borderColor.getColor());
    }

    @Override public void deactivate() {
        keyHeld = false;
        releaseResources(Minecraft.getInstance());
    }

    public void releaseResources(Minecraft client) {
        faces.clear();
        pins.clear();
        visible.clear();
        waypoints = List.of();
        coordinates = clock = biome = "";
        surface.reset(client);
    }

    @Override public void tickHud(Minecraft client) {
        if (client.level == null || client.player == null) { deactivate(); return; }
        int key = fullView.getKey();
        long handle = client.getWindow().handle();
        boolean held = key >= KeyCodes.KEY_SPACE && key <= KeyCodes.KEY_LAST
                ? KeyCodes.isKeyDown(key)
                : key >= 2 && key <= KeyCodes.MOUSE_BUTTON_LAST && KeyCodes.isMouseDown(key);
        if (held && !keyHeld && client.isWindowActive()) {
            if (client.gui.screen() == null) openFullView(client);
            else if (client.gui.screen() instanceof MapScreen screen) screen.onClose();
        }
        keyHeld = held;
        View view = client.gui.screen() instanceof MapScreen screen ? screen.view(1) : view(client, 1);
        surface.update(client, view);
        boolean hide = StreamerMode.getInstance().isHideCoordinatesEnabled();
        coordinates = !hide && showCoordinates.isValue() ? String.format(Locale.ROOT, "%.2f, %.2f, %.2f",
                client.player.getX(), client.player.getY(), client.player.getZ()) : "";
        clock = showClock.isValue() ? formatTime(client.level.getOverworldClockTime(), militaryTime.isValue(), showAmPm.isValue()) : "";
        biome = "";
        if (showBiome.isValue()) {
            var entry = client.level.getBiome(client.player.blockPosition());
            biome = entry.unwrapKey().map(k -> Component.translatable(k.identifier().toLanguageKey("biome")).getString()).orElse("");
            biomeColor = 0xFF000000 | entry.value().getGrassColor(client.player.getX(), client.player.getZ());
        }
        refreshWaypoints();
        collectMobs(client, view);
    }

    private void refreshWaypoints() {
        waypoints = Waypoints.getInstance().isEnabled()
                ? WaypointStore.get().snapshot(WaypointStore.currentWorldKey(), ChatWorld.dimension()) : List.of();
    }

    private void collectMobs(Minecraft client, View view) {
        visible.clear();
        if (!client.isLocalServer() || entityMarker.isSelected("None")
                || (!entityMarker.isSelected("Head") && entityOpacity.getValue() <= 0)) return;
        double rangeSquared = view.markerRangeSquared();
        Entity camera = client.getCameraEntity();
        double level = client.player.getY();
        for (Entity entity : client.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity mob) || mob instanceof Player || mob == camera
                    || mob.tickCount <= 2 || mob.isRemoved() || !mob.isAlive() || mob.isSpectator()) continue;
            if (Math.abs(mob.getY() - level) >= MOB_HEIGHT_LIMIT) continue;
            double dx = mob.getX() - view.x(), dz = mob.getZ() - view.z();
            if (dx * dx + dz * dz <= rangeSquared && !mob.isInvisibleTo(client.player)) visible.add(mob);
        }
    }

    static float markerOpacity(float verticalDistance) {
        return Math.max(0f, 1f - Math.abs(verticalDistance) / MOB_HEIGHT_LIMIT);
    }

    static String formatTime(long ticks, boolean military, boolean amPm) {
        int minutes = (int) (Math.floorMod(ticks, 24000L) * 60 / 1000);
        int hour = (minutes / 60 + 6) % 24;
        return String.format(Locale.ROOT, "Day %d, %02d:%02d%s", Math.floorDiv(ticks, 24000),
                military ? hour : (hour + 11) % 12 + 1, minutes % 60, military || !amPm ? "" : hour < 12 ? " AM" : " PM");
    }

    private String positionLabel() {
        return StreamerMode.getInstance().isHideCoordinatesEnabled() ? "" : coordinates;
    }

    private int panelWidth(Minecraft client, int width, String position) {
        if (fitText.isValue()) return width;
        var font = client.font;
        return Math.max(Math.max(width, font.width(position)), Math.max(font.width(clock), font.width(biome)));
    }

    @Override public Bounds measure(Minecraft client, boolean editing) {
        if (client.player == null || client.level == null || client.gui.screen() instanceof MapScreen) return null;
        int width = widthPixels(), height = shape.isSelected("Circle") ? width : heightPixels();
        String position = positionLabel();
        int lines = (position.isEmpty() ? 0 : 1) + (clock.isEmpty() ? 0 : 1) + (biome.isEmpty() ? 0 : 1);
        return new Bounds(panelWidth(client, width, position), height + (lines == 0 ? 0 : 1 + lines * (client.font.lineHeight + 1)));
    }

    @Override public void paint(PhazeGraphics context, Minecraft client, boolean editing) {
        if (client.player == null || client.level == null || client.gui.screen() instanceof MapScreen) return;
        String position = positionLabel();
        float delta = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        View v = view(client, delta);
        var matrices = context.pose();
        matrices.pushPose();
        try {
            matrices.translate((panelWidth(client, v.width(), position) - v.width()) / 2f, 0, 0);
            drawMap(context, client, v, delta, 0, 0, null);
            int color = textColor.getColor();
            float y = caption(context, client, v.width(), v.height() + 3, position, color);
            y = caption(context, client, v.width(), y, clock, color);
            caption(context, client, v.width(), y, biome, presetBiomeColor.isValue() ? biomeColor : color);
        } finally { matrices.popPose(); }
    }

    private float caption(PhazeGraphics context, Minecraft client, int width, float top, String text, int color) {
        if (text.isEmpty()) return top;
        int length = client.font.width(text);
        float factor = fitText.isValue() && length > width ? width / (float) length : 1;
        var matrices = context.pose();
        matrices.pushPose();
        try {
            matrices.translate((width - length * factor) / 2, top, 0);
            matrices.scale(factor, factor, 1);
            context.drawString(client.font, text, 0, 0, color, textShadow.isValue());
        } finally { matrices.popPose(); }
        return top + (client.font.lineHeight + 1) * factor;
    }

    private void drawMap(PhazeGraphics context, Minecraft client, View v, float delta,
                         double playerX, double playerZ, Waypoint dragging) {
        surface.draw(context, client, v);
        var matrices = context.pose();
        matrices.pushPose();
        try {
            matrices.translate(v.width() * .5f, v.height() * .5f, 0);
            drawMobs(context, client, v, delta);
            pins.project(v, waypoints, Waypoints.getInstance().maxDistance.getValue(), distant.isValue());
            pins.draw(context, dragging);
            marker(context, v, playerX, playerZ, client.player.getViewYRot(delta),
                    playerMarker.getSelected(), playerRadius.getInt(), playerColor.getColor(), client.player);
            if (compass.isValue()) {
                double dx = v.sin(), dy = -v.cos();
                for (String name : CARDINALS) {
                    label(context, client, v, name, dx * 512, dy * 512, compassColor.getColor());
                    double oldX = dx;
                    dx = -dy;
                    dy = oldX;
                }
            }
        } finally { matrices.popPose(); }
    }

    private void label(PhazeGraphics context, Minecraft client, View v, String text, double x, double y, int color) {
        double factor = Math.max(1, v.extent(x, y, 5));
        var matrices = context.pose();
        matrices.pushPose();
        try {
            matrices.translate((float) (x / factor - client.font.width(text) * .5), (float) (y / factor - 4), 0);
            context.drawString(client.font, text, 0, 0, color, compassShadow.isValue());
        } finally { matrices.popPose(); }
    }

    private void drawMobs(PhazeGraphics context, Minecraft client, View v, float delta) {
        if (visible.isEmpty() || !client.isLocalServer() || entityMarker.isSelected("None")) return;
        boolean heads = entityMarker.isSelected("Head"), triangles = entityMarker.isSelected("Triangle");
        int opacity = (int) (255 * entityOpacity.getValue());
        if (!heads && opacity == 0) return;
        int size = Math.min(entityRadius.getInt(), Math.min(v.width(), v.height()) / 2 - 1);
        double level = Mth.lerp(delta, client.player.yo, client.player.getY());
        double rotation = triangles ? Math.atan2(v.sin(), v.cos()) : 0;
        var matrices = context.pose();
        for (int i = 0; i < visible.size(); i++) {
            LivingEntity mob = visible.get(i);
            if (mob.isRemoved() || mob.level() != client.level) continue;
            double dx = Mth.lerp(delta, mob.xo, mob.getX()) - v.x();
            double dz = Mth.lerp(delta, mob.zo, mob.getZ()) - v.z();
            double x = v.projectX(dx, dz), y = v.projectY(dx, dz);
            if (v.extent(x, y, size + 1) > 1) continue;
            int alpha = opacity;
            if (heads) {
                double dy = Mth.lerp(delta, mob.yo, mob.getY()) - level;
                alpha = (int) (255 * markerOpacity((float) dy));
                if (alpha == 0) continue;
            }
            matrices.pushPose();
            try {
                matrices.translate((float) x, (float) y, 0);
                // Resolve a game model only for heads that actually reach this frame.
                if (heads) {
                    var face = faces.get(client, mob);
                    if (face != null) {
                        face.draw(context, size, alpha);
                        continue;
                    }
                }
                var colors = MinimapPalette.forMob(mob.getType());
                if (triangles) matrices.rotate(new org.joml.Quaternionf().rotationZ((float) (Math.toRadians(mob.getViewYRot(delta) + 180) + rotation)));
                if (!heads && entityShadow.isValue()) {
                    MinimapSurface.symbol(context, size + .5f, (alpha << 24) | colors.edge, triangles);
                }
                MinimapSurface.symbol(context, size, (alpha << 24) | colors.fill, triangles);
            } finally { matrices.popPose(); }
        }
    }

    private static void marker(PhazeGraphics context, View v, double dx, double dz, float yaw, String type, int radius,
                               int color, AbstractClientPlayer player) {
        if (type.equals("None") || (!type.equals("Head") && color >>> 24 == 0)) return;
        radius = Math.min(radius, Math.min(v.width(), v.height()) / 2 - 1);
        double x = v.projectX(dx, dz), y = v.projectY(dx, dz);
        if (v.extent(x, y, radius + 1) > 1) return;
        var matrices = context.pose();
        matrices.pushPose();
        try {
            matrices.translate((float) x, (float) y, 0);
            switch (type) {
                case "Head" -> HudPlayerFaces.draw(context, player.getSkin(), -radius, -radius, radius * 2);
                case "Triangle", "Circle" -> {
                    boolean triangle = type.equals("Triangle");
                    if (triangle) matrices.rotate(new org.joml.Quaternionf().rotationZ((float) (Math.toRadians(yaw + 180) + Math.atan2(v.sin(), v.cos()))));
                    MinimapSurface.symbol(context, radius, color, triangle);
                }
                case "Cross" -> {
                    context.fill(-radius, 0, radius + 1, 1, color);
                    context.fill(0, -radius, 1, radius + 1, color);
                }
            }
        } finally { matrices.popPose(); }
    }

    void openFullView(Minecraft client) {
        refreshWaypoints();
        client.gui.setScreen(new MapScreen());
    }

    private final class MapScreen extends Screen {
        private double offsetX, offsetZ, pixels = 1;
        private View displayed;
        private Waypoint grabbed;
        private String grabWorld;
        private double grabX, grabY, startX, startY;
        private boolean dragging, panning;

        private MapScreen() { super(Component.literal("Minimap")); }
        @Override public boolean isPauseScreen() { return false; }

        private View view(float delta) {
            var pos = minecraft.player.getPosition(delta);
            return new View(384, 384, pos.x + offsetX, pos.z + offsetZ,
                    pixels, 1, 0, false, 0, 0);
        }

        private int side() { return Math.max(1, Math.min(width - 12, height - 36)); }

        private double mapX(double x) { return (x - width * .5) * 384 / side(); }
        private double mapY(double y) { return (y - 6 - side() * .5) * 384 / side(); }

        private boolean canDrop(double x, double y) {
            return displayed.extent(x, y, 0) <= 1 && displayed.extent(x - grabX, y - grabY, 0) <= 1;
        }

        private boolean active(Waypoint point, String world) {
            return isEnabled() && Waypoints.getInstance().isEnabled() && world != null
                    && world.equals(WaypointStore.currentWorldKey()) && point.dimension().equals(ChatWorld.dimension())
                    && point.equals(WaypointStore.get().find(world, point.id()));
        }

        private void resetGesture() {
            grabbed = null;
            grabWorld = null;
            dragging = panning = false;
        }

        @Override public void extractRenderState(net.minecraft.client.gui.GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            render(PhazeGraphics.of(graphics), mouseX, mouseY, delta);
        }
        public void render(PhazeGraphics context, int mouseX, int mouseY, float delta) {
            if (!isEnabled() || minecraft == null || minecraft.player == null || minecraft.level == null) return;
            context.fill(0, 0, width, height, 0xDB0F1118);
            int size = side();
            float progress = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
            View current = displayed = view(progress);
            if (grabbed != null && !active(grabbed, grabWorld)) resetGesture();
            double mx = mapX(mouseX), my = mapY(mouseY);
            float scale = size / 384f;
            var matrices = context.pose();
            matrices.pushPose();
            try {
                matrices.translate((width - size) / 2f, 6, 0);
                matrices.scale(scale, scale, 1);
                drawMap(context, minecraft, current, progress, -offsetX, -offsetZ, dragging ? grabbed : null);
                if (dragging && canDrop(mx, my)) {
                    MinimapWaypoints.drawPin(context, mx - grabX, my - grabY, grabbed.color(), false);
                }
            } finally { matrices.popPose(); }
            int color = textColor.getColor();
            String center = StreamerMode.getInstance().isHideCoordinatesEnabled() ? "Map" : String.format(Locale.ROOT,
                    "X %.0f   Z %.0f", current.x(), current.z());
            centered(context, font, center + "   " + pixels + "×", width / 2, size + 10, color);
            centered(context, font, Lang.t("setting.description.minimap.controls"), width / 2, size + 22, color);
            if (dragging) {
                double x = current.x() + (mx - grabX) / pixels, z = current.z() + (my - grabY) / pixels;
                tooltip(context, mouseX, mouseY, grabbed, x, z, canDrop(mx, my) ? Lang.t("setting.release_to_move") : Lang.t("setting.release_to_cancel"));
            } else if (!panning) {
                var hit = pins.hit(mx, my);
                if (hit != null) {
                    String hint = hit.pinned ? Lang.t("setting.off_map") : Lang.t("setting.drag_to_move");
                    if (!StreamerMode.getInstance().isHideCoordinatesEnabled()) hint += "  ·  " + Lang.t("setting.right_click_to_edit");
                    tooltip(context, mouseX, mouseY, hit.point, hit.point.x(), hit.point.z(), hint);
                }
            }
        }

        private void centered(PhazeGraphics context, net.minecraft.client.gui.Font font, String text, int x, int y, int color) {
            context.drawString(font, text, x - font.width(text) / 2, y, color, true);
        }
        private void tooltip(PhazeGraphics context, int x, int y, Waypoint point, double wx, double wz, String hint) {
            String name = point.name().isBlank() ? "Waypoint" : point.name();
            String location = StreamerMode.getInstance().isHideCoordinatesEnabled() ? ""
                    : "X " + Mth.floor(wx) + (dragging ? "" : "   Y " + point.blockY()) + "   Z " + Mth.floor(wz);
            int line = font.lineHeight + 2;
            int w = Math.max(font.width(name), Math.max(font.width(location), font.width(hint))) + 10;
            int h = (location.isEmpty() ? 2 : 3) * line + 6;
            int left = Math.max(1, x + 9 + w < width ? x + 9 : x - w - 9);
            int top = Math.max(1, y + 9 + h < height ? y + 9 : y - h - 9);
            context.fill(left, top, left + w, top + h, 0xEF10131B);
            context.fill(left, top, left + 2, top + h, point.color());
            context.drawString(font, name, left + 6, top + 4, -1, false);
            if (!location.isEmpty()) context.drawString(font, location, left + 6, top + 4 + line, 0xFFDBDFE5, false);
            context.drawString(font, hint, left + 6, top + h - line - 2, 0xFFA6B5C9, false);
        }

        @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
            if (grabbed != null) return true;
            pixels = Mth.clamp(pixels + Math.signum(vertical) * .5, 1, 8);
            return true;
        }

        @Override public boolean mouseClicked(MouseButtonEvent click, boolean twice) {
            if (displayed == null || minecraft.player == null || minecraft.level == null) return false;
            double x = mapX(click.x()), y = mapY(click.y());
            var hit = pins.hit(x, y);
            if (click.button() == 1) {
                if (grabbed != null) { resetGesture(); return true; }
                if (hit == null || StreamerMode.getInstance().isHideCoordinatesEnabled()) offsetX = offsetZ = 0;
                else {
                    String world = WaypointStore.currentWorldKey();
                    if (active(hit.point, world)) {
                        MenuScreen.INSTANCE.openGui();
                        MenuScreen.INSTANCE.openWaypointEditor(world, hit.point, true, ChatWorld.serverLabel());
                    }
                }
                return true;
            }
            if (click.button() == 0) {
                resetGesture();
                if (hit == null) panning = displayed.extent(x, y, 0) <= 1;
                else if (!hit.pinned) {
                    grabbed = hit.point;
                    grabWorld = WaypointStore.currentWorldKey();
                    grabX = x - hit.x;
                    grabY = y - hit.y;
                    startX = click.x();
                    startY = click.y();
                }
                return true;
            }
            return super.mouseClicked(click, twice);
        }

        @Override public boolean mouseDragged(MouseButtonEvent click, double dx, double dy) {
            if (click.button() != 0) return false;
            if (grabbed != null) {
                if (Math.hypot(click.x() - startX, click.y() - startY) >= 2) dragging = true;
                return true;
            }
            if (!panning) return false;
            double blocks = 384 / (side() * pixels);
            offsetX = Mth.clamp(offsetX - dx * blocks, -192, 192);
            offsetZ = Mth.clamp(offsetZ - dy * blocks, -192, 192);
            return true;
        }

        @Override public boolean mouseReleased(MouseButtonEvent click) {
            if (click.button() != 0) return super.mouseReleased(click);
            try {
                if (!dragging || minecraft.level == null || minecraft.player == null || !active(grabbed, grabWorld)) return true;
                double mx = mapX(click.x()), my = mapY(click.y());
                if (!canDrop(mx, my)) return true;
                double x = displayed.x() + (mx - grabX) / displayed.zoom();
                double z = displayed.z() + (my - grabY) / displayed.zoom();
                double y = MinimapWaypoints.landingY(minecraft.level, x, z, grabbed.y());
                if (WaypointStore.get().move(grabWorld, grabbed, x, y, z)) refreshWaypoints();
                return true;
            } finally { resetGesture(); }
        }
    }
}
