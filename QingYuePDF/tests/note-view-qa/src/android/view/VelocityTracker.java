package android.view;

import java.util.HashMap;

/** Per-pointer two-sample velocities for deterministic fling tests. */
public final class VelocityTracker {
    private static final class Samples {
        long firstTime,lastTime;
        float firstX,firstY,lastX,lastY,vx,vy;
    }
    private final HashMap<Integer,Samples> pointers=new HashMap<>();
    public static VelocityTracker obtain(){return new VelocityTracker();}
    public void addMovement(MotionEvent e){
        for(int i=0;i<e.getPointerCount();i++){
            int id=e.getPointerId(i);
            Samples s=pointers.get(id);
            if(s==null){
                s=new Samples();pointers.put(id,s);
                s.firstTime=e.getEventTime();s.firstX=e.getX(i);s.firstY=e.getY(i);
            }else if(e.getEventTime()-s.lastTime>100){
                s.firstTime=s.lastTime;s.firstX=s.lastX;s.firstY=s.lastY;
            }
            s.lastTime=e.getEventTime();s.lastX=e.getX(i);s.lastY=e.getY(i);
        }
    }
    public void computeCurrentVelocity(int units,float max){
        for(Samples s:pointers.values()){
            float dt=s.lastTime-s.firstTime;
            if(dt<=0){s.vx=s.vy=0;continue;}
            s.vx=Math.max(-max,Math.min(max,(s.lastX-s.firstX)*units/dt));
            s.vy=Math.max(-max,Math.min(max,(s.lastY-s.firstY)*units/dt));
        }
    }
    public float getXVelocity(int id){return pointers.get(id).vx;}
    public float getYVelocity(int id){return pointers.get(id).vy;}
    public void recycle(){pointers.clear();}
    public void clear(){pointers.clear();}
}
