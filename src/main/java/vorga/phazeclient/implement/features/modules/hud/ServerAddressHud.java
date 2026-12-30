package vorga.phazeclient.implement.features.modules.hud;

import java.util.Locale;

import net.minecraft.client.renderer.RenderPipelines;

import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.gui.screens.FaviconTexture;
import net.minecraft.client.multiplayer.ServerData;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.resources.Identifier;
import vorga.phazeclient.api.feature.module.setting.implement.BooleanSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SectionSetting;

import vorga.phazeclient.api.feature.module.ConnectionScoped;
import vorga.phazeclient.api.system.logging.FailureNotice;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Arrays;

public final class ServerAddressHud extends RectHudModule implements ConnectionScoped {
    private static final ServerAddressHud INSTANCE = new ServerAddressHud();

    public static ServerAddressHud getInstance() {
        return INSTANCE;
    }

    public final BooleanSetting displayServerIcon = new BooleanSetting("Display Server Icon", "Show server icon next to address").setValue(true);

    private static final Identifier UNKNOWN_SERVER_TEXTURE =
            Identifier.withDefaultNamespace("textures/misc/unknown_server.png");

    private FaviconTexture currentIcon;

    private String currentIconServerAddress;

    private byte[] lastFavicon;

    private ServerAddressHud() {
        super("server_address_hud", "Server Address", 100.0f, 50.0f, 1.0f);
        setupTextPanel(0, 0);
        setup(new SectionSetting("Server"), displayServerIcon);
    }

    public String getServerAddress() {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getConnection() == null) {
            return "Local";
        }

        if (client.hasSingleplayerServer()) {
            return "Local";
        }
        ServerData serverInfo = getServerInfo();
        if (serverInfo != null && serverInfo.ip != null && !serverInfo.ip.isEmpty()) {
            String address = normalizeServerAddress(serverInfo.ip);
            if (!isNumericAddress(address)) {
                return address;
            }
        }
        if (serverInfo != null && serverInfo.name != null && !serverInfo.name.isEmpty() && !isNumericAddress(serverInfo.name)) {
            return serverInfo.name;
        }
        String address = client.getConnection().getConnection().getRemoteAddress().toString();
        address = normalizeServerAddress(address);
        if (isNumericAddress(address)) {
            return "Unknown";
        }

        return address;
    }

    private String normalizeServerAddress(String address) {
        if (address.startsWith("/")) {
            address = address.substring(1);
        }

        if (address.contains("[")) {
            int bracketEnd = address.indexOf("]");
            if (bracketEnd != -1 && bracketEnd < address.length() - 1 && address.charAt(bracketEnd + 1) == ':') {
                address = address.substring(0, bracketEnd + 1);
            }
            address = address.replace("[", "").replace("]", "");
        } else {
            int lastColon = address.lastIndexOf(':');
            if (lastColon != -1 && address.indexOf(':') == lastColon) {
                address = address.substring(0, lastColon);
            }
        }

        return address;
    }

    private boolean isNumericAddress(String address) {
        String normalized = address.trim().toLowerCase(Locale.ROOT);
        return normalized.matches("\\d{1,3}(\\.\\d{1,3}){3}") || normalized.matches("[0-9a-f:]+") && normalized.contains(":");
    }

    public ServerData getServerInfo() {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getConnection() == null) {
            return null;
        }
        return client.getCurrentServer();
    }

    public void renderServerIcon(PhazeGraphics context, float rectX, float rectY, float rectHeight, float inverseGuiScale) {
        if (!displayServerIcon.isValue()) {
            releaseIcon();
            return;
        }
        Minecraft client = Minecraft.getInstance();
        if (client == null) {
            return;
        }
        ServerData serverInfo = getServerInfo();
        if (serverInfo == null) {

            releaseIcon();
            return;
        }
        updateIcon(client, serverInfo);

        Identifier textureId = currentIcon != null
                ? currentIcon.textureLocation()
                : UNKNOWN_SERVER_TEXTURE;

        int iconSize = Math.max(1, Math.round(rectHeight));
        int iconX = Math.round(rectX);
        int iconY = Math.round(rectY);

        context.pose().pushPose();
        try {
            context.pose().scale(inverseGuiScale, inverseGuiScale, 1);
            context.blit(PhazeGraphics.Layer.TEXTURED, textureId, iconX, iconY,
                    0.0F, 0.0F, iconSize, iconSize, iconSize, iconSize);
        } finally {
            context.pose().popPose();
        }
    }

    private void updateIcon(Minecraft client, ServerData info) {
        byte[] favicon = info.getIconBytes();
        if (!beginIconUpdate(info.ip, favicon)) return;
        try {
            currentIcon = FaviconTexture.forServer(client.getTextureManager(), info.ip);
            // In 1.21.11 WorldIcon.load takes ownership, including its failure path.
            currentIcon.upload(NativeImage.read(new ByteArrayInputStream(favicon)));
        } catch (IOException | RuntimeException failure) {
            closeTexture();
            FailureNotice.SERVER_ICON_LOAD.warnOnce(failure);
        }
    }

    /** Remember failed decodes, too. Retry only when the input changes or resources reset. */
    boolean beginIconUpdate(String address, byte[] favicon) {
        if (address == null || address.isEmpty() || favicon == null || favicon.length == 0) {
            releaseIcon();
            return false;
        }
        if (address.equals(currentIconServerAddress) && Arrays.equals(favicon, lastFavicon)) return false;
        closeTexture();
        currentIconServerAddress = address;
        lastFavicon = favicon;
        return true;
    }

    private void closeTexture() {
        FaviconTexture icon = currentIcon;
        currentIcon = null;
        if (icon == null) return;
        try {
            icon.close();
        } catch (RuntimeException failure) {
            FailureNotice.SERVER_ICON_CLOSE.warnOnce(failure);
        }
    }

    private void releaseIcon() {
        closeTexture();
        currentIconServerAddress = null;
        lastFavicon = null;
    }

    @Override
    public void resetConnectionState() {
        releaseIcon();
    }

    @Override
    public void deactivate() {
        super.deactivate();

        releaseIcon();
    }

    @Override
    public String getDescription() {
        return "Shows server IP address in HUD";
    }

    @Override
    public String getIcon() {
        return "server_address_hud.png";
    }

    @Override
    public float getIconSize() {
        return 21.0F;
    }
}
