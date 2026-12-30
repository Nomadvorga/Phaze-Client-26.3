package vorga.phazeclient.api.system.shape.implement;

import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;

public class BlurFramebuffer {
    public int textureWidth, textureHeight;
    public final PhazeOffscreen offscreen;
    private final RenderTarget borrowed;
    public BlurFramebuffer(String label,int width,int height,boolean depth) {
        offscreen=new PhazeOffscreen(label,depth); borrowed=null; resize(width,height);
    }
    protected BlurFramebuffer() { offscreen=null;borrowed=null; }
    private BlurFramebuffer(RenderTarget main) {
        offscreen=null;borrowed=main;textureWidth=main.width;textureHeight=main.height;
    }
    static BlurFramebuffer main() { return new BlurFramebuffer(Minecraft.getInstance().gameRenderer.mainRenderTarget()); }
    public void resize(int width,int height) { offscreen.resize(width,height);textureWidth=width;textureHeight=height; }
    public GpuTextureView getColorAttachmentView() { return borrowed==null?offscreen.colorView():borrowed.getColorTextureView(); }
    public Object getColorAttachment() { return getColorAttachmentView(); }
    public void delete() { if(offscreen!=null) offscreen.close(); }
}
