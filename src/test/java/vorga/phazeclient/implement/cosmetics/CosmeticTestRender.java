package vorga.phazeclient.implement.cosmetics;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.rendertype.RenderType;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import vorga.phazeclient.api.system.render.OverlayVertexConsumers;
import java.util.*;

/** Test-only bridge from recorded vertex streams to the actual native feature renderer and GPU target. */
public final class CosmeticTestRender extends SubmitNodeStorage implements OverlayVertexConsumers, AutoCloseable {
    private final Map<RenderType,Stream> streams=new LinkedHashMap<>();
    private final boolean gpu,previousWorld,previousTransparency;
    private final net.minecraft.client.renderer.state.OptionsRenderState options;
    private final CosmeticWorldPass pass;
    private boolean closed;
    public CosmeticTestRender(){this(false);}
    public CosmeticTestRender(boolean gpu){
        this.gpu=gpu;
        var client=Minecraft.getInstance();
        options=client.gameRenderer.gameRenderState().optionsRenderState;
        previousTransparency=options.improvedTransparency;
        previousWorld=worldActive();
        try{
            // A manual fixture draw has no preceding native extraction. Scope its requested option
            // into the same captured state used by native sorting and the instanced eligibility check.
            options.improvedTransparency=client.options.improvedTransparency().get();
            setUseImprovedTransparency(client.gameRenderer.useImprovedTransparency());
            worldActive(true);
            pass=new CosmeticWorldPass(client);
        }catch(RuntimeException|Error failure){
            options.improvedTransparency=previousTransparency;
            try{worldActive(previousWorld);}catch(RuntimeException|Error cleanup){failure.addSuppressed(cleanup);}
            throw failure;
        }
    }
    private static boolean worldActive(){try{var f=CosmeticsRenderer.class.getDeclaredField("worldFrameActive");f.setAccessible(true);return f.getBoolean(null);}catch(ReflectiveOperationException e){throw new AssertionError(e);}}
    private static void worldActive(boolean value){try{var f=CosmeticsRenderer.class.getDeclaredField("worldFrameActive");f.setAccessible(true);f.setBoolean(null,value);}catch(ReflectiveOperationException e){throw new AssertionError(e);}}
    @Override public void submitCustomGeometry(PoseStack pose,RenderType type,net.minecraft.client.renderer.SubmitNodeCollector.CustomGeometryRenderer draw){super.submitCustomGeometry(pose,type,gpu?draw:(entry,out)->draw.render(entry,out));}
    public static void renderFrame(Minecraft client) {
        client.gameRenderer.update(net.minecraft.client.DeltaTracker.ZERO);
        client.gameRenderer.extract(net.minecraft.client.DeltaTracker.ZERO, true);
        client.gameRenderer.render();
        RenderSystem.getDevice().createCommandEncoder().submit();
    }
    public static RenderTarget target(PhazeOffscreen offscreen){
        try{var f=PhazeOffscreen.class.getDeclaredField("target");f.setAccessible(true);return (RenderTarget)f.get(offscreen);}
        catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    public static void clearDepth(PhazeOffscreen offscreen){
        var encoder=RenderSystem.getDevice().createCommandEncoder();
        // Native26 uses reversed Z (GREATER_THAN_OR_EQUAL): zero is the empty/far depth.
        // Clearing to the pre-port value one rejects every in-range entity fragment.
        encoder.clearDepthTexture(Objects.requireNonNull(target(offscreen).getDepthTexture()),0);encoder.submit();
    }
    public VertexConsumer getBuffer(RenderType type){return streams.computeIfAbsent(type,ignored->new Stream());}
    public void draw(PhazeOffscreen target){
        for(var e:streams.entrySet()){
            e.getValue().commit();var vertices=List.copyOf(e.getValue().vertices);
            submitCustomGeometry(new PoseStack(),e.getKey(),(pose,out)->{for(var v:vertices)v.emit(out);});
        }
        streams.clear();pass.draw(this,target(target),true);
    }
    public void close(){
        if(closed)return;
        closed=true;
        try{streams.clear();drainPhases(phase->{});}
        finally{
            try{pass.close();}
            finally{options.improvedTransparency=previousTransparency;worldActive(previousWorld);}
        }
    }
    private record Vertex(float x,float y,float z,int color,float u,float v,int overlay,int light,float nx,float ny,float nz,float width,float extraU,float extraV){
        void emit(VertexConsumer out){out.addVertex(x,y,z).setColor(color).setUv(u,v).setOverlay(overlay).setLight(light).setNormal(nx,ny,nz).setLineWidth(width).setUv3(extraU,extraV);}
    }
    private static final class Stream implements VertexConsumer {
        final List<Vertex> vertices=new ArrayList<>();boolean open;float x,y,z,u,v,nx,ny,nz,width=1,extraU,extraV;int color=-1,overlay,light;
        void commit(){if(open){vertices.add(new Vertex(x,y,z,color,u,v,overlay,light,nx,ny,nz,width,extraU,extraV));open=false;}}
        public VertexConsumer addVertex(float x,float y,float z){commit();this.x=x;this.y=y;this.z=z;open=true;return this;}
        public VertexConsumer setColor(int c){color=c;return this;}
        public VertexConsumer setColor(int r,int g,int b,int a){return setColor(a<<24|r<<16|g<<8|b);}
        public VertexConsumer setUv(float u,float v){this.u=u;this.v=v;return this;}
        public VertexConsumer setUv1(int u,int v){overlay=u|v<<16;return this;}
        public VertexConsumer setUv2(int u,int v){light=u|v<<16;return this;}
        public VertexConsumer setUv3(float u,float v){extraU=u;extraV=v;return this;}
        public VertexConsumer setNormal(float x,float y,float z){nx=x;ny=y;nz=z;return this;}
        public VertexConsumer setLineWidth(float w){width=w;return this;}
    }
}
