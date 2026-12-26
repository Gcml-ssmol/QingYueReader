package cn.qingyue.pdf;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.Toast;

final class LassoFilterDialog {
    interface Apply {void save(int flags);}
    private LassoFilterDialog(){}
    static AlertDialog show(Activity activity,int current,Apply apply){
        int[] flags={NoteEditorOps.HANDWRITING,NoteEditorOps.GRAPHICS,NoteEditorOps.TEXT,NoteEditorOps.IMAGE};
        boolean[] selected=new boolean[flags.length];
        for(int i=0;i<flags.length;i++)selected[i]=(current&flags[i])!=0;
        AlertDialog choice=new AlertDialog.Builder(activity).setTitle("套索对象类型")
                .setMultiChoiceItems(new String[]{"笔迹（含荧光笔）","图形","文本框","图片"},selected,
                        (d,index,value)->selected[index]=value)
                .setNegativeButton("取消",null).setPositiveButton("应用",null).show();
        choice.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button->{
            int mask=0;
            for(int i=0;i<flags.length;i++)if(selected[i])mask|=flags[i];
            if(mask==0){Toast.makeText(activity,"至少选择一种对象类型",Toast.LENGTH_SHORT).show();return;}
            choice.dismiss();apply.save(mask);
        });
        return choice;
    }
}
