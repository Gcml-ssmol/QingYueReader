package cn.qingyue.pdf;

import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import static cn.qingyue.pdf.AppColors.*;

/** Settings index and detail. Layout decisions use the inset-free window, including split screen. */
public final class AppearanceActivity extends ThemedActivity {
    static final String ACTION = "libraryAction";
    static final int APPEARANCE=0, WRITING=1, SEARCH=2, TRASH=3, BACKUP=4, RESTORE=5, SAFETY=6, REPAIR=7, REPORT=8, ABOUT=9;
    private static final String[] TITLES = {"外观与主题","笔迹与操作","全库搜索","最近删除","导出整库备份",
            "从备份恢复","恢复前安全副本","扫描并修复资料库","故障记录","关于晴阅"};
    private static final String[] GLYPHS = {"sun","pen","search","trash","backup","restore","backup","repair","report","info"};
    private static final String[] HINTS = {"深色 浅色 界面 风格 纸张 原色 夜间 经典 极简 阅读 显示",
            "手写笔 手指 手势 撤销 双指 试写 钢笔 圆珠笔 铅笔 荧光笔","查找 笔记 PDF","回收站 还原",
            "导出 保存 qyb","还原 导入 qyb","清理 备份 导出 占用 空间 qyb","索引 重建 修复","日志 诊断 异常","版本 信息"};
    private static final String[] EXPLANATIONS = {"","","查找资料库里的 PDF、笔记和文本。",
            "查看已删除的资料，可以恢复到资料库，也可以彻底删除。",
            "把资料库打包为 .qyb 文件，保存位置由你选择。",
            "选择本机的 .qyb 文件。晴阅会先校验备份，遇到冲突时保留副本。",
            "每次从备份恢复前，晴阅都会保存一份本机资料库副本。可以导出到其他位置，也可以逐份删除以释放空间。",
            "检查本机 PDF 和笔记，重建资料库索引。开始扫描前还会请你确认。",
            "查看或复制本机的故障记录，便于排查使用中遇到的问题。",
            "查看当前安装的晴阅版本及应用信息。"};
    private static final String[] COMMANDS = {"","","打开全库搜索","查看最近删除","选择保存位置",
            "选择备份文件","管理安全副本","检查资料库","查看故障记录","查看版本信息"};
    private final SettingsViews ui = new SettingsViews(this);
    private SharedPreferences appearance, gestures;
    private LinearLayout host, index, entries, detail;
    private ScrollView navigation, content;
    private EditText search;
    private IconButton clear;
    private int section, indexY, detailY, panelWidth, bodyWidth, pen;
    private boolean opened, split, trying;
    private String query = "";
    private WritingPad pad;
    private NoteDocument sample;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        appearance = getSharedPreferences("appearance", MODE_PRIVATE);
        gestures = GesturePreferences.open(this);
        if (state != null) {
            section = state.getInt("section");
            opened = state.getBoolean("opened");
            indexY = state.getInt("indexY");
            detailY = state.getInt("detailY");
            pen = state.getInt("pen");
            query = state.getString("query", "");
            trying = state.getBoolean("trying");
        }
        sample = (NoteDocument)getLastNonConfigurationInstance();
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        FrameLayout safe = new FrameLayout(this);
        safe.setBackgroundColor(BACKGROUND);
        host = ui.box(false);
        safe.addView(host, new FrameLayout.LayoutParams(-1,-1));
        safe.setOnApplyWindowInsetsListener((v,insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });
        host.addOnLayoutChangeListener((v,l,t,r,b,oldL,oldT,oldR,oldB) -> {
            if (r-l != oldR-oldL && r > l) host.post(this::relayout);
        });
        setContentView(safe);
        safe.requestApplyInsets();
    }

    private void remember() {
        if (navigation != null) indexY = navigation.getScrollY();
        if (content != null && detail.getVisibility() == View.VISIBLE) detailY = content.getScrollY();
        if (pad != null) pen = pad.pen();
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        remember();
        state.putInt("section", section);
        state.putBoolean("opened",opened);
        state.putString("query",query);
        state.putInt("indexY",indexY);
        state.putInt("detailY",detailY);
        state.putInt("pen",pen);
        state.putBoolean("trying",trying);
        super.onSaveInstanceState(state);
    }
    @Override public Object onRetainNonConfigurationInstance() {
        if (pad != null) pad.finishStroke();
        return sample;
    }
    private CardDialog inkOptions;
    @Override protected void onDestroy() {
        if(inkOptions!=null)inkOptions.dismiss();
        if (pad != null) pad.close();
        super.onDestroy();
    }
    @Override public void onBackPressed() {
        if (trying) {
            pen = pad.pen();
            pad.close();
            pad = null;
            trying = false;
            build();
        } else if (!split && opened) {
            opened = false;
            detail.setVisibility(View.GONE);
            index.setVisibility(View.VISIBLE);
            navigation.post(() -> navigation.scrollTo(0,indexY));
            NoteMotion.enter(index);
        } else if (!query.isEmpty()) {
            search.setText("");
        } else {
            finish();
        }
    }
    private void relayout() {
        if (isDestroyed() || isFinishing() || panelWidth == host.getWidth()) return;
        remember();
        panelWidth = host.getWidth();
        build();
    }
    private void build() {
        if (pad != null) { pad.close(); pad = null; }
        host.removeAllViews();
        content = navigation = null;
        if (trying) {
            if (sample == null) sample = NoteDocument.create("grid","infinite");
            pad = new WritingPad(this,ui,sample,pen,this::onBackPressed);
            host.addView(pad,new LinearLayout.LayoutParams(-1,-1));
            return;
        }
        int minNav = Math.max(ui.dp(228), ui.sp(15)*9 + ui.dp(90));
        int navWidth = Math.max(minNav, Math.min(ui.dp(326), Math.round(panelWidth*.247f)));
        int minRight = Math.max(ui.dp(470), ui.sp(15)*26 + ui.dp(72));
        split = panelWidth >= ui.dp(760) && panelWidth >= navWidth + minRight;
        int rightWidth = split ? panelWidth - navWidth - 1 : panelWidth;
        int padding = rightWidth < ui.dp(600) ? ui.dp(18) : Math.min(ui.dp(62),rightWidth/16);
        bodyWidth = Math.min(ui.dp(856), rightWidth - padding*2);
        index = ui.box(true);
        index.setPadding(ui.dp(split ? 20 : 16),ui.dp(6),ui.dp(split ? 20 : 16),0);
        host.addView(index, new LinearLayout.LayoutParams(split ? navWidth : -1,-1));
        if (split) {
            View line = new View(this);
            line.setBackgroundColor(BORDER);
            host.addView(line,new LinearLayout.LayoutParams(1,-1));
        }
        FrameLayout field = new FrameLayout(this);
        field.setBackgroundColor(SURFACE);
        detail = ui.box(true);
        field.addView(detail,new FrameLayout.LayoutParams(Math.max(1,bodyWidth),-1,Gravity.CENTER_HORIZONTAL));
        host.addView(field,new LinearLayout.LayoutParams(0,-1,1));
        buildIndex();
        display(false);
        ScrollView list = navigation;
        list.post(() -> list.scrollTo(0,indexY));
    }
    private void buildIndex() {
        LinearLayout title = ui.box(false);
        title.setMinimumHeight(ui.dp(66));
        title.addView(ui.button("back","返回资料库",this::finish));
        title.addView(ui.text("设置",24,INK,true),ui.weight());
        index.addView(title);
        LinearLayout bar = ui.box(false);
        bar.setBackground(ui.shape(SURFACE,12,BORDER));
        bar.setPadding(ui.dp(14),0,0,0);
        bar.addView(ui.icon("search",20,MUTED));
        search = new EditText(this);
        search.setHint("搜索设置");
        search.setHintTextColor(MUTED);
        search.setTextColor(INK);
        search.setBackground(null);
        search.setTextSize(15);
        search.setSingleLine();
        search.setMinimumHeight(ui.dp(48));
        search.setPadding(ui.dp(9),ui.dp(6),0,ui.dp(6));
        search.setText(query);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        bar.addView(search,ui.weight());
        clear = ui.button("close","清空搜索",() -> search.setText(""));
        bar.addView(clear);
        index.addView(bar);
        ui.gap(index,6);
        navigation = new ScrollView(this);
        navigation.setVerticalScrollBarEnabled(false);
        entries = ui.box(true);
        navigation.addView(entries,new ScrollView.LayoutParams(-1,-2));
        index.addView(navigation,new LinearLayout.LayoutParams(-1,0,1));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            public void onTextChanged(CharSequence s,int start,int before,int count) {}
            public void afterTextChanged(Editable s) {
                query = s.toString();
                indexY = 0;
                navigation.scrollTo(0,0);
                populate();
            }
        });
        search.setOnEditorActionListener((v,id,event) -> {
            for (int i=0; i<TITLES.length; i++) if (matches(i)) { select(i); break; }
            return true;
        });
    }
    private boolean matches(int i) {
        return (TITLES[i]+" "+HINTS[i]).toLowerCase(java.util.Locale.ROOT)
                .contains(query.trim().toLowerCase(java.util.Locale.ROOT));
    }
    private void populate() {
        clear.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
        entries.removeAllViews();
        String[] headings = {"偏好设置","资料库","支持"};
        int[] bounds = {0,SEARCH,REPORT,TITLES.length};
        for (int g=0; g<headings.length; g++) {
            LinearLayout group = ui.box(true);
            if (!split) group.setBackground(ui.shape(SURFACE,16,0));
            for (int i=bounds[g]; i<bounds[g+1]; i++) {
                if (!matches(i)) continue;
                final int id = i;
                boolean selected = split && section == id;
                if (group.getChildCount() > 0 && !split) ui.rule(group);
                LinearLayout row = ui.box(false);
                int tint = selected ? ACCENT : INK;
                row.setPadding(ui.dp(12),ui.dp(11),ui.dp(11),ui.dp(11));
                row.addView(ui.icon(GLYPHS[i],22,tint));
                ui.gap(row,12);
                row.addView(ui.text(TITLES[i],15,tint,selected),ui.weight());
                if (!split) row.addView(ui.icon("next",16,MUTED));
                ui.clickable(row,selected ? ui.highlight() : Color.TRANSPARENT,12,0,() -> select(id));
                row.setSelected(selected);
                row.setMinimumHeight(ui.dp(51));
                group.addView(row,new LinearLayout.LayoutParams(-1,-2));
            }
            if (group.getChildCount() > 0) {
                heading(headings[g]);
                entries.addView(group);
            }
        }
        if (entries.getChildCount()==0) {
            TextView empty = ui.text("没有找到相关设置",15,MUTED,false);
            empty.setGravity(Gravity.CENTER);
            ui.gap(entries,36);
            entries.addView(empty);
        } else if (!split && query.isEmpty()) {
            heading("书写工具");
            LinearLayout row = pens();
            row.setBackground(ui.shape(SURFACE,16,0));
            entries.addView(row);
        }
        ui.gap(entries,22);
    }
    private void heading(String label) {
        TextView title = ui.text(label,13,MUTED,false);
        title.setPadding(ui.dp(11),ui.dp(16),0,ui.dp(8));
        entries.addView(title);
    }
    private void hideKeyboard() {
        search.clearFocus();
        ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(host.getWindowToken(),0);
    }
    private void select(int id) {
        hideKeyboard();
        indexY = navigation.getScrollY();
        if (section!=id || !opened) detailY = 0;
        section = id;
        opened = true;
        display(true);
    }
    private void display(boolean animate) {
        index.setVisibility(split || !opened ? View.VISIBLE : View.GONE);
        detail.setVisibility(split || opened ? View.VISIBLE : View.GONE);
        populate();
        if (!split && !opened) return;
        detail.removeAllViews();
        LinearLayout title = ui.box(false);
        title.setMinimumHeight(ui.dp(split ? 82 : 66));
        if (!split) title.addView(ui.button("back","返回设置",this::onBackPressed));
        title.addView(ui.text(TITLES[section],split ? 24 : 20,INK,true),ui.weight());
        if (section <= WRITING) {
            LinearLayout go = ui.box(false);
            go.addView(ui.icon("penbox",21,ACCENT));
            if (bodyWidth >= ui.sp(22)*8 + ui.dp(68)) {
                ui.gap(go,6);
                go.addView(ui.text("去试写",15,ACCENT,true));
            }
            go.setPadding(ui.dp(10),0,ui.dp(6),0);
            go.setContentDescription("去试写");
            ui.clickable(go,Color.TRANSPARENT,10,0,() -> tryPen(pen));
            go.setMinimumWidth(ui.dp(48));
            title.addView(go);
        }
        detail.addView(title,new LinearLayout.LayoutParams(-1,-2));
        content = new ScrollView(this);
        content.setVerticalScrollBarEnabled(false);
        LinearLayout body = ui.box(true);
        content.addView(body,new ScrollView.LayoutParams(-1,-2));
        detail.addView(content,new LinearLayout.LayoutParams(-1,0,1));
        if (section==APPEARANCE) appearance(body);
        else if (section==WRITING) writing(body);
        else command(body);
        ui.gap(body,28);
        ScrollView scroller = content;
        int position = detailY;
        scroller.post(() -> scroller.scrollTo(0,position));
        if (animate) NoteMotion.enter(detail);
    }

    private void choose(String key, int value) {
        if (appearance.getInt(key,0)==value) return;
        remember();
        appearance.edit().putInt(key,value).apply();
        recreate();
    }
    private void appearance(LinearLayout body) {
        ui.gap(body,10);
        body.addView(ui.text("界面主题",17,INK,true));
        ui.gap(body,14);
        String[] modes = {"跟随系统","浅色","深色"};
        boolean vertical = bodyWidth < ui.sp(15)*12 + ui.dp(124);
        LinearLayout themes = ui.box(vertical);
        for (int i=0; i<3; i++) {
            final int id = i;
            boolean selected = appearance.getInt("mode",0)==i;
            LinearLayout tile = ui.box(!vertical);
            tile.setPadding(ui.dp(3),ui.dp(3),ui.dp(3),ui.dp(3));
            FrameLayout edge = new FrameLayout(this);
            edge.setBackground(ui.shape(SURFACE,12,selected ? ACCENT : BORDER));
            edge.setPadding(ui.dp(3),ui.dp(3),ui.dp(3),ui.dp(3));
            View picture = ui.preview(i);
            picture.setBackground(ui.shape(BACKGROUND,9,0));
            picture.setClipToOutline(true);
            edge.addView(picture,new FrameLayout.LayoutParams(-1,-2));
            tile.addView(edge,new LinearLayout.LayoutParams(vertical ? Math.min(bodyWidth/3,ui.dp(152)) : -1,-2));
            LinearLayout desc = ui.box(false);
            desc.setPadding(ui.dp(5),ui.dp(6),ui.dp(5),ui.dp(5));
            desc.addView(ui.text(modes[i],15,selected ? ACCENT : INK,selected),ui.weight());
            desc.addView(ui.radio(selected));
            tile.addView(desc,vertical ? ui.weight() : new LinearLayout.LayoutParams(-1,-2));
            ui.clickable(tile,Color.TRANSPARENT,10,0,() -> choose("mode",id));
            tile.setSelected(selected);
            if (i>0) ui.gap(themes,vertical ? 4 : 9);
            themes.addView(tile,vertical ? new LinearLayout.LayoutParams(-1,-2) : ui.weight());
        }
        body.addView(themes);
        ui.gap(body,18);
        ui.rule(body);
        setting(body,"界面风格","资料库和阅读器的配色",
                options("style",new String[]{"极简","经典"},null));
        setting(body,"阅读页面显示",UiDisplayMode.selected(this)==2 ? "夜间页面可能改变 PDF 照片的显示颜色" : "跟随主题时，深色界面自动显示夜间页面",
                options("nightPages",new String[]{"跟随主题","原色","夜间"},new String[]{"system","sun","moon"}));
        setting(body,"笔记纸张","纸张底色独立于界面主题",
                options("paper",new String[]{"柔和米白","纯白"},null));
        tools(body);
        TextView hint = ui.text("这些设置只改变屏幕显示，原文件、笔迹颜色和导出内容保持不变。",13,MUTED,false);
        hint.setPadding(0,ui.dp(16),0,0);
        body.addView(hint);
    }
    private LinearLayout options(String key, String[] labels, String[] icons) {
        boolean paper = "paper".equals(key);
        boolean narrow = bodyWidth < ui.sp(14)*12 + ui.dp(114);
        boolean stack = narrow && (paper || icons!=null);
        LinearLayout row = ui.box(stack);
        if (!paper) {
            row.setBackground(ui.shape(BACKGROUND,12,BORDER));
            row.setPadding(ui.dp(4),ui.dp(4),ui.dp(4),ui.dp(4));
        }
        for (int i=0; i<labels.length; i++) {
            final int id = i;
            boolean selected = appearance.getInt(key,0)==i;
            int color = selected ? ACCENT : INK;
            LinearLayout cell = ui.box(false);
            cell.setPadding(ui.dp(6),ui.dp(6),ui.dp(6),ui.dp(6));
            cell.setGravity(Gravity.CENTER);
            TextView label = ui.text(labels[i],14,color,selected);
            label.setGravity(Gravity.CENTER);
            if (paper) {
                cell.addView(ui.paper(i==0 ? EXPORT_PAPER : Color.WHITE,false),
                        new LinearLayout.LayoutParams(ui.dp(34),ui.dp(44)));
                ui.gap(cell,4);
                cell.addView(label,ui.weight());
                cell.addView(ui.radio(selected));
            } else {
                if (icons!=null) cell.addView(ui.icon(icons[i],16,color));
                else {
                    View swatch = new View(this);
                    swatch.setBackground(ui.shape(i==0 ? 0xffececea : 0xfff2bf89,10,0x33888888));
                    cell.addView(swatch,new LinearLayout.LayoutParams(ui.dp(16),ui.dp(16)));
                }
                ui.gap(cell,4);
                cell.addView(label);
            }
            ui.clickable(cell,selected || paper ? SURFACE : Color.TRANSPARENT,10,
                    paper ? (selected ? ACCENT : BORDER) : (selected ? BORDER : 0),() -> choose(key,id));
            cell.setSelected(selected);
            if (i>0 && paper) ui.gap(row,9);
            row.addView(cell,stack ? new LinearLayout.LayoutParams(-1,-2) : ui.weight());
        }
        return row;
    }
    private LinearLayout description(String title, String subtitle) {
        LinearLayout labels = ui.box(true);
        labels.addView(ui.text(title,17,INK,true));
        ui.gap(labels,5);
        labels.addView(ui.text(subtitle,13,MUTED,false));
        return labels;
    }
    private void setting(LinearLayout body, String title, String hint, View control) {
        int needed = Math.max(ui.dp(350),ui.sp(15)*14 + ui.dp(132));
        boolean stack = bodyWidth < needed + Math.max(ui.dp(230),ui.sp(15)*16);
        LinearLayout row = ui.box(stack);
        row.setMinimumHeight(ui.dp(96));
        row.setPadding(0,ui.dp(16),0,ui.dp(16));
        LinearLayout desc = description(title,hint);
        row.addView(desc,stack ? new LinearLayout.LayoutParams(-1,-2) : ui.weight());
        ui.gap(row,stack ? 12 : 22);
        row.addView(control,new LinearLayout.LayoutParams(stack ? -1 : Math.max(needed,bodyWidth/2),-2));
        body.addView(row);
        ui.rule(body);
    }
    private void writing(LinearLayout body) {
        android.widget.Button feel=NoteDialogs.button(this,"压感、防抖与笔尖预览",false);
        feel.setOnClickListener(v->inkOptions=InkOptions.writing(this));body.addView(feel,new LinearLayout.LayoutParams(-1,-2));
        ui.gap(body,8);
        android.widget.Button erase=NoteDialogs.button(this,"橡皮筛选与自动切笔",false);
        erase.setOnClickListener(v->inkOptions=InkOptions.eraser(this,new int[0]));body.addView(erase,new LinearLayout.LayoutParams(-1,-2));
        ui.gap(body,10);
        toggle(body,"仅手写笔绘制","开启后，手指只移动画布。","stylusOnly",true);
        Switch undo = toggle(body,"双指轻点撤销","两根手指同时轻点画布，撤销上一步编辑。","twoFingerUndo",true);
        Switch twice = toggle(body,"连点两下才撤销","连续两次双指轻点才撤销，避免误触。","twoFingerUndoTwice",false);
        View row = (View)twice.getParent();
        Runnable sync = () -> {
            row.setEnabled(undo.isChecked());
            twice.setEnabled(undo.isChecked());
            row.setAlpha(undo.isChecked() ? 1f : .48f);
        };
        sync.run();
        undo.setOnCheckedChangeListener((v,on) -> {
            gestures.edit().putBoolean("twoFingerUndo",on).apply();
            sync.run();
        });
        tools(body);
        ui.gap(body,17);
        FrameLayout sampleBox = new FrameLayout(this);
        sampleBox.addView(ui.paper(PAPER,true),new FrameLayout.LayoutParams(-1,-1));
        LinearLayout notes = ui.box(true);
        TextView label = ui.text(WritingPad.NAMES[pen]+"   "+WritingPad.WIDTHS[pen]+" pt",15,0xff332d28,false);
        label.setGravity(Gravity.CENTER);
        notes.addView(label);
        ui.gap(notes,84);
        TextView enter = ui.text("进入试写",15,0xffa9490f,true);
        enter.setGravity(Gravity.CENTER);
        notes.addView(enter);
        notes.setPadding(0,ui.dp(18),0,ui.dp(18));
        sampleBox.addView(notes,new FrameLayout.LayoutParams(-1,-2));
        ui.clickable(sampleBox,Color.TRANSPARENT,12,0,() -> tryPen(pen));
        body.addView(sampleBox,new LinearLayout.LayoutParams(-1,-2));
    }
    private Switch toggle(LinearLayout body,String title,String subtitle,String key,boolean fallback) {
        LinearLayout row = ui.box(false);
        row.setPadding(0,ui.dp(16),ui.dp(4),ui.dp(16));
        row.addView(description(title,subtitle),ui.weight());
        ui.gap(row,16);
        Switch button = new Switch(this);
        button.setChecked(gestures.getBoolean(key,fallback));
        GradientDrawable thumb = new GradientDrawable() {
            private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override public void draw(android.graphics.Canvas canvas) {
                android.graphics.Rect bounds = getBounds();
                paint.setColor(SURFACE);
                canvas.drawCircle(bounds.exactCenterX(),bounds.exactCenterY(),ui.dp(11),paint);
            }
        };
        thumb.setSize(ui.dp(22),ui.dp(28));
        button.setThumbDrawable(thumb);
        StateListDrawable track = new StateListDrawable() {
            @Override public boolean getPadding(android.graphics.Rect padding) {
                padding.set(ui.dp(3),0,ui.dp(3),0);
                return true;
            }
        };
        for (boolean on : new boolean[]{true,false}) {
            GradientDrawable bg = ui.shape(on ? ACCENT : (isDark() ? 0xff787876 : 0xff989895),16,0);
            bg.setSize(ui.dp(50),ui.dp(28));
            track.addState(on ? new int[]{android.R.attr.state_checked} : new int[]{},bg);
        }
        button.setTrackDrawable(track);
        button.setSwitchMinWidth(ui.dp(50));
        button.setSplitTrack(false);
        button.setOnCheckedChangeListener((v,on) -> gestures.edit().putBoolean(key,on).apply());
        button.setContentDescription(title);
        button.setMinimumHeight(ui.dp(48));
        row.addView(button);
        ui.clickable(row,Color.TRANSPARENT,10,0,button::toggle);
        row.setMinimumHeight(ui.dp(94));
        body.addView(row);
        ui.rule(body);
        return button;
    }
    private void tools(LinearLayout body) {
        setting(body,"书写工具","选一支笔，在临时画布上试写",pens());
    }
    private LinearLayout pens() {
        LinearLayout bar = ui.box(false);
        for (int i=0; i<4; i++) {
            final int id = i;
            LinearLayout cell = ui.box(true);
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(0,ui.dp(9),0,ui.dp(9));
            int color = pen==id ? ACCENT : INK;
            cell.addView(ui.icon(WritingPad.KINDS[id],27,color));
            ui.gap(cell,4);
            TextView text = ui.text(WritingPad.NAMES[id],14,color,pen==id);
            text.setGravity(Gravity.CENTER);
            cell.addView(text);
            ui.clickable(cell,Color.TRANSPARENT,12,0,() -> tryPen(id));
            bar.addView(cell,ui.weight());
        }
        return bar;
    }
    private void tryPen(int id) {
        remember();
        hideKeyboard();
        pen = id;
        trying = true;
        build();
        NoteMotion.enter(pad);
    }
    private void command(LinearLayout body) {
        ui.gap(body,18);
        ImageView symbol = ui.icon(GLYPHS[section],36,ACCENT);
        body.addView(symbol);
        ui.gap(body,16);
        TextView info = ui.text(EXPLANATIONS[section],16,INK,false);
        info.setLineSpacing(ui.dp(4),1f);
        body.addView(info);
        ui.gap(body,26);
        TextView action = ui.text(COMMANDS[section],16,ON_ACCENT,true);
        action.setGravity(Gravity.CENTER);
        action.setPadding(ui.dp(22),ui.dp(10),ui.dp(22),ui.dp(10));
        ui.clickable(action,ACCENT,12,0,() -> {
            setResult(RESULT_OK,new Intent().putExtra(ACTION,section));
            finish();
        });
        body.addView(action,new LinearLayout.LayoutParams(-2,-2));
    }
}
