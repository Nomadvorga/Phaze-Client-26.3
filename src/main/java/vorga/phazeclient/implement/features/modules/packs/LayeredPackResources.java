package vorga.phazeclient.implement.features.modules.packs;

import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.metadata.MetadataSectionType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.resources.IoSupplier;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** An inspected pack includes its base resources and all active overlays, in repository order. */
final class LayeredPackResources implements PackResources {
    private final List<PackResources> layers;
    private boolean closed;

    LayeredPackResources(List<PackResources> layers) {
        if (layers.isEmpty()) throw new IllegalArgumentException("Pack has no resource layers");
        this.layers = List.copyOf(layers);
    }

    static PackResources open(Pack profile) {
        return open(profile.open());
    }

    static PackResources open(java.util.stream.Stream<PackResources> layers) {
        List<PackResources> opened = new ArrayList<>();
        try (var stream = layers) {
            stream.forEachOrdered(opened::add);
            return new LayeredPackResources(opened);
        } catch (RuntimeException | Error failure) {
            for (PackResources layer : opened) {
                try { layer.close(); } catch (RuntimeException | Error closeFailure) { if (closeFailure != failure) failure.addSuppressed(closeFailure); }
            }
            throw failure;
        }
    }

    @Override
    public IoSupplier<InputStream> getResource(PackType type, Identifier id) {
        for (int i = layers.size() - 1; i >= 0; i--) {
            IoSupplier<InputStream> resource = layers.get(i).getResource(type, id);
            if (resource != null) return resource;
        }
        return null;
    }

    @Override
    public void listResources(PackType type, String namespace, String prefix, ResourceOutput output) {
        Map<Identifier, IoSupplier<InputStream>> resources = new LinkedHashMap<>();
        for (PackResources layer : layers) layer.listResources(type, namespace, prefix, resources::put);
        resources.forEach(output);
    }

    @Override
    public Set<String> getNamespaces(PackType type) {
        Set<String> namespaces = new LinkedHashSet<>();
        for (PackResources layer : layers) namespaces.addAll(layer.getNamespaces(type));
        return namespaces;
    }

    @Override
    public PackLocationInfo location() { return layers.getFirst().location(); }

    @Override
    public IoSupplier<InputStream> getRootResource(String... path) {
        for (int i = layers.size() - 1; i >= 0; i--) {
            IoSupplier<InputStream> resource = layers.get(i).getRootResource(path);
            if (resource != null) return resource;
        }
        return null;
    }

    @Override
    public <T> T getMetadataSection(MetadataSectionType<T> type) throws IOException {
        for (int i = layers.size() - 1; i >= 0; i--) {
            T metadata = layers.get(i).getMetadataSection(type);
            if (metadata != null) return metadata;
        }
        return null;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        Throwable failure = null;
        for (int i = layers.size() - 1; i >= 0; i--) {
            try { layers.get(i).close(); } catch (RuntimeException | Error e) {
                if (failure == null) failure = e; else if (failure != e) failure.addSuppressed(e);
            }
        }
        if (failure instanceof RuntimeException runtime) throw runtime;
        if (failure instanceof Error error) throw error;
    }
}
