package vorga.phazeclient.implement.features.modules.world;

import net.minecraft.server.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.core.SectionPos;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.*;
import vorga.phazeclient.api.feature.module.setting.implement.SelectSetting;
import vorga.phazeclient.api.feature.module.setting.implement.ValueSetting;
import vorga.phazeclient.base.util.animation.Interpolation;
import vorga.phazeclient.base.util.animation.Interpolations;
import vorga.phazeclient.base.util.shader.ChunkAnimatorShaderPatcher;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ChunkAnimatorChecks {
    private static final String SUBJECT = "vorga/phazeclient/implement/features/modules/world/ChunkAnimator";
    private static final String MIXIN = "vorga/phazeclient/mixins/sodium/DefaultChunkRendererChunkAnimatorMixin";
    private static final String CHECKS = "vorga/phazeclient/implement/features/modules/world/ChunkAnimatorChecks";
    private static final long START = 1_000_000L;
    private static long now = START;
    private static int checks;

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        Harness harness = new Harness();
        timing(harness);
        removedFadeAndShaderScale(harness);
        directions(harness);
        columnOffsets(harness);
        lateSections(harness);
        firstDrawableFrame(harness);
        shaderFallback(harness);
        vanillaScale(harness);
        nativeVanillaPayload(harness);
        disabledAndNonSpatial(harness);
        System.out.println("Chunk animation CPU geometry assertions completed: " + checks);
        integrationContract();
        sodiumPayload(harness);
        nonSpatialPayload(harness);
        System.out.println("Chunk animation checks passed: " + checks);
    }

    private static void removedFadeAndShaderScale(Harness harness) throws Exception {
        String nativeVertex="#version 330 core\n#include <sodium:globals.glsl>\nuniform isamplerBuffer u_SectionTimeInfo;\nuint u_RegionID;\nvoid main(){ _vert_init(); }\n";
        String nativeFragment="#version 330 core\nuniform sampler2D u_BlockTex;\nvec4 calculateFinalColor(vec4 color){return color;}\nvoid main(){fragColor = calculateFinalColor(color);}\n";
        vorga.phazeclient.base.util.shader.SodiumChunkAnimShaderPatcher.inspect(nativeVertex,nativeFragment);
        String nativePatched=vorga.phazeclient.base.util.shader.SodiumChunkAnimShaderPatcher.patchVertex(nativeVertex);
        check(nativePatched.contains("phazeAnimMode == 3 && phazeAnim > 0.0")
                && nativePatched.contains("mix(vec3(8.0), _vert_position, 1.0 - phazeAnim)"),"native Sodium consumes inverse Scale payload around section centre");
        check(nativePatched.contains("phazeAnimMode == 2 ? 1.0 - phazeAnim : 1.0"),"native Scale never inherits legacy fade attenuation");
        String nativeIris="#version 330 core\nuint iris_RegionID;\nuint _draw_id;\nvec3 _vert_position;\nfloat mc_chunkFade;\nvoid main(){ _vert_init(); mc_chunkFade = 1.0; }\n";
        String nativeIrisPatched=vorga.phazeclient.base.util.shader.IrisChunkAnimShaderPatcher.patch(nativeIris);
        check(nativeIrisPatched.contains("u_PhazeChunkAnimParams.w == 3.0")
                && nativeIrisPatched.contains("mix(vec3(8.0), _vert_position, 1.0 - phazeAnim)"),"native Iris consumes the same inverse Scale payload");
        check(nativeIrisPatched.contains("u_PhazeChunkAnimParams.w == 2.0")
                && !nativeIrisPatched.contains("u_PhazeChunkAnimParams.w >= 2.0"),"native Iris fade is excluded from Scale");
        check(vorga.phazeclient.base.util.shader.IrisChunkAnimShaderPatcher.patch(nativeIrisPatched).equals(nativeIrisPatched),"native Iris patch is idempotent");

        harness.enabled(true);
        check(!harness.type.getList().contains("Fade"), "Fade is absent from the selectable mode list");
        harness.type.setSelected("Fade");
        check(harness.type.isSelected("Bottom"), "legacy persisted Fade mode normalizes to Bottom");

        harness.type.setSelected("Scale");
        check((int) harness.typeClass.getMethod("getAnimationModeIndex").invoke(harness.subject) == 2,
                "Scale uses the active scale shader branch");
        harness.type.setSelected("Bottom");
        check((int) harness.typeClass.getMethod("getAnimationModeIndex").invoke(harness.subject) == 1,
                "spatial modes retain the offset shader branch");

        String shaderVariant = "#version 330 core\n"
                + "uint _draw_id;\n"
                + "void main() {\n"
                + "    vec3 translation = vec3(0.0);\n"
                + "    vec3 position = _vert_position + translation;\n"
                + "}\n";
        String patched = ChunkAnimatorShaderPatcher.patch(shaderVariant);
        check(patched.contains("u_PhazeChunkAnimMode == 2")
                        && patched.contains("mix(phazeChunkCenter, position, phazeValue)"),
                "Scale shader branch is injected even when shader variants omit Sodium fade/time declarations");
        check(!patched.contains("v_PhazeChunkAnimFade"), "World Animator vertex patch has no Fade path");

        String irisShader = "#version 330 core\n"
                + "uint _draw_id;\n"
                + "vec3 _vert_position;\n"
                + "void main() {\n"
                + "    _vert_init();\n"
                + "    vec3 position = _vert_position + u_RegionOffset;\n"
                + "}\n";
        String irisPatched = ChunkAnimatorShaderPatcher.patch(irisShader);
        check(irisPatched.contains("_vert_position = mix(vec3(8.0), _vert_position, phazeValue)")
                        && irisPatched.indexOf("u_PhazeSectionValue[int(_draw_id) & 255]")
                        < irisPatched.indexOf("vec3 position = _vert_position"),
                "Iris terrain patch animates decoded local coordinates before shader-pack world transforms");

        String regionShader = "#version 330 core\n"
                + "void main() {\n"
                + "    vec3 translation = vec3(0.0);\n"
                + "    vec3 position = _vert_position + translation;\n"
                + "}\n";
        String regionPatched = ChunkAnimatorShaderPatcher.patch(regionShader);
        check(regionPatched.contains("u_PhazeRegionValue")
                        && regionPatched.contains("mix(phazeChunkCenter, position, u_PhazeRegionValue)"),
                "Iris vertex sources without Sodium draw IDs receive the region Scale fallback");

        String regionInitShader = "#version 330 core\n"
                + "vec3 _vert_position;\n"
                + "void main() { _vert_init(); }\n";
        String regionInitPatched = ChunkAnimatorShaderPatcher.patch(regionInitShader);
        check(regionInitPatched.contains("u_PhazeRegionValue")
                        && regionInitPatched.contains("_vert_position = mix(vec3(8.0), _vert_position, phazeValue)"),
                "Iris terrain fallback applies Scale at the shared vertex initialization point");
    }

    private static void integrationContract() throws Exception {
        ClassNode subject = read(SUBJECT);
        check(subject.methods.stream().noneMatch(method -> method.name.equals("writeRegionSectionFadeValues")
                        || method.name.equals("isFadeMode")),
                "removed Fade mode has no remaining animation methods");
        check(subject.fields.stream().noneMatch(field -> field.name.equals("playerYAtRegister")),
                "Distance has no player-altitude reference");
        for (String name : new String[]{"getYOffset", "writeRegionSectionYOffsets", "getRegionMagnitude"}) {
            boolean sharedTiming = false;
            for (AbstractInsnNode instruction : method(subject, name).instructions) {
                if (instruction instanceof MethodInsnNode call) {
                    sharedTiming |= call.owner.equals(SUBJECT) && call.name.equals("offsetMagnitude");
                    check(!call.owner.equals("net/minecraft/client/Minecraft"),
                            "offset calculation does not read the player's height: " + name);
                }
            }
            check(sharedTiming, "all render paths use the same Duration/easing calculation: " + name);
        }
        check(hasCall(method(subject, "writeAnimationDirectionPerSection"), SUBJECT, "writeAnimationDirection"),
                "Sodium uses the same sign convention as vanilla and the Iris fallback");
        Set<String> chunkEvents = new java.util.HashSet<>();
        for (AbstractInsnNode instruction : method(subject, "<init>").instructions) {
            if (instruction instanceof FieldInsnNode field && field.owner.equals("net/fabricmc/fabric/api/client/event/lifecycle/v1/ClientChunkEvents")) {
                chunkEvents.add(field.name);
            }
        }
        check(chunkEvents.equals(Set.of("CHUNK_LOAD", "CHUNK_UNLOAD")), "column tracking remains wired to real load/unload events");
        String terrain;
        try (var resource = ChunkAnimatorChecks.class.getResourceAsStream("/assets/minecraft/shaders/core/terrain.vsh")) {
            check(resource != null, "native vanilla terrain override is shipped");
            terrain = new String(resource.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        check(terrain.contains("mix(vec3(8.0), Position, 1.0 - phazeSlideSteps / 256.0)")
                && terrain.contains("== 3"), "native vanilla Scale grows local section vertices around its centre");
        check(terrain.contains("== 1") && terrain.contains("PhazeChunkAnim.xyz * (phazeSlideSteps / 256.0)"),
                "native vanilla slide applies global direction only to mode1");
        check(terrain.contains("ChunkVisibility - phazeSlideSteps * 2.0") && terrain.contains("phazeVisibility"),
                "animation payload preserves the independent vanilla visibility channel");
        MethodNode vanilla = method(read("vorga/phazeclient/mixins/WorldRendererChunkAnimatorMixin"),"phaze$chunkAnimatorSlide");
        check(hasCall(vanilla,SUBJECT,"packVanillaVisibility"),"vanilla native visibility payload uses the shared column clock");
        List<AnnotationNode> annotations = new java.util.ArrayList<>();
        if(vanilla.visibleAnnotations!=null)annotations.addAll(vanilla.visibleAnnotations);
        if(vanilla.invisibleAnnotations!=null)annotations.addAll(vanilla.invisibleAnnotations);
        check(annotations.stream().anyMatch(annotation->annotation.desc.contains("WrapOperation")&&annotation.values.toString().contains("extractSectionDrawGroups")),"vanilla animation targets native extracted section groups");
        MethodNode upload=method(read(MIXIN),"phaze$updateSectionAnimation");
        check(hasCall(upload,SUBJECT,"writeRegionSectionAnimation"),"Sodium prepare uploads native section scalar rows");
        check(hasCall(upload,"vorga/phazeclient/implement/chunkanimator/SodiumSectionAnimBuffer","setRow"),"native drawable row is sent to the texture buffer");
        check(hasCall(upload,"vorga/phazeclient/implement/chunkanimator/SodiumSectionAnimBuffer","flush"),"native row updates are flushed");
        check(hasCall(method(subject,"writeRegionSectionAnimation"),SUBJECT,"writeRegionSectionYOffsets"),"native slide rows consume shared Duration/easing");
        check(hasCall(method(subject,"writeRegionSectionAnimation"),SUBJECT,"writeRegionSectionScaleValues"),"native Scale rows consume shared section progress");
        check(read("vorga/phazeclient/mixins/GameRendererMixin").methods.stream().anyMatch(method->hasCall(method,SUBJECT,"beginFrame")),"render frames refresh the shared native direction");
        check(read("vorga/phazeclient/mixins/GlobalSettingsUniformWorldColorMixin").methods.stream().anyMatch(method->hasCall(method,SUBJECT,"putGlobals")),"native global uniforms receive animation direction and mode");
    }

    private static void nativeVanillaPayload(Harness harness) throws Exception {
        var patched=field(harness.typeClass,"vanillaTerrainShaderPatched");
        var pack=harness.typeClass.getMethod("packVanillaVisibility",BlockPos.class,float.class);
        var origin=new BlockPos(0,64,0);
        for(String mode:new String[]{"Bottom","Top","Side","Scale"}) {
            harness.configure(mode);harness.freshColumn(new Region(0,64,0),0,0);
            patched.setBoolean(harness.subject,true);
            for(int elapsed:new int[]{0,150,300,599,600}) {
                now=START+elapsed;
                float expected=mode.equals("Scale")?1-elapsed/600f:8*(1-elapsed/600f);
                for(float visibility:new float[]{0,.25f,1}) {
                    float encoded=(float)pack.invoke(harness.subject,origin,visibility);
                    float steps=(float)Math.floor(encoded*.5f);
                    near(steps/256f,Math.round(expected*256)/256f,"vanilla payload carries quantized shared slide/Scale progress");
                    near(encoded-steps*2,visibility,"vanilla visibility stays independent of animation");
                }
            }
            patched.setBoolean(harness.subject,false);
            near((float)pack.invoke(harness.subject,origin,.25f),.25f,"replacement terrain shader retains untouched visibility");
            patched.setBoolean(harness.subject,true);harness.enabled(false);
            near((float)pack.invoke(harness.subject,origin,.25f),.25f,"disabled vanilla payload preserves original visibility");
            near((float)pack.invoke(harness.subject,null,.25f),.25f,"missing native section is safe");
        }
    }

    private static void timing(Harness harness) throws Exception {
        for (String name : Interpolations.getAllNames()) {
            Interpolation curve = Interpolations.getByName(name);
            for (int distance : new int[]{8, 64, 256}) {
                for (long duration : new long[]{100, 600, 1200, 5000}) {
                    near(harness.magnitude(distance, 0, duration, curve), distance, name + " starts at exactly Distance");
                    near(harness.magnitude(distance, -1, duration, curve), distance, "clock correction retains the entry position");
                    for (long elapsed : new long[]{1, duration / 4, duration / 2, duration - 1}) {
                        float magnitude = harness.magnitude(distance, elapsed, duration, curve);
                        near(magnitude, (float) Math.max(0, distance * (1 - curve.interpolate((double) elapsed / duration))),
                                name + " uses elapsed/Duration, not frame count");
                        check(Float.isFinite(magnitude) && magnitude >= 0, "easing cannot flip the entry direction");
                    }
                    near(harness.magnitude(distance, duration, duration, curve), 0, "lands exactly at Duration");
                    near(harness.magnitude(distance, duration + 1, duration, curve), 0, "stays at its original position");
                }
            }
        }
        near(harness.magnitude(8, 0, 0, Interpolations.LINEAR), 8, "invalid duration has a safe initial frame");
        near(harness.magnitude(8, 1, 0, Interpolations.LINEAR), 0, "invalid duration is clamped to one millisecond");
    }

    private static void directions(Harness harness) throws Exception {
        for (String type : new String[]{"Bottom", "Top", "Side", "Scale"}) {
            harness.type.selected(type);
            for (String side : new String[]{"North", "South", "East", "West"}) {
                harness.side.selected(side);
                float[] expected = switch (type) {
                    case "Bottom" -> new float[]{0, -1, 0};
                    case "Top" -> new float[]{0, 1, 0};
                    case "Side" -> switch (side) {
                        case "North" -> new float[]{0, 0, -1};
                        case "South" -> new float[]{0, 0, 1};
                        case "East" -> new float[]{1, 0, 0};
                        default -> new float[]{-1, 0, 0};
                    };
                    default -> new float[3];
                };
                check(Arrays.equals(harness.direction(false), expected), "vanilla/Iris direction: " + type + "/" + side);
                check(Arrays.equals(harness.direction(true), expected), "Sodium direction: " + type + "/" + side);
            }
        }
    }

    private static void columnOffsets(Harness harness) throws Exception {
        int[] slots = {slot(2, 0, 5), slot(2, 1, 5), slot(2, 2, 5), slot(2, 3, 5)};
        for (String type : new String[]{"Bottom", "Top"}) {
            for (Region region : new Region[]{new Region(0, -64, 0), new Region(-128, 64, 256), new Region(0, 256, 0)}) {
                harness.configure(type);
                long key = harness.freshColumn(region, 2, 5);
                float[] out = new float[256];
                Arrays.fill(out, 999);
                check(harness.offsets(region, slots, out), "freshly loaded column begins animating");
                float sign = type.equals("Bottom") ? -1 : 1;
                for (int y = 0; y < 4; y++) {
                    near(out[slots[y]], 8, "all section heights start at Distance=8");
                    float home = region.originY + y * 16;
                    near(home + out[slots[y]] * sign, home + sign * 8, type + " starts relative to the section, not the player");
                }
                check(harness.columns.size() == 1 && harness.columns.get(key) == START,
                        "all four section slots share one column timestamp");
                check(!harness.pending.contains(key), "first drawable section consumes CHUNK_LOAD exactly once");
                near(out[slot(3, 0, 5)], 0, "reused output clears sections that are not drawable");

                now = START + 150;
                Region higher = new Region(region.originX, region.originY + 64, region.originZ);
                check(harness.offsets(higher, slots, out), "another vertical region joins the same column clock");
                for (int index : slots) near(out[index], 6, "all Y strata share quarter-duration progress");
                near(harness.vanilla(new BlockPos((region.originX >> 4) * 16 + 32, higher.originY,
                        (region.originZ >> 4) * 16 + 80)), 6, "vanilla uses the same column timing as Sodium");
                check(harness.columns.get(key) == START, "later sections cannot restart the timer");

                now = START + 600;
                check(!harness.offsets(region, slots, out), "Sodium finishes at the configured Duration");
                for (float value : out) near(value, 0, "finished region uploads zero offset");
                near(harness.vanilla(new BlockPos(region.originX + 32, region.originY, region.originZ + 80)),
                        0, "vanilla finishes at the same Duration");

                now = START + 10_000;
                harness.columns.clear();
                check(!harness.offsets(region, slots, out) && harness.columns.isEmpty(),
                        "frustum return after eviction cannot register or replay an animation");
                near(harness.vanilla(new BlockPos(region.originX + 32, region.originY, region.originZ + 80)),
                        0, "vanilla frustum return cannot replay an animation either");
                harness.pending.add(key);
                check(harness.offsets(region, slots, out), "a genuine new CHUNK_LOAD can animate the same coordinates again");
                for (int index : slots) near(out[index], 8, "fresh reload starts at full Distance again");
            }
        }
    }

    private static void lateSections(Harness harness) throws Exception {
        harness.configure("Bottom");
        Region region = new Region(-128, -64, -128);
        long key = harness.freshColumn(region, 7, 7);
        float[] out = new float[256];
        check(harness.offsets(region, new int[]{slot(7, 0, 7)}, out), "first section starts its column");
        now = START + 300;
        check(harness.offsets(region, new int[]{slot(7, 3, 7)}, out), "late section joins an in-flight column");
        near(out[slot(7, 3, 7)], 4, "late upload joins halfway, not eight blocks from its home position");
        check(harness.columns.get(key) == START, "late upload retains the original start time");
        now = START + 600;
        check(!harness.offsets(region, new int[]{slot(7, 0, 7), slot(7, 3, 7)}, out), "both early and late sections land together");
    }

    private static void firstDrawableFrame(Harness harness) throws Exception {
        harness.configure("Bottom");
        Region region = new Region(0, -64, 0);
        int[] slots = {
                slot(1, 0, 1), slot(1, 3, 1),
                slot(2, 0, 1), slot(2, 3, 1),
                slot(3, 0, 1), slot(3, 3, 1)
        };
        long first = harness.freshColumn(region, 1, 1);
        long second = harness.freshColumn(region, 2, 1);
        long third = harness.freshColumn(region, 3, 1);
        float[] out = new float[256];

        check(harness.offsets(region, slots, out), "fresh visible columns start on the first drawable frame");
        near(out[slots[0]], 8, "first column starts at Distance");
        near(out[slots[1]], 8, "all vertical sections of the first column start together");
        near(out[slots[2]], 8, "second fresh visible column starts without a global delay");
        near(out[slots[4]], 8, "third fresh visible column starts in the same rendered frame");
        check(harness.columns.containsKey(first) && harness.columns.containsKey(second)
                        && harness.columns.containsKey(third),
                "each visible fresh column gets a first-render timestamp");
        check(harness.columns.get(first) == START && harness.columns.get(second) == START
                        && harness.columns.get(third) == START,
                "animation clocks use first visibility, not load queue order");
        check(!harness.pending.contains(first) && !harness.pending.contains(second) && !harness.pending.contains(third),
                "visible load markers are consumed on the first drawable frame");

        now = START + 300;
        check(harness.offsets(region, slots, out), "active column continues through its configured transition");
        near(out[slots[0]], 4, "active column follows the normal elapsed-time curve");
        near(out[slots[2]], 4, "all visible columns advance from their own first-render time");

        now = START + 600;
        check(!harness.offsets(region, slots, out), "all visible columns finish together at Duration");
        near(out[slots[0]], 0, "finished column returns to its home position");
        near(out[slots[2]], 0, "second visible column returns home with the first");
        near(out[slots[3]], 0, "vertical sections of the second column settle together");
        near(out[slots[4]], 0, "third visible column returns home with the first two");
        check(harness.columns.get(first) == START && harness.columns.get(second) == START
                        && harness.columns.get(third) == START,
                "rendered column timestamps do not serialize or reset one another");

        now = START + 1_200;
        check(!harness.offsets(region, slots, out), "settled columns do not replay on later draws");
        near(out[slots[2]], 0, "second column remains settled");
        near(out[slots[4]], 0, "third column remains settled");

        harness.configure("Scale");
        long scaleFirst = harness.freshColumn(region, 1, 1);
        long scaleSecond = harness.freshColumn(region, 2, 1);
        float[] scaleValues = new float[256];
        check(harness.scales(region, slots, scaleValues), "Scale starts all fresh visible shader columns");
        near(scaleValues[slots[0]], 0, "Scale starts from a collapsed section");
        near(scaleValues[slots[1]], 0, "Scale keeps vertical sections on one shared clock");
        near(scaleValues[slots[2]], 0, "Scale starts the next visible column without a global delay");
        check(harness.columns.containsKey(scaleFirst) && harness.columns.containsKey(scaleSecond),
                "Scale timestamps every fresh visible column on its first drawn frame");
        now = START + 600;
        check(!harness.scales(region, slots, scaleValues), "Scale settles every visible column after Duration");
        near(scaleValues[slots[0]], 1, "Scale restores the first column");
        near(scaleValues[slots[2]], 1, "Scale restores the second column on the same clock");

        harness.configure("Bottom");
        Region adjacentRegion = new Region(128, -64, 0);
        int[] westSlot = {slot(7, 0, 1)};
        int[] eastSlot = {slot(0, 0, 1)};
        long west = harness.freshColumn(region, 7, 1);
        long east = harness.freshColumn(adjacentRegion, 0, 1);
        check(harness.offsets(region, westSlot, out), "first region claims its visible fresh column");
        check(harness.offsets(adjacentRegion, eastSlot, out), "adjacent visible region starts its fresh column immediately");
        check(harness.columns.containsKey(west) && harness.columns.containsKey(east),
                "render-region boundaries do not impose a global animation queue");
        now = START + 600;
        check(!harness.offsets(adjacentRegion, eastSlot, out), "adjacent region settles at its own start time");
        near(out[eastSlot[0]], 0, "adjacent region does not receive a delayed animation");
    }

    private static void shaderFallback(Harness harness) throws Exception {
        for (String type : new String[]{"Bottom", "Top"}) {
            for (int height : new int[]{-64, 64, 256}) {
                harness.configure(type);
                Region region = new Region(128, height, -128);
                int[] slots = {0};
                harness.freshColumn(region, 0, 0);
                near(harness.fallback(region, slots), 8, "Iris fallback starts at Distance");
                long key = SectionPos.asLong(8, height >> 4, -8);
                now = START + 300;
                near(harness.fallback(region, new int[]{0, 1, 2, 3}), 4, "new drawable sections do not restart a fallback region");
                check(harness.regions.get(key) == START, "fallback region retains its initial timestamp");
                now = START + 600;
                near(harness.fallback(region, slots), 0, "Iris fallback reaches home at Duration");
                now = START + 10_000;
                near(harness.fallback(region, slots), 0, "Iris fallback frustum return does not restart the region");
            }
        }

        harness.configure("Scale");
        Region scaleRegion = new Region(128, -64, -128);
        int[] scaleSlots = {0, 1, 2, 3};
        harness.freshColumn(scaleRegion, 0, 0);
        near(harness.regionScale(scaleRegion, scaleSlots), 0,
                "Iris region Scale starts when fresh geometry is first drawn");
        now = START + 300;
        near(harness.regionScale(scaleRegion, scaleSlots), 0.5F, "Iris region Scale advances linearly");
        now = START + 600;
        near(harness.regionScale(scaleRegion, scaleSlots), 1, "Iris region Scale reaches identity at Duration");
    }

    private static void sodiumPayload(Harness harness) throws Exception {
        Region region=new Region(0,-64,0);
        int[] slots={slot(1,0,2),slot(1,1,2),slot(1,2,2),slot(1,3,2)};
        for(String type:new String[]{"Bottom","Top","Side"}) {
            harness.configure(type); harness.freshColumn(region,1,2);
            harness.typeClass.getMethod("beginFrame").invoke(harness.subject);
            java.nio.ByteBuffer globals=java.nio.ByteBuffer.allocate(16).order(java.nio.ByteOrder.nativeOrder());
            harness.typeClass.getMethod("putGlobals",java.nio.ByteBuffer.class).invoke(harness.subject,globals);
            float[] direction=harness.direction(false);
            for(int axis=0;axis<3;axis++)near(globals.getFloat(axis*4),direction[axis],"native globals preserve entry direction");
            near(globals.getFloat(12),1,"slide uses native mode1");
            for(int elapsed:new int[]{0,150,300,599,600}) {
                now=START+elapsed;float[] row=new float[256];Arrays.fill(row,999);
                check(harness.pack(region,slots,row)==(elapsed<600),"actual native row bridge reports active payload only before Duration");
                for(int index=0;index<256;index++) {
                    boolean drawable=index>=slots[0]&&index<=slots[3];
                    near(row[index],drawable?8*(1-elapsed/600f):0,"native texel stores shared magnitude once, empty texels are zero");
                    for(int axis=0;axis<3;axis++)near(row[index]*direction[axis],drawable?8*(1-elapsed/600f)*direction[axis]:0,"native magnitude times direction matches section translation");
                }
            }
            harness.enabled(false);float[] row=new float[256];Arrays.fill(row,999);
            check(!harness.pack(region,slots,row),"disabled native bridge has no active payload");
            for(float value:row)near(value,0,"disabled native row clears reused values");
        }
    }

    private static void disabledAndNonSpatial(Harness harness) throws Exception {
        Region region = new Region(0, 64, 0);
        int[] slots = {0, 1, 2, 3};
        for (String type : new String[]{"Scale"}) {
            harness.configure(type);
            harness.freshColumn(region, 0, 0);
            float[] offsets = new float[256];
            check(!harness.offsets(region, slots, offsets), "non-spatial modes do not translate sections");
            near(harness.vanilla(new BlockPos(0, 64, 0)), 0, "non-spatial modes retain vanilla position");
        }
        harness.configure("Bottom");
        harness.freshColumn(region, 0, 0);
        harness.enabled(false);
        float[] out = new float[256];
        Arrays.fill(out, 999);
        check(!harness.offsets(region, slots, out), "disabled animator cannot move chunks");
        for (float value : out) near(value, 0, "disabled output clears old offsets");
        near(harness.vanilla(new BlockPos(0, 64, 0)), 0, "disabled vanilla path leaves the chunk at home");
        harness.reset.invoke(harness.subject);
        check(harness.columns.isEmpty() && harness.regions.isEmpty() && harness.pending.isEmpty(),
                "world reset clears all animation trackers");
    }

    private static void nonSpatialPayload(Harness harness) throws Exception {
        Region region=new Region(0,64,0);int[] slots={0,1,2,3};
        harness.configure("Scale");harness.freshColumn(region,0,0);
        check((int)harness.typeClass.getMethod("nativeAnimationModeIndex").invoke(harness.subject)==3,"native mode3 selects geometric Scale without legacy fade");
        for(int elapsed:new int[]{0,150,300,599,600}) {
            now=START+elapsed;float[] row=new float[256];Arrays.fill(row,999);
            check(harness.pack(region,slots,row)==(elapsed<600),"native Scale uses shared linear duration");
            for(int i=0;i<256;i++)near(row[i],i<4?1-elapsed/600f:0,"native inverse progress is zero for settled or absent sections");
        }
        harness.configure("Scale");harness.freshColumn(region,0,0);float[] row=new float[256];
        harness.pack(region,new int[]{0},row);now=START+300;harness.pack(region,new int[]{3},row);
        near(row[3],.5f,"late native Scale sections join the original column clock");
        harness.enabled(false);Arrays.fill(row,999);check(!harness.pack(region,slots,row),"disabled Scale row is inactive");
        for(float value:row)near(value,0,"disabled Scale row restores identity");
        java.nio.ByteBuffer globals=java.nio.ByteBuffer.allocate(16);harness.typeClass.getMethod("putGlobals",java.nio.ByteBuffer.class).invoke(harness.subject,globals);
        for(int i=0;i<4;i++)near(globals.getFloat(i*4),0,"disabled native global payload is zero");
    }

    private static void vanillaScale(Harness harness) throws Exception {
        harness.configure("Scale");
        Region nativeRegion = new Region(0, 0, 0);
        harness.freshColumn(nativeRegion, 0, 0);
        for (int elapsed : new int[]{0,150,300,599,600}) {
            now = START + elapsed;
            float actual = (float)harness.typeClass.getMethod("getScaleProgress", BlockPos.class).invoke(harness.subject, new BlockPos(0,0,0));
            near(actual, elapsed/600f, "native vanilla Scale shares the column clock");
            float[] row = new float[256];
            harness.scales(nativeRegion, new int[]{0}, row);
            near(row[0], actual, "native vanilla and Sodium Scale progress agree");
        }
        Region region = new Region(-128, -64, 256);
        int[] slots = {slot(2, 0, 5), slot(2, 1, 5), slot(2, 2, 5), slot(2, 3, 5)};
        BlockPos origin = new BlockPos(region.originX + 32, region.originY, region.originZ + 80);
        for (boolean vanillaFirst : new boolean[]{true, false}) {
            harness.configure("Scale");
            harness.easing.selected("Bounce");
            long key = harness.freshColumn(region, 2, 5);
            float[] payload = new float[256];
            if (vanillaFirst) near(harness.scale(origin), 0, "vanilla starts a fresh Scale column at zero");
            check(harness.scales(region, slots, payload), "per-section writer joins the same fresh Scale column");
            near(harness.scale(origin), 0, "renderer order does not change the first Scale frame");
            for (int elapsed : new int[]{150, 300, 599, 600}) {
                now = START + elapsed;
                harness.scales(region, slots, payload);
                for (int index : slots) {
                    float expected = elapsed / 600F;
                    near(payload[index], expected, "per-section writer keeps the source linear Scale ramp");
                    near(harness.scale(origin.atY(region.originY + (index & 3) * 16)), expected,
                            "single-section and region Scale preserve all section heights on one clock");
                }
                check(harness.columns.get(key) == START, "Scale sections cannot restart the column timer");
            }
            now = START + 10_000;
            harness.columns.clear();
            near(harness.scale(origin), 1, "frustum return after eviction never replays Scale");
            harness.enabled(false);
            near(harness.scale(origin), 1, "disabled vanilla Scale is identity");
            harness.enabled(true);
            harness.type.selected("Bottom");
            near(harness.scale(origin), 1, "spatial modes cannot accidentally shrink vanilla sections");
        }
    }

    public static long currentTimeMillis() { return now; }

    public record Region(int originX, int originY, int originZ) {
        public int getOriginX() { return originX; }
        public int getOriginY() { return originY; }
        public int getOriginZ() { return originZ; }
    }

    private static final class Harness {
        final Class<?> typeClass;
        final Object subject;
        final SelectSetting type, side, easing;
        final ValueSetting distance, duration;
        final Map<Long, Long> columns, regions;
        final Set<Long> pending;
        final Method reset, magnitude, direction, sectionDirection, offsets, vanilla, scale, fallback, regionScale;
        final OfflineClasses loader;

        @SuppressWarnings("unchecked")
        Harness() throws Exception {
            loader = new OfflineClasses();
            ClassNode node = read(SUBJECT);
            check(node.methods.stream().noneMatch(method -> method.name.equals("isEnabled")), "offline eligibility does not overwrite animator logic");
            MethodNode eligibility = new MethodNode(Opcodes.ACC_PUBLIC, "isEnabled", "()Z", null, null);
            eligibility.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
            eligibility.instructions.add(new FieldInsnNode(Opcodes.GETFIELD, "vorga/phazeclient/api/feature/module/Module", "state", "Z"));
            eligibility.instructions.add(new InsnNode(Opcodes.IRETURN));
            node.methods.add(eligibility);
            MethodNode constructor = method(node, "<init>");
            boolean registration = false;
            int removedRegistrations = 0;
            for (AbstractInsnNode instruction = constructor.instructions.getFirst(); instruction != null;) {
                AbstractInsnNode next = instruction.getNext();
                if (instruction instanceof FieldInsnNode field
                        && field.owner.equals("net/fabricmc/fabric/api/client/event/lifecycle/v1/ClientChunkEvents")) registration = true;
                if (registration) {
                    if (instruction instanceof MethodInsnNode call && call.name.equals("register")) {
                        registration = false;
                        removedRegistrations++;
                    }
                    constructor.instructions.remove(instruction);
                }
                instruction = next;
            }
            check(removedRegistrations == 2 && !registration, "offline fixture isolates only the two Fabric event registrations");
            for (MethodNode method : node.methods) {
                for (AbstractInsnNode instruction : method.instructions) {
                    if (instruction instanceof MethodInsnNode call && call.owner.equals("java/lang/System")
                            && call.name.equals("currentTimeMillis")) call.owner = CHECKS;
                }
            }
            typeClass = loader.define(node);
            subject = typeClass.getMethod("getInstance").invoke(null);
            type = (SelectSetting) typeClass.getField("animationType").get(subject);
            side = (SelectSetting) typeClass.getField("directionSide").get(subject);
            easing = (SelectSetting) typeClass.getField("easing").get(subject);
            distance = (ValueSetting) typeClass.getField("distance").get(subject);
            duration = (ValueSetting) typeClass.getField("duration").get(subject);
            columns = (Map<Long, Long>) field(typeClass, "firstSeenMs").get(subject);
            regions = (Map<Long, Long>) field(typeClass, "regionFirstSeenMs").get(subject);
            pending = (Set<Long>) field(typeClass, "pendingAnimationKeys").get(subject);
            reset = typeClass.getMethod("resetTracker");
            magnitude = accessibleMethod(typeClass, "offsetMagnitude", int.class, long.class, long.class, Interpolation.class);
            direction = typeClass.getMethod("writeAnimationDirection", float[].class);
            sectionDirection = typeClass.getMethod("writeAnimationDirectionPerSection", float[].class);
            offsets = typeClass.getMethod("writeRegionSectionYOffsets", int.class, int.class, int.class, int[].class, int.class, float[].class);
            vanilla = typeClass.getMethod("getYOffset", BlockPos.class);
            scale = typeClass.getMethod("writeRegionSectionScaleValues", int.class, int.class, int.class,
                    int[].class, int.class, float[].class);
            fallback = typeClass.getMethod("getRegionMagnitude", int.class, int.class, int.class, int[].class, int.class);
            regionScale = typeClass.getMethod("getRegionScaleProgress", int.class, int.class, int.class,
                    int[].class, int.class);
        }



        void configure(String animation) throws Exception {
            reset.invoke(subject);
            enabled(true);
            type.selected(animation);
            easing.selected("Linear");
            distance.setValue(8);
            duration.setValue(600);
            now = START;
        }

        void enabled(boolean enabled) throws Exception { typeClass.getField("state").setBoolean(subject, enabled); }

        long freshColumn(Region region, int x, int z) {
            long key = ChunkPos.pack((region.originX >> 4) + x, (region.originZ >> 4) + z);
            pending.add(key);
            return key;
        }

        float magnitude(int distance, long elapsed, long duration, Interpolation curve) throws Exception {
            return (float) magnitude.invoke(null, distance, elapsed, duration, curve);
        }

        float[] direction(boolean perSection) throws Exception {
            float[] out = {99, 99, 99};
            (perSection ? sectionDirection : direction).invoke(subject, (Object) out);
            return out;
        }

        boolean offsets(Region region, int[] slots, float[] out) throws Exception {
            return (boolean) offsets.invoke(subject, region.originX, region.originY, region.originZ, slots, slots.length, out);
        }

        float vanilla(BlockPos position) throws Exception { return (float) vanilla.invoke(subject, position); }
        float scale(BlockPos position) throws Exception {
            float[] values = new float[256];
            scales(new Region(position.getX(), position.getY(), position.getZ()), new int[]{0}, values);
            return values[0];
        }

        boolean scales(Region region, int[] slots, float[] values) throws Exception {
            return (boolean) scale.invoke(subject, region.originX, region.originY, region.originZ, slots, slots.length, values);
        }

        float fallback(Region region, int[] slots) throws Exception {
            return (float) fallback.invoke(subject, region.originX, region.originY, region.originZ, slots, slots.length);
        }

        float regionScale(Region region, int[] slots) throws Exception {
            return (float) regionScale.invoke(subject, region.originX, region.originY, region.originZ, slots, slots.length);
        }

        boolean pack(Region region,int[] slots,float[] row) throws Exception {
            return (boolean)typeClass.getMethod("writeRegionSectionAnimation",int.class,int.class,int[].class,int.class,float[].class)
                    .invoke(subject,region.originX,region.originZ,slots,slots.length,row);
        }
    }


    private static final class OfflineClasses extends ClassLoader {
        OfflineClasses() { super(ChunkAnimatorChecks.class.getClassLoader()); }

        Class<?> define(ClassNode node) {
            ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            byte[] bytes = writer.toByteArray();
            return defineClass(node.name.replace('/', '.'), bytes, 0, bytes.length);
        }
    }

    private static int slot(int x, int y, int z) { return (x << 5) | (z << 2) | y; }

    private static ClassNode read(String name) throws Exception {
        try (InputStream input = ChunkAnimatorChecks.class.getClassLoader().getResourceAsStream(name + ".class")) {
            if (input == null) throw new AssertionError("Missing class " + name);
            ClassNode node = new ClassNode();
            new ClassReader(input).accept(node, ClassReader.SKIP_DEBUG);
            return node;
        }
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(method -> method.name.equals(name)).findFirst().orElseThrow();
    }

    private static boolean hasCall(MethodNode method, String owner, String name) {
        for (AbstractInsnNode instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)) return true;
        }
        return false;
    }

    private static Method accessibleMethod(Class<?> type, String name, Class<?>... arguments) throws Exception {
        Method method = type.getDeclaredMethod(name, arguments);
        method.setAccessible(true);
        return method;
    }

    private static Field field(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static void near(float actual, float expected, String message) {
        check(Math.abs(actual - expected) <= 0.0001F, message + ": " + actual + " != " + expected);
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
