package cn.qingyue.pdf;

import android.content.Context;
import android.content.SharedPreferences;

/** Shared setup and input policy for a full notebook and a PDF companion. */
final class NoteEditorController {
    private NoteEditorController() {}

    static int height(Context c) {
        return AppColors.isClassic()?48:Math.max(60,35+(int)Math.ceil(UiMetrics.sp(c,16)/c.getResources().getDisplayMetrics().density));
    }

    static NoteCanvasView create(Context context,NoteDocument document,String id,NoteCanvasView.Host host) {
        NoteCanvasView view=new NoteCanvasView(context,document,id,host);
        view.readingInput(new TextSelector(view));
        InkOptions.bind(view);
        SharedPreferences prefs=context.getSharedPreferences("note_tools",Context.MODE_PRIVATE);
        view.setMotionEnabled(NoteMotion.enabled(context));
        view.setHorizontalPages(prefs.getBoolean("horizontalPages",false));
        SharedPreferences positions=context.getSharedPreferences("note_viewports",Context.MODE_PRIVATE);
        if(document.viewportSaved&&positions.getInt(id+".page",-1)==document.currentPage()
                &&positions.getLong(id+".scale",0)==Double.doubleToLongBits(document.zoom)){
            view.restoreMagnification(positions.getFloat(id+".ratio",0));
        }
        return view;
    }

    static android.widget.FrameLayout pane(NoteCanvasView view){
        android.widget.FrameLayout frame=new android.widget.FrameLayout(view.getContext());
        frame.addView(view,new android.widget.FrameLayout.LayoutParams(-1,-1));
        return frame;
    }

    static void remember(NoteCanvasView view,String id){
        if(view==null||view.magnification()<=0)return;
        NoteDocument doc=view.document();
        view.getContext().getSharedPreferences("note_viewports",Context.MODE_PRIVATE).edit()
            .putInt(id+".page",doc.currentPage()).putLong(id+".scale",Double.doubleToLongBits(doc.zoom))
            .putFloat(id+".ratio",view.magnification()).apply();
    }

    static void configure(NoteCanvasView view,boolean readOnly,String tool,int color,float size,
                          boolean penOnly,boolean twoFinger,boolean twice,boolean wholeStroke,
                          float eraser,boolean freeform,int filter) {
        view.setNightPageDisplay(UiDisplayMode.nightPage(view.getContext()));
        view.setReadOnly(readOnly);
        view.setTool(readOnly?"hand":tool,color,size,penOnly);
        view.setTwoFingerUndoEnabled(!readOnly&&twoFinger);
        view.setTwoFingerUndoTwice(twice);
        view.setWholeStrokeEraser(wholeStroke);
        view.setEraserSize(eraser);
        view.setLassoFreeform(freeform);
        view.setLassoFilter(filter);
    }

    static java.util.ArrayList<ReaderSourceLink> sources(NoteDocument document) {
        java.util.ArrayList<ReaderSourceLink> links=new java.util.ArrayList<>();
        for(int page=0;page<document.pageCount();page++) for(NoteDocument.Item item:document.pageItems(page)){
            if(item.type!=NoteDocument.TEXT||item.image.isEmpty())continue;
            try {links.add(ReaderSourceLink.parse(item.image));}
            catch(IllegalArgumentException notSource){ /* Legacy plain text has no source link. */ }
        }
        return links;
    }
}
