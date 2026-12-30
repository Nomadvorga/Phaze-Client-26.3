package vorga.phazeclient.implement.cosmetics;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.gui.*;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.*;
/** Each thumbnail owns a native PIP target; its lifetime and animation budget follow the reference cache. */
public final class CosmeticGuiElementRenderer extends PictureInPictureRenderer<CosmeticGuiElementState> {
 private static final int MAX_THUMBNAILS=64,EVICT_AFTER_FRAMES=600;
 private static final Map<String,Thumbnail> thumbnails=new HashMap<>();
 private static int rendererCount;
 private boolean closed;
 public CosmeticGuiElementRenderer(){rendererCount++;}
 private static long frame,submittedFrameId=Long.MIN_VALUE,rasterFrame=Long.MIN_VALUE,resourceRevision=Long.MIN_VALUE,assetRevision=Long.MIN_VALUE;
 private static int rastersThisFrame;
 private static long rasterCount,rasterNanos;
 public static boolean hasCachedThumbnail(String selection){
  if(rendererCount==0||selection==null||resourceRevision!=CosmeticPreviewResources.revision()||assetRevision!=CosmeticsRenderer.previewAssetRevision())return false;
  String prefix=selection.toLowerCase(Locale.ROOT)+"@";
  return thumbnails.entrySet().stream().anyMatch(e->e.getKey().startsWith(prefix)&&e.getValue().populated);
 }
 @Override public Class<CosmeticGuiElementState> getRenderStateClass(){return CosmeticGuiElementState.class;}
 @Override public void prepare(CosmeticGuiElementState state,GuiRenderState gui,FeatureRenderDispatcher features,int scale){
  if(!state.isVisible())return;
  long resources=CosmeticPreviewResources.revision(),assets=CosmeticsRenderer.previewAssetRevision();
  if(resourceRevision!=resources||assetRevision!=assets){
   thumbnails.values().removeIf(t->{boolean stale=resourceRevision!=resources||t.asset!=CosmeticsRenderer.previewAssetKey(t.selection);
    if(stale)t.close();return stale;});resourceRevision=resources;assetRevision=assets;
  }
  if(submittedFrameId!=state.frameId()){submittedFrameId=state.frameId();frame++;}
  if((frame&63)==0)thumbnails.values().removeIf(t->{if(frame-t.lastUsedFrame<EVICT_AFTER_FRAMES)return false;t.close();return true;});
  String key=state.selection().toLowerCase(Locale.ROOT)+"@"+(state.x1()-state.x0())*scale+"x"+(state.y1()-state.y0())*scale;
  Thumbnail t=thumbnails.get(key);
  boolean dirty=t==null||t.animationFrame!=state.animationFrame();
  if(dirty){
   if(rasterFrame!=state.frameId()){rasterFrame=state.frameId();rastersThisFrame=0;}
   if(rastersThisFrame>=CosmeticCatalogAnimation.RASTER_BUDGET){
    vorga.phazeclient.api.system.animation.FrameRepaint.at((state.frameId()+1)*CosmeticCatalogAnimation.BUDGET_NANOS);
    if(t==null)return;dirty=false;
   }else{
    if(CosmeticsRenderer.thumbnailModel(state.selection())==null)return;
    rastersThisFrame++;
    if(t==null){if(thumbnails.size()>=MAX_THUMBNAILS){String oldest=thumbnails.entrySet().stream().min(Comparator.comparingLong(e->e.getValue().lastUsedFrame)).orElseThrow().getKey();thumbnails.remove(oldest).close();}
     t=new Thumbnail();t.selection=state.selection();t.asset=CosmeticsRenderer.previewAssetKey(state.selection());thumbnails.put(key,t);}
   }
  }
  t.lastUsedFrame=frame;t.needsRaster=dirty;
  long started=System.nanoTime();
  Thumbnail thumbnail=t;
  rasteriseUnclipped(() -> thumbnail.prepare(state,tint(gui,state.alpha()),features,scale));
  if(dirty){t.animationFrame=state.animationFrame();t.populated=true;rasterCount++;rasterNanos+=System.nanoTime()-started;}
 }
 static GuiRenderState tint(GuiRenderState destination,float alpha){return new GuiRenderState(){
  @Override public void addBlitToCurrentLayer(BlitRenderState q){int c=Math.round(Math.clamp(alpha,0,1)*255);int color=c<<24|c<<16|c<<8|c;
   destination.addBlitToCurrentLayer(new BlitRenderState(q.pipeline(),q.textureSetup(),q.pose(),q.x0(),q.y0(),q.x1(),q.y1(),q.u0(),q.u1(),q.v0(),q.v1(),color,q.scissorArea(),q.bounds()));}
 };}
 static void rasteriseUnclipped(Runnable draw){
  var clip=RenderSystem.getScissorStateForRenderTypeDraws();boolean enabled=clip.enabled();
  int x=clip.x(),y=clip.y(),w=clip.width(),h=clip.height();RenderSystem.disableScissorForRenderTypeDraws();
  try{draw.run();}finally{if(enabled)RenderSystem.enableScissorForRenderTypeDraws(x,y,w,h);else RenderSystem.disableScissorForRenderTypeDraws();}
 }
 @Override protected void renderToTexture(CosmeticGuiElementState s,PoseStack m,SubmitNodeCollector c){CosmeticsRenderer.renderCatalogMannequin(s.selection(),m,c,s.x1()-s.x0(),s.y1()-s.y0(),CosmeticCatalogAnimation.seconds(s.selection(),s.animationFrame()));}
 @Override protected String getTextureLabel(){return "Phaze cosmetic thumbnails";}
 @Override public void close(){
  if(closed)return;
  closed=true;
  try{
   if(--rendererCount==0){
    try{thumbnails.values().forEach(Thumbnail::close);}
    finally{
     thumbnails.clear();frame=0;rastersThisFrame=0;
     submittedFrameId=rasterFrame=resourceRevision=assetRevision=Long.MIN_VALUE;
    }
   }
  }finally{super.close();}
 }
 private static final class Thumbnail extends PictureInPictureRenderer<CosmeticGuiElementState>{
  String selection;Object asset;long lastUsedFrame,animationFrame=Long.MIN_VALUE;boolean populated,needsRaster;
  @Override public Class<CosmeticGuiElementState> getRenderStateClass(){return CosmeticGuiElementState.class;}
  @Override protected boolean textureIsReadyToBlit(CosmeticGuiElementState s){return populated&&!needsRaster;}
  @Override protected void renderToTexture(CosmeticGuiElementState s,PoseStack m,SubmitNodeCollector c){
   m.scale(1,1,-1);CosmeticsRenderer.renderCatalogMannequin(s.selection(),m,c,s.x1()-s.x0(),s.y1()-s.y0(),CosmeticCatalogAnimation.seconds(s.selection(),s.animationFrame()));
  }
  @Override protected String getTextureLabel(){return "Phaze cosmetic "+selection;}
 }
}
