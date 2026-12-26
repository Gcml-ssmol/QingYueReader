package cn.qingyue.pdf;

import static cn.qingyue.pdf.NoteDialogs.*;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/** Compact document cards shared by the library's manage, rename and remove flows. */
public final class DocumentDialogs {
    private static final int REMOVE = 0xffb75448;
    private static final int REMOVE_SOFT = 0xffffeeea;
    private DocumentDialogs() { }

    public interface Rename { void changed(String name); }
    public interface Organization { void changed(String folder, List<String> tags); }
    public interface ImportOption { void chosen(boolean keepOriginal); }
    public interface ImportOptionWithLayout {
        void chosen(boolean keepOriginal,DocumentImport.LayoutOptions options);
    }

    /** A lifecycle-replaceable task card. The worker is owned outside the Activity. */
    public static final class TaskDialog {
        private final CardDialog dialog;
        private final TextView stage, detail;
        private final ProgressBar progress;
        private final Button cancel;
        TaskDialog(CardDialog dialog, TextView stage, TextView detail, ProgressBar progress, Button cancel) {
            this.dialog=dialog;this.stage=stage;this.detail=detail;this.progress=progress;this.cancel=cancel;
        }
        public Dialog dialog(){return dialog;}
        public void update(String title,String message,int percent){
            stage.setText(safe(title));detail.setText(safe(message));
            progress.setIndeterminate(percent<0);if(percent>=0)progress.setProgress(Math.max(0,Math.min(100,percent)));
        }
        public void setCancellationEnabled(boolean enabled){if(cancel!=null){cancel.setEnabled(enabled);cancel.setVisibility(enabled?View.VISIBLE:View.GONE);}}
        public void dismiss(){if(dialog.isShowing())dialog.dismiss();}
    }

    public static Dialog actions(Activity activity, String name, String metadata,
            int page1Based, int total, Runnable read, Runnable rename, Runnable remove) {
        return actions(activity,name,metadata,page1Based,total,false,"PDF",read,rename,remove);
    }
    public static Dialog actions(Activity activity, String name, String metadata,
            int page1Based, int total, boolean note, String format, Runnable read, Runnable rename, Runnable remove) {
        CardDialog dialog = new CardDialog(activity);
        LinearLayout body = dialog.body;
        LinearLayout heading = row(activity);
        TextView badge = label(activity, note?"笔记":format, 14, AppColors.ACCENT_DARK);
        badge.setTypeface(null, 1);
        badge.setGravity(Gravity.CENTER);
        GradientDrawable cover = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xffffedda, 0xffffd7b6});
        cover.setCornerRadius(dp(activity, 13));
        badge.setBackground(cover);
        heading.addView(badge, new LinearLayout.LayoutParams(dp(activity, 54), dp(activity, 66)));

        LinearLayout document = column(activity);
        document.setPadding(dp(activity, 13), dp(activity, 3), dp(activity, 4), dp(activity, 3));
        TextView title = label(activity, safe(name), 17, AppColors.INK);
        title.setTypeface(null, 1);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        document.addView(title, new LinearLayout.LayoutParams(-1, -2));
        TextView detail = label(activity, safe(metadata), 12, AppColors.MUTED);
        LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(-1, -2);
        detailParams.topMargin = dp(activity, 6);
        document.addView(detail, detailParams);
        heading.addView(document, new LinearLayout.LayoutParams(0, -2, 1));
        addClose(dialog, heading);
        body.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        gap(body, 22);

        int count = Math.max(1, total);
        int page = Math.max(1, Math.min(page1Based, count));
        LinearLayout reading = row(activity);
        TextView progressLabel = label(activity, "阅读至第 " + page + " / " + count + " 页", 12, AppColors.MUTED);
        reading.addView(progressLabel, new LinearLayout.LayoutParams(0, -2, 1));
        TextView percent = label(activity, Math.round(page * 100f / count) + "%", 12, AppColors.ACCENT_DARK);
        reading.addView(percent, new LinearLayout.LayoutParams(-2, -2));
        if(!note)body.addView(reading);
        if(!note)gap(body, 8);
        ProgressBar progress = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);
        progress.setProgress(Math.round(page * 1000f / count));
        progress.setProgressTintList(ColorStateList.valueOf(AppColors.ACCENT));
        progress.setProgressBackgroundTintList(ColorStateList.valueOf(AppColors.SOFT));
        if(!note)body.addView(progress, new LinearLayout.LayoutParams(-1, dp(activity, 4)));
        if(!note)gap(body, 19);

        LinearLayout continueButton = row(activity);
        continueButton.setGravity(Gravity.CENTER);
        continueButton.setPadding(dp(activity, 12), dp(activity, 9), dp(activity, 12), dp(activity, 9));
        continueButton.setMinimumHeight(dp(activity, 52));
        continueButton.addView(decoration(activity, "book", AppColors.ON_ACCENT), new LinearLayout.LayoutParams(dp(activity, 28), dp(activity, 30)));
        TextView continueLabel = label(activity, note?"继续记录":"继续阅读", 16, AppColors.ON_ACCENT);
        continueLabel.setTypeface(null, 1);
        continueLabel.setPadding(dp(activity, 9), 0, 0, 0);
        continueButton.addView(continueLabel);
        makeAction(continueButton, AppColors.ACCENT, note?"继续记录":"继续阅读", () -> dialog.complete(read));
        body.addView(continueButton, new LinearLayout.LayoutParams(-1, -2));
        gap(body, 18);

        LinearLayout renameRow = operation(activity, "rename", "重命名", "修改文档显示名称", false);
        makeAction(renameRow, AppColors.BACKGROUND, "重命名，修改文档显示名称", () -> dialog.complete(rename));
        body.addView(renameRow, new LinearLayout.LayoutParams(-1, -2));
        gap(body, 10);
        String removeTitle=note?"删除笔记":"移除文档",removeHint=note?"同时删除笔迹、图形与插入的图片":"原始文档文件不受影响";
        LinearLayout removeRow = operation(activity, "trash", removeTitle, removeHint, true);
        makeAction(removeRow, REMOVE_SOFT, removeTitle+"，"+removeHint, () -> dialog.complete(remove));
        body.addView(removeRow, new LinearLayout.LayoutParams(-1, -2));
        dialog.show();
        return dialog;
    }

    /** Full library actions. Removal means moving to the recoverable trash. */
    public static Dialog libraryActions(Activity activity,String name,String metadata,int page1Based,int total,
            boolean note,String format,boolean favorite,String folder,List<String> tags,Runnable read,
            Runnable rename,Runnable organize,Runnable toggleFavorite,Runnable moveToTrash){
        CardDialog dialog=new CardDialog(activity);LinearLayout body=dialog.body;
        LinearLayout heading=row(activity);
        TextView badge=label(activity,note?"笔记":safe(format),14,AppColors.ACCENT_DARK);
        badge.setTypeface(null,1);
        badge.setGravity(Gravity.CENTER);
        badge.setMaxLines(2);
        badge.setEllipsize(TextUtils.TruncateAt.END);
        int[] shades=AppColors.isDark()?new int[]{0xff503624,0xff382b25}:new int[]{0xffffefdc,0xffffdfbe};
        GradientDrawable cover=new GradientDrawable(GradientDrawable.Orientation.TL_BR,shades);
        cover.setCornerRadius(dp(activity,12));
        badge.setBackground(cover);
        heading.addView(badge,new LinearLayout.LayoutParams(dp(activity,56),dp(activity,68)));
        LinearLayout copy=column(activity);
        copy.setPadding(dp(activity,14),0,dp(activity,4),0);
        TextView title=label(activity,safe(name),18,AppColors.INK);
        title.setTypeface(null,1);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(title);
        String details=safe(metadata);
        if(!note&&total>0)details+=" · 第 "+Math.max(1,Math.min(page1Based,total))+" 页";
        TextView meta=label(activity,details,13,AppColors.MUTED);
        meta.setMaxLines(2);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        gap(copy,4);
        copy.addView(meta);
        String organization=folder==null||folder.trim().isEmpty()?"未分类":folder.trim();
        if(tags!=null&&!tags.isEmpty())organization+=" · "+TextUtils.join(" / ",tags);
        TextView organized=label(activity,organization,12,AppColors.ACCENT_DARK);
        organized.setSingleLine();
        organized.setEllipsize(TextUtils.TruncateAt.END);
        gap(copy,3);
        copy.addView(organized);
        heading.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
        addClose(dialog,heading);
        body.addView(heading);
        gap(body,10);
        libraryButton(dialog,note?"resume":"book",note?"继续记录":"继续阅读",
                note?"打开可编辑笔记":"从上次位置继续",true,false,read);
        libraryButton(dialog,favorite?"starred":"star",favorite?"取消收藏":"加入收藏",
                favorite?"从收藏筛选中移除":"在收藏中快速找到",false,false,toggleFavorite);
        libraryButton(dialog,"organize","整理分类","设置文件夹与标签",false,false,organize);
        libraryButton(dialog,"editname","重命名","修改资料库显示名称",false,false,rename);
        libraryButton(dialog,"trash","移入最近删除","可在最近删除中恢复",false,true,moveToTrash);
        dialog.show();return dialog;
    }

    /** Equal side slots keep the label on the button's true centre, including at large font scales. */
    private static void libraryButton(CardDialog dialog,String icon,String title,String hint,
                                      boolean primary,boolean warning,Runnable action){
        Activity context=dialog.owner;
        int danger=AppColors.isDark()?0xffffaea2:0xffa8372a;
        int fill=primary?AppColors.ACCENT:warning?(AppColors.isDark()?0xff422925:0xfffff1ee):AppColors.BACKGROUND;
        int ink=primary?AppColors.ON_ACCENT:warning?danger:AppColors.INK;
        int symbol=primary||warning?ink:AppColors.ACCENT_DARK;
        LinearLayout button=row(context);
        int inset=dp(context,10),slot=dp(context,38);
        button.setPadding(inset,inset,inset,inset);
        button.setMinimumHeight(dp(context,primary?62:58));
        button.addView(decoration(context,icon,symbol),new LinearLayout.LayoutParams(slot,slot));
        TextView text=label(context,title,primary?19:17,ink);
        text.setTypeface(null,android.graphics.Typeface.BOLD);
        text.setIncludeFontPadding(false);
        text.setGravity(Gravity.CENTER);
        text.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        button.addView(text,new LinearLayout.LayoutParams(0,-2,1));
        button.addView(decoration(context,"right",primary||warning?ink:AppColors.MUTED),
                new LinearLayout.LayoutParams(slot,slot));
        makeAction(button,fill,title+"，"+hint,()->dialog.complete(action));
        if(android.os.Build.VERSION.SDK_INT>=26)button.setTooltipText(hint);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
        params.topMargin=dp(context,10);
        dialog.body.addView(button,params);
    }

    public static Dialog organize(Activity activity,String currentFolder,List<String> currentTags,Organization callback){
        CardDialog dialog=new CardDialog(activity);addTitle(dialog,"整理文档","settings",AppColors.ACCENT_DARK);gap(dialog.body,12);
        dialog.body.addView(label(activity,"文件夹",12,AppColors.MUTED));gap(dialog.body,7);
        EditText folder=input(activity,"例如：高等数学",80);folder.setText(safe(currentFolder));dialog.body.addView(folder);
        gap(dialog.body,15);dialog.body.addView(label(activity,"标签",12,AppColors.MUTED));gap(dialog.body,7);
        EditText tags=input(activity,"用逗号分隔，例如：重点, 期末",240);tags.setSingleLine(false);tags.setMaxLines(3);tags.setText(currentTags==null?"":TextUtils.join(", ",currentTags));dialog.body.addView(tags);
        gap(dialog.body,8);TextView hint=label(activity,"文件夹可留空。标签自动去重，最多 20 个，每个最多 30 个字符。",11,AppColors.MUTED);hint.setLineSpacing(dp(activity,3),1f);dialog.body.addView(hint);gap(dialog.body,22);
        Runnable save=()->{String value=folder.getText().toString().trim();LinkedHashSet<String> unique=new LinkedHashSet<>();
            for(String raw:tags.getText().toString().split("[,，\\n]")){String tag=raw.trim();if(tag.isEmpty())continue;if(tag.length()>30){tags.setError("每个标签最多 30 个字符");return;}if(unique.size()<20)unique.add(tag);}
            dialog.complete(callback==null?null:()->callback.changed(value,new ArrayList<>(unique)));};
        addButtons(dialog,"保存整理",AppColors.ACCENT,AppColors.ON_ACCENT,save);dialog.show();return dialog;
    }

    public static Dialog importOptions(Activity activity,String name,boolean convertible,ImportOption callback){
        CardDialog dialog=new CardDialog(activity);addTitle(dialog,"导入文档","book",AppColors.ACCENT_DARK);gap(dialog.body,12);
        TextView filename=label(activity,safe(name),15,AppColors.INK);filename.setTypeface(null,1);filename.setMaxLines(2);filename.setEllipsize(TextUtils.TruncateAt.END);dialog.body.addView(filename);gap(dialog.body,10);
        TextView explanation=label(activity,convertible?"EPUB / Word / TXT 会按正文重排为可批注 PDF。EPUB 按章节顺序阅读，图片仅保留说明文字，暂不还原原字体和 CSS；不支持受 DRM 保护的正文。":"PDF 将复制到晴阅本地资料库。",13,AppColors.MUTED);explanation.setLineSpacing(dp(activity,4),1f);dialog.body.addView(explanation);
        CheckBox keep=new CheckBox(activity);keep.setText("同时保留原始文件附件");keep.setTextColor(AppColors.INK);keep.setTextSize(13);keep.setChecked(convertible);keep.setEnabled(convertible);keep.setPadding(0,dp(activity,12),0,dp(activity,8));dialog.body.addView(keep);
        gap(dialog.body,15);addButtons(dialog,"开始导入",AppColors.ACCENT,AppColors.ON_ACCENT,()->dialog.complete(callback==null?null:()->callback.chosen(keep.isChecked())));dialog.show();return dialog;
    }

    /** New inputs only: a fixed PDF is copied without reflow regardless of these controls. */
    public static Dialog importOptions(Activity activity,String name,boolean convertible,
            ImportOptionWithLayout callback){
        CardDialog dialog=new CardDialog(activity);addTitle(dialog,"导入文档","book",AppColors.ACCENT_DARK);gap(dialog.body,12);
        TextView filename=label(activity,safe(name),15,AppColors.INK);filename.setTypeface(null,1);filename.setMaxLines(2);filename.setEllipsize(TextUtils.TruncateAt.END);dialog.body.addView(filename);gap(dialog.body,10);
        TextView explanation=label(activity,convertible?"EPUB / Word / TXT 将生成新的可批注 PDF；此选项不修改已有 PDF 或批注。原字体、CSS 与图片版式不保证还原。":"PDF 会按原页复制到本地资料库，不重排正文。",13,AppColors.MUTED);
        explanation.setLineSpacing(dp(activity,4),1f);dialog.body.addView(explanation);
        DocumentImport.LayoutOptions defaults=DocumentImport.LayoutOptions.defaultFor(activity);
        RadioGroup pages=new RadioGroup(activity);pages.setOrientation(RadioGroup.HORIZONTAL);
        RadioButton phone=radio(activity,"手机阅读",10101),a4=radio(activity,"标准 A4",10102);
        pages.addView(phone,new RadioGroup.LayoutParams(0,-2,1));pages.addView(a4,new RadioGroup.LayoutParams(0,-2,1));
        pages.check(defaults.page==DocumentImport.PagePreset.PHONE?phone.getId():a4.getId());
        RadioGroup sizes=new RadioGroup(activity);sizes.setOrientation(RadioGroup.HORIZONTAL);
        RadioButton small=radio(activity,"小",10201),medium=radio(activity,"中",10202),large=radio(activity,"大",10203);
        sizes.addView(small,new RadioGroup.LayoutParams(0,-2,1));sizes.addView(medium,new RadioGroup.LayoutParams(0,-2,1));sizes.addView(large,new RadioGroup.LayoutParams(0,-2,1));sizes.check(medium.getId());
        if(convertible){gap(dialog.body,12);dialog.body.addView(label(activity,"新文档页面",13,AppColors.INK));dialog.body.addView(pages);gap(dialog.body,8);dialog.body.addView(label(activity,"正文字号",13,AppColors.INK));dialog.body.addView(sizes);}
        CheckBox keep=new CheckBox(activity);keep.setText("同时保留原始文件附件");keep.setTextColor(AppColors.INK);keep.setTextSize(13);keep.setChecked(convertible);keep.setEnabled(convertible);keep.setPadding(0,dp(activity,12),0,dp(activity,8));dialog.body.addView(keep);
        gap(dialog.body,15);addButtons(dialog,"开始导入",AppColors.ACCENT,AppColors.ON_ACCENT,()->{
            DocumentImport.PagePreset page=pages.getCheckedRadioButtonId()==a4.getId()?DocumentImport.PagePreset.A4:DocumentImport.PagePreset.PHONE;
            DocumentImport.FontSize font=sizes.getCheckedRadioButtonId()==small.getId()?DocumentImport.FontSize.SMALL:sizes.getCheckedRadioButtonId()==large.getId()?DocumentImport.FontSize.LARGE:DocumentImport.FontSize.MEDIUM;
            DocumentImport.LayoutOptions chosen=convertible?new DocumentImport.LayoutOptions(page,font):defaults;
            dialog.complete(callback==null?null:()->callback.chosen(keep.isChecked(),chosen));
        });dialog.show();return dialog;
    }
    private static RadioButton radio(Activity owner,String label,int id){
        RadioButton button=new RadioButton(owner);button.setId(id);button.setText(label);button.setTextColor(AppColors.INK);button.setTextSize(13);button.setMinHeight(dp(owner,48));return button;
    }

    public static TaskDialog task(Activity activity,String title,String message,Runnable cancel){
        CardDialog dialog=new CardDialog(activity);dialog.setCancelable(false);dialog.setCanceledOnTouchOutside(false);
        addTitle(dialog,title,"book",AppColors.ACCENT_DARK,false);gap(dialog.body,13);
        TextView stage=label(activity,message,14,AppColors.INK);stage.setTypeface(null,1);dialog.body.addView(stage);gap(dialog.body,7);
        TextView detail=label(activity,"准备中…",12,AppColors.MUTED);detail.setLineSpacing(dp(activity,3),1f);dialog.body.addView(detail);gap(dialog.body,14);
        ProgressBar bar=new ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal);bar.setMax(100);bar.setIndeterminate(true);bar.setProgressTintList(ColorStateList.valueOf(AppColors.ACCENT));bar.setProgressBackgroundTintList(ColorStateList.valueOf(AppColors.SOFT));dialog.body.addView(bar,new LinearLayout.LayoutParams(-1,dp(activity,4)));gap(dialog.body,18);
        Button stop=null;if(cancel!=null){stop=button(activity,"取消",AppColors.BACKGROUND,REMOVE);final Button cancelButton=stop;stop.setOnClickListener(v->{cancelButton.setEnabled(false);stage.setText("正在取消…");cancel.run();});dialog.body.addView(stop);}dialog.show();return new TaskDialog(dialog,stage,detail,bar,stop);
    }

    public static Dialog trashActions(Activity activity,String name,long deletedAt,Runnable restore,Runnable permanent){
        CardDialog dialog=new CardDialog(activity);addTitle(dialog,"最近删除","trash",REMOVE);gap(dialog.body,12);
        TextView title=label(activity,safe(name),16,AppColors.INK);title.setTypeface(null,1);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);dialog.body.addView(title);gap(dialog.body,8);
        dialog.body.addView(label(activity,"删除时间："+new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",java.util.Locale.CHINA).format(new java.util.Date(deletedAt)),12,AppColors.MUTED));gap(dialog.body,18);
        LinearLayout restoreRow=operation(activity,"undo","恢复到资料库","保留原文件夹、标签和批注",false);makeAction(restoreRow,AppColors.SOFT,"恢复到资料库",()->dialog.complete(restore));dialog.body.addView(restoreRow);gap(dialog.body,10);
        LinearLayout deleteRow=operation(activity,"trash","彻底删除","删除正文、批注、笔记图片与附件",true);makeAction(deleteRow,REMOVE_SOFT,"彻底删除",()->dialog.complete(permanent));dialog.body.addView(deleteRow);dialog.show();return dialog;
    }

    public static Dialog confirmPermanent(Activity activity,String name,Runnable confirmed){
        CardDialog dialog=new CardDialog(activity);addTitle(dialog,"彻底删除？","trash",REMOVE);gap(dialog.body,14);
        TextView message=label(activity,"“"+safe(name)+"”及其正文、批注、图片和附件将被永久删除。此操作无法撤销。",14,AppColors.INK);message.setLineSpacing(dp(activity,4),1f);dialog.body.addView(message);gap(dialog.body,22);
        addButtons(dialog,"彻底删除",REMOVE_SOFT,REMOVE,()->dialog.complete(confirmed));dialog.show();return dialog;
    }

    public static Dialog batchActions(Activity activity,int count,Runnable favorite,Runnable organize,Runnable trash){
        CardDialog dialog=new CardDialog(activity);addTitle(dialog,"已选择 "+count+" 项","check",AppColors.ACCENT_DARK);gap(dialog.body,15);
        LinearLayout fav=operation(activity,"sun","加入收藏","批量标记为收藏",false);makeAction(fav,AppColors.BACKGROUND,"批量加入收藏",()->dialog.complete(favorite));dialog.body.addView(fav);gap(dialog.body,9);
        LinearLayout org=operation(activity,"settings","移动与加标签","统一设置文件夹和标签",false);makeAction(org,AppColors.BACKGROUND,"批量整理",()->dialog.complete(organize));dialog.body.addView(org);gap(dialog.body,9);
        LinearLayout remove=operation(activity,"trash","移入最近删除","可稍后逐项恢复",true);makeAction(remove,REMOVE_SOFT,"批量移入最近删除",()->dialog.complete(trash));dialog.body.addView(remove);dialog.show();return dialog;
    }

    public static Dialog about(Activity activity) {
        String version = "暂时无法读取";
        try {
            // Read the installed APK so future releases never display a stale UI version.
            PackageInfo info = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
            if (!TextUtils.isEmpty(info.versionName)) version = info.versionName;
        } catch (PackageManager.NameNotFoundException ignored) { }
        CardDialog dialog = new CardDialog(activity);
        addTitle(dialog, "关于晴阅", "info", AppColors.ACCENT_DARK);
        gap(dialog.body, 22);
        TextView versionLabel = label(activity, "版本号：" + version, 18, AppColors.INK);
        versionLabel.setTextIsSelectable(true);
        dialog.body.addView(versionLabel, new LinearLayout.LayoutParams(-1, -2));
        gap(dialog.body, 24);
        Button close = button(activity, "知道了", AppColors.ACCENT, AppColors.ON_ACCENT);
        close.setOnClickListener(v -> dialog.dismiss());
        dialog.body.addView(close, new LinearLayout.LayoutParams(-1, -2));
        dialog.show();
        return dialog;
    }

    public static Dialog rename(Activity activity, String oldName, Rename callback) {
        CardDialog dialog = new CardDialog(activity);
        addTitle(dialog, "重命名文档", "rename", AppColors.ACCENT_DARK);
        gap(dialog.body, 10);
        TextView hint = label(activity, "修改在晴阅中的显示名称，文档内容不会改变。", 13, AppColors.MUTED);
        hint.setLineSpacing(dp(activity, 3), 1f);
        dialog.body.addView(hint);
        gap(dialog.body, 22);
        dialog.body.addView(label(activity, "文档名称", 12, AppColors.MUTED));
        gap(dialog.body, 8);
        EditText input = new EditText(activity);
        input.setSingleLine(true);
        input.setTextSize(16);
        input.setTextColor(AppColors.INK);
        input.setHintTextColor(AppColors.MUTED);
        input.setHint("输入文档名称");
        input.setContentDescription("文档名称，最多 150 个字符");
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(150)});
        input.setText(safe(oldName));
        input.setSelectAllOnFocus(true);
        input.setPadding(dp(activity, 14), dp(activity, 13), dp(activity, 14), dp(activity, 13));
        GradientDrawable inputBackground = shape(activity, AppColors.BACKGROUND, 14);
        inputBackground.setStroke(dp(activity, 1), AppColors.BORDER);
        input.setBackground(inputBackground);
        dialog.body.addView(input, new LinearLayout.LayoutParams(-1, -2));
        TextView length = label(activity, input.length() + " / 150", 11, AppColors.MUTED);
        length.setGravity(Gravity.RIGHT);
        LinearLayout.LayoutParams lengthParams = new LinearLayout.LayoutParams(-1, -2);
        lengthParams.topMargin = dp(activity, 7);
        dialog.body.addView(length, lengthParams);
        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                length.setText(s.length() + " / 150");
                if (hasVisibleName(s.toString())) input.setError(null);
            }
            public void afterTextChanged(Editable text) { }
        });
        Runnable save = () -> {
            String name = input.getText().toString().trim();
            if (!hasVisibleName(name)) { input.setError("请输入文档名称"); input.requestFocus(); return; }
            dialog.complete(callback == null ? null : () -> callback.changed(name));
        };
        input.setOnEditorActionListener((view, action, event) -> {
            if (action == EditorInfo.IME_ACTION_DONE) { save.run(); return true; }
            return false;
        });
        gap(dialog.body, 24);
        addButtons(dialog, "保存", AppColors.ACCENT, AppColors.ON_ACCENT, save);
        dialog.show();
        input.requestFocus();
        input.post(() -> {
            if (!dialog.isShowing() || activity.isFinishing() || activity.isDestroyed()) return;
            InputMethodManager keyboard = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (keyboard != null) keyboard.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
        });
        return dialog;
    }

    public static Dialog remove(Activity activity, String name, Runnable confirmed) {
        return remove(activity,name,false,confirmed);
    }
    public static Dialog remove(Activity activity, String name, boolean note, Runnable confirmed) {
        CardDialog dialog = new CardDialog(activity);
        addTitle(dialog, note?"删除这本笔记？":"移除这份文档？", "trash", REMOVE);
        gap(dialog.body, 17);
        LinearLayout document = column(activity);
        document.setPadding(dp(activity, 15), dp(activity, 14), dp(activity, 15), dp(activity, 14));
        document.setBackground(shape(activity, AppColors.BACKGROUND, 14));
        TextView filename = label(activity, safe(name), 15, AppColors.INK);
        filename.setTypeface(null, 1);
        filename.setMaxLines(2);
        filename.setEllipsize(TextUtils.TruncateAt.END);
        document.addView(filename);
        dialog.body.addView(document, new LinearLayout.LayoutParams(-1, -2));
        gap(dialog.body, 17);
        TextView message = label(activity, note?"将永久删除这本笔记，包括笔迹、图形和插入的图片。":"将删除晴阅内的文档副本、手写批注和阅读进度。", 14, AppColors.INK);
        message.setLineSpacing(dp(activity, 4), 1f);
        dialog.body.addView(message);
        gap(dialog.body, 9);
        TextView original = label(activity, note?"此操作无法撤销。":"原始文档文件不受影响。", 13, AppColors.MUTED);
        dialog.body.addView(original);
        gap(dialog.body, 25);
        addButtons(dialog, note?"删除笔记":"移除文档", REMOVE_SOFT, REMOVE, () -> dialog.complete(confirmed));
        dialog.show();
        return dialog;
    }

    private static LinearLayout operation(Activity activity, String icon, String title, String subtitle, boolean remove) {
        LinearLayout row = row(activity);
        row.setPadding(dp(activity, 12), dp(activity, 12), dp(activity, 8), dp(activity, 12));
        row.setMinimumHeight(dp(activity, 74));
        IconButton symbol = decoration(activity, icon, remove ? REMOVE : AppColors.ACCENT_DARK);
        symbol.setBackground(shape(activity, remove ? 0xffffdfd7 : AppColors.SOFT, 12));
        row.addView(symbol, new LinearLayout.LayoutParams(dp(activity, 40), dp(activity, 40)));
        LinearLayout label = column(activity);
        label.setPadding(dp(activity, 12), 0, dp(activity, 4), 0);
        TextView titleView = label(activity, title, 15, remove ? REMOVE : AppColors.INK);
        titleView.setTypeface(null, 1);
        label.addView(titleView);
        TextView subtitleView = label(activity, subtitle, 11, remove ? 0xff9b7066 : AppColors.MUTED);
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(-1, -2);
        subtitleParams.topMargin = dp(activity, 4);
        label.addView(subtitleView, subtitleParams);
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(decoration(activity, "right", remove ? 0xffbe9388 : AppColors.MUTED), new LinearLayout.LayoutParams(dp(activity, 24), dp(activity, 30)));
        return row;
    }

    private static void addTitle(CardDialog dialog, String title, String kind, int color) {
        addTitle(dialog,title,kind,color,true);
    }

    private static void addTitle(CardDialog dialog, String title, String kind, int color, boolean closable) {
        LinearLayout heading = row(dialog.owner);
        IconButton symbol = decoration(dialog.owner, kind, color);
        symbol.setBackground(shape(dialog.owner, color == REMOVE ? REMOVE_SOFT : AppColors.SOFT, 12));
        heading.addView(symbol, new LinearLayout.LayoutParams(dp(dialog.owner, 42), dp(dialog.owner, 42)));
        TextView label = label(dialog.owner, title, 18, AppColors.INK);
        label.setTypeface(null, 1);
        label.setPadding(dp(dialog.owner, 11), 0, 0, 0);
        heading.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        if(closable)addClose(dialog, heading);
        dialog.body.addView(heading, new LinearLayout.LayoutParams(-1, -2));
    }

    private static void addClose(CardDialog dialog, LinearLayout heading) {
        IconButton close = new IconButton(dialog.owner, "close", "关闭");
        close.setTint(AppColors.MUTED);
        close.setOnClickListener(v -> dialog.dismiss());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(dialog.owner, 48), dp(dialog.owner, 48));
        params.gravity = Gravity.TOP;
        heading.addView(close, params);
    }

    private static void addButtons(CardDialog dialog, String title, int background, int foreground, Runnable action) {
        LinearLayout buttons = row(dialog.owner);
        Button cancel = button(dialog.owner, "取消", AppColors.BACKGROUND, AppColors.MUTED);
        cancel.setOnClickListener(v -> dialog.dismiss());
        buttons.addView(cancel, new LinearLayout.LayoutParams(0, -2, 1));
        Button positive = button(dialog.owner, title, background, foreground);
        positive.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams positiveParams = new LinearLayout.LayoutParams(0, -2, 1);
        positiveParams.leftMargin = dp(dialog.owner, 12);
        buttons.addView(positive, positiveParams);
        dialog.body.addView(buttons, new LinearLayout.LayoutParams(-1, -2));
    }

    private static Button button(Activity activity, String title, int background, int foreground) {
        Button button = new Button(activity);
        button.setText(title);
        button.setTextSize(15);
        button.setAllCaps(false);
        button.setTextColor(foreground);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(dp(activity, 48));
        button.setMinimumHeight(dp(activity, 48));
        button.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22ad4a14), shape(activity, background, 14), null));
        return button;
    }

    private static EditText input(Activity activity,String hint,int maxLength){
        EditText input=new EditText(activity);input.setSingleLine(true);input.setTextSize(15);input.setTextColor(AppColors.INK);input.setHintTextColor(AppColors.MUTED);input.setHint(hint);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(maxLength)});input.setPadding(dp(activity,14),dp(activity,12),dp(activity,14),dp(activity,12));
        GradientDrawable background=shape(activity,AppColors.BACKGROUND,14);background.setStroke(dp(activity,1),AppColors.BORDER);input.setBackground(background);return input;
    }

    private static void makeAction(LinearLayout view, int color, String label, Runnable action) {
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22ad4a14), shape(view.getContext(), color, 15), null));
        view.setFocusable(true);
        view.setContentDescription(label);
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        });
        view.setOnClickListener(v -> action.run());
    }

    private static IconButton decoration(Activity activity, String kind, int color) {
        IconButton icon = new IconButton(activity, kind, "");
        icon.setTint(color);
        icon.setOnLongClickListener(null);
        icon.setLongClickable(false);
        icon.setClickable(false);
        icon.setFocusable(false);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return icon;
    }

    private static boolean hasVisibleName(String value) {
        for (int offset = 0; offset < value.length();) {
            int cp = value.codePointAt(offset);
            if (!Character.isWhitespace(cp) && !Character.isSpaceChar(cp) && Character.getType(cp) != Character.FORMAT) return true;
            offset += Character.charCount(cp);
        }
        return false;
    }

    private static String safe(String value) { return value == null ? "" : value; }

}
