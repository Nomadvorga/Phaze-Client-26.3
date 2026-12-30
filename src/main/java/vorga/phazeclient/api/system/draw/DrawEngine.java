package vorga.phazeclient.api.system.draw;

import com.mojang.blaze3d.vertex.BufferBuilder;

import org.joml.Matrix4f;
import org.joml.Vector4i;

public interface DrawEngine {

    void quad(Matrix4f matrix4f, BufferBuilder buffer, float x, float y, float width, float height);

    void quad(Matrix4f matrix4f, BufferBuilder buffer, float x, float y, float width, float height, int color);

    void quad(Matrix4f matrix4f, float x, float y, float width, float height, int color);
}
