package vorga.phazeclient.implement.hud;

import net.minecraft.server.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3x2f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import vorga.phazeclient.implement.features.modules.hud.PaperDoll;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

public final class PaperDollRenderChecks {
    private static int checks;

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        vorga.phazeclient.api.system.hud.HudTestBootstrap.bindDefaultComponents();
        skipsDiscardedWorldShadows();
        updatesIdleAndMovingStatesWithoutSharing();
        preservesPlayerFeatures();
        preservesFullFrameAndSubmissionOwnership();
        boundsLocalTargetsWithoutMovingThePlayer();
        cameraOrientationUsesItsExistingQuaternion();
        livePathUsesTheOptimizedExtraction();
        System.out.println("PaperDoll render checks passed: " + checks);
    }

    private static void skipsDiscardedWorldShadows() throws Exception {
        CountingRenderer renderer = renderer();
        renderer.createRenderState(null, 0.25F);
        check(renderer.created == 1 && renderer.updated == 1 && renderer.shadows == 1,
                "the vanilla entry point includes a separate world-shadow update");
        renderer.created = renderer.updated = renderer.shadows = 0;
        for (int count : new int[]{1, 2, 8}) {
            for (int i = 0; i < count; i++) {
                EntityRenderState state = PaperDollRenderer.extractRenderState(renderer, null, 0.25F);
                check(state.lightCoords == LightCoordsUtil.FULL_BRIGHT && !state.appearsGlowing(),
                        "standalone, rider and full groups retain full-bright UI lighting and no glow outline");
                check(state.shadowPieces.isEmpty() && state.nameTag == null
                                && state.leashStates == null && state.passengerOffset == null,
                        "world-only data from renderer update hooks is still removed");
            }
        }
        check(renderer.created == 11 && renderer.updated == 11 && renderer.shadows == 0,
                "one factory/update per part and zero discarded world-shadow updates");
        check(renderer.delta == 0.25F, "the exact interpolation delta reaches the renderer hook");
    }

    private static void updatesIdleAndMovingStatesWithoutSharing() throws Exception {
        CountingRenderer renderer = renderer();
        List<EntityRenderState> pending = new ArrayList<>();
        for (int frame = 0; frame < 40; frame++) {
            renderer.age = frame + 0.375F;
            EntityRenderState state = PaperDollRenderer.extractRenderState(renderer, null, 0.375F);
            check(state.ageInTicks == renderer.age, "every submission sees the current idle/moving animation time");
            check(pending.stream().noneMatch(previous -> previous == state),
                    "deferred submissions and group members never share a mutable entity state");
            pending.add(state);
        }
        for (int frame = 0; frame < pending.size(); frame++) {
            check(pending.get(frame).ageInTicks == frame + 0.375F, "later extractions cannot overwrite pending poses");
        }
        check(renderer.created == 40 && renderer.updated == 40 && renderer.shadows == 0,
                "idle and moving frames use the same bounded extraction budget");
        renderer.failure = new IllegalStateException("fixture extraction failure");
        try {
            PaperDollRenderer.extractRenderState(renderer, null, 1);
            throw new AssertionError("renderer update failure was swallowed");
        } catch (IllegalStateException expected) {
            check(expected == renderer.failure, "renderer failures propagate to the existing pose-restoration finally");
        }
    }

    private static void preservesPlayerFeatures() throws Exception {
        CountingRenderer renderer = renderer();
        renderer.player = true;
        renderer.chest = new ItemStack(Items.DIAMOND_CHESTPLATE);
        TaggedPlayerState state = (TaggedPlayerState) PaperDollRenderer.extractRenderState(renderer, null, 0.5F);
        check(state.cosmeticData == renderer && state.revision == 1,
                "the renderer factory's custom subtype and cosmetic/skin extension payload survive");
        check(state.skin != null && state.showHat && state.showCape && state.showJacket,
                "skin and cosmetic visibility are retained");
        check(state.isFallFlying && state.isPassenger && state.isCrouching && state.isAutoSpinAttack,
                "flight, riding, sneak and riptide pose flags are retained");
        check(state.elytraRotX == 0.7F && state.elytraRotY == 0.4F && state.elytraRotZ == 0.2F,
                "wing pose geometry is unchanged");
        check(state.chestEquipment == renderer.chest && state.chestEquipment.is(Items.DIAMOND_CHESTPLATE)
                        && state.rightHandItemState != null && state.leftHandItemState != null,
                "native armor stack identity and held-item states remain available");
        check(state.capeFlap == 0 && state.capeLean == 0 && state.capeLean2 == 0
                        && !state.shouldApplyFlyingYRot && state.flyingYRot == 0,
                "the same extracted cape/flying fields are normalized without modifying live entities");
    }

    private static void preservesFullFrameAndSubmissionOwnership() {
        EntityRenderState entity=new EntityRenderState();
        var entities=new EntityRenderState[]{entity};var offsets=new double[]{1,2,3};
        Quaternionf rotation=new Quaternionf().rotationZ(.3F),camera=new Quaternionf().rotationX(.4F);
        Matrix3x2f pose=new Matrix3x2f().translate(7,9);
        var clip=new ScreenRectangle(0,0,800,600);
        var picture=new PaperDollPicture(entities,offsets,.25F,-.5F,rotation,camera,10,20,210,320,25,pose,clip,clip);
        entities[0]=new EntityRenderState();offsets[0]=99;rotation.identity();camera.identity();pose.identity();
        check(picture.entities()[0]==entity && picture.offsets()[0]==1,"pending PIP owns entity group and xyz array copies");
        check(!picture.rotation().equals(rotation)&&!picture.camera().equals(camera)&&!picture.pose().equals(pose),
                "later GUI/camera changes cannot mutate queued PIP state");
        check(picture.feetX()==.25F&&picture.feetY()==-.5F&&picture.scale()==25,"PIP retains exact subpixel anchor and density");
    }
    private static void boundsLocalTargetsWithoutMovingThePlayer() {
        var player = new AvatarRenderState();
        player.pose = Pose.STANDING;
        player.scale = player.ageScale = 1;
        for(float scale:new float[]{.5F,1,3,6}) {
            check(Float.isInfinite(PaperDollRenderer.capturePadding(scale)),
                    "capture starts unbounded until a local model has been drawn");
            float size=PaperDoll.BASE_DOLL_SIZE*scale;
            int side = PaperDollRenderer.targetSide(player, size);
            check(side >= 4 * size + 4 && side < 4 * size + 20 && side % 16 == 0,
                    "normal player coverage is bounded and rounded up to a stable texture size");
            float padding = PaperDollRenderer.paddingUnits(side, size) * scale;
            check(2 * padding + PaperDoll.panelWidth(scale) >= side + 3
                            && 2 * padding + PaperDoll.BASE_HEIGHT * scale >= side + 3,
                    "the HUD blit covers both axes of the centered native target plus rounding");
            for(int width:new int[]{321,1280}) {
                int height=width*9/16;
                for(float x:new float[]{0,width*.5F+.375F,width})for(float y:new float[]{0,height*.5F+.125F,height}) {
                    var pose=new Matrix3x2f();var clip=new ScreenRectangle(0,0,width,height);
                    var picture = PaperDollPicture.place(new EntityRenderState[]{player}, new double[3], x, y,
                            new Quaternionf(), new Quaternionf(), size, width, height, side, pose, clip);
                    var bounds = picture.bounds();
                    check(picture.x0() >= 0 && picture.x1() <= width && picture.y0() >= 0 && picture.y1() <= height
                                    && picture.x1() - picture.x0() == Math.min(width, side)
                                    && picture.y1() - picture.y0() == Math.min(height, side),
                            "only target origin moves at screen edges");
                    check(Math.abs((picture.x0()+picture.x1())*.5F+picture.feetX()*picture.scale()-x)<.0001F
                                    &&Math.abs(picture.y1()+picture.feetY()*picture.scale()-y)<.0001F,
                            "native PIP anchor stays exact at edges, odd viewport sizes and every supported scale");
                    check(bounds!=null&&bounds.left()>=0&&bounds.top()>=0&&bounds.right()<=width&&bounds.bottom()<=height,
                            "native PIP bounds intersect actual parent clip without moving the subject");
                }
            }
        }
        int empty = PaperDollRenderer.targetSide(player, 25);
        var clipped = PaperDollPicture.place(new EntityRenderState[]{player}, new double[3], 450, 350,
                new Quaternionf(), new Quaternionf(), 25, 800, 600, empty, new Matrix3x2f(), new ScreenRectangle(0,0,10,10));
        check(clipped.bounds()==null,"fully clipped native PIP submission is excluded");
        player.pose = Pose.CROUCHING;
        check(PaperDollRenderer.targetSide(player, 25) == empty, "sneak keeps the standing texture");
        player.rightHandItemState.newLayer().setExtents(() -> new Vector3f[]{new Vector3f(3.5F, .5F, .5F)});
        check(PaperDollRenderer.targetSide(player, 25) >= 250, "outlying held-item vertices enlarge the target");
        player.rightHandItemState.clear();
        player.isFallFlying = true;
        check(PaperDollRenderer.targetSide(player, 25) == PaperDollRenderer.FULL_FRAME, "flight uses full coverage");
        player.isFallFlying = false;
        player.isPassenger = true;
        check(PaperDollRenderer.targetSide(player, 25) == PaperDollRenderer.FULL_FRAME, "riders use full coverage");
        check(PaperDollRenderer.targetSide(new TaggedPlayerState(), 25) == PaperDollRenderer.FULL_FRAME
                        && PaperDollRenderer.targetSide(new EntityRenderState(), 25) == PaperDollRenderer.FULL_FRAME
                        && Float.isInfinite(PaperDollRenderer.paddingUnits(PaperDollRenderer.FULL_FRAME, 25)),
                "unknown model geometry uses full coverage");
    }

    private static void cameraOrientationUsesItsExistingQuaternion() {
        for (float tilt : new float[]{-2, -0.5F, 0, 0.5F, 2}) {
            Quaternionf angle = new Quaternionf().rotationX(tilt);
            Quaternionf original = new Quaternionf(angle);
            Quaternionf expected = angle.conjugate(new Quaternionf()).rotateY((float) Math.PI);
            CameraRenderState camera = new CameraRenderState();
            Quaternionf owned = camera.orientation;
            angle.conjugate(camera.orientation).rotateY((float) Math.PI);
            check(camera.orientation == owned && camera.orientation.equals(expected, 0.000001F),
                    "camera conjugation has identical output without a replacement quaternion");
            check(angle.equals(original), "camera setup never changes the submitted viewing angle");
        }
    }

    private static void livePathUsesTheOptimizedExtraction() throws Exception {
        ClassNode renderer=read(PaperDollRenderer.class);MethodNode draw=method(renderer,"draw");
        check(calls(draw,"extractRenderState")==1&&calls(draw,"extractEntity")==0,"real part loop bypasses terrain shadow finalization");
        MethodNode extract=method(renderer,"extractRenderState");
        check(calls(extract,"createRenderState")==1&&calls(extract,"extractRenderState")==1
                        &&calls(extract,"finalizeRenderState")==0,"native factory/extraction hooks retained without world-shadow scans");
        check(calls(draw,"restore")==2,"normal and exceptional exits restore every captured entity");
        check(calls(draw,"pictureInPicture")==1,"native compositor receives one owned PIP group");
        MethodNode submit=method(renderer,"submit");
        check(calls(submit,"submit")==1&&calls(submit,"iterator")==0,"indexed native group shares one submit collector");
        check(!submit.tryCatchBlocks.isEmpty(),"submission restores drawing flag on renderer failure");
        ClassNode picture=read(PaperDollPicture.Renderer.class);
        MethodNode render=method(picture,"renderToTexture");
        check(calls(render,"setupFor")==1&&calls(render,"submit")==1,"native PIP configures UI lightmap and real dispatcher submission");
        boolean captured=false,increment=false;
        for(AbstractInsnNode instruction:draw.instructions) {
            if(instruction instanceof MethodInsnNode m&&m.name.equals("capture"))captured=true;
            if(captured&&instruction instanceof org.objectweb.asm.tree.IincInsnNode)increment=true;
            if(instruction instanceof MethodInsnNode m&&m.name.equals("pose"))break;
        }
        check(increment,"current snapshot enters restoration range before pose/extraction can throw");
    }

    private static CountingRenderer renderer() throws Exception {
        Class<?> unsafeType = Class.forName("sun.misc.Unsafe");
        Field field = unsafeType.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (CountingRenderer) unsafeType.getMethod("allocateInstance", Class.class)
                .invoke(field.get(null), CountingRenderer.class);
    }

    private static final class TaggedPlayerState extends AvatarRenderState {
        private Object cosmeticData;
        private int revision;
    }

    private static final class CountingRenderer extends EntityRenderer<Entity, EntityRenderState> {
        private int created, updated, shadows;
        private float age, delta;
        private boolean player;
        private ItemStack chest;
        private IllegalStateException failure;

        private CountingRenderer() { super(null); }

        @Override public EntityRenderState createRenderState() {
            created++;
            return player ? new TaggedPlayerState() : new EntityRenderState();
        }

        @Override public void extractRenderState(Entity entity, EntityRenderState state, float tickDelta) {
            updated++;
            delta = tickDelta;
            if (failure != null) throw failure;
            state.ageInTicks = age;
            state.lightCoords = 0;
            state.outlineColor = 0xFFFFFF;
            state.nameTag = Component.literal("world label");
            state.leashStates = new ArrayList<>();
            state.passengerOffset = new Vec3(1, 2, 3);
            state.shadowPieces.add(null);
            if (state instanceof TaggedPlayerState tagged) {
                tagged.skin = new net.minecraft.world.entity.player.PlayerSkin(null,null,null,net.minecraft.world.entity.player.PlayerModelType.WIDE,false);
                tagged.showHat = tagged.showCape = tagged.showJacket = true;
                tagged.cosmeticData = this;
                tagged.revision = updated;
                tagged.chestEquipment = chest;
                tagged.isFallFlying = tagged.isPassenger = tagged.isCrouching = tagged.isAutoSpinAttack = true;
                tagged.elytraRotX = 0.7F; tagged.elytraRotY = 0.4F; tagged.elytraRotZ = 0.2F;
                tagged.capeFlap = 1; tagged.capeLean = 2; tagged.capeLean2 = 3;
                tagged.shouldApplyFlyingYRot = true; tagged.flyingYRot = 0.8F;
            }
        }

        @Override protected void finalizeRenderState(Entity entity, EntityRenderState state) { shadows++; }
    }

    private static ClassNode read(Class<?> type) throws Exception {
        ClassNode node = new ClassNode();
        try (InputStream input = type.getResourceAsStream("/" + type.getName().replace('.','/') + ".class")) {
            if (input == null) throw new AssertionError("Missing bytecode: " + type.getName());
            new ClassReader(input).accept(node, 0);
        }
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(value -> value.name.equals(name)).findFirst().orElseThrow();
    }

    private static int calls(MethodNode method, String name) {
        int count = 0;
        for (AbstractInsnNode instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call && call.name.equals(name)) count++;
        }
        return count;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
