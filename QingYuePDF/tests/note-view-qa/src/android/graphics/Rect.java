package android.graphics;
public class Rect {
    public int left,top,right,bottom;
    public Rect(){}
    public Rect(int l,int t,int r,int b){set(l,t,r,b);}
    public void set(int l,int t,int r,int b){left=l;top=t;right=r;bottom=b;}
    public void set(Rect r){set(r.left,r.top,r.right,r.bottom);}
    public int width(){return right-left;}
    public int height(){return bottom-top;}
    public boolean isEmpty(){return right<=left || bottom<=top;}
    public boolean intersect(Rect other){
        int l=Math.max(left,other.left),t=Math.max(top,other.top);
        int r=Math.min(right,other.right),b=Math.min(bottom,other.bottom);
        if(l>=r||t>=b)return false;
        set(l,t,r,b);return true;
    }
}
