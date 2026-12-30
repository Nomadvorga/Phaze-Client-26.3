package vorga.phazeclient.implement.cosmetics;

import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.Difficulty;
import vorga.phazeclient.implement.menu.MenuScreen;
import vorga.phazeclient.implement.features.modules.client.Theme;
import java.util.*;

public final class CosmeticsCrowdClientTest implements FabricClientGameTest {
    private final List<RemotePlayer> players = new ArrayList<>();
    private long frames, start, previous;
    private double phase;
    private final long[] times = new long[100000];
    private final boolean varied = Boolean.getBoolean("phaze.cosmetics.varied");
    private final int rounds = Math.clamp(Integer.getInteger("phaze.cosmetics.rounds", 1), 1, 5);
    private final Map<CosmeticsState.CosmeticType, List<String>> variants = new EnumMap<>(CosmeticsState.CosmeticType.class);

    @Override public void runTest(ClientGameTestContext context) {
        if (!Boolean.getBoolean("phaze.cosmetics.performance")) return;
        context.waitFor(client -> client.gui.overlay() == null);
        context.getInput().resizeWindow(1280, 720);
        context.runOnClient(client -> {
            client.options.enableVsync().set(false);
            client.options.framerateLimit().set(260);
            client.options.inactivityFpsLimit().set(net.minecraft.client.InactivityFpsLimit.MINIMIZED);
            client.options.pauseOnLostFocus = false;
            client.options.renderDistance().set(3);
            client.options.fov().set(70);
            if(!client.gui.hud.isHidden())client.gui.hud.toggle();
            LevelRenderEvents.END_MAIN.register(render -> {
                long now = System.nanoTime();
                if (previous != 0 && frames < times.length) times[(int)frames++] = now - previous;
                previous = now;
            });
            ClientTickEvents.END_CLIENT_TICK.register(mc -> {
                phase += .18;
                for (int i = 0; i < players.size(); i++) players.get(i).setPos(position(i));
            });
        });
        try (var world = context.worldBuilder().adjustSettings(creator -> {
            creator.setName("Cosmetic benchmark");
            creator.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
            creator.setDifficulty(Difficulty.PEACEFUL);
        }).create()) {
            world.getConnection().waitForChunksRender();
            context.runOnClient(client -> {
                client.gui.setScreen(null);
                client.player.getAbilities().flying = true;
                client.player.setPos(0, 240, 0);
                client.player.setDeltaMovement(0, 0, 0);
                client.player.setYRot(0);
                client.player.setXRot(0);
                CosmeticsState.getInstance().refreshCatalog();
                for (var type : CosmeticsState.CosmeticType.values()) {
                    variants.put(type, CosmeticsCatalog.entries().stream().filter(entry -> entry.type() == type)
                            .map(CosmeticsCatalog.Definition::id).toList());
                }
                Theme.getInstance().hideAllOtherCosmetics.setValue(false);
                System.out.println("BENCH GPU " + org.lwjgl.opengl.GL11.glGetString(7937));
                System.out.println("BENCH scene " + (varied ? "varied" : "identical"));
                System.out.println("BENCH rounds " + rounds);
            });
            context.waitTicks(60);
            context.runOnClient(client -> CosmeticsGpuClientComparison.verify());
            if (rounds > 1) {
                context.runOnClient(client -> { spawn(client,100); equip("both"); });
                context.waitTicks(100);
            }
            for (int n : new int[]{1,3,5,20,50,100}) {
                context.runOnClient(client -> spawn(client,n));
                for (int round = 0; round < rounds; round++) {
                    int currentRound = round + 1;
                    context.runOnClient(client -> System.out.println("BENCH round " + currentRound));
                    var modes = round % 2 == 0 ? List.of("off","gear","trail","both")
                            : List.of("both","trail","gear","off");
                    for (String mode : modes) {
                        context.runOnClient(client -> equip(mode));
                        sample(context,n,mode);
                        if (round == rounds - 1 && mode.equals("both") && (n == 5 || n == 100))
                            context.takeScreenshot("crowd-" + n);
                    }
                }
            }
            context.runOnClient(client -> {
                spawn(client,0);
                MenuScreen.INSTANCE.openGui();
                MenuScreen.INSTANCE.openCosmeticsView();
            });
            context.waitTicks(60);
            for (int round = 0; round < rounds; round++) {
                int currentRound = round + 1;
                context.runOnClient(client -> System.out.println("BENCH round " + currentRound));
                sample(context,0,"catalog");
            }
            context.takeScreenshot("catalog");
            context.runOnClient(client -> { MenuScreen.INSTANCE.closeCosmeticsView(); client.gui.setScreen(null); });
        }
    }

    private void sample(ClientGameTestContext context, int count, String mode) {
        context.waitTicks(25);
        context.runOnClient(client -> {
            CosmeticsRenderer.resetRenderCosts();
            CosmeticsGpuRenderer.instances = CosmeticsGpuRenderer.draws = 0;
            frames = 0;
            previous = start = System.nanoTime();
        });
        context.waitTicks(60);
        context.runOnClient(client -> {
            double elapsed = (System.nanoTime() - start) * 1e-9;
            long calls = CosmeticsRenderer.renderCostSnapshot().values().stream().mapToLong(CosmeticsRenderer.RenderCost::calls).sum();
            Arrays.sort(times,0,(int)frames);
            System.out.printf(Locale.ROOT,"BENCH %d %s %.1f fps p95 %.2f ms calls/frame %.1f frames %d GPU %.1f instances %.1f draws%n",
                    count,mode,frames/elapsed,times[(int)(frames*.95)]*1e-6,calls/(double)frames,frames,
                    CosmeticsGpuRenderer.instances/(double)frames,CosmeticsGpuRenderer.draws/(double)frames);
            if(frames == 0) throw new AssertionError("No world frames");
        });
    }

    private Vec3 position(int i) {
        int columns = Math.min(players.size(),10);
        return new Vec3((i%10-(columns-1)*.5)*1.95 + 1.1*Math.sin(phase),240,
                (columns<=5?7:13) + i/10*1.8);
    }

    private void spawn(Minecraft client,int count) {
        for (var player:players) client.level.removeEntity(player.getId(),Entity.RemovalReason.DISCARDED);
        players.clear();
        for(int i=0;i<count;i++) players.add(new RemotePlayer(client.level,
                new GameProfile(new UUID(0x7068617A65002000L,i+1),"Bench"+i)));
        for(int i=0;i<count;i++) {
            var player=players.get(i);
            player.setId(100000+i);
            player.snapTo(position(i).x,position(i).y,position(i).z,180,0);
            player.xOld=player.xo=player.getX();player.yOld=player.yo=player.getY();player.zOld=player.zo=player.getZ();player.yRotO=180;player.xRotO=0;
            player.setNoGravity(true);
            client.level.addEntity(player);
        }
    }

    private void equip(String mode) {
        boolean gear = mode.equals("gear") || mode.equals("both");
        boolean trail = mode.equals("trail") || mode.equals("both");
        for(int index = 0; index < players.size(); index++) {
            var player = players.get(index);
            int variant = index;
            var event = new JsonObject();
            event.addProperty("playerUuid",player.getStringUUID());
            event.addProperty("cosmetic",CosmeticIds.encode(type -> switch(type) {
                case WING -> gear ? selection(type, variant, "angel_wings") : null;
                case HAT -> gear ? selection(type, variant, "gold_crown") : null;
                case PET -> gear ? selection(type, variant, "tiny_fluffy_cloud_dragon_pet") : null;
                case TRAIL -> trail ? selection(type, variant, "iridescent_soap_bubbles_trail") : null;
                default -> null;
            }));
            event.addProperty("equipped",gear || trail);
            event.addProperty("updatedAt",System.currentTimeMillis());
            CosmeticsSyncService.getInstance().acceptEvent(event);
        }
    }

    private String selection(CosmeticsState.CosmeticType type, int index, String identical) {
        List<String> ids = variants.get(type);
        return varied ? ids.get(index % ids.size()) : identical;
    }
}
