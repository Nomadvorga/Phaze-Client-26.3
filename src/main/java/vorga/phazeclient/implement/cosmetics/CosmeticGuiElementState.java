package vorga.phazeclient.implement.cosmetics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import org.joml.Matrix3x2f;
public record CosmeticGuiElementState(String selection,int x0,int y0,int x1,int y1,float alpha,float scale,
 long frameId,long animationFrame,Matrix3x2f pose,ScreenRectangle scissorArea,ScreenRectangle bounds) implements PictureInPictureRenderState {
 public CosmeticGuiElementState(String selection,int x0,int y0,int x1,int y1,float alpha,long frame,
 Matrix3x2f pose,ScreenRectangle clip){this(selection,x0,y0,x1,y1,alpha,frame,0,pose,clip);}
 public CosmeticGuiElementState(String selection,int x0,int y0,int x1,int y1,float alpha,long frame,long animation,
 Matrix3x2f pose,ScreenRectangle clip){this(selection,x0,y0,x1,y1,alpha,1,frame,animation,pose,clip,
 PictureInPictureRenderState.getBounds(x0,y0,x1,y1,pose,clip));}
 boolean isVisible(){return alpha>.001f&&bounds!=null&&bounds.width()>0&&bounds.height()>0;}
}
