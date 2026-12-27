package android.graphics;
/** Recording test double for display-list eligibility and invalidation. */
public final class RenderNode {
    public static int recordings,discards;
    Canvas canvas;
    public RenderNode(String name) {}
    public boolean setPosition(int l,int t,int r,int b){return true;}
    public Canvas beginRecording(){recordings++;canvas=new Canvas();canvas.hardware=true;return canvas;}
    public void endRecording(){}
    public boolean hasDisplayList(){return canvas!=null;}
    public void discardDisplayList(){discards++;canvas=null;}
}
