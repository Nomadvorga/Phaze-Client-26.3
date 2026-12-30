package vorga.phazeclient.api.system.font.msdf;

import com.google.gson.Gson;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

public final class ResourceProvider {
    private static final Gson GSON = new Gson();

    private ResourceProvider() {
    }

    private static ResourceManager resourceManager() {
        return Minecraft.getInstance().getResourceManager();
    }

    public static <T> T fromJsonToInstance(Identifier identifier, Class<T> clazz) {
        return GSON.fromJson(toString(identifier), clazz);
    }

    public static String toString(Identifier identifier) {
        try {
            Optional<Resource> resource = resourceManager().getResource(identifier);
            if (resource.isPresent()) {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(resource.get().open(), StandardCharsets.UTF_8))) {
                    StringBuilder builder = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        builder.append(line).append('\n');
                    }
                    return builder.toString();
                }
            }
        } catch (Exception e) {
            throw new RuntimeException("Failed to read resource: " + identifier, e);
        }

        throw new RuntimeException("Resource not found: " + identifier);
    }
    public static FontData loadFontData(net.minecraft.resources.Identifier identifier) {
        return FontData.loadCached(identifier.getPath(), toString(identifier).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
