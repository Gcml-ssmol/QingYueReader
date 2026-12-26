package cn.qingyue.pdf;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

import cn.qingyue.pdf.NotePenPresets.Preset;
import static cn.qingyue.pdf.NoteDialogs.*;
import static cn.qingyue.pdf.ToolTile.*;

/** One visual vocabulary and the same dragging rules in all three editors. */
final class ToolPalette implements ToolDragScroll.Host {
    enum Page { MORE, EDIT, BOX }
    private final AdaptiveToolbar bar;
    private final Activity c;
    private final ToolbarDraft draft;
    private final Page page;
    private final CardDialog card;
    private final ToolDragScroll scroll;
    private final LinearLayout top,body,bottom;
    private final boolean motion;
    private final int inset;
    private ToolGrid pinned,pens;
    private LinearLayout tray;
    private View empty;
    private TextView guide;
    private String guideText;
    private boolean removing;
    private PopupMenu reset;
    private AlertDialog useConfirmation;

    ToolPalette(AdaptiveToolbar bar,Page page,ToolbarDraft draft) {
        this.bar=bar;
        this.page=page;
        this.draft=draft;
        c=(Activity)bar.getContext();
        motion=NoteMotion.enabled(c);
        scroll=new ToolDragScroll(c);
        top=column(c);
        bottom=column(c);
        card=new CardDialog(c,page==Page.MORE?616:656,24,scroll,top,bottom);
        body=card.body;
        inset=dp(c,c.getResources().getConfiguration().screenWidthDp<460?14:22);
        body.setPadding(inset,dp(c,4),inset,dp(c,18));
        header();
        if(page!=Page.MORE)footer();
        populate();
        card.setOnDismissListener(d->{
            if(reset!=null)reset.dismiss();
            if(useConfirmation!=null)useConfirmation.dismiss();
        });
    }

    void show(){
        if(page==Page.BOX){
            // Keep the pens and a drop target together, even with several rows of pinned tools.
            body.addOnLayoutChangeListener(new View.OnLayoutChangeListener(){
                @Override public void onLayoutChange(View view,int l,int t,int r,int b,int ol,int ot,int or,int ob){
                    if(scroll.getHeight()<=0||tray.getHeight()<=0)return;
                    view.removeOnLayoutChangeListener(this);
                    int visible=Math.min(scroll.getHeight()/3,pinned.getChildCount()==0?
                            dp(c,84):pinned.getChildAt(pinned.getChildCount()-1).getHeight()+dp(c,17));
                    if(tray.getBottom()+dp(c,206)>scroll.getHeight())
                        scroll.scrollTo(0,Math.max(0,tray.getBottom()-visible));
                }
            });
        }
        card.show();
        if(motion)NoteMotion.enter(body);
    }
    void dismiss(){card.dismiss();}
    static int warm(){return AppColors.isDark()?0xff392a21:0xfffff3e7;}
    private LinearLayout.LayoutParams params(int w,int h){
        return new LinearLayout.LayoutParams(w,h);
    }
    private LinearLayout.LayoutParams flex(){return new LinearLayout.LayoutParams(0,-2,1f);}
    private void space(LinearLayout row,int w){row.addView(new View(c),params(dp(c,w),1));}
    private TextView title(String text,int size){
        TextView v=label(c,text,size,AppColors.INK);
        v.setTypeface(null,Typeface.BOLD);
        v.setIncludeFontPadding(false);
        if(android.os.Build.VERSION.SDK_INT>=28)v.setAccessibilityHeading(true);
        return v;
    }
    private GradientDrawable box(int fill,int radius,int border){
        GradientDrawable surface=new GradientDrawable();
        surface.setColor(fill);
        surface.setCornerRadius(dp(c,radius));
        if(border!=0)surface.setStroke(Math.max(1,dp(c,1)),border);
        return surface;
    }
    private RippleDrawable touch(int fill,int radius){
        return new RippleDrawable(ColorStateList.valueOf(AppColors.isDark()?0x28ffffff:0x1d945122),
                box(fill,radius,0),null);
    }
    private TextView action(String text,String icon,int mode,Runnable what){
        boolean primary=mode==2;
        int ink=primary?AppColors.ON_ACCENT:mode==0?AppColors.MUTED:AppColors.ACCENT_DARK;
        TextView button=label(c,text,primary?16:mode==0?15:14,ink);
        button.setGravity(Gravity.CENTER);
        button.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        button.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        button.setIncludeFontPadding(false);
        button.setFocusable(true);
        button.setMinimumHeight(dp(c,48));
        button.setMinimumWidth(dp(c,48));
        int pad=dp(c,primary?22:mode==0?10:9);
        button.setPadding(pad,dp(c,6),pad,dp(c,6));
        if(icon!=null) {
            Drawable glyph=LineIcons.get(c,icon);
            if(glyph!=null){
                glyph.setTint(ink);glyph.setBounds(0,0,dp(c,19),dp(c,19));
                button.setCompoundDrawablePadding(dp(c,6));
                button.setCompoundDrawablesRelative(glyph,null,null,null);
                if(mode==3)button.setMinWidth((int)Math.ceil(button.getPaint().measureText(text))+2*pad+dp(c,27));
            }
        }
        button.setBackground(touch(primary?AppColors.ACCENT:mode==1?warm():AppColors.SURFACE,14));
        button.setOnClickListener(v->what.run());
        button.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View host,AccessibilityNodeInfo info){
                super.onInitializeAccessibilityNodeInfo(host,info);
                info.setClassName("android.widget.Button");
            }
        });
        return button;
    }
    private boolean compact(){
        float font=c.getResources().getConfiguration().fontScale;
        return c.getResources().getConfiguration().screenWidthDp<Math.round(378*font);
    }
    private void header(){
        int gap=dp(c,10);
        top.setPadding(inset,gap,inset,page==Page.MORE?dp(c,6):dp(c,12));
        LinearLayout heading=row(c);
        if(page==Page.MORE){
            heading.addView(title("更多工具",21),flex());
            TextView customize=action(compact()?"自定义":"自定义工具栏","configure",1,
                    ()->card.complete(()->bar.open(Page.EDIT)));
            customize.setContentDescription("自定义工具栏");
            heading.addView(customize);
            space(heading,3);
            IconButton close=new IconButton(c,"close","关闭");
            close.setTint(AppColors.MUTED);
            close.setOnClickListener(v->dismiss());
            heading.addView(close,params(dp(c,48),dp(c,48)));
            top.addView(heading);
            return;
        }
        boolean box=page==Page.BOX;
        heading.setMinimumHeight(dp(c,42));
        heading.addView(title(box?"常用笔盒":"自定义工具栏",21),flex());
        if(!compact()){
            TextView scope=label(c,"笔记、草稿与 PDF 共用",12,AppColors.MUTED);
            heading.addView(scope);
        }
        top.addView(heading);
        guideText=box?"轻点用笔，长按拖动排序或上移":"长按拖动排序，轻点添加或移出";
        guide=label(c,guideText,13,AppColors.MUTED);
        guide.setLineSpacing(dp(c,2),1);
        top.addView(guide);
    }
    private void footer(){
        bottom.addView(divider(),params(-1,1));
        LinearLayout row=row(c);
        row.setPadding(inset,dp(c,10),inset,dp(c,12));
        if(page==Page.EDIT){
            TextView restore=action(compact()?"恢复":"恢复布局",compact()?null:"restore",3,null);
            restore.setContentDescription("恢复布局");
            restore.setOnClickListener(v->{
                reset=new PopupMenu(c,v);
                reset.getMenu().add(0,1,1,"恢复默认");
                reset.getMenu().add(0,2,2,"原完整布局");
                reset.setOnMenuItemClickListener(item->{
                    draft.reset(item.getItemId()==2);
                    refresh();
                    scroll.scrollTo(0,0);
                    return true;
                });
                reset.show();
            });
            row.addView(restore);
        }
        row.addView(new View(c),new LinearLayout.LayoutParams(0,1,1));
        row.addView(action("取消",null,0,this::dismiss));
        space(row,8);
        row.addView(action("完成",null,2,()->{if(bar.save(draft))dismiss();}));
        bottom.addView(row);
    }
    private View divider(){
        View v=new View(c);
        v.setBackgroundColor(AppColors.BORDER);
        return v;
    }
    private void populate(){
        if(page==Page.MORE){overflow();return;}
        tray=column(c);
        tray.setPadding(dp(c,8),dp(c,8),dp(c,8),dp(c,9));
        tray.setBackground(box(warm(),18,AppColors.isDark()?0xff574032:0xfff4dfc9));
        LinearLayout heading=row(c);
        heading.setPadding(dp(c,6),dp(c,3),dp(c,6),dp(c,5));
        heading.addView(title("我的工具栏",16));
        space(heading,8);
        TextView count=label(c,Integer.toString(draft.pinned.size()),13,AppColors.ACCENT_DARK);
        count.setTypeface(null,Typeface.BOLD);
        count.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        heading.addView(count,flex());
        int fit=bar.capacity(draft.pinned);
        if(fit<draft.pinned.size()&&!compact()){
            heading.addView(label(c,"当前可放 "+fit+" 项，其余在更多",12,AppColors.ACCENT_DARK));
        }
        tray.addView(heading);
        pinned=new ToolGrid(c,8,68,motion);
        for(String id:draft.pinned)addTile(pinned,id,MINUS);
        FrameLayout well=new FrameLayout(c);
        well.addView(pinned,new FrameLayout.LayoutParams(-1,-2));
        empty=null;
        if(draft.pinned.isEmpty()){
            TextView note=label(c,"拖动工具到这里",14,AppColors.ACCENT_DARK);
            note.setGravity(Gravity.CENTER);
            well.addView(note,new FrameLayout.LayoutParams(-1,-1));
            empty=note;
        }
        tray.addView(well,params(-1,-2));
        body.addView(tray,params(-1,-2));
        pens=null;
        if(page==Page.EDIT){
            ArrayList<String> tools=new ArrayList<>();
            for(String id:bar.toolIds()){
                if(!isPen(id)&&!draft.pinned.contains(id))tools.add(id);
            }
            if(!tools.isEmpty()){
                section("可添加工具",null);
                ToolGrid hidden=new ToolGrid(c,8,68,motion);
                for(String id:tools)addTile(hidden,id,ADD);
                body.addView(hidden,params(-1,-2));
            }
        }
        penSections();
        scroll.connect(this,top,tray,pinned,pens);
    }
    private void refresh(){
        body.removeAllViews();
        populate();
    }
    private boolean isPen(String id){return id.startsWith("quick")||ToolbarDraft.favorite(id);}
    private void section(String label,View action){section(body,label,action);}
    private void section(LinearLayout panel,String label,View action){
        LinearLayout heading=row(c);
        heading.setPadding(dp(c,3),dp(c,10),0,dp(c,5));
        heading.setMinimumHeight(dp(c,panel==body?48:63));
        heading.addView(title(label,16),flex());
        if(action!=null)heading.addView(action);
        panel.addView(heading,params(-1,-2));
    }
    private void penSections(){
        android.content.res.Configuration cfg=c.getResources().getConfiguration();
        boolean quick=false;
        for(String key:bar.toolIds())if(key.startsWith("quick")&&
                (page!=Page.EDIT||!draft.pinned.contains(key)))quick=true;
        if(page!=Page.BOX && quick && !draft.pens.isEmpty() && draft.pens.size()<=3 &&
                cfg.screenWidthDp>=600 && cfg.fontScale<=1.09f){
            LinearLayout row=row(c);
            row.setGravity(Gravity.TOP);
            LinearLayout left=column(c),right=column(c);
            row.addView(left,flex());
            space(row,16);
            row.addView(right,flex());
            body.addView(row,params(-1,-2));
            penShelf(left);
            quickShelf(right);
        }else{
            penShelf(body);
            quickShelf(body);
        }
    }
    private void penShelf(LinearLayout panel){
        if(page==Page.MORE){
            section(panel,"我的笔盒",action("整理笔盒","penbox",3,()->card.complete(()->bar.open(Page.BOX))));
        }else if(page==Page.BOX){
            TextView mode=action(removing?"完成移除":compact()?"移除":"移除画笔",removing?"tick":"trash",3,()->{
                removing=!removing;
                refresh();
            });
            mode.setContentDescription(removing?"完成移除":"移除画笔");
            section(panel,"我的笔  "+draft.pens.size()+"/"+NotePenPresets.LIMIT,draft.pens.isEmpty()?null:mode);
        }else{
            if(draft.pens.isEmpty())return;
            section(panel,"我的笔盒",null);
        }
        if(!draft.pens.isEmpty()){
            pens=new ToolGrid(c,6,panel==body?83:74,motion);
            for(Preset p:draft.pens){
                String key=ToolbarDraft.id(p);
                int badge=removing?REMOVE:draft.pinned.contains(key)?CHECK:page==Page.EDIT?ADD:NONE;
                addTile(pens,key,badge);
            }
            panel.addView(pens,params(-1,-2));
        }else if(page==Page.MORE){
            panel.addView(label(c,"选择画笔后，可在笔盒里收藏它的颜色和粗细。",13,AppColors.MUTED));
        }
        if(page==Page.BOX){
            gap(panel,6);
            Preset current=bar.currentPen();
            boolean already=current!=null&&NotePenPresets.contains(draft.pens,current);
            boolean full=draft.pens.size()>=NotePenPresets.LIMIT;
            String caption=removing?"点按要移除的笔，完成后保存":current==null?"先选择一支笔，再收藏它":already?"当前笔已收藏":full?"笔盒已满，可先移除画笔":"收藏当前笔";
            TextView add=action(caption,already?"tick":"newpen",1,()->{
                if(draft.add(current)){
                    refresh();
                    scroll.announceForAccessibility("已加入笔盒，点完成保存");
                }
            });
            add.setEnabled(!removing&&current!=null&&!already&&!full);
            if(!add.isEnabled())add.setTextColor(AppColors.MUTED);
            panel.addView(add,params(-1,-2));
        }
    }
    private void quickShelf(LinearLayout panel){
        ToolGrid quick=new ToolGrid(c,6,panel==body?83:74,motion);
        for(String key:bar.toolIds())if(key.startsWith("quick")){
            boolean in=draft.pinned.contains(key);
            if(in&&page==Page.EDIT)continue;
            addTile(quick,key,page==Page.EDIT?ADD:in?CHECK:NONE);
        }
        if(quick.getChildCount()>0){
            section(panel,"快捷笔",null);
            panel.addView(quick,params(-1,-2));
        }
    }

    private void overflow(){
        ArrayList<String> insert=new ArrayList<>();
        if(bar.ready("image"))insert.add("image");
        if(bar.ready("browseFiles"))insert.add("browseFiles");
        cards(insert);
        ToolGrid tools=new ToolGrid(c,7,71,motion);
        for(String id:bar.toolIds()){
            if("image".equals(id)||"penbox".equals(id)||isPen(id)||!bar.hidden(id))continue;
            addTile(tools,id,bar.active(id)?CHECK:NONE);
        }
        if(bar.ready("paste"))addTile(tools,"paste",NONE);
        if(tools.getChildCount()>0){
            section("绘制与编辑",null);
            body.addView(tools,params(-1,-2));
        }
        penSections();
        if(bar.ready("writing")){
            gap(body,10);
            body.addView(divider(),params(-1,1));
            gap(body,12);
            cards(java.util.Arrays.asList("writing","eraseFilter"));
        }
    }
    private void cards(List<String> keys){
        if(keys.isEmpty())return;
        ToolGrid pair=new ToolGrid(c,2,143,motion);
        for(String key:keys){
            String label;
            switch(key){
                case "image":label="手机相册";break;
                case "browseFiles":label="文件插图";break;
                case "writing":label="书写手感";break;
                default:label="橡皮设置";
            }
            ToolTile tile=new ToolTile(c,key,label,null,NONE,true);
            tile.setContentDescription(bar.label(key));
            tile.setBackground(touch(AppColors.BACKGROUND,14));
            tile.setOnClickListener(v->invoke(key));
            pair.addView(tile);
        }
        body.addView(pair,params(-1,-2));
    }
    private void invoke(String key){card.complete(()->bar.runAction(key));}
    private Preset pen(String id){
        return ToolbarDraft.favorite(id)?draft.pen(id):bar.quick(id);
    }
    private void addTile(ToolGrid parent,String id,int badge){
        Preset p=pen(id);
        boolean saved=ToolbarDraft.favorite(id);
        String title=saved?NotePenPresets.name(p.tool):bar.shortLabel(id);
        ToolTile tile=new ToolTile(c,id,title,p,badge,false);
        parent.addView(tile);
        boolean above=parent==pinned;
        String spoken=saved?"笔盒 "+(draft.penIndex(id)+1)+"，"+p.title():bar.label(id);
        if(page==Page.MORE){
            tile.setContentDescription(spoken);
            tile.setOnClickListener(v->invoke(id));
            return;
        }
        boolean removeMode=removing&&parent==pens;
        boolean toUse=page==Page.BOX&&!above&&!removeMode;
        String what=removeMode?"从笔盒移除":toUse?"使用":above||draft.pinned.contains(id)?"移出工具栏":"添加到工具栏";
        tile.setContentDescription(what+"，"+spoken);
        tile.setOnClickListener(v->{
            if(removeMode){
                draft.removePen(id);
                if(draft.pens.isEmpty())removing=false;
                refresh();
            }else if(toUse)use(p);
            else toggle(id);
        });
        if(removeMode)return;
        tile.setOnLongClickListener(v->scroll.begin(tile));
        accessibleMoves(parent,tile);
    }
    private void use(Preset p){
        if(p==null)return;
        if(draft.matches(draft.order(),draft.box())){
            card.complete(()->bar.applyPen(p));
            return;
        }
        useConfirmation=new AlertDialog.Builder(c).setTitle("保存调整并使用这支笔？")
                .setNegativeButton("取消",null)
                .setPositiveButton("保存并使用",(d,i)->{
                    if(bar.save(draft))card.complete(()->bar.applyPen(p));
                }).show();
    }
    private void toggle(String id){
        boolean remove=draft.pinned.remove(id);
        if(!remove)draft.place(id,draft.pinned.size());
        refresh();
        scroll.announceForAccessibility(remove?"已移出工具栏":"已添加到工具栏");
    }
    private void accessibleMoves(ToolGrid parent,ToolTile tile){
        boolean sortable=parent==pinned || parent==pens;
        int index=parent.getChildCount()-1;
        boolean box=page==Page.BOX&&parent!=pinned;
        if(!sortable&&!box)return;
        tile.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View host,AccessibilityNodeInfo info){
                super.onInitializeAccessibilityNodeInfo(host,info);
                if(sortable&&index>0)info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD,"向前移动"));
                if(sortable&&index+1<parent.getChildCount())info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD,"向后移动"));
                if(box)info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                        AccessibilityNodeInfo.ACTION_LONG_CLICK,draft.pinned.contains(tile.key)?"移出工具栏":"添加到工具栏"));
            }
            @Override public boolean performAccessibilityAction(View host,int action,Bundle args){
                if(box && action==AccessibilityNodeInfo.ACTION_LONG_CLICK){toggle(tile.key);return true;}
                if(sortable && (action==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD||action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)){
                    int to=index+(action==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD?-1:1);
                    if(to<0||to>=parent.getChildCount())return false;
                    dropped(tile.key,parent,to);
                    return true;
                }
                return super.performAccessibilityAction(host,action,args);
            }
        });
        tile.setOnKeyListener((v,key,event)->{
            if(!event.isCtrlPressed()||event.getAction()!=KeyEvent.ACTION_DOWN)return false;
            if(box&&key==KeyEvent.KEYCODE_ENTER){toggle(tile.key);return true;}
            if(!sortable || (key!=KeyEvent.KEYCODE_DPAD_LEFT&&key!=KeyEvent.KEYCODE_DPAD_RIGHT))return false;
            int to=index+(key==KeyEvent.KEYCODE_DPAD_LEFT?-1:1);
            if(to<0||to>=parent.getChildCount())return false;
            boolean above=parent==pinned;
            dropped(tile.key,parent,to);
            (above?pinned:pens).getChildAt(to).requestFocus();
            return true;
        });
    }
    @Override public void pinHint(boolean visible,boolean active){
        if(visible){
            guide.setHeight(guide.getHeight());
            guide.setText(active?"松开，固定在最前":"拖到这里，固定在最前");
            guide.setTextColor(active?AppColors.ON_ACCENT:AppColors.ACCENT_DARK);
            guide.setGravity(Gravity.CENTER);
            guide.setBackground(box(active?AppColors.ACCENT:warm(),8,0));
        }else{
            guide.setMinHeight(0);guide.setMaxHeight(Integer.MAX_VALUE);
            guide.setText(guideText);
            guide.setTextColor(AppColors.MUTED);
            guide.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            guide.setBackground(null);
        }
    }
    @Override public void holding(boolean hold){
        card.holdSize=hold;
        if(empty!=null)empty.setVisibility(hold?View.INVISIBLE:View.VISIBLE);
    }
    @Override public void dropped(String id,ToolGrid target,int slot){
        boolean changed=target==pinned?(slot<0?draft.pinned.remove(id):draft.place(id,slot)):draft.movePen(id,slot);
        if(!changed)return;
        refresh();
        scroll.announceForAccessibility(slot<0?"已移出工具栏":"已移至第 "+(slot+1)+" 位");
    }
}
