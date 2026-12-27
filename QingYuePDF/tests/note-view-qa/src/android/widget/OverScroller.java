package android.widget;
import android.content.Context;
/** Deterministic decay: each computeScrollOffset() advances one 16 ms frame. */
public class OverScroller {
 private float x,y,vx,vy;private boolean finished=true;
 public OverScroller(Context c){}
 public void fling(int sx,int sy,int velocityX,int velocityY,int minX,int maxX,int minY,int maxY){x=sx;y=sy;vx=velocityX;vy=velocityY;finished=false;}
 public boolean computeScrollOffset(){if(finished)return false;x+=vx*.016f;y+=vy*.016f;vx*=.9f;vy*=.9f;if(Math.hypot(vx,vy)<20)finished=true;return true;}
 public int getCurrX(){return Math.round(x);}public int getCurrY(){return Math.round(y);}public boolean isFinished(){return finished;}public void forceFinished(boolean f){finished=f;}
}
