package vorga.phazeclient.implement.features.modules.hud;

import vorga.phazeclient.api.feature.module.setting.implement.BooleanSetting;
import com.mojang.blaze3d.platform.NativeImage;
import java.io.ByteArrayInputStream;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.gui.screens.FaviconTexture;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;

public final class ServerAddressHud extends RectHudModule {
    private static final ServerAddressHud INSTANCE = new ServerAddressHud();

    public static ServerAddressHud getInstance() {
        return INSTANCE;
    }

    public final BooleanSetting displayServerIcon = new BooleanSetting("Display Server Icon", "Show server icon next to address").setValue(true);

    private static final Identifier UNKNOWN_SERVER_TEXTURE =
            Identifier.withDefaultNamespace("textures/misc/unknown_server.png");

    private FaviconTexture currentIcon;
    private String currentIconServerAddress;
    private byte[] currentIconFaviconBytes;

    private ServerAddressHud() {
        super("server_address_hud", "Server Address", 100.0f, 50.0f, 1.0f);
        displayServerIcon.setFullWidth(true);
        setup(displayServerIcon);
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
        String normalized = address.trim().toLowerCase();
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

        Identifier textureId = (currentIcon != null && currentIconFaviconBytes != null)
                ? currentIcon.textureLocation()
                : UNKNOWN_SERVER_TEXTURE;

        int iconSize = Math.max(1, Math.round(rectHeight));
        int iconX = Math.round(rectX - rectHeight);
        int iconY = Math.round(rectY);

        context.pose().pushPose();
        context.pose().scale(inverseGuiScale, inverseGuiScale, 1.0f);
        context.blit(
                PhazeGraphics.Layer.TEXTURED,
                textureId,
                iconX, iconY,
                0.0F, 0.0F,
                iconSize, iconSize,
                iconSize, iconSize
        );
        context.pose().popPose();
    }

    private void updateIcon(Minecraft client, ServerData info) {
        String address = info.ip;
        if (address == null || address.isEmpty()) {
            releaseIcon();
            return;
        }
        if (currentIcon == null || !address.equals(currentIconServerAddress)) {
            releaseIcon();
            currentIcon = FaviconTexture.forServer(client.getTextureManager(), address);
            currentIconServerAddress = address;
            currentIconFaviconBytes = null;
        }

        byte[] favicon = info.getIconBytes();
        if (favicon == null || favicon.length == 0) {
            return;
        }
        if (Arrays.equals(favicon, currentIconFaviconBytes)) {
            return;
        }
        NativeImage image = null;
        try {
            image = NativeImage.read(new ByteArrayInputStream(favicon));
            currentIcon.upload(image);
            image = null;
            currentIconFaviconBytes = favicon;
        } catch (Exception ignored) {
            currentIconFaviconBytes = null;
            if (image != null) {
                try {
                    image.close();
                } catch (Exception swallowed) {
                }
            }
        }
    }

    private void releaseIcon() {
        if (currentIcon != null) {
            try {
                currentIcon.close();
            } catch (Exception ignored) {
            }
            currentIcon = null;
        }
        currentIconServerAddress = null;
        currentIconFaviconBytes = null;
    }

    @Override
    public void activate() {
        super.activate();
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
