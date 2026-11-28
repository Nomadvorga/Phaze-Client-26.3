package vorga.phazeclient.api.system.colorcorrection;

import com.mojang.blaze3d.vertex.VertexConsumer;

final class TintingVertexConsumer implements VertexConsumer {
    private final WorldColorTint tint;
    private VertexConsumer parent;
    private boolean marked;

    TintingVertexConsumer(WorldColorTint tint) {
        this.tint = tint;
    }

    TintingVertexConsumer wrap(VertexConsumer parent) {
        this.parent = parent;
        this.marked = false;
        return this;
    }

    @Override
    public VertexConsumer addVertex(float x, float y, float z) {
        marked = false;
        parent.addVertex(x, y, z);
        return this;
    }

    @Override
    public VertexConsumer setColor(int red, int green, int blue, int alpha) {
        return setColor(((alpha & 0xFF) << 24) | ((red & 0xFF) << 16) | ((green & 0xFF) << 8) | (blue & 0xFF));
    }

    @Override
    public VertexConsumer setColor(int argb) {
        marked = tint.marks(argb);
        parent.setColor(tint.color(argb));
        return this;
    }

    @Override
    public VertexConsumer setUv(float u, float v) {
        parent.setUv(u, v);
        return this;
    }

    @Override
    public VertexConsumer setUv1(int u, int v) {
        parent.setUv1(u, marked ? tint.markedOverlayRow(v) : v);
        return this;
    }

    @Override
    public VertexConsumer setUv2(int u, int v) {
        parent.setUv2(u, v);
        return this;
    }

    @Override
    public VertexConsumer setUv3(float u, float v) {
        parent.setUv3(u, v);
        return this;
    }

    @Override
    public VertexConsumer setNormal(float x, float y, float z) {
        parent.setNormal(x, y, z);
        return this;
    }

    @Override
    public VertexConsumer setLineWidth(float width) {
        parent.setLineWidth(width);
        return this;
    }

    @Override
    public void addVertex(
            float x,
            float y,
            float z,
            int color,
            float u,
            float v,
            int overlay,
            int light,
            float normalX,
            float normalY,
            float normalZ
    ) {
        marked = false;
        parent.addVertex(x, y, z, tint.color(color), u, v, tint.overlay(overlay, color), light, normalX, normalY, normalZ);
    }
}
