package vorga.phazeclient.api.system.gfx;

import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Compiles pipelines from the shader files bundled on the class path instead of the loaded resource
 * packs. The loading screen draws before the first resource load has finished, when the game can only
 * compile its own GUI shaders, and must not change with a resource reload.
 */
final class PhazeBootstrapShaders implements ShaderSource {
    private static final Logger LOGGER = LoggerFactory.getLogger("PhazeBootstrapShaders");
    private static final Set<RenderPipeline> FAILED = ConcurrentHashMap.newKeySet();
    private static PipelineCache cache;

    /** Compilation runs on a worker thread. */
    private final Map<Identifier, CachedIncludeSource> includes = new ConcurrentHashMap<>();

    private PhazeBootstrapShaders() {
    }

    /** The compiled pipeline, or null when its bundled shaders do not compile; that is reported once. */
    static @Nullable CompiledRenderPipeline compile(RenderPipeline pipeline) {
        if (FAILED.contains(pipeline)) return null;
        if (cache == null) cache = new PipelineCache(RenderSystem.getDevice(), new PhazeBootstrapShaders());
        CompiledRenderPipeline compiled = cache.get(pipeline);
        if (compiled == null && FAILED.add(pipeline)) LOGGER.error("Bundled pipeline {} did not compile", pipeline.getLocation());
        return compiled;
    }

    static void closeCache() {
        if (cache != null) {
            cache.close();
            cache = null;
        }
        FAILED.clear();
    }

    @Override
    public @Nullable String getShader(Identifier id, ShaderType type) {
        return read(type.idConverter().idToFile(id));
    }

    @Override
    public @Nullable CachedIncludeSource getInclude(Identifier id) {
        return includes.computeIfAbsent(id, key -> {
            String source = read(key.withPrefix("shaders/include/"));
            return source == null ? null : CachedIncludeSource.create(key, source);
        });
    }

    @Override
    public void close() {
        includes.values().forEach(CachedIncludeSource::close);
        includes.clear();
    }

    private static @Nullable String read(Identifier file) {
        String path = "/assets/" + file.getNamespace() + "/" + file.getPath();
        try (InputStream stream = PhazeBootstrapShaders.class.getResourceAsStream(path)) {
            if (stream == null) {
                LOGGER.error("Missing bundled shader file {}", path);
                return null;
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            LOGGER.error("Cannot read bundled shader file {}", path, failure);
            return null;
        }
    }
}
