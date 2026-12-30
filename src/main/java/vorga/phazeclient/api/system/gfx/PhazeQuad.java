package vorga.phazeclient.api.system.gfx;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

public final class PhazeQuad implements PhazeDraw {
    private final PhazePipelines.Pair pipelines;
    private final float[] corners;
    private final float[] params;
    private final @Nullable GpuTextureView texture;
    private final @Nullable GpuSampler sampler;
    private @Nullable GpuTextureView texture1;
    private @Nullable GpuSampler sampler1;
    private CompiledRenderPipeline pipeline;
    private GpuBufferSlice quadBlock;
    private GpuBufferSlice paramsBlock;

    private PhazeQuad(PhazePipelines.Pair pipelines, float[] corners, float[] params,
                      @Nullable GpuTextureView texture, @Nullable GpuSampler sampler) {
        this.pipelines = pipelines;
        this.corners = corners;
        this.params = params;
        this.texture = texture;
        this.sampler = sampler;
    }

    public static void submit(PhazePipelines.Pair pipelines, Matrix4f matrix, float x, float y, float width, float height,
                              float[] params) {
        float[] corners = new float[16];
        corners(corners, matrix, x, y, width, height);
        PhazeGfx.submit(new PhazeQuad(pipelines, corners, params, null, null));
    }

    public static void submit(PhazePipelines.Pair pipelines, Matrix4f matrix, float x, float y, float width, float height,
                              float[] params, GpuTextureView texture0, GpuSampler sampler0,
                              GpuTextureView texture1, GpuSampler sampler1) {
        float[] corners = new float[16];
        corners(corners, matrix, x, y, width, height);
        PhazeQuad quad = new PhazeQuad(pipelines, corners, params, texture0, sampler0);
        quad.texture1 = texture1;
        quad.sampler1 = sampler1;
        PhazeGfx.submit(quad);
    }

    public static void submitTextured(PhazePipelines.Pair pipelines, Matrix4f matrix, float x, float y, float width, float height,
                                      float u0, float v0, float u1, float v1, GpuTextureView texture, GpuSampler sampler,
                                      float[] params) {
        float[] corners = new float[32];
        corners(corners, matrix, x, y, width, height);
        corners[16] = u0;
        corners[17] = v0;
        corners[20] = u0;
        corners[21] = v1;
        corners[24] = u1;
        corners[25] = v1;
        corners[28] = u1;
        corners[29] = v0;
        PhazeGfx.submit(new PhazeQuad(pipelines, corners, params, texture, sampler));
    }

    public static void submitTextured(PhazePipelines.Pair pipelines, Matrix4f matrix, float x, float y, float width, float height,
                                      float[] cornerUv, GpuTextureView texture, GpuSampler sampler, float[] params) {
        float[] corners = new float[32];
        corners(corners, matrix, x, y, width, height);
        for (int i = 0; i < 4; i++) {
            corners[16 + i * 4] = cornerUv[i * 2];
            corners[17 + i * 4] = cornerUv[i * 2 + 1];
        }
        PhazeGfx.submit(new PhazeQuad(pipelines, corners, params, texture, sampler));
    }

    public static void submitTexturedCorners(PhazePipelines.Pair pipelines,Matrix4f matrix,float[] xy,float[] uv,
                                             GpuTextureView texture,GpuSampler sampler,float[] params) {
        if(xy.length!=8 || uv.length!=8) throw new IllegalArgumentException("Four corners required");
        float[] corners=new float[32];
        for(int i=0;i<4;i++) {
            corner(corners,i*4,matrix,xy[i*2],xy[i*2+1]);
            corners[16+i*4]=uv[i*2];corners[17+i*4]=uv[i*2+1];
        }
        PhazeGfx.submit(new PhazeQuad(pipelines,corners,params,texture,sampler));
    }

    private static void corners(float[] corners, Matrix4f matrix, float x, float y, float width, float height) {
        corner(corners, 0, matrix, x, y);
        corner(corners, 4, matrix, x, y + height);
        corner(corners, 8, matrix, x + width, y + height);
        corner(corners, 12, matrix, x + width, y);
    }

    private static void corner(float[] corners, int offset, Matrix4f m, float x, float y) {
        corners[offset] = m.m00() * x + m.m10() * y + m.m30();
        corners[offset + 1] = m.m01() * x + m.m11() * y + m.m31();
        corners[offset + 2] = m.m02() * x + m.m12() * y + m.m32();
        corners[offset + 3] = 1.0F;
    }

    @Override
    public boolean prepare(PhazeTarget target) {
        pipeline = PhazePipelines.compiled(pipelines.forTarget(target));
        if (pipeline == null || (texture != null && texture.isClosed()) || (texture1 != null && texture1.isClosed())) return false;
        GpuBufferSlice[] blocks = PhazeUniforms.write(corners, params);
        quadBlock = blocks[0];
        paramsBlock = blocks[1];
        return true;
    }

    @Override
    public void draw(RenderPass pass, PhazeTarget target) {
        pass.setPipeline(pipeline);
        pass.setUniform("PhazeQuad", quadBlock);
        pass.setUniform("PhazeParams", paramsBlock);
        if (texture != null) pass.setUniform("Sampler0", texture, sampler);
        if (texture1 != null) pass.setUniform("Sampler1", texture1, sampler1);
        pass.draw(4, 1, 0, 0);
    }
}
