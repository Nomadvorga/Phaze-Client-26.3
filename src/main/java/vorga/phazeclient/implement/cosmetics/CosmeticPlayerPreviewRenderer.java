package vorga.phazeclient.implement.cosmetics;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.pip.GuiEntityRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.gui.pip.GuiEntityRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import vorga.phazeclient.api.system.gfx.PhazeCommand;
import vorga.phazeclient.api.system.gfx.PhazeDraw;
import vorga.phazeclient.api.system.gfx.PhazeGfx;
import vorga.phazeclient.api.system.gfx.PhazePipelines;
import vorga.phazeclient.api.system.gfx.PhazeQuad;
import vorga.phazeclient.api.system.gfx.PhazeTarget;
import vorga.phazeclient.api.system.hud.Render2DState;
import vorga.phazeclient.api.system.shape.batched.GuiClipState;
import vorga.phazeclient.mixins.PictureInPictureRendererAccessor;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.FilterMode;
import org.joml.Matrix4f;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** A page owns one bounded native target. Native renderer.close is terminal, so each owner gets a child. */
public final class CosmeticPlayerPreviewRenderer extends GuiEntityRenderer {
    private static CosmeticPlayerPreviewRenderer active;
    private CosmeticPreviewFrame owner;
    private RasterKey renderedKey;
    private long resources=Long.MIN_VALUE;
    private CachedEntityRenderer cached;
    public CosmeticPlayerPreviewRenderer(){super(Minecraft.getInstance().getEntityRenderDispatcher());}

    record Vector(float x,float y,float z){static Vector of(org.joml.Vector3fc v){return v==null?null:new Vector(v.x(),v.y(),v.z());}}
    record Rotation(float x,float y,float z,float w){static Rotation of(org.joml.Quaternionfc q){return q==null?null:new Rotation(q.x(),q.y(),q.z(),q.w());}}
    record RasterKey(long revision,float scale,int guiScale,int width,int height,Vector translation,Rotation rotation,Rotation camera){
        static RasterKey of(long revision,GuiEntityRenderState s,int scale){return new RasterKey(revision,s.scale(),scale,
                s.x1()-s.x0(),s.y1()-s.y0(),Vector.of(s.translation()),Rotation.of(s.rotation()),Rotation.of(s.overrideCameraAngle()));}
    }
    record RasterSize(int width,int height){
        static RasterSize of(int width,int height){float density=Math.min(1.5f,768f/Math.max(1,Math.max(width,height)));
            return new RasterSize(Math.max(1,Math.round(width*density)),Math.max(1,Math.round(height*density)));}
    }
    public static boolean replay(GuiEntityRenderState state,PhazeGraphics context,int scale){
        if(!(state.renderState() instanceof PreviewMarker marker)||marker.phaze$previewFrame()==null)return false;
        var renderer=active;
        var frame=marker.phaze$previewFrame();
        if(renderer==null||!renderer.canReplay(frame,state,scale))return false;
        // Keep the live island in the same native GUI stream. Only a cold owner goes
        // through the generic GUI entity preparation/registration path.
        PhazeGfx.submit(new ReplayDraw(renderer,frame,state,scale));
        return true;
    }
    private boolean canReplay(CosmeticPreviewFrame frame,GuiEntityRenderState state,int scale){
        if(active!=this||!frame.isOpen()||owner!=frame||cached==null
                ||resources!=CosmeticPreviewResources.revision())return false;
        var size=RasterSize.of((state.x1()-state.x0())*scale,(state.y1()-state.y0())*scale);
        return cached.width==size.width()&&cached.height==size.height();
    }
    private static final class ReplayDraw implements PhazeDraw {
        private final CosmeticPlayerPreviewRenderer renderer;
        private final CosmeticPreviewFrame frame;
        private final GuiEntityRenderState state;
        private final int scale;
        private PhazeDraw quad;
        ReplayDraw(CosmeticPlayerPreviewRenderer renderer,CosmeticPreviewFrame frame,GuiEntityRenderState state,int scale){
            this.renderer=renderer;this.frame=frame;this.state=state;this.scale=scale;
        }
        @Override public boolean prepare(PhazeTarget target){
            quad=null;
            // A closed page or resource generation must never resurrect a queued owner.
            if(!renderer.canReplay(frame,state,scale))return false;
            if(((PreviewMarker)state.renderState()).phaze$previewAlpha()<=0)return false;
            var fog=RenderSystem.getShaderFog();var lights=RenderSystem.getShaderLights();
            List<PhazeCommand> draws=new ArrayList<>(1);
            try(Render2DState ignored=Render2DState.capture()){
                // The surrounding PhazeDraw already owns its exact extraction-time clip.
                GuiClipState.onDisable();
                RenderSystem.getModelViewStack().identity();
                renderer.prepare(state,new GuiRenderState(){
                    @Override public void addBlitToCurrentLayer(BlitRenderState blit){
                        var previous=PhazeGfx.record(draws);
                        try{
                            float alpha=(blit.color()>>>24)/255.0f;
                            var texture=((PictureInPictureRendererAccessor)(Object)renderer.cached).phaze$textureView();
                            PhazeQuad.submitTextured(PhazePipelines.TEXTURED_PREMULTIPLIED,new Matrix4f(),
                                    blit.x0(),blit.y0(),blit.x1()-blit.x0(),blit.y1()-blit.y0(),
                                    blit.u0(),blit.v0(),blit.u1(),blit.v1(),texture,
                                    RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST),
                                    new float[]{alpha,alpha,alpha,alpha,1,1,1,1});
                        }finally{PhazeGfx.record(previous);}
                    }
                },Minecraft.getInstance().gameRenderer.featureRenderDispatcher(),scale);
            }finally{RenderSystem.setShaderFog(fog);RenderSystem.setShaderLights(lights);}
            if(draws.size()!=1||!(draws.getFirst() instanceof PhazeDraw draw))
                throw new IllegalStateException("Cosmetic player replay must emit exactly one native composite");
            quad=draw;
            return quad.prepare(target);
        }
        @Override public void draw(RenderPass pass,PhazeTarget target){quad.draw(pass,target);}
    }
    @Override public void prepare(GuiEntityRenderState state,GuiRenderState gui,FeatureRenderDispatcher features,int scale){
        if(!(state.renderState() instanceof PreviewMarker marker)||marker.phaze$previewFrame()==null){super.prepare(state,gui,features,scale);return;}
        var frame=marker.phaze$previewFrame();if(!frame.isOpen()||marker.phaze$previewAlpha()<=0)return;
        RasterKey key=RasterKey.of(frame.revision(),state,scale);
        long revision=CosmeticPreviewResources.revision();
        RasterSize size=RasterSize.of(key.width()*scale,key.height()*scale);
        if(active!=this){if(active!=null)active.retire();active=this;}
        if(owner!=frame||resources!=revision||cached==null||cached.width!=size.width()||cached.height!=size.height()){
            retire();active=this;cached=new CachedEntityRenderer(size.width(),size.height());owner=frame;resources=revision;
        }
        cached.dirty=!Objects.equals(renderedKey,key);
        float alpha=marker.phaze$previewAlpha();marker.phaze$previewAlpha(1);
        float sx=(float)size.width()/Math.max(1,key.width()*scale),sy=(float)size.height()/Math.max(1,key.height()*scale);
        cached.yRatio=sy/sx;
        var raster=new GuiEntityRenderState(state.renderState(),state.translation(),state.rotation(),state.overrideCameraAngle(),
                0,0,size.width(),size.height(),state.scale()*scale*sx,null);
        GuiRenderState composite=new GuiRenderState(){
            @Override public void addBlitToCurrentLayer(BlitRenderState q){
                gui.addBlitToCurrentLayer(new BlitRenderState(q.pipeline(),q.textureSetup(),q.pose(),state.x0(),state.y0(),state.x1(),state.y1(),
                        q.u0(),q.u1(),q.v0(),q.v1(),premultipliedWhite(alpha),state.scissorArea(),state.bounds()));
            }
        };
        try{
            boolean dirty=cached.dirty;
            CosmeticGuiElementRenderer.rasteriseUnclipped(() -> cached.prepare(raster,composite,features,1));
            renderedKey=key;cached.populated=true;
            if(dirty)frame.rasterised();frame.composited();
        }catch(RuntimeException|Error failure){retire();throw failure;}finally{marker.phaze$previewAlpha(alpha);}
    }
    static int premultipliedWhite(float alpha){int c=Math.round(Math.clamp(alpha,0,1)*255);return c<<24|c<<16|c<<8|c;}
    public static void release(CosmeticPreviewFrame frame){if(active!=null&&active.owner==frame)active.retire();}
    private void retire(){if(cached!=null)cached.close();cached=null;owner=null;renderedKey=null;if(active==this)active=null;}
    @Override public void close(){retire();super.close();}
    private static final class CachedEntityRenderer extends GuiEntityRenderer{
        final int width,height;boolean populated,dirty;float yRatio=1;
        CachedEntityRenderer(int width,int height){super(Minecraft.getInstance().getEntityRenderDispatcher());this.width=width;this.height=height;}
        @Override protected boolean textureIsReadyToBlit(GuiEntityRenderState state){return populated&&!dirty;}
        @Override protected void renderToTexture(GuiEntityRenderState state,PoseStack pose,SubmitNodeCollector collector){
            pose.scale(1,yRatio,1);super.renderToTexture(state,pose,collector);
        }
    }
}
