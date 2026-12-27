package cn.qingyue.pdf;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.Gravity;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import static cn.qingyue.pdf.AppColors.*;

/** A temporary, finger-friendly surface. Shares ink rendering and undo, never the library. */
final class WritingPad extends LinearLayout implements NoteCanvasView.Host {
    static final String[] KINDS = {"pen","ballpoint","pencil","marker","eraser"};
    static final String[] NAMES = {"钢笔","圆珠笔","铅笔","荧光笔","橡皮"};
    static final int[] WIDTHS = {3,2,3,14,24};
    private static final int[] COLORS = {0xff342c25,0xff265ab0,0xff5b5753,0xffffce4a,0};
    private final IconButton[] tools = new IconButton[KINDS.length];
    private final IconButton undo, redo, clear;
    private final NoteCanvasView canvas;
    private final NoteDocument paper;
    private int pen;

    WritingPad(Context context, SettingsViews ui, NoteDocument document, int initial, Runnable back) {
        super(context);
        paper = document;
        setOrientation(VERTICAL);
        setBackgroundColor(SURFACE);
        LinearLayout title = ui.box(false);
        title.setPadding(ui.dp(4),ui.dp(5),ui.dp(4),ui.dp(5));
        title.addView(ui.button("back","返回设置",back));
        title.addView(ui.text("试写",19,INK,true),ui.weight());
        canvas = NoteCanvasView.scratchpad(context,document,this);
        InkOptions.bind(canvas);
        canvas.setContentDescription("临时试写画布，支持手指和手写笔");
        canvas.setNightPageDisplay(UiDisplayMode.nightPage(context));
        SharedPreferences gestures = GesturePreferences.open(context);
        canvas.setTwoFingerUndoEnabled(gestures.getBoolean("twoFingerUndo",true));
        canvas.setTwoFingerUndoTwice(gestures.getBoolean("twoFingerUndoTwice",false));
        undo = ui.button("undo","撤销试写",canvas::undo);
        redo = ui.button("redo","重做试写",canvas::redo);
        clear = ui.button("trash","清空试写",canvas::clearPage);
        title.addView(undo);
        title.addView(redo);
        title.addView(clear);
        addView(title);
        ui.rule(this);
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setFillViewport(true);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout bar = ui.box(false);
        bar.setGravity(Gravity.CENTER);
        for (int i=0;i<KINDS.length;i++) {
            final int index=i;
            IconButton button = ui.button(KINDS[i],NAMES[i],() -> use(index));
            button.setVisualLabel(NAMES[i]);
            tools[i]=button;
            bar.addView(button,new LayoutParams(Math.max(ui.dp(60),ui.sp(11)*3+ui.dp(12)),
                    Math.max(ui.dp(62),ui.sp(16)+ui.dp(36))));
        }
        scroll.addView(bar);
        addView(scroll,new LayoutParams(-1,-2));
        ui.rule(this);
        addView(canvas,new LayoutParams(-1,0,1));
        TextView hint = ui.text("可用手指或手写笔试写，退出设置后清空。",12,MUTED,false);
        hint.setPadding(ui.dp(10),ui.dp(8),ui.dp(10),ui.dp(8));
        hint.setGravity(Gravity.CENTER);
        addView(hint,new LayoutParams(-1,-2));
        use(initial);
        changed();
    }

    private void use(int index) {
        if (index<4) pen=index;
        canvas.setTool(KINDS[index],COLORS[index],WIDTHS[index],false);
        canvas.setEraserSize(WIDTHS[4]);
        for (int i=0;i<tools.length;i++) tools[i].setActive(i==index);
    }
    @Override public void eraserFinished() {
        if(InkOptions.returnPen(GesturePreferences.open(getContext())))use(pen);
    }
    int pen() { return pen; }
    void finishStroke() { canvas.finishGesture(); }
    void close() { canvas.dispose(); }
    @Override public void changed() {
        undo.setEnabled(canvas.canUndo());
        redo.setEnabled(canvas.canRedo());
        clear.setEnabled(!paper.items().isEmpty());
    }
    @Override public void error(String message) {
        Toast.makeText(getContext(),message,Toast.LENGTH_SHORT).show();
    }
}
