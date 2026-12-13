package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.gui.Font;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.implement.cosmetics.CosmeticsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.feature.TextFeatureRenderer;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import vorga.phazeclient.implement.features.modules.hud.NametagHud;
import vorga.phazeclient.implement.hud.NametagWorldRenderer;

/** How {@link NametagHud} draws a world nametag: text shadow, background colour and the blurred backdrop. */
@Mixin(SubmitNodeCollection.class)
public abstract class SubmitNodeCollectionNametagMixin {
    @WrapOperation(
            method = "submitNameTag",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/SubmitNodeCollection;nameTag(Lorg/joml/Matrix4f;FF"
                            + "Lnet/minecraft/util/FormattedCharSequence;IIILnet/minecraft/client/gui/Font$DisplayMode;)"
                            + "Lnet/minecraft/client/renderer/feature/TextFeatureRenderer$Submit;"
            )
    )
    private TextFeatureRenderer.Submit phaze$styleNametag(
            Matrix4f pose, float x, float y, FormattedCharSequence name, int lightCoords, int color, int backgroundColor,
            Font.DisplayMode displayMode, Operation<TextFeatureRenderer.Submit> original,
            @Local(argsOnly = true) boolean seeThrough
    ) {
        NametagHud module = NametagHud.getInstance();
        if (!module.isEnabled()) {
            return original.call(pose, x, y, name, lightCoords, color, backgroundColor, displayMode);
        }
        int background = CosmeticsRenderer.isRenderingPreview()
                ? (module.background.isValue() ? module.getResolvedBackgroundColor(Minecraft.getInstance()) : 0)
                : NametagWorldRenderer.background(pose, x, y, displayMode, seeThrough, backgroundColor);
        TextFeatureRenderer.Submit submit = original.call(pose, x, y, name, lightCoords, color, background, displayMode);
        if (module.nametagTextShadow.isValue() && submit.content() instanceof TextFeatureRenderer.Content.Text text
                && !text.dropShadow()) {
            return new TextFeatureRenderer.Submit(submit.pose(), submit.displayMode(), submit.lightCoords(),
                    new TextFeatureRenderer.Content.Text(text.x(), text.y(), text.string(), true, text.color(),
                            text.backgroundColor(), text.outlineColor()));
        }
        return submit;
    }

    @WrapOperation(
            method = "submitNameTag",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/SubmitNodeCollection;submitNameTagPart("
                            + "Lnet/minecraft/client/renderer/feature/TextFeatureRenderer$Submit;)V"
            )
    )
    private void phaze$drawNametagOverBackdrop(SubmitNodeCollection collection, TextFeatureRenderer.Submit nameTag,
                                               Operation<Void> original) {
        if (NametagWorldRenderer.takeLateText()) {
            NametagWorldRenderer.LATE_TEXTS.submit(nameTag);
        } else {
            original.call(collection, nameTag);
        }
    }
}
