package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.feature.TextFeatureRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import net.minecraft.client.renderer.feature.phase.TranslucentFeatureRenderPhase;
import net.minecraft.client.renderer.feature.submit.TranslucentSubmit;
import org.spongepowered.asm.mixin.injection.At;
import vorga.phazeclient.base.util.PhazeBadgeUtil;
import vorga.phazeclient.api.system.nametag.NametagBatchRenderer;
import vorga.phazeclient.api.system.render.IrisCompat;
import vorga.phazeclient.api.system.render.WorldOverlayRenderer;
import vorga.phazeclient.implement.features.modules.hud.NametagHud;
import vorga.phazeclient.implement.hud.NametagWorldRenderer;

@Mixin(SubmitNodeCollection.class)
public abstract class SubmitNodeCollectionNametagMixin {
    @WrapOperation(method = "submitNameTag", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/SubmitNodeCollection;submitNameTagPart(Lnet/minecraft/client/renderer/feature/TextFeatureRenderer$Submit;)V"), require = 1)
    private void phaze$drawNametagOverBackdrop(SubmitNodeCollection collection, TextFeatureRenderer.Submit submit,
                                               Operation<Void> original) {
        TextFeatureRenderer.Submit fallback = phaze$prepareNametag(submit);
        if (fallback != null) original.call(collection, fallback);
    }

    @WrapOperation(method = "submitNameTag", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/feature/phase/TranslucentFeatureRenderPhase;submit(Lnet/minecraft/client/renderer/feature/submit/TranslucentSubmit;)V"),
            require = 1, allow = 1)
    private void phaze$drawSeeThroughNametag(TranslucentFeatureRenderPhase phase, TranslucentSubmit node,
                                           Operation<Void> original) {
        if (!(node instanceof TextFeatureRenderer.Submit submit)) {
            original.call(phase, node);
            return;
        }
        TextFeatureRenderer.Submit fallback = phaze$prepareNametag(submit);
        if (fallback != null) original.call(phase, fallback);
    }

    /** Both native name-tag branches share styling, recording and ownership semantics. */
    @Unique
    private static TextFeatureRenderer.Submit phaze$prepareNametag(TextFeatureRenderer.Submit submit) {
        if (!(submit.content() instanceof TextFeatureRenderer.Content.Text text)) return submit;
        NametagHud module = NametagHud.getInstance();
        boolean custom = module != null && module.isEnabled();
        // Native world badge glyphs are actual textured glyphs, not the GUI's spacer marks.
        boolean[] badge = {false};
        text.string().accept((index, style, codePoint) -> {
            if (PhazeBadgeUtil.BADGE_FONT.equals(style.getFont())) badge[0] = true;
            return !badge[0];
        });
        if ((custom || badge[0]) && IrisCompat.isShadowPass()) return null;
        if (!(custom || badge[0]) || !WorldOverlayRenderer.isRecording()) {
            if (custom) {
                boolean owns = NametagBatchRenderer.ownsBackground(submit.displayMode() == Font.DisplayMode.SEE_THROUGH,
                        text.color(), text.backgroundColor());
                int tint = owns && module.background.isValue() ? module.getResolvedBackgroundColor(Minecraft.getInstance()) : 0;
                submit = new TextFeatureRenderer.Submit(submit.pose(), submit.displayMode(), submit.lightCoords(),
                        new TextFeatureRenderer.Content.Text(text.x(), text.y(), text.string(),
                                module.nametagTextShadow.isValue(), text.color(), tint, text.outlineColor()));
            }
            return submit;
        }
        boolean owns = NametagBatchRenderer.ownsBackground(submit.displayMode() == Font.DisplayMode.SEE_THROUGH,
                text.color(), text.backgroundColor());
        int tint = custom ? owns && module.background.isValue()
                ? module.getResolvedBackgroundColor(Minecraft.getInstance()) : 0 : text.backgroundColor();
        // Force only the background effect's emission; its four exact native vertices get the real tint.
        int preparedBackground = owns ? (tint >>> 24) == 0 ? 0x01000000 : tint : 0;
        Font.PreparedText prepared = Minecraft.getInstance().font.prepareText(text.string(), text.x(), text.y(),
                text.color(), custom ? module.nametagTextShadow.isValue() : text.dropShadow(), false, preparedBackground);
        float setting = custom && module.background.isValue() ? module.backgroundBlurRadius.getValue() : 0;
        float fade = setting > 0 ? NametagBatchRenderer.fade(NametagWorldRenderer.distanceSquared(submit.distanceToCameraSq())) : 0;
        NametagBatchRenderer.renderPreparedLabel(prepared, new Matrix4f(submit.pose()), submit.displayMode(),
                submit.lightCoords(), tint, setting, fade, owns);
        return null;
    }
}
