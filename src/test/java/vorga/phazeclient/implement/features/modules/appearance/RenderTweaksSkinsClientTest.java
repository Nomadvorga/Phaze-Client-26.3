package vorga.phazeclient.implement.features.modules.appearance;

import vorga.phazeclient.implement.features.modules.graphics.NoRender;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.ClientAsset;
import net.minecraft.core.particles.*;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.Queue;

public final class RenderTweaksSkinsClientTest {
    private RenderTweaksSkinsClientTest() {}

    public static void run(Minecraft mc) {
        if (!mc.isSameThread() || mc.level == null || mc.player == null) {
            throw new IllegalStateException("Requires the client thread and a loaded world");
        }
        checkParticles(mc);
        checkSkins(mc);
    }

    private static void checkParticles(Minecraft mc) {
        NoRender mod = NoRender.getInstance();
        boolean enabled = mod.isEnabled(), all = mod.particles.isValue(), glow = mod.glowing.isValue();
        String[] selection = mod.particleTypes.getSelected().toArray(String[]::new);
        Queue<?> queue;
        try {
            var field = ParticleEngine.class.getDeclaredField("particlesToAdd");
            field.setAccessible(true);
            queue = (Queue<?>) field.get(mc.particleEngine);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        var previous = List.copyOf(queue);
        try {
            var stand = new ArmorStand(mc.level, 0, 0, 0) {
                @Override public boolean isCurrentlyGlowing() { return true; }
            };
            mod.setStateSilent(false);
            mod.glowing.setValue(true);
            mod.particles.setValue(true);
            Particle direct = spawn(mc, ParticleTypes.CRIT);
            check(direct != null && queue.contains(direct), "Vanilla particle enqueue");
            check(mc.shouldEntityAppearGlowing(stand), "Vanilla glow");
            mod.setStateSilent(true);
            check(!mc.shouldEntityAppearGlowing(stand), "NoRender glow injection");
            int size = queue.size();
            mc.particleEngine.add(direct);
            check(queue.size() == size && spawn(mc, ParticleTypes.FLAME) == null, "Global particle filter");
            mod.particles.setValue(false);
            mod.particleTypes.selected("Break Block Particles");
            mc.level.addDestroyBlockEffect(mc.player.blockPosition(), Blocks.STONE.defaultBlockState());
            check(queue.size() == size, "Block shard injection");
            filtered(mc, "Hit Particles", ParticleTypes.CRIT, ParticleTypes.ENCHANTED_HIT,
                    ParticleTypes.DAMAGE_INDICATOR, ParticleTypes.SWEEP_ATTACK);
            filtered(mc, "Potion Particles", ColorParticleOption.create(ParticleTypes.ENTITY_EFFECT, -1));
            filtered(mc, "Splash Potion Particles", SpellParticleOption.create(ParticleTypes.EFFECT, -1, 1f),
                    SpellParticleOption.create(ParticleTypes.INSTANT_EFFECT, -1, 1f));
            filtered(mc, "Food Particles", new ItemParticleOption(ParticleTypes.ITEM, Items.APPLE));
            filtered(mc, "Mace Particles", ParticleTypes.GUST, ParticleTypes.SMALL_GUST);
        } finally {
            queue.retainAll(previous);
            mod.particleTypes.selected(selection);
            mod.glowing.setValue(glow);
            mod.particles.setValue(all);
            mod.setStateSilent(enabled);
        }
    }

    private static Particle spawn(Minecraft mc, ParticleOptions options) {
        var p = mc.player.position();
        return mc.particleEngine.createParticle(options, p.x, p.y, p.z, 0, 0, 0);
    }

    private static void filtered(Minecraft mc, String category, ParticleOptions... options) {
        var setting = NoRender.getInstance().particleTypes;
        setting.selected(new String[0]);
        for (var option : options) check(spawn(mc, option) != null, "Vanilla provider for " + category);
        setting.selected(category);
        for (var option : options) check(spawn(mc, option) == null, category);
        check(spawn(mc, ParticleTypes.FLAME) != null, "Unrelated particle under " + category);
    }

    private static void checkSkins(Minecraft mc) {
        ThreeDSkins mod = ThreeDSkins.getInstance();
        boolean enabled = mod.isEnabled(), hat = mod.hat3D.isValue(), sleeves = mod.sleeves3D.isValue();
        var texture = new ClientAsset.ResourceTexture(Identifier.parse("phaze:test/skin_layers"));
        var id = texture.texturePath();
        try (var image = new NativeImage(64, 64, true)) {
            mod.setStateSilent(true);
            mod.hat3D.setValue(true);
            mod.sleeves3D.setValue(true);
            image.setPixel(9, 9, -1);
            ThreeDSkinsVoxelizer.capture(id, image);
            check(!ThreeDSkinsVoxelizer.get(id).hasAny(), "Base skin alone has no outer layers");
            image.setPixel(42, 10, -1);
            image.setPixel(45, 38, 0x80FFFFFF);
            ThreeDSkinsVoxelizer.capture(id, image);
            var model = new PlayerModel(mc.getEntityModels().bakeLayer(ModelLayers.PLAYER), false);
            var state = new AvatarRenderState();
            state.skin = PlayerSkin.insecure(texture, null, null, PlayerModelType.WIDE);
            state.id = mc.player.getId();
            state.showHat = state.showRightSleeve = state.showLeftSleeve = true;
            state.distanceToCameraSq = 10000;
            ThreeDSkinsHelper.preRender(model, state);
            check(state.showHat && state.showRightSleeve, "Distant player keeps vanilla layers");
            state.distanceToCameraSq = 0;
            ThreeDSkinsHelper.preRender(model, state);
            check(!state.showHat && !state.showRightSleeve && state.showLeftSleeve, "Per-layer replacement");
            var output = new GeometryCounter();
            var pose = new PoseStack();
            ThreeDSkinsHelper.postRender(model, state, pose, output, 0, 0);
            check(output.count == 2, "Hat and right sleeve submitted");
            check(ThreeDSkinsHelper.firstPersonMesh(id, model, model.leftArm, false) == null, "Empty sleeve");
            check(ThreeDSkinsHelper.firstPersonMesh(id, model, model.rightArm, true) == ThreeDSkinsVoxelizer.get(id).rightSleeveSlim,
                    "Slim sleeve");
            check(ThreeDSkinsHelper.submitHead(pose, output, 0, id, RenderTypes.entityTranslucent(id), 0, 0)
                    && output.count == 3 && pose.isEmpty(), "Skull submission and pose balance");
        } finally {
            mod.hat3D.setValue(hat);
            mod.sleeves3D.setValue(sleeves);
            mod.setStateSilent(enabled);
        }
    }

    private static final class GeometryCounter extends SubmitNodeStorage {
        int count;
        @Override public void submitCustomGeometry(PoseStack pose, RenderType type, SubmitNodeCollector.CustomGeometryRenderer draw) {
            count++;
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
