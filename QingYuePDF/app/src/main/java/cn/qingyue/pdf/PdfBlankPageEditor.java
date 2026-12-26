package cn.qingyue.pdf;

import com.tom_roush.pdfbox.cos.*;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.common.*;
import java.io.*;
import java.util.*;

/** PDF-only changes. PdfPageInsertion publishes the new document and all sidecars together. */
final class PdfBlankPageEditor {
    private PdfBlankPageEditor(){}
    private static MemoryUsageSetting memory(File cache){
        return MemoryUsageSetting.setupMixed(16L*1024*1024).setTempDir(cache);
    }
    static void rewrite(File original,File output,File cache,PdfPagePlan plan)throws IOException {
        try(PDDocument doc=PDDocument.load(original,memory(cache))){
            if(doc.getNumberOfPages()!=plan.before())throw new IOException("PDF 页数已变化，请重新打开后操作");
            if(doc.isEncrypted()||!doc.getCurrentAccessPermission().canModify())throw new IOException("加密或限制修改的 PDF 无法调整页面");
            if(!doc.getSignatureDictionaries().isEmpty())throw new IOException("调整页面会使原 PDF 的签名失效，已取消操作");
            PDDocumentCatalog catalog=doc.getDocumentCatalog();
            PDPageLabels labels=catalog.getPageLabels();
            PDPageLabels next=labels==null?null:labels(doc,labels,plan);
            List<PDPage> pages=new ArrayList<>();
            IdentityHashMap<COSDictionary,Integer> pageNumbers=new IdentityHashMap<>();
            for(PDPage page:doc.getPages()){
                if(pageNumbers.put(page.getCOSObject(),pages.size())!=null)throw new IOException("PDF 包含重复页面引用，无法安全修改");
                pages.add(page);
            }
            if(pages.size()!=plan.before())throw new IOException("PDF 页面索引不一致");
            shiftDestinations(catalog.getCOSObject(),plan,pages,pageNumbers,
                    Collections.newSetFromMap(new IdentityHashMap<>()));
            if(plan.blank>=0){
                int index=plan.blank;
                PDPage reference=pages.get(index==0?0:index-1);
                PDPage blank=new PDPage(rectangle(reference.getMediaBox()));
                blank.setCropBox(rectangle(reference.getCropBox()));blank.setRotation(reference.getRotation());
                blank.setUserUnit(reference.getUserUnit());
                if(index==plan.before())doc.addPage(blank);else doc.getPages().insertBefore(blank,pages.get(index));
            }else reorder(doc,plan,pages);
            if(next!=null)catalog.setPageLabels(next);
            doc.save(output);
        }
        try(FileOutputStream out=new FileOutputStream(output,true)){out.getFD().sync();}
        try(PDDocument check=PDDocument.load(output,memory(cache))){
            if(check.getNumberOfPages()!=plan.after())throw new IOException("新 PDF 页数验证失败");
            int count=0;
            for(PDPage page:check.getPages()){
                count++;
                if(page.getMediaBox().getWidth()<=0||page.getMediaBox().getHeight()<=0)throw new IOException("新 PDF 页面尺寸无效");
            }
            if(count!=plan.after())throw new IOException("新 PDF 页面索引不完整");
        }
    }
    private static void reorder(PDDocument doc,PdfPagePlan plan,List<PDPage> old)throws IOException{
        // Preserve inherited values before flattening the page tree. Reuse original COS objects for links.
        for(int i=0;i<old.size();i++){
            PDPage page=old.get(i);
            if(plan.original[i]<0||plan.duplicate[i]>=0){
                for(com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation a:page.getAnnotations()){
                    if("Widget".equals(a.getSubtype()))throw new IOException("第 "+(i+1)+" 页含交互表单，无法安全复制或删除");
                }
            }
            if(plan.original[i]<0)continue;
            page.setMediaBox(page.getMediaBox());
            page.setCropBox(page.getCropBox());
            page.setRotation(page.getRotation());
            if(page.getResources()!=null)page.setResources(page.getResources());
        }
        PDPageTree tree=doc.getPages();
        tree.getCOSObject().setItem(COSName.KIDS,new COSArray());
        tree.getCOSObject().setInt(COSName.COUNT,0);
        for(int target=0;target<plan.after();target++){
            int from=plan.source[target];
            PDPage page=old.get(from);
            doc.addPage(plan.duplicate[from]==target?duplicate(page):page);
        }
    }
    private static PDPage duplicate(PDPage original)throws IOException{
        COSDictionary copy=new COSDictionary(original.getCOSObject());
        copy.removeItem(COSName.PARENT);
        // Content streams stay shared, but appending annotations to the copy must not touch the original.
        COSBase streams=copy.getDictionaryObject(COSName.CONTENTS);
        if(streams instanceof COSArray){
            COSArray items=new COSArray();
            for(COSBase stream:(COSArray)streams)items.add(stream);
            copy.setItem(COSName.CONTENTS,items);
        }
        if(original.getResources()!=null)copy.setItem(COSName.RESOURCES,new COSDictionary(original.getResources().getCOSObject()));
        COSBase annotations=copy.getDictionaryObject(COSName.ANNOTS);
        if(annotations instanceof COSArray){
            COSArray items=new COSArray();
            for(COSBase raw:(COSArray)annotations){
                if(!(direct(raw) instanceof COSDictionary))throw new IOException("无法读取页面批注");
                COSDictionary own=new COSDictionary((COSDictionary)direct(raw));
                own.setItem(COSName.P,copy);
                if(own.containsKey(COSName.NM))own.setString(COSName.NM,UUID.randomUUID().toString());
                items.add(own);
            }
            copy.setItem(COSName.ANNOTS,items);
        }
        return new PDPage(copy);
    }
    private static PDRectangle rectangle(PDRectangle r){return new PDRectangle(r.getLowerLeftX(),r.getLowerLeftY(),r.getWidth(),r.getHeight());}
    private static PDPageLabels labels(PDDocument doc,PDPageLabels old,PdfPagePlan plan){
        PDPageLabels next=new PDPageLabels(doc);
        NavigableSet<Integer> starts=old.getPageIndices();
        for(int i=0;i<plan.after();i++){
            int src=plan.source[i];
            if(src<0){
                PDPageLabelRange blank=new PDPageLabelRange();blank.setPrefix("空白");next.setLabelItem(i,blank);continue;
            }
            if(i>0 && plan.source[i-1]>=0 && src==plan.source[i-1]+1 && !starts.contains(src))continue;
            Integer start=starts.floor(src);
            if(start!=null){
                PDPageLabelRange resumed=new PDPageLabelRange(new COSDictionary(old.getPageLabelRange(start).getCOSObject()));
                if(resumed.getStyle()!=null)resumed.setStart(resumed.getStart()+src-start);
                next.setLabelItem(i,resumed);
            }
        }
        return next;
    }
    private static COSBase direct(COSBase value){return value instanceof COSObject?((COSObject)value).getObject():value;}
    private static final Set<String> DEST_TYPES=new HashSet<>(Arrays.asList("XYZ","Fit","FitH","FitV","FitR","FitB","FitBH","FitBV"));
    private static void shiftDestinations(COSBase raw,PdfPagePlan plan,List<PDPage> pages,
            IdentityHashMap<COSDictionary,Integer> numbers,Set<COSBase> seen)throws IOException {
        COSBase value=direct(raw);if(value==null||!seen.add(value))return;
        if(value instanceof COSArray){
            COSArray array=(COSArray)value;
            if(array.size()>=2&&array.getObject(1) instanceof COSName&&DEST_TYPES.contains(((COSName)array.getObject(1)).getName())){
                COSBase target=array.getObject(0);
                if(target instanceof COSInteger)array.setInt(0,plan.linkedPage(array.getInt(0)));
                else if(target instanceof COSDictionary){
                    Integer old=numbers.get(target);
                    if(old!=null&&plan.original[old]<0)array.set(0,pages.get(plan.source[plan.linkedPage(old)]).getCOSObject());
                }
            }
            for(COSBase child:array)shiftDestinations(child,plan,pages,numbers,seen);
        }else if(value instanceof COSDictionary){
            COSDictionary dictionary=(COSDictionary)value;
            boolean remote="GoToR".equals(dictionary.getNameAsString(COSName.S))||"GoToE".equals(dictionary.getNameAsString(COSName.S));
            for(Map.Entry<COSName,COSBase> child:dictionary.entrySet()){
                if(remote&&COSName.D.equals(child.getKey()))continue;
                shiftDestinations(child.getValue(),plan,pages,numbers,seen);
            }
        }
    }
}
