package cn.qingyue.pdf;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Native workspace over the existing library. Selecting a document never opens it for writing. */
final class StudioDashboard extends LinearLayout {
    interface Actions {
        void open(LibraryItem item);
        void create();
        void pick();
        void library();
        void search();
        void restore();
        void settings();
        void exports();
    }

    private final Actions actions;
    private final LibraryThumbnailLoader loader;
    private final boolean split;
    private final LinearLayout hero;
    private final LinearLayout queue;
    private final ArrayList<LibraryItem> recent = new ArrayList<>();
    private LibraryThumbnailLoader.Token preview;
    private String selection;
    private String signature;

    StudioDashboard(Activity owner, LibraryThumbnailLoader loader, String selection, Actions actions) {
        super(owner);
        this.loader = loader;
        this.actions = actions;
        this.selection = selection;
        float font = getResources().getConfiguration().fontScale;
        int width = getResources().getConfiguration().screenWidthDp;
        split = width >= (font > 1.3f ? 1040 : 760);
        boolean rail = width >= (font > 1.3f ? 1160 : 960);
        setOrientation(VERTICAL);
        setBackgroundColor(AppColors.BACKGROUND);

        LinearLayout header = row();
        header.setBackgroundColor(AppColors.SURFACE);
        header.setPadding(dp(12), dp(4), dp(8), dp(4));
        ImageButton brand=new ImageButton(owner);
        brand.setImageResource(getResources().getIdentifier("ic_launcher","drawable",owner.getPackageName()));
        brand.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        brand.setScaleType(ImageView.ScaleType.FIT_CENTER);
        brand.setPadding(dp(9),dp(9),dp(9),dp(9));
        brand.setContentDescription("打开资料库");brand.setOnClickListener(v -> actions.library());
        header.addView(brand, square());
        header.addView(label("晴阅工作台", 17, true), new LayoutParams(0,-2,1));
        header.addView(icon("search","全库搜索", actions::search), square());
        header.addView(icon("gear","资料库工具与设置", actions::settings), square());
        addView(header, new LayoutParams(-1,-2));

        LinearLayout body = row();
        body.setGravity(Gravity.TOP);
        addView(body,new LayoutParams(-1,0,1));
        ScrollView scroll = new ScrollView(owner);
        if (rail) {
            LinearLayout navigation = column();
            navigation.setBackgroundColor(AppColors.SURFACE);
            navigation.setPadding(dp(12),dp(22),dp(12),dp(12));
            navigation.addView(label("本地空间",12,false));
            navigation.addView(nav("home","工作区",true,() -> scroll.smoothScrollTo(0,0)));
            navigation.addView(nav("book","资料库",false,actions::library));
            navigation.addView(nav("search","全库搜索",false,actions::search));
            navigation.addView(nav("import","导出中心",false,actions::exports));
            body.addView(navigation,new LayoutParams(dp(150),-1));
        }
        LinearLayout desk = column();
        int pad = dp(split ? 22 : 14);
        desk.setPadding(pad,dp(16),pad,dp(22));
        scroll.addView(desk);
        body.addView(scroll,new LayoutParams(0,-1,1));
        boolean inline = width >= (font > 1.3f ? 740 : 550);
        LinearLayout heading = inline ? row() : column();
        TextView title = label("我的工作区", split ? 29 : 25, true);
        heading.addView(title,inline ? new LayoutParams(0,-2,1) : new LayoutParams(-1,-2));
        LinearLayout shortcuts = row();
        shortcuts.addView(command("导入资料", false, actions::pick));
        gap(shortcuts,8,false);
        shortcuts.addView(command("新建笔记", true, actions::create));
        heading.addView(shortcuts);
        desk.addView(heading);
        gap(desk,14,true);

        LinearLayout panels = split ? row() : column();
        panels.setGravity(Gravity.TOP);
        hero = panel();
        queue = panel();
        panels.addView(hero, split ? new LayoutParams(0,-2,1.45f) : new LayoutParams(-1,-2));
        gap(panels,12,!split);
        panels.addView(queue, split ? new LayoutParams(0,-2,1) : new LayoutParams(-1,-2));
        desk.addView(panels);
        gap(desk,14,true);
        if (!rail) desk.addView(nav("book","原版资料库",false,actions::library));
        desk.addView(nav("restore","从整库备份导入",false,actions::restore));
    }

    String selectedId() { return selection; }

    void update(List<LibraryItem> items, String warning) {
        StringBuilder stamp = new StringBuilder(warning);
        recent.clear();
        for (LibraryItem item : items) {
            if (item.isTrashed()) continue;
            recent.add(item);
            stamp.append('|').append(item.id).append(':').append(item.name).append(':').append(item.page)
                 .append(':').append(item.pages).append(':').append(item.opened).append(':').append(item.modified);
        }
        if (stamp.toString().equals(signature)) return;
        signature = stamp.toString();
        Collections.sort(recent, (a,b) -> Long.compare(Math.max(b.opened,b.modified),Math.max(a.opened,a.modified)));
        LibraryItem selected = null;
        for (LibraryItem item : recent) if (item.id.equals(selection)) selected = item;
        select(selected != null ? selected : recent.isEmpty() ? null : recent.get(0));
        if (!warning.isEmpty()) hero.addView(nav("info","检查资料库状态",false,actions::library));
    }

    private void select(LibraryItem item) {
        if (preview != null) preview.cancel();
        selection = item == null ? "" : item.id;
        hero.removeAllViews();
        hero.addView(label("上次工作",13,true));
        gap(hero,8,true);
        if (item == null) {
            hero.addView(label("还没有打开过资料",21,true));
            gap(hero,6,true);
            hero.addView(label("可以新建笔记，也可以从原版晴阅的 .qyb 备份导入资料。",14,false));
            gap(hero,12,true);
            hero.addView(command("导入整库备份",false,actions::restore));
        } else {
            ImageView paper = new ImageView(getContext());
            paper.setBackgroundColor(AppColors.CANVAS);
            paper.setScaleType(ImageView.ScaleType.FIT_CENTER);
            paper.setContentDescription(item.name + "，第 " + (item.page+1) + " 页预览");
            paper.setOnClickListener(v -> actions.open(item));
            hero.addView(paper,new LayoutParams(-1,dp(split ? 218 : 146)));
            preview = loader.requestPage(item,item.page,dp(430),dp(230),(token,bitmap) -> {
                if (preview == token && bitmap != null) paper.setImageBitmap(bitmap);
            });
            gap(hero,8,true);
            boolean inline=split && getResources().getConfiguration().fontScale<=1.3f;
            LinearLayout footer=inline ? row() : column();
            LinearLayout words=column();
            words.addView(label(item.name,18,true));words.addView(label(location(item),12,false));
            footer.addView(words,inline ? new LayoutParams(0,-2,1) : new LayoutParams(-1,-2));
            gap(footer,8,!inline);
            footer.addView(command(item.isNote() ? "继续书写" : "继续批注",true,() -> actions.open(item)));
            hero.addView(footer);
        }
        queue.removeAllViews();
        queue.addView(label("文档队列",14,true));
        gap(queue,6,true);
        if (recent.isEmpty()) queue.addView(label("最近编辑或打开的资料会出现在这里。",13,false));
        for (int i=0;i<Math.min(5,recent.size());i++) {
            LibraryItem doc = recent.get(i);
            LinearLayout entry = row();
            boolean active = doc.id.equals(selection);
            entry.setBackground(shape(active ? AppColors.SOFT : AppColors.SURFACE,active));
            IconButton glyph = new IconButton(getContext(),doc.isNote() ? "note" : "page",doc.name);
            glyph.setClickable(false);glyph.setFocusable(false);glyph.setLongClickable(false);
            glyph.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            entry.addView(glyph,square());
            LinearLayout words = column();
            TextView name = label(doc.name,14,true);
            name.setMaxLines(2); name.setEllipsize(TextUtils.TruncateAt.END);
            words.addView(name); words.addView(label(location(doc),12,false));
            entry.addView(words,new LayoutParams(0,-2,1));
            entry.setPadding(0,dp(5),dp(7),dp(5));
            entry.setContentDescription("预览 " + doc.name);entry.setSelected(active);
            entry.setOnClickListener(v -> { select(doc); NoteMotion.enter(hero); });
            queue.addView(entry);gap(queue,4,true);
        }
        queue.addView(command("查看全部资料",false,actions::library));
    }

    private String location(LibraryItem doc) {
        if (doc.isNote() && "infinite".equals(doc.paper)) return "无限草稿 · 画布 " + (doc.page+1);
        return (doc.isNote() ? "分页笔记" : doc.format) + "  ·  第 " + (doc.page+1) + " / " + Math.max(doc.pages,1) + " 页";
    }
    @Override protected void onDetachedFromWindow() {
        if (preview != null) preview.cancel();
        super.onDetachedFromWindow();
    }
    private int dp(int value) { return UiMetrics.dp(getContext(),value); }
    private LayoutParams square() { return new LayoutParams(dp(48),dp(48)); }
    private LinearLayout column() { LinearLayout l=new LinearLayout(getContext());l.setOrientation(VERTICAL);return l; }
    private LinearLayout row() { LinearLayout l=new LinearLayout(getContext());l.setGravity(Gravity.CENTER_VERTICAL);return l; }
    private LinearLayout panel() {
        LinearLayout l=column();l.setBackground(shape(AppColors.SURFACE,false));int p=dp(13);l.setPadding(p,p,p,p);return l;
    }
    private GradientDrawable shape(int color, boolean selected) {
        GradientDrawable bg=new GradientDrawable();bg.setColor(color);bg.setCornerRadius(dp(7));
        bg.setStroke(dp(1),selected ? AppColors.ACCENT_DARK : AppColors.BORDER);return bg;
    }
    private TextView label(String text,int sp,boolean strong) {
        TextView t=new TextView(getContext());t.setText(text);t.setTextSize(sp);
        t.setTextColor(strong ? AppColors.INK : AppColors.MUTED);
        if(strong)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;
    }
    private IconButton icon(String kind,String label,Runnable action) {
        IconButton b=new IconButton(getContext(),kind,label);b.setOnClickListener(v -> action.run());return b;
    }
    private Button command(String title,boolean primary,Runnable action) {
        Button b=new Button(getContext());b.setText(title);b.setAllCaps(false);b.setTextSize(14);
        b.setTextColor(primary ? AppColors.ON_ACCENT : AppColors.INK);
        b.setBackground(shape(primary ? AppColors.ACCENT : AppColors.SURFACE,false));
        b.setMinimumHeight(dp(48));b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(12),dp(6),dp(12),dp(6));
        b.setOnClickListener(v -> action.run());return b;
    }
    private View nav(String glyph,String title,boolean active,Runnable action) {
        LinearLayout cell=row();cell.setMinimumHeight(dp(48));
        if (active) cell.setBackground(shape(AppColors.SOFT,false));
        IconButton image=new IconButton(getContext(),glyph,title);
        image.setClickable(false);image.setFocusable(false);image.setLongClickable(false);image.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        cell.addView(image,square());cell.addView(label(title,14,false),new LayoutParams(0,-2,1));
        cell.setOnClickListener(v -> action.run());cell.setContentDescription(title);return cell;
    }
    private void gap(LinearLayout l,int size,boolean vertical) {
        l.addView(new View(getContext()),new LayoutParams(vertical ? 1 : dp(size),vertical ? dp(size) : 1));
    }
}
