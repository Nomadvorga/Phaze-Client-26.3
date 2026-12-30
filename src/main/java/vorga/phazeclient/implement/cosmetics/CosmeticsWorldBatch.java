package vorga.phazeclient.implement.cosmetics;
import net.minecraft.client.renderer.SubmitNodeStorage;
final class CosmeticsWorldBatch extends SubmitNodeStorage {
 CosmeticsWorldBatch(){} CosmeticsWorldBatch(boolean ordered){}
 void clear(){drainPhases(phase->{});}
}
