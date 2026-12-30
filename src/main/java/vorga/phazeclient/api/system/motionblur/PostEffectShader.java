package vorga.phazeclient.api.system.motionblur;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import vorga.phazeclient.api.system.gfx.PhazePass;

public class PostEffectShader {
    private final RenderPipeline pipeline;
    private final boolean readsDepth;
    private final PhazeOffscreen swap = new PhazeOffscreen("Phaze post effect", false);

    public PostEffectShader(RenderPipeline pipeline, boolean readsDepth) {
        this.pipeline = pipeline;
        this.readsDepth = readsDepth;
    }

    private final java.util.Map<String, Integer> offsets = new java.util.HashMap<>();
    private float[] values;

    public PostEffectShader(net.minecraft.resources.Identifier location) {
        this(location.getPath().contains("motion_blur") ? vorga.phazeclient.api.system.gfx.PhazePipelines.MOTION_BLUR
                : vorga.phazeclient.api.system.gfx.PhazePipelines.COLOR_CORRECTION, location.getPath().contains("motion_blur"));
        values = new float[readsDepth ? 78 : 7];
    }
    public void declareUniformBlock(String name, String... members) {
        if (readsDepth) {
            String[] keys = {"mvInverse","projInverse","prevModelView","prevProjection","cameraPos","BlendFactor",
                    "prevCameraPos","inverseSamples","view_res","handDepthThreshold","motionBlurSamples","halfSamples","blurAlgorithm"};
            int[] starts = {0,16,32,48,64,67,68,71,72,74,75,76,77};
            for (int i=0;i<keys.length;i++) offsets.put(keys[i],starts[i]);
        } else {
            String[] keys={"Brightness","Contrast","Saturation","Hue","Gamma","Temperature","Vibrance"};
            for(int i=0;i<keys.length;i++) offsets.put(keys[i],i);
        }
        for(String member:members) if(!offsets.containsKey(member)) throw new IllegalArgumentException("Unknown post uniform: "+member);
    }
    public void setUniformValue(String name, float... data) {
        Integer offset=offsets.get(name);
        if(offset==null) throw new IllegalArgumentException("Unknown post uniform: "+name);
        System.arraycopy(data,0,values,offset,data.length);
    }
    public void setUniformValue(String name, float v) { setUniformValue(name,new float[]{v}); }
    public void setUniformValue(String name, float x,float y) { setUniformValue(name,new float[]{x,y}); }
    public void setUniformValue(String name, float x,float y,float z) { setUniformValue(name,new float[]{x,y,z}); }
    public void setUniformValue(String name, float x,float y,float z,float w) { setUniformValue(name,new float[]{x,y,z,w}); }
    public void setUniformValue(String name, int value) { setUniformValue(name, Float.intBitsToFloat(value)); }
    public void setUniformValue(String name, org.joml.Matrix4f matrix) {
        Integer offset=offsets.get(name);
        if(offset==null) throw new IllegalArgumentException("Unknown post matrix: "+name);
        matrix.get(values,offset);
    }
    public void render(float tickDelta) { render(values); }
    public void render(float[] params) {
        RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        GpuTextureView frame = main.getColorTextureView();
        GpuTextureView depth = main.getDepthTextureView();
        if (frame == null || (readsDepth && depth == null)) return;
        swap.resize(main.width, main.height);
        GpuTextureView output = swap.colorView();
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        if (readsDepth) {
            PhazePass.submit(output, pipeline, params, frame, nearest, depth, nearest);
        } else {
            PhazePass.submit(output, pipeline, params, frame, nearest, null);
        }
        PhazePass.copy(output, nearest, 0, 0, main.width, main.height, frame, 0, 0, main.width, main.height);
    }

    public void reload() {
        swap.close();
    }
}
