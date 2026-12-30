package vorga.phazeclient.api.system.draw;
import com.mojang.blaze3d.vertex.BufferBuilder;
import org.joml.Matrix4f;
import vorga.phazeclient.api.system.gfx.*;
public final class DrawEngineImpl implements DrawEngine {
    public void quad(Matrix4f m,BufferBuilder b,float x,float y,float w,float h) {
        b.addVertex(m,x,y,0);b.addVertex(m,x,y+h,0);b.addVertex(m,x+w,y+h,0);b.addVertex(m,x+w,y,0);
    }
    public void quad(Matrix4f m,BufferBuilder b,float x,float y,float w,float h,int color) {
        b.addVertex(m,x,y,0).setColor(color);b.addVertex(m,x,y+h,0).setColor(color);
        b.addVertex(m,x+w,y+h,0).setColor(color);b.addVertex(m,x+w,y,0).setColor(color);
    }
    public void quad(Matrix4f m,float x,float y,float w,float h,int color) {
        float[] uv={0,0,0,1,1,1,1,0};
        PhazeQuad.submitTextured(PhazePipelines.TEXTURED,m,x,y,w,h,uv,PhazeGfx.whiteTexture(),
            com.mojang.blaze3d.systems.RenderSystem.getSamplerCache().getClampToEdge(com.mojang.renderpearl.api.textures.FilterMode.NEAREST),
            new float[]{((color>>>16)&255)/255F,((color>>>8)&255)/255F,(color&255)/255F,(color>>>24)/255F,1,1,1,1});
    }
}
