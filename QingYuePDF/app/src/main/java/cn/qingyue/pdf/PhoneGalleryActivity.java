package cn.qingyue.pdf;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.AbsListView;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import static cn.qingyue.pdf.NoteDialogs.*;

/** Shared local albums for notes, PDF and the split editor. The system picker never needs a grant. */
public final class PhoneGalleryActivity extends ThemedActivity {
    private static final int ACCESS=1,PICK=2;
    private static final String IMAGES=Manifest.permission.READ_MEDIA_IMAGES;
    private static final String SELECTED=Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private CancellationSignal query;
    private PhotoGridAdapter adapter;
    private GridView grid;
    private TextView title,recent,albums;
    private LinearLayout controls,partial;
    private FrameLayout content;
    private View message;
    private ProgressBar busy;
    private boolean folders,loading,more,requesting,choosing;
    private String bucket,bucketName;
    private int restorePosition,folderPosition;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setResult(RESULT_CANCELED);
        if(state!=null){
            bucket=state.getString("bucket");bucketName=state.getString("name");
            folders=state.getBoolean("folders");folderPosition=state.getInt("folderPosition");
            restorePosition=state.getInt("first");
            requesting=state.getBoolean("requesting");choosing=state.getBoolean("choosing");
        }
        LinearLayout root=column(this);
        root.setBackgroundColor(AppColors.SURFACE);
        root.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),
                    i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());
            return i;
        });
        LinearLayout main=column(this);
        int pad=dp(this,16);
        main.setPadding(pad,dp(this,6),pad,0);
        LinearLayout header=row(this);
        IconButton back=new IconButton(this,"back","返回");
        back.setOnClickListener(v->onBackPressed());
        header.addView(back,new LinearLayout.LayoutParams(dp(this,48),dp(this,48)));
        title=heading("手机相册",21);
        title.setSingleLine();
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        header.addView(action("系统选图",false,this::system));
        main.addView(header);
        gap(main,10);
        controls=column(this);
        LinearLayout tabs=row(this);
        tabs.setBackground(shape(this,AppColors.BACKGROUND,16));
        tabs.setPadding(dp(this,4),dp(this,4),dp(this,4),dp(this,4));
        recent=action("最近照片",false,()->navigate(false,null,null,0));
        albums=action("相册",false,()->navigate(true,null,null,0));
        tabs.addView(recent,new LinearLayout.LayoutParams(0,-2,1));
        tabs.addView(albums,new LinearLayout.LayoutParams(0,-2,1));
        controls.addView(tabs);
        partial=row(this);
        partial.addView(label(this,"仅显示已授权的照片",13,AppColors.MUTED),new LinearLayout.LayoutParams(0,-2,1));
        partial.addView(action("管理照片",false,this::ask));
        controls.addView(partial);
        gap(controls,10);
        main.addView(controls);
        content=new FrameLayout(this);
        main.addView(content,new LinearLayout.LayoutParams(-1,0,1f));
        grid=new GridView(this);
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setHorizontalSpacing(dp(this,6));
        grid.setVerticalSpacing(dp(this,6));
        grid.setClipToPadding(false);
        grid.setPadding(0,0,0,pad);
        grid.setDrawSelectorOnTop(true);
        grid.setVerticalScrollBarEnabled(true);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(dp(this,100));
        adapter=new PhotoGridAdapter(this);
        grid.setAdapter(adapter);
        grid.setRecyclerListener(adapter::recycle);
        grid.setOnItemClickListener((parent,view,index,id)->{
            if(index<0||index>=adapter.getCount())return;
            PhonePhotos.Entry entry=adapter.getItem(index);
            if(entry.bucket!=null){
                folderPosition=grid.getFirstVisiblePosition();
                navigate(false,entry.bucket,entry.name,0);
            }else choose(entry.uri());
        });
        grid.setOnScrollListener(new AbsListView.OnScrollListener(){
            @Override public void onScrollStateChanged(AbsListView v,int state){}
            @Override public void onScroll(AbsListView v,int first,int visible,int count){
                if(more&&!loading&&count>0&&first+visible+20>=count)load();
            }
        });
        content.addView(grid,new FrameLayout.LayoutParams(-1,-1));
        busy=new ProgressBar(this);
        busy.setVisibility(View.GONE);
        content.addView(busy,new FrameLayout.LayoutParams(dp(this,36),dp(this,36),Gravity.CENTER));
        root.addView(main,new LinearLayout.LayoutParams(-1,-1));
        setContentView(root);
        root.requestApplyInsets();
    }

    private TextView heading(String s,int sp){
        TextView v=label(this,s,sp,AppColors.INK);
        v.setTypeface(null,Typeface.BOLD);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }
    private TextView action(String s,boolean primary,Runnable run){
        TextView v=label(this,s,15,primary?AppColors.ON_ACCENT:AppColors.ACCENT_DARK);
        v.setGravity(Gravity.CENTER);
        v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        v.setPadding(dp(this,14),dp(this,8),dp(this,14),dp(this,8));
        v.setMinHeight(dp(this,48));
        v.setFocusable(true);
        v.setOnClickListener(x->run.run());
        v.setBackground(shape(this,primary?AppColors.ACCENT:AppColors.SURFACE,14));
        return v;
    }
    private void tab(TextView tab,boolean on){
        tab.setSelected(on);
        tab.setTextColor(on?AppColors.ACCENT_DARK:AppColors.MUTED);
        tab.setTypeface(null,on?Typeface.BOLD:Typeface.NORMAL);
        tab.setBackground(on?shape(this,AppColors.SURFACE,13):null);
    }
    private void navigate(boolean albumList,String id,String name,int first){
        folders=albumList;bucket=id;bucketName=name;restorePosition=first;
        reload();
    }
    @Override public void onBackPressed(){
        if(bucket!=null)navigate(true,null,null,folderPosition);
        else super.onBackPressed();
    }

    private String broad(){return Build.VERSION.SDK_INT>=33?IMAGES:Manifest.permission.READ_EXTERNAL_STORAGE;}
    private boolean granted(String name){return checkSelfPermission(name)==PackageManager.PERMISSION_GRANTED;}
    private boolean limited(){return Build.VERSION.SDK_INT>=34&&granted(SELECTED)&&!granted(IMAGES);}
    private void ask(){
        if(requesting||choosing)return;
        requesting=true;
        requestPermissions(Build.VERSION.SDK_INT>=34?new String[]{IMAGES,SELECTED}:new String[]{broad()},ACCESS);
    }
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] results){
        super.onRequestPermissionsResult(code,names,results);
        if(code!=ACCESS)return;
        requesting=false;
        if(!granted(broad())&&!limited())getPreferences(0).edit().putBoolean("declined",true).apply();
        // Refresh from onResume, including after partial access was changed by the system.
    }
    private void system(){
        if(choosing||requesting)return;
        choosing=NoteImageImport.systemPicker(this,PICK);
        if(!choosing)Toast.makeText(this,"没有可用的系统图片选择器",Toast.LENGTH_SHORT).show();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==PICK){
            choosing=false;
            Uri selected=result==RESULT_OK?NoteImageImport.selected(data):null;
            if(selected!=null)choose(selected);
        }
    }
    private void choose(Uri image){
        if(isFinishing())return;
        setResult(RESULT_OK,new Intent().setData(image).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        finish();
    }
    private void cancel(){
        if(query!=null)query.cancel();
        query=null;loading=false;more=false;
        busy.setVisibility(View.GONE);
    }
    private void clear(){
        cancel();
        for(int i=0;i<grid.getChildCount();i++)adapter.recycle(grid.getChildAt(i));
        adapter.clear();
        if(message!=null){content.removeView(message);message=null;}
    }
    private void reload(){
        clear();
        title.setText(bucket==null?"手机相册":bucketName);
        boolean partialAccess=limited();
        boolean allowed=partialAccess||granted(broad());
        controls.setVisibility(allowed?View.VISIBLE:View.GONE);
        grid.setVisibility(allowed?View.VISIBLE:View.GONE);
        partial.setVisibility(partialAccess?View.VISIBLE:View.GONE);
        if(!allowed){
            boolean blocked=getPreferences(0).getBoolean("declined",false)&&!shouldShowRequestPermissionRationale(broad());
            explain("在晴阅里浏览照片","仅在插图时读取你授权的照片。也可以用系统选图，单次选取一张。",
                    blocked?"打开权限设置":"允许访问照片",blocked?this::appSettings:this::ask);
            return;
        }
        tab(recent,!folders&&bucket==null);
        tab(albums,folders||bucket!=null);
        grid.setColumnWidth(dp(this,folders?144:100));
        grid.setSelection(0);
        load();
    }
    private void appSettings(){
        try{startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:"+getPackageName())));}
        catch(RuntimeException unavailable){Toast.makeText(this,"请在系统设置里管理照片权限",Toast.LENGTH_SHORT).show();}
    }
    private void explain(String text,String hint,String button,Runnable action){
        ScrollView scroller=new ScrollView(this);
        scroller.setFillViewport(true);
        LinearLayout center=column(this);
        center.setGravity(Gravity.CENTER);
        center.setPadding(dp(this,12),dp(this,14),dp(this,12),dp(this,24));
        ImageView icon=new ImageView(this);
        Drawable image=LineIcons.get(this,"gallery");
        if(image!=null)image.setTint(AppColors.ACCENT_DARK);
        icon.setImageDrawable(image);
        icon.setBackground(shape(this,ToolPalette.warm(),22));
        int pad=dp(this,17);
        icon.setPadding(pad,pad,pad,pad);
        center.addView(icon,new LinearLayout.LayoutParams(dp(this,76),dp(this,76)));
        gap(center,18);
        TextView title=heading(text,20);title.setGravity(Gravity.CENTER);center.addView(title);
        gap(center,9);
        TextView detail=label(this,hint,14,AppColors.MUTED);
        detail.setMaxWidth(dp(this,324));detail.setGravity(Gravity.CENTER);detail.setLineSpacing(dp(this,4),1);
        center.addView(detail);
        gap(center,20);
        TextView go=action(button,true,action);
        go.setMinWidth(dp(this,200));center.addView(go);
        scroller.addView(center,new ScrollView.LayoutParams(-1,-2));
        message=scroller;
        content.addView(scroller,new FrameLayout.LayoutParams(-1,-1));
    }
    private void load(){
        if(loading||choosing||requesting||isFinishing()||isDestroyed())return;
        loading=true;
        boolean groups=folders;
        String folder=bucket;
        PhonePhotos.Entry last=adapter.getCount()==0?null:adapter.getItem(adapter.getCount()-1);
        if(last==null)busy.setVisibility(View.VISIBLE);
        CancellationSignal task=new CancellationSignal();
        query=task;
        worker.execute(()->{
            PhonePhotos.Page value=null;
            try{value=PhonePhotos.list(getContentResolver(),groups,folder,last,task);}
            catch(IOException|RuntimeException|OutOfMemoryError unavailable){/* Offer retry or the system picker. */}
            if(!task.isCanceled()){
                PhonePhotos.Page result=value;
                ui.post(()->loaded(task,result));
            }
        });
    }
    private void loaded(CancellationSignal task,PhonePhotos.Page result){
        if(query!=task || task.isCanceled() || isFinishing() || isDestroyed())return;
        cancel();
        if(result==null){
            if(adapter.getCount()==0)explain("暂时无法加载照片","可重试，或点右上角的系统选图。","重试",this::reload);
            else Toast.makeText(this,"未能加载更多，请重新打开相册",Toast.LENGTH_SHORT).show();
            return;
        }
        adapter.add(result);
        more=result.more;
        if(adapter.getCount()==0){
            explain("没有可显示的照片",limited()?"可以调整照片访问范围，也可以使用系统选图。":"可通过系统选图从其他位置插入。",
                    limited()?"管理照片":"系统选图",limited()?this::ask:this::system);
        }else if(restorePosition>0){
            if(more && restorePosition>=adapter.getCount()){load();return;}
            grid.setSelection(Math.min(restorePosition,adapter.getCount()-1));
            restorePosition=0;
        }
    }
    @Override protected void onResume(){
        super.onResume();
        if(!choosing&&!requesting&&!isFinishing())reload();
    }
    @Override protected void onPause(){
        if(adapter.getCount()>0)restorePosition=grid.getFirstVisiblePosition();
        super.onPause();
    }
    @Override protected void onStop(){clear();super.onStop();}
    @Override public void onTrimMemory(int level){
        super.onTrimMemory(level);
        if(adapter!=null)adapter.trim();
    }
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        out.putBoolean("folders",folders);out.putString("bucket",bucket);
        out.putString("name",bucketName);out.putInt("folderPosition",folderPosition);
        out.putInt("first",adapter.getCount()==0?restorePosition:grid.getFirstVisiblePosition());
        out.putBoolean("choosing",choosing);out.putBoolean("requesting",requesting);
    }
    @Override protected void onDestroy(){
        cancel();
        worker.shutdownNow();
        adapter.close();
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
