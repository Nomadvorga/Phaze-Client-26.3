package vorga.phazeclient.mixins.test;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import org.joml.Matrix4f;
import vorga.phazeclient.implement.features.modules.overlay.TntCountdown;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import com.mojang.blaze3d.vertex.MeshData;
import net.minecraft.client.renderer.debug.EntityHitboxDebugRenderer;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.SubmitNodeCollector;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.benchmark.world.WorldRenderBenchmarkProbe;
import vorga.phazeclient.implement.features.modules.trajectory.PredictionsRenderer;
import vorga.phazeclient.implement.features.modules.inventory.ShulkerPreview;
import vorga.phazeclient.implement.hitrange.HitRangeCircleRenderer;
import vorga.phazeclient.api.system.render.WorldOverlayRenderer;
import vorga.phazeclient.api.system.gfx.PhazeMeshData;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import vorga.phazeclient.api.system.hud.BatchedHudBuffer;
import vorga.phazeclient.implement.features.modules.overlay.HitRange;

public final class WorldRenderBenchmarkTestMixins {
    private WorldRenderBenchmarkTestMixins() { }

    @Mixin(value = TntCountdown.class, remap = false)
    public abstract static class Timers {
        @Inject(method = "renderTimer", at = @At("RETURN"))
        private static void count(CallbackInfo ci) {
            if (WorldRenderBenchmarkProbe.diagnostic) WorldRenderBenchmarkProbe.timers++;
        }
    }

    @Mixin(net.minecraft.client.renderer.SubmitNodeCollection.class)
    public abstract static class Names {
        @Inject(method = "nameTag", at = @At("RETURN"))
        private static void count(Matrix4f pose, float x, float y, net.minecraft.util.FormattedCharSequence name, int light, int color, int background, Font.DisplayMode mode, CallbackInfoReturnable<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> result) {
            if (!WorldRenderBenchmarkProbe.diagnostic || mode != Font.DisplayMode.NORMAL) return;
            StringBuilder text = new StringBuilder();
            name.accept((index, style, point) -> { text.appendCodePoint(point); return true; });
            if (text.toString().startsWith("Bench")) WorldRenderBenchmarkProbe.names++;
        }
    }

    @Mixin(Minecraft.class)
    public abstract static class ClientLoop {
        @Inject(method = "renderFrame(Z)V", at = @At("HEAD"))
        private void frameStart(boolean tick, CallbackInfo ci) { WorldRenderBenchmarkProbe.frameStart(); }
        @Inject(method = "renderFrame(Z)V", at = @At("RETURN"))
        private void frameEnd(boolean tick, CallbackInfo ci) {
            WorldRenderBenchmarkProbe.frameEnd((Minecraft) (Object) this);
        }
        @Inject(method = "tick()V", at = @At("HEAD"))
        private void fixtureTick(CallbackInfo ci) { WorldRenderBenchmarkProbe.tick(); }
    }

    @Mixin(value = PredictionsRenderer.class, remap = false)
    public abstract static class Predictions {
        @Inject(method = "render", at = @At("HEAD"))
        private static void enter(CallbackInfo ci) {
            if (WorldRenderBenchmarkProbe.diagnostic) {
                WorldRenderBenchmarkProbe.predictionCalls++;
                WorldRenderBenchmarkProbe.scope = WorldRenderBenchmarkProbe.PREDICTIONS;
            }
        }
        @Inject(method = "render", at = @At("RETURN"))
        private static void leave(CallbackInfo ci) { WorldRenderBenchmarkProbe.scope = WorldRenderBenchmarkProbe.NONE; }
    }

    @Mixin(value = vorga.phazeclient.base.util.PhazeBadgeUtil.class, remap = false)
    public abstract static class BadgeFixture {
        @Inject(method = "isCodeBadgeUser", at = @At("HEAD"), cancellable = true)
        private static void code(String name, CallbackInfoReturnable<Boolean> result) {
            if (WorldRenderBenchmarkProbe.codeBadgeFixture && "Bench0".equalsIgnoreCase(name)) result.setReturnValue(true);
        }

        @Inject(method = "isPhazeUser", at = @At("HEAD"), cancellable = true)
        private static void fixture(String name, CallbackInfoReturnable<Boolean> result) {
            if (WorldRenderBenchmarkProbe.badgeFixture && "Bench0".equalsIgnoreCase(name)) result.setReturnValue(true);
        }
    }

    @Mixin(value = WorldOverlayRenderer.class, remap = false)
    public abstract static class PredictionGeometry {
        @Inject(method = "captureLabelDepth", at = @At("HEAD"))
        private static void obstruction(CallbackInfo ci) { phaze$cover(-1); }
        @Inject(method = "captureLabelDepth", at = @At("RETURN"))
        private static void accessory(CallbackInfo ci) { phaze$cover(1); }
        @Unique private static void phaze$cover(int phase) {
            if (WorldRenderBenchmarkProbe.depthFixture != phase) return;
            // Synthetic occluder at the near plane. No changes to the colour attachment or models.
            com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().clearDepthTexture(
                    Minecraft.getInstance().gameRenderer.mainRenderTarget().getDepthTexture(), 1.0);
            WorldRenderBenchmarkProbe.depthWrites++;
        }

        @Inject(method = "flush()V", at = @At("HEAD"))
        private static void enter(CallbackInfo ci) {
            if (WorldRenderBenchmarkProbe.diagnostic && WorldRenderBenchmarkProbe.hitRangeCase) WorldRenderBenchmarkProbe.scope = WorldRenderBenchmarkProbe.HIT_RANGE;
        }
        @Inject(method = "flush()V", at = @At("RETURN"))
        private static void leave(CallbackInfo ci) { WorldRenderBenchmarkProbe.scope = WorldRenderBenchmarkProbe.NONE; }
    }

    @Mixin(value = PhazeMeshData.class, remap = false)
    public abstract static class GpuSubmissions {
        @Shadow @Final private MeshData.DrawState state;
        @Shadow @Final private com.mojang.renderpearl.api.pipeline.RenderPipeline definition;
        @Unique private int phaze$scope;
        @Inject(method = "<init>", at = @At("RETURN"))
        private void captureScope(CallbackInfo ci) { phaze$scope = WorldRenderBenchmarkProbe.scope; }
        @Inject(method = "draw", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/commands/RenderPass;drawIndexed(IIIII)V", shift = At.Shift.AFTER))
        private void submitted(CallbackInfo ci) {
            if (WorldRenderBenchmarkProbe.diagnostic && definition != null && definition.getLocation().getPath().startsWith("pipeline/nametag_") && definition.getLocation().getPath().endsWith("_true")) {
                WorldRenderBenchmarkProbe.backdropDraws++;
                WorldRenderBenchmarkProbe.backdropVertices += state.vertexCount();
            }
            WorldRenderBenchmarkProbe.submittedWorldVertices(phaze$scope, state.vertexCount(), state.format() == com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_COLOR);
        }
    }

    @Mixin(targets = "vorga.phazeclient.implement.features.modules.trajectory.PredictionRenderBatch", remap = false)
    public abstract static class PredictionOutputs {
        @Unique private int phaze$emittedVertices;
        @Unique private int phaze$beforeLines, phaze$beforeSpheres;
        @Inject(method = "vertex", at = @At("RETURN"))
        private void emittedVertex(CallbackInfoReturnable<com.mojang.blaze3d.vertex.BufferBuilder> cir) {
            if (WorldRenderBenchmarkProbe.diagnostic) phaze$emittedVertices++;
        }
        @Inject(method = "emitSegment", at = @At("RETURN"), require = 0)
        private void emittedPackedLine(CallbackInfo ci) {
            if (WorldRenderBenchmarkProbe.diagnostic) phaze$emittedVertices += 2;
        }
        @Inject(method = "trail", at = @At("HEAD"))
        private void beforeTrail(CallbackInfo ci) { if (WorldRenderBenchmarkProbe.diagnostic) phaze$beforeLines = phaze$emittedVertices; }
        @Inject(method = "trail", at = @At("RETURN"))
        private void trail(CallbackInfo ci) {
            if (WorldRenderBenchmarkProbe.diagnostic && phaze$emittedVertices > phaze$beforeLines) WorldRenderBenchmarkProbe.predictionTrails++;
        }
        @Inject(method = "sphere", at = @At("HEAD"))
        private void beforeMarker(CallbackInfo ci) { if (WorldRenderBenchmarkProbe.diagnostic) phaze$beforeSpheres = phaze$emittedVertices; }
        @Inject(method = "sphere", at = @At("RETURN"))
        private void marker(CallbackInfo ci) {
            if (WorldRenderBenchmarkProbe.diagnostic && phaze$emittedVertices > phaze$beforeSpheres) WorldRenderBenchmarkProbe.predictionMarkers++;
        }
    }

    @Mixin(value = HitRangeCircleRenderer.class, remap = false)
    public abstract static class Circles {
        @Inject(method = "drawCircle(Lcom/mojang/blaze3d/vertex/PoseStack;DDDILjava/lang/String;F)V", at = @At("RETURN"))
        private static void circle(PoseStack matrices, double x, double y, double z, int id, String name,
                                   float offset, CallbackInfo ci) {
            if (WorldRenderBenchmarkProbe.diagnostic && WorldOverlayRenderer.isRecording()
                    && Minecraft.getInstance().player != null && (HitRange.getInstance().color.getColor() >>> 24) != 0) {
                WorldRenderBenchmarkProbe.circle(id);
            }
        }
    }

    @Mixin(EntityHitboxDebugRenderer.class)
    public abstract static class Hitboxes {
        @Inject(method = "showHitboxes(Lnet/minecraft/world/entity/Entity;FZ)V", at = @At(value = "INVOKE",
                target = "Lnet/minecraft/gizmos/Gizmos;cuboid(Lnet/minecraft/world/phys/AABB;Lnet/minecraft/gizmos/GizmoStyle;)Lnet/minecraft/gizmos/GizmoProperties;",
                ordinal = 0, shift = At.Shift.AFTER))
        private void hitbox(Entity entity, float tickDelta, boolean highlighted, CallbackInfo ci) {
            WorldRenderBenchmarkProbe.hitbox(entity.getId());
        }
    }

    @Mixin(EntityRenderDispatcher.class)
    public abstract static class VisibleEntities {
        @Inject(method = "extractEntity", at = @At("RETURN"))
        private void extracted(Entity entity, float tickDelta, CallbackInfoReturnable<EntityRenderState> cir) {
            WorldRenderBenchmarkProbe.extracted(entity.getId(), cir.getReturnValue());
        }
        @Inject(method = "submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lnet/minecraft/client/renderer/state/level/CameraRenderState;DDDLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;)V", at = @At("HEAD"))
        private void entity(EntityRenderState state, CameraRenderState camera, double x, double y, double z,
                            PoseStack matrices, SubmitNodeCollector queue, CallbackInfo ci) {
            WorldRenderBenchmarkProbe.renderedState(state);
        }
    }

    @Mixin(InventoryScreen.class)
    public abstract static class VanillaInventory {
        @ModifyExpressionValue(method = {"init", "containerTick"}, at = @At(value = "INVOKE",
                target = "Lnet/minecraft/client/player/LocalPlayer;hasInfiniteMaterials()Z"))
        private boolean retainVanillaScreen(boolean creative) {
            return WorldRenderBenchmarkProbe.forceVanillaInventory ? false : creative;
        }
    }

    private static final String RENDER_INVENTORY = "renderInventoryHud(Lvorga/phazeclient/api/system/gfx/PhazeGraphics;"
            + "Lnet/minecraft/client/Minecraft;Lvorga/phazeclient/implement/features/modules/hud/InventoryHud;"
            + "Lvorga/phazeclient/implement/hud/HudFrame;)V";

    @Mixin(targets = "vorga.phazeclient.implement.hud.HudPanelPainter", remap = false)
    public abstract static class Inventory {
        @Inject(method = RENDER_INVENTORY, at = @At("HEAD"))
        private static void enter(CallbackInfo ci) {
            if (WorldRenderBenchmarkProbe.diagnostic) {
                WorldRenderBenchmarkProbe.inventoryCalls++;
                WorldRenderBenchmarkProbe.scope = WorldRenderBenchmarkProbe.INVENTORY;
            }
        }
        @Inject(method = RENDER_INVENTORY, at = @At("RETURN"))
        private static void leave(CallbackInfo ci) { WorldRenderBenchmarkProbe.scope = WorldRenderBenchmarkProbe.NONE; }
    }

    @Mixin(targets = "vorga.phazeclient.api.system.hud.HudBlit", remap = false)
    public abstract static class InventoryDisplay {
        @Inject(method = "drawRegions", at = @At("RETURN"))
        private static void displayed(CallbackInfoReturnable<Boolean> result) {
            if (Boolean.TRUE.equals(result.getReturnValue()) && WorldRenderBenchmarkProbe.diagnostic && WorldRenderBenchmarkProbe.inventoryCase) WorldRenderBenchmarkProbe.cachedHudBlits++;
        }
    }

    @Mixin(value = ShulkerPreview.class, remap = false)
    public abstract static class Shulker {
        @Inject(method = "renderPreview(Lvorga/phazeclient/api/system/gfx/PhazeGraphics;IILnet/minecraft/world/item/component/ItemContainerContents;Lnet/minecraft/world/item/ItemStack;)V", at = @At("HEAD"))
        private void enter(CallbackInfo ci) {
            if (WorldRenderBenchmarkProbe.diagnostic) {
                WorldRenderBenchmarkProbe.shulkerCalls++;
                WorldRenderBenchmarkProbe.scope = WorldRenderBenchmarkProbe.SHULKER;
            }
        }
        @Inject(method = "renderPreview(Lvorga/phazeclient/api/system/gfx/PhazeGraphics;IILnet/minecraft/world/item/component/ItemContainerContents;Lnet/minecraft/world/item/ItemStack;)V", at = @At("RETURN"))
        private void leave(CallbackInfo ci) { WorldRenderBenchmarkProbe.scope = WorldRenderBenchmarkProbe.NONE; }
    }

    @Mixin(GuiRenderState.class)
    public abstract static class GuiSubmissions {
        @Inject(method = "addItem", at = @At("HEAD"))
        private void item(GuiItemRenderState item, CallbackInfo ci) {
            if (!WorldRenderBenchmarkProbe.diagnostic) return;
            WorldRenderBenchmarkProbe.guiItems++;
            if (WorldRenderBenchmarkProbe.scope == WorldRenderBenchmarkProbe.INVENTORY) WorldRenderBenchmarkProbe.inventoryItems++;
            if (WorldRenderBenchmarkProbe.scope == WorldRenderBenchmarkProbe.SHULKER) WorldRenderBenchmarkProbe.shulkerItems++;
        }
        @Inject(method = "addPicturesInPictureState", at = @At("HEAD"))
        private void special(PictureInPictureRenderState element, CallbackInfo ci) {
            if (WorldRenderBenchmarkProbe.diagnostic && element.getClass().getSimpleName().equals("PaperDollPicture")) {
                WorldRenderBenchmarkProbe.dollElements++;
            }
        }
    }
}
