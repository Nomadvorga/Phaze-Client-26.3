package vorga.phazeclient.api.system.render;

import net.minecraft.client.renderer.rendertype.RenderType;
import com.mojang.blaze3d.vertex.VertexConsumer;
import vorga.phazeclient.api.system.render.OverlayVertexConsumers;
import net.minecraft.client.renderer.SubmitNodeCollector;
import com.mojang.blaze3d.vertex.PoseStack;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

public final class QueuedVertexConsumers implements OverlayVertexConsumers {
    private static final PoseStack IDENTITY = new PoseStack();
    private static final ArrayDeque<QueuedVertexConsumers> POOL = new ArrayDeque<>();
    private final Map<RenderType, Batch> batches = new LinkedHashMap<>();

    private QueuedVertexConsumers() {}

    public static QueuedVertexConsumers borrow() {
        QueuedVertexConsumers next = POOL.pollFirst();
        if (next == null) next = new QueuedVertexConsumers();
        next.batches.clear();
        return next;
    }

    @Override
    public VertexConsumer getBuffer(RenderType layer) {
        return batches.computeIfAbsent(layer, ignored -> new Batch());
    }

    public void flush(SubmitNodeCollector queue) {
        try {
            if (queue == null) return;
            for (Map.Entry<RenderType, Batch> entry : batches.entrySet()) {
                Batch batch = entry.getValue();
                if (batch.open) batch.commit();
                if (batch.count == 0) continue;
                float[] vertices = Arrays.copyOf(batch.vertices, batch.count * Batch.STRIDE);
                int[] packed = Arrays.copyOf(batch.packed, batch.count * 4);
                int count = batch.count;
                queue.submitCustomGeometry(IDENTITY, entry.getKey(), (ignored, consumer) -> {
                    for (int i = 0; i < count; i++) {
                        int v = i * Batch.STRIDE;
                        int p = i * 4;
                        consumer.addVertex(vertices[v], vertices[v + 1], vertices[v + 2])
                                .setColor(vertices[v + 3], vertices[v + 4], vertices[v + 5], vertices[v + 6])
                                .setUv(vertices[v + 7], vertices[v + 8])
                                .setUv1(packed[p], packed[p + 1])
                                .setUv2(packed[p + 2], packed[p + 3])
                                .setNormal(vertices[v + 9], vertices[v + 10], vertices[v + 11])
                                .setLineWidth(vertices[v + 12]).setUv3(vertices[v + 13], vertices[v + 14]);
                    }
                });
            }
        } finally {
            batches.clear();
            POOL.addFirst(this);
        }
    }

    private static final class Batch implements VertexConsumer {
        private static final int STRIDE = 15;
        private float[] vertices = new float[256 * STRIDE];
        private int[] packed = new int[256 * 4];
        private int count;
        private float x, y, z, r = 1, g = 1, b = 1, a = 1, u, v;
        private int overlayU, overlayV, lightU, lightV;
        private float nx, ny = 1, nz, width = 1, uv3U, uv3V;
        private boolean open;

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            if (open) commit();
            this.x = x;
            this.y = y;
            this.z = z;
            nx = 0; ny = 1; nz = 0;
            open = true;
            return this;
        }

        @Override
        public VertexConsumer setColor(float red, float green, float blue, float alpha) {
            r = red;
            g = green;
            b = blue;
            a = alpha;
            return this;
        }

        @Override
        public VertexConsumer setColor(int red, int green, int blue, int alpha) {
            return setColor(red / 255.0F, green / 255.0F, blue / 255.0F, alpha / 255.0F);
        }

        @Override
        public VertexConsumer setColor(int argb) {
            return setColor((argb >>> 16) & 255, (argb >>> 8) & 255, argb & 255, (argb >>> 24) & 255);
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            this.u = u;
            this.v = v;
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            overlayU = u;
            overlayV = v;
            return this;
        }

        @Override
        public VertexConsumer setOverlay(int uv) {
            return setUv1(uv & 0xFFFF, uv >>> 16);
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            lightU = u;
            lightV = v;
            return this;
        }

        @Override
        public VertexConsumer setLight(int uv) {
            return setUv2(uv & 0xFFFF, uv >>> 16);
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            nx = x; ny = y; nz = z;
            return this;
        }

        @Override
        public VertexConsumer setLineWidth(float width) {
            this.width = width;
            return this;
        }

        @Override public VertexConsumer setUv3(float u, float v) { uv3U = u; uv3V = v; return this; }

        private void commit() {
            if (count * STRIDE + STRIDE > vertices.length) {
                vertices = Arrays.copyOf(vertices, vertices.length * 2);
                packed = Arrays.copyOf(packed, packed.length * 2);
            }
            int base = count * STRIDE;
            int p = count * 4;
            vertices[base] = x;
            vertices[base + 1] = y;
            vertices[base + 2] = z;
            vertices[base + 3] = r;
            vertices[base + 4] = g;
            vertices[base + 5] = b;
            vertices[base + 6] = a;
            vertices[base + 7] = u;
            vertices[base + 8] = v;
            vertices[base + 9] = nx;
            vertices[base + 10] = ny;
            vertices[base + 11] = nz;
            vertices[base + 12] = width;
            vertices[base + 13] = uv3U;
            vertices[base + 14] = uv3V;
            packed[p] = overlayU;
            packed[p + 1] = overlayV;
            packed[p + 2] = lightU;
            packed[p + 3] = lightV;
            count++;
            open = false;
        }
    }
}
