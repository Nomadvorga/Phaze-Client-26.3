package vorga.phazeclient.implement.chunkanimator;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.backend.opengl.GlBuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import vorga.phazeclient.implement.features.modules.other.ChunkAnimator;

/**
 * Gives an Iris terrain program the World Animator inputs. Iris only binds the pipeline resources it knows by
 * name, so {@link SodiumSectionAnimBuffer} is attached here as a buffer texture on the last combined texture
 * unit, above the per-stage range Iris hands out to shader pack samplers.
 */
public final class IrisSectionAnimBinding {
    private static int texture;
    private static int unit = -1;
    private static int boundFrame = -1;
    private static int boundBuffer;

    private IrisSectionAnimBinding() {
    }

    /** For the currently bound program; the locations are -1 when the program was not patched. */
    public static void apply(int bufferLocation, int paramsLocation) {
        if (bufferLocation < 0 || paramsLocation < 0) {
            return;
        }
        ChunkAnimator animator = ChunkAnimator.getInstance();
        int mode = animator.getAnimationModeIndex();
        GpuBuffer buffer = SodiumSectionAnimBuffer.buffer();
        // Even when disabled, a live samplerBuffer cannot share unit zero with a sampler2D.
        if (!(buffer instanceof GlBuffer glBuffer)) {
            GL20.glUniform4f(paramsLocation, 0.0F, 0.0F, 0.0F, 0.0F);
            return;
        }

        // The unit keeps its texture between programs, so attaching once a frame (or when the buffer was
        // replaced) is enough; reading the active unit back from GL is too slow to do per program.
        int frame = animator.frameId();
        int handle = glBuffer.handle();
        if (frame != boundFrame || handle != boundBuffer) {
            boundFrame = frame;
            boundBuffer = handle;
            if (unit < 0) {
                unit = GL11.glGetInteger(GL20.GL_MAX_COMBINED_TEXTURE_IMAGE_UNITS) - 1;
                texture = GL11.glGenTextures();
            }
            // Raw calls, put back afterwards: the backend's texture state cache only covers its own units.
            int previousUnit = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
            GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, texture);
            GL31.glTexBuffer(GL31.GL_TEXTURE_BUFFER, GL30.GL_R32F, handle);
            GL13.glActiveTexture(previousUnit);
        }

        float[] direction = animator.frameDirection();
        GL20.glUniform1i(bufferLocation, unit);
        GL20.glUniform4f(paramsLocation, direction[0], direction[1], direction[2], mode);
    }
}
