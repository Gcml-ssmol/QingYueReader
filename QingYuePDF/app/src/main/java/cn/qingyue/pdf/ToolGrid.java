package cn.qingyue.pdf;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import static cn.qingyue.pdf.UiMetrics.dp;

/** Responsive launcher grid. Previewing a drop only changes slots, never child identity or order. */
final class ToolGrid extends ViewGroup {
    private final int maxColumns,cellWidth,gap;
    private final boolean motion;
    private int columns=1,rowHeight;
    private int from=-1,to=-1;
    private boolean animateNext;
    private final Paint outline=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF slot=new RectF();
    private final DecelerateInterpolator curve=new DecelerateInterpolator();

    ToolGrid(Context c,int columns,int minimumDp,boolean motion) {
        super(c);
        maxColumns=columns;
        this.motion=motion;
        float scale=UiMetrics.sp(c,13)/Math.max(1f,dp(c,13));
        cellWidth=dp(c,minimumDp*Math.max(1f,Math.min(1.65f,.42f+.58f*scale)));
        gap=dp(c,columns==2?8:2);
        outline.setStyle(Paint.Style.STROKE);
        outline.setStrokeWidth(dp(c,1.6f));
        outline.setColor(AppColors.ACCENT_DARK);
        outline.setPathEffect(new DashPathEffect(new float[]{dp(c,5),dp(c,4)},0));
        setWillNotDraw(false);
        setClipChildren(false);
    }
    int index(String id) {
        for(int i=0;i<getChildCount();i++)if(((ToolTile)getChildAt(i)).key.equals(id))return i;
        return -1;
    }
    private int lineCount() {
        int size=getChildCount()+(from<0 && to>=0?1:0);
        return Math.max(1,(size+columns-1)/columns);
    }
    private int x(int i){return i%columns*(getMeasuredWidth()+gap)/columns;}
    private int y(int i){return i/columns*(rowHeight+gap);}
    private int width(int i){return (i%columns+1)*(getMeasuredWidth()+gap)/columns-x(i)-gap;}
    int nearest(float px,float py,boolean inserting){
        int count=getChildCount();
        int col=Math.max(0,Math.min(columns-1,(int)(px*columns/Math.max(1,getWidth()))));
        int row=Math.max(0,(int)(py/Math.max(1,rowHeight+gap)));
        return Math.max(0,Math.min(count-(inserting?0:1),row*columns+col));
    }
    void preview(int source,int target){
        if(from==source && to==target)return;
        from=source;
        to=target;
        animateNext=motion;
        requestLayout();
        invalidate();
    }
    void release(){
        from=to=-1;
        animateNext=false;
        for(int i=0;i<getChildCount();i++){
            View child=getChildAt(i);
            child.animate().cancel();
            child.setAlpha(1f);
            child.setTranslationX(0);
            child.setTranslationY(0);
        }
        requestLayout();
        invalidate();
    }
    @Override protected void onMeasure(int wSpec,int hSpec){
        int w=MeasureSpec.getSize(wSpec);
        columns=Math.max(1,Math.min(maxColumns,(w+gap)/(cellWidth+gap)));
        // Action cards divide the row evenly, icon grids keep the same pitch across rows.
        if(maxColumns==2)columns=Math.min(columns,Math.max(1,getChildCount()));
        int tileWidth=Math.max(1,(w+gap)/columns-gap);
        rowHeight=dp(getContext(),getChildCount()==0?68:48);
        int unspecified=MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED);
        for(int i=0;i<getChildCount();i++){
            View child=getChildAt(i);
            child.measure(MeasureSpec.makeMeasureSpec(tileWidth,MeasureSpec.EXACTLY),unspecified);
            rowHeight=Math.max(rowHeight,child.getMeasuredHeight());
        }
        for(int i=0;i<getChildCount();i++){
            View child=getChildAt(i);
            if(child.getMeasuredHeight()!=rowHeight)
                child.measure(MeasureSpec.makeMeasureSpec(tileWidth,MeasureSpec.EXACTLY),
                              MeasureSpec.makeMeasureSpec(rowHeight,MeasureSpec.EXACTLY));
        }
        setMeasuredDimension(w,Math.max(0,lineCount()*(rowHeight+gap)-gap));
    }
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
        for(int i=0;i<getChildCount();i++){
            View child=getChildAt(i);
            int target=ToolbarDraft.previewSlot(i,from,to);
            if(i==from){
                child.setAlpha(0f);
                continue;
            }
            if(child.getAlpha()==0f)child.setAlpha(1f);
            int x=x(target),y=y(target);
            float oldX=child.getX(),oldY=child.getY();
            boolean move=animateNext && child.isLaidOut() && (child.getLeft()!=x || child.getTop()!=y);
            child.layout(x,y,x+width(target),y+rowHeight);
            if(move){
                child.animate().cancel();
                child.setTranslationX(oldX-x);
                child.setTranslationY(oldY-y);
                child.animate().translationX(0).translationY(0).setDuration(145).setInterpolator(curve).start();
            }
        }
        animateNext=false;
    }
    @Override protected void onDraw(Canvas canvas){
        if(to<0)return;
        int pad=dp(getContext(),4),radius=dp(getContext(),14);
        slot.set(x(to)+pad,y(to)+pad,x(to)+width(to)-pad,y(to)+rowHeight-pad);
        canvas.drawRoundRect(slot,radius,radius,outline);
    }
}
