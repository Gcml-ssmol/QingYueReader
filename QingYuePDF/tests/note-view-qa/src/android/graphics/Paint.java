package android.graphics;

public class Paint {
    public static final int ANTI_ALIAS_FLAG=1,FILTER_BITMAP_FLAG=2;
    public enum Style{FILL,STROKE}
    public enum Cap{ROUND}
    public enum Join{ROUND}
    public enum Align{LEFT,CENTER,RIGHT}
    private int color;
    private float textSize=16;
    public Paint(int flags){}
    public void setColor(int c){color=c;}
    public int getColor(){return color;}
    public void setAlpha(int a){color=(color&0xffffff)|(a<<24);}
    public void setStyle(Style s){}
    public void setStrokeWidth(float w){}
    public void setStrokeCap(Cap c){}
    public void setStrokeJoin(Join j){}
    public void setTextSize(float size){textSize=size;}
    public void setTextAlign(Align align){}
    // Approximate one em per Chinese glyph in recorded canvas prompts.
    public float measureText(String text){return text.codePointCount(0,text.length())*textSize;}
    public float ascent(){return -.8f*textSize;}
    public float descent(){return .2f*textSize;}
}
