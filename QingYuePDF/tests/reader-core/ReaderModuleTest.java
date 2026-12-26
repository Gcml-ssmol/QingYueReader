package cn.qingyue.pdf;

import java.io.*;
import java.util.*;

public final class ReaderModuleTest {
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    private static void invalid(byte[] bytes)throws Exception{try{ReaderDocument.read(new ByteArrayInputStream(bytes));throw new AssertionError("invalid reader data accepted");}catch(IOException expected){}}
    private static void photos()throws Exception{
        String name=UUID.randomUUID()+".png";
        ReaderDocument.Box visible=new ReaderDocument.Box(.12f,.2f,.75f,.9f);
        ReaderDocument.Photo original=ReaderDocument.Photo.fit(name,2,640,400,visible);
        ReaderDocument.Box b=original.bounds;
        check(b.left>visible.left&&b.top>visible.top&&b.right<visible.right&&b.bottom<visible.bottom,"fit outside viewport");
        for(boolean left:new boolean[]{false,true})for(boolean top:new boolean[]{false,true}){
            for(float drag:new float[]{-5,-.02f,.02f,5}){
                ReaderDocument.Box changed=original.resized(left,top,left?-drag:drag,top?-drag:drag,.05f,1.25f).bounds;
                check(changed.left>=0&&changed.top>=0&&changed.right<=1&&changed.bottom<=1.25f,"resize overflow");
                check(Math.abs((changed.right-changed.left)/(changed.bottom-changed.top)-1.6)<.00002,"distorted ratio");
                check((left?changed.right==b.right:changed.left==b.left)&&(top?changed.bottom==b.bottom:changed.top==b.top),"opposite corner moved");
            }
        }
        ReaderDocument.Photo moved=original.moved(5,-5,1.25f);
        check(moved.bounds.right==1&&moved.bounds.top==0,"drag not clipped");
        ReaderDocument doc=new ReaderDocument();
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();doc.write(bytes);
        check(bytes.toByteArray()[7]==2&&ReaderDocument.read(new ByteArrayInputStream(bytes.toByteArray())).photos().isEmpty(),"v2 compatibility");
        doc.replacePhotos(Collections.singletonList(original));
        ReaderDocument copied=doc.copy();
        doc.replacePhotos(Collections.emptyList());bytes.reset();copied.write(bytes);
        byte[] raw=bytes.toByteArray();
        check(raw[7]==3,"photo version");
        ReaderDocument after=ReaderDocument.read(new ByteArrayInputStream(raw));
        check(after.insertingPage(1,3).photos(3).get(0).file.equals(name)&&after.photos(2).get(0).bounds.top==b.top,"page insert anchor");
        invalid(Arrays.copyOf(raw,raw.length-1));
        raw[raw.length-21]=(byte)'/';invalid(raw);
        for(String bad:Arrays.asList("../"+name,"/sdcard/"+name,"test.png",name+".png",name+"\n")){
            try{new ReaderDocument.Photo(bad,0,b);throw new AssertionError("unsafe filename");}catch(IllegalArgumentException expected){}
        }
        try{doc.replacePhotos(Arrays.asList(original,moved));throw new AssertionError("duplicate image");}catch(IllegalArgumentException expected){}
        PdfOverlayHistory history=new PdfOverlayHistory();
        history.setWriter((next,boxes)->{doc.replacePhotos(next);return true;});
        InkPage ink=new InkPage(Collections.emptyList());
        check(history.change(null,original,ink),"insert");
        ink.add(new InkPage.Stroke(0xff222222,.006f,new float[]{.2f,.2f}));
        check(history.undoOrder(2)<ink.undoOrder(),"ink order");
        check(history.change(original,moved,ink)&&history.undoOrder(2)>ink.undoOrder(),"move order");
        check(history.replay(2,false,ink)&&ink.undo()&&history.redoOrder(2)>ink.redoOrder(),"mixed redo order");
        check(history.change(original,null,ink)&&!ink.canRedo()&&history.redoOrder(2)==Long.MAX_VALUE,"redo branch invalidation");
        check(history.replay(2,false,ink)&&doc.photos().get(0)==original,"undo delete");
        ReaderDocument.Photo other=ReaderDocument.Photo.fit(UUID.randomUUID()+".jpg",0,4,3,visible);
        check(history.change(null,other,null)&&history.replay(2,false,ink)&&doc.photos().get(0)==other,"cross-page undo");
        check(history.replay(2,true,ink)&&doc.photos().size()==2,"cross-page redo");
        history.setWriter((next,boxes)->false);
        check(!history.change(original,null,null)&&history.page(2).size()==1,"stale window edit must not publish");
        history.setWriter((next,boxes)->{doc.replacePhotos(next);return true;});
        for(int i=0;i<150;i++)history.change(i%2==0?original:moved,i%2==0?moved:original,null);
        ReaderDocument.TextBox t=new ReaderDocument.TextBox("text-a",5,"文字",0xff223344,.3f,.1f,.03f,7);
        PdfOverlayHistory layers=new PdfOverlayHistory();
        ReaderDocument combined=new ReaderDocument();
        layers.setWriter((images,boxes)->{combined.replacePhotos(images);combined.replaceTextBoxes(boxes);return true;});
        InkPage written=new InkPage(Collections.emptyList());
        InkPage.Stroke dot=new InkPage.Stroke(0xff223344,.003f,new float[]{.3f,.4f});
        check(layers.changeText(null,t,written)&&layers.text(5).size()==1,"add text");
        check(layers.edit(5,Collections.emptyList(),Collections.emptyList(),written,Arrays.asList(dot)),"mixed lasso");
        check(layers.undoOrder(5)==written.undoOrder(),"shared step");
        check(!layers.replay(5,false,new InkPage(Collections.emptyList())),"cannot replay half a step");
        check(layers.canStep(5,false,written)&&!written.undo(),"only the complete selection can undo the ink half");
        PdfOverlayHistory reopened=new PdfOverlayHistory();reopened.bind(combined);
        check(!reopened.canStep(5,false,written)&&written.strokes().size()==1,"reopened history cannot undo a stale ink half");
        check(!layers.canStep(5,false,new InkPage(written.strokes())),"reloaded ink cannot undo a stale overlay half");
        layers.setWriter((images,boxes)->false);
        check(!layers.replay(5,false,written)&&written.strokes().size()==1&&layers.text(5).isEmpty(),"writer conflict leaves both layers alone");
        layers.setWriter((images,boxes)->{combined.replacePhotos(images);combined.replaceTextBoxes(boxes);return true;});
        check(layers.replay(5,false,written)&&written.strokes().isEmpty()&&combined.textBoxes().size()==1,"undo text+ink");
        check(!written.redo()&&layers.canStep(5,true,written),"only the complete selection can redo");
        check(layers.replay(5,true,written)&&written.strokes().size()==1&&combined.textBoxes().isEmpty(),"redo text+ink");
        check(layers.replay(5,false,written)&&layers.changeText(t,null,written)&&layers.redoOrder(5)==Long.MAX_VALUE&&!written.canRedo(),"redo invalidation");
        check(layers.edit(5,Collections.emptyList(),Arrays.asList(t),written,Arrays.asList(dot)),"eviction fixture");
        for(int i=0;i<131;i++)check(layers.change(i==0?null:i%2==0?moved:original,i%2==0?original:moved,null),"other page history");
        check(!layers.canStep(5,false,written)&&!written.undo()&&written.strokes().size()==1,
                "evicted paired layer cannot delete an isolated stroke");
        written.add(dot);
        check(layers.canStep(5,false,written)&&written.undo()&&written.strokes().size()==1,"new strokes above history barrier remain undoable");
        int depth=0;while(history.replay(2,false,ink))depth++;
        check(depth==128,"unbounded undo history");
        System.out.println("PASS: PDF photo placement, four corners, storage v2/v3, path validation, history and stale edits");
    }
    private static void chunkedInkStorage() throws IOException {
        int[] reads={0},writes={0};
        ByteArrayOutputStream bytes=new ByteArrayOutputStream(){
            @Override public void write(int value){writes[0]++;super.write(value);}
            @Override public void write(byte[] data,int offset,int count){writes[0]++;super.write(data,offset,count);}
        };
        float[] points=new float[20_000];
        Arrays.fill(points,.25f);
        InkPage.write(bytes,Collections.singletonList(new InkPage.Stroke(0xff101010,.01f,points)));
        ByteArrayInputStream input=new ByteArrayInputStream(bytes.toByteArray()){
            @Override public int read(){reads[0]++;return super.read();}
            @Override public int read(byte[] data,int offset,int count){reads[0]++;return super.read(data,offset,count);}
        };
        check(Arrays.equals(InkPage.read(input).get(0).points(),points),"ink batch changed coordinates");
        check(reads[0]<32&&writes[0]<32,"ink I/O scales with individual coordinates");
        System.out.println("10,000 ink points: "+reads[0]+" stream reads, "+writes[0]+" stream writes");
    }

    private static void sharedInkHistory(){
        String document="shared-reader-history",key=document+"-0";
        List<InkPage.Stroke> disk=Collections.emptyList();
        InkPage first=InkHistoryRegistry.open(key,disk);
        InkPage.Stroke stroke=new InkPage.Stroke(0xff223344,.006f,new float[]{.1f,.2f,.3f,.4f});
        first.add(stroke);
        InkPage second=InkHistoryRegistry.open(key,disk);
        check(second==first&&second.strokes().size()==1,"a late page load replaced live ink");
        check(second.undo()&&first.canRedo(),"windows acquired separate undo stacks");
        for(int page=1;page<=90;page++)InkHistoryRegistry.open(document+"-"+page,disk).add(stroke);
        check(InkHistoryRegistry.get(key)==first,"LRU eviction split the still-open page history");
        check(first.redo()&&second.strokes().get(0)==stroke,"restored stroke not visible in second window");
        InkHistoryRegistry.removeDocument(document);
        check(InkHistoryRegistry.get(key)==null&&InkHistoryRegistry.get(document+"-1")==null,"deleted history revived from cache");
    }
    public static void main(String[] args)throws Exception {
        chunkedInkStorage();
        photos();
        sharedInkHistory();
        File root=new File(System.getProperty("reader.test.root"));check(root.mkdirs()||root.isDirectory(),"test root");
        ReaderDocument document=new ReaderDocument();ReaderDocument.Bookmark bookmark=document.addBookmark(8,"定理 3");document.addMarkup(8,0xfff6c343,"随机变量",Arrays.asList(new ReaderDocument.Box(.1f,.2f,.3f,.24f),new ReaderDocument.Box(.32f,.2f,.5f,.24f)));
        String mixed="一二三四五六七八九😀甲\n\n下一行\n";
        ReaderDocument.TextBox wrapped=new ReaderDocument.TextBox("wrap",0,mixed,0xff112233,0,0,.1f,42);
        check(wrapped.text.equals(mixed)&&wrapped.lines.size()==5,"wrapping keeps editable text and blank lines");
        check(wrapped.lines.get(0).endsWith("😀")&&wrapped.lines.get(1).equals("甲"),"no surrogate splitting on line boundaries");
        check(wrapped.layoutWidth<=1f&&Math.abs(wrapped.layoutHeight-.625f)<.0001f,"same text layout for selection and PDF export");
        ReaderDocument.TextBox original=document.addTextBox(8,"Hello 世界\n第二行",0xff123456,.12f,.33f,.026f);
        ByteArrayOutputStream encoded=new ByteArrayOutputStream();document.write(encoded);ReaderDocument decoded=ReaderDocument.read(new ByteArrayInputStream(encoded.toByteArray()));check(decoded.bookmarks().size()==1&&decoded.markups(8).size()==1&&decoded.textBoxes(8).size()==1&&decoded.textBoxes(8).get(0).text.equals("Hello 世界\n第二行"),"reader round trip");
        document.updateTextBox(original,"修改\nline 2",0xffabcdef,.2f,.4f,.03f);check(document.textBoxes(8).get(0).id.equals(original.id)&&Math.abs(document.textBoxes(8).get(0).x-.2f)<.0001f,"text edit/position");
        List<ReaderDocument.TextBox> textUndo=document.textBoxes();document.remove(original.id);document.addBookmark(9,"later bookmark");document.replaceTextBoxes(textUndo);check(document.textBoxes(8).size()==1&&document.bookmarked(9),"text undo erased later bookmark");
        ByteArrayOutputStream legacyBytes=new ByteArrayOutputStream();DataOutputStream legacy=new DataOutputStream(legacyBytes);legacy.writeInt(0x51524452);legacy.writeInt(1);legacy.writeInt(0);legacy.writeInt(0);legacy.flush();check(ReaderDocument.read(new ByteArrayInputStream(legacyBytes.toByteArray())).textBoxes().isEmpty(),"v1 metadata compatibility");
        ReaderDocument snapshot=document.copy();document.remove(bookmark.id);check(snapshot.bookmarked(8)&&!document.bookmarked(8),"snapshot shares mutable lists");
        byte[] trailing=Arrays.copyOf(encoded.toByteArray(),encoded.size()+1);invalid(trailing);invalid(new byte[0]);
        ReaderStore.save(root,"doc-1",snapshot);check(ReaderStore.load(root,"doc-1").bookmarked(8),"reader store round trip");check(ReaderStore.load(root,"missing").bookmarks().isEmpty(),"missing sidecar not empty");try{ReaderStore.file(root,"../escape");throw new AssertionError("unsafe id accepted");}catch(IllegalArgumentException expected){}
        ReaderDocument names=new ReaderDocument();ReaderDocument.Bookmark first=names.addBookmark(23,"  第三章\n重点\u0000  "),second=names.addBookmark(2,"第二页");
        check(first.label.equals("第三章 重点"),"bookmark control characters were not normalized");
        check(names.renameBookmark(first.id,"  定理与例题  "),"rename failed");ReaderDocument.Bookmark renamed=names.bookmarks().get(0);
        check(renamed.id.equals(first.id)&&renamed.page==23&&renamed.createdAt==first.createdAt&&renamed.label.equals("定理与例题"),"rename changed bookmark destination or identity");
        check(names.bookmarks().get(1).id.equals(second.id)&&names.bookmarks().get(1).page==2,"bookmark ordinal confused with PDF page");
        ReaderStore.save(root,"named",names);ReaderDocument savedNames=ReaderStore.load(root,"named");check(savedNames.bookmarks().get(0).page==23&&savedNames.bookmarks().get(0).label.equals("定理与例题"),"named bookmark lost after reopen");
        ByteArrayOutputStream backupNames=new ByteArrayOutputStream();names.write(backupNames);ReaderDocument restoredNames=ReaderDocument.read(new ByteArrayInputStream(backupNames.toByteArray()));check(restoredNames.bookmarks().get(1).id.equals(second.id)&&restoredNames.bookmarks().get(1).page==2,"restore changed bookmark page");
        names.remove(first.id);check(names.bookmarks().get(0).page==2&&!names.renameBookmark(first.id,"已删除"),"deleted bookmark identity retargeted another row");
        try{names.addBookmark(0," \n\u0000\t ");throw new AssertionError("blank name accepted");}catch(IllegalArgumentException expected){}
        String longName=String.join("",Collections.nCopies(121,"🙂"));String safeBookmark=ReaderDocument.bookmarkName(longName);check(safeBookmark.length()==240&&!Character.isHighSurrogate(safeBookmark.charAt(239)),"bookmark clipping split emoji");
        ByteArrayOutputStream oldNamedBytes=new ByteArrayOutputStream();DataOutputStream oldNamed=new DataOutputStream(oldNamedBytes);oldNamed.writeInt(0x51524452);oldNamed.writeInt(1);oldNamed.writeInt(1);byte[] oldId="legacy-bookmark".getBytes("UTF-8"),oldLabel="旧版自定义书签".getBytes("UTF-8");oldNamed.writeInt(oldId.length);oldNamed.write(oldId);oldNamed.writeInt(17);oldNamed.writeInt(oldLabel.length);oldNamed.write(oldLabel);oldNamed.writeLong(1234);oldNamed.writeInt(0);oldNamed.flush();
        ReaderDocument legacyNamed=ReaderDocument.read(new ByteArrayInputStream(oldNamedBytes.toByteArray()));check(legacyNamed.bookmarks().get(0).page==17&&legacyNamed.bookmarks().get(0).label.equals("旧版自定义书签"),"v1 named bookmark target changed");check(legacyNamed.renameBookmark("legacy-bookmark","新版名称")&&legacyNamed.bookmarks().get(0).page==17,"legacy bookmark rename lost target");
        ReaderDocument queuedA=snapshot.copy();queuedA.addBookmark(10,"旧实例待写");long oldRevision=ReaderStore.stage(root,"handoff",queuedA);ReaderDocument reopened=ReaderStore.load(root,"handoff");check(reopened.bookmarked(10),"new instance did not see queued snapshot");reopened.addBookmark(11,"新实例编辑");long newRevision=ReaderStore.stage(root,"handoff",reopened);check(!ReaderStore.saveStaged(root,"handoff",oldRevision),"stale save must not report success");check(ReaderStore.hasPending(root,"handoff"),"old revision cleared newer pending state");check(ReaderStore.saveStaged(root,"handoff",newRevision),"durable save must report success");ReaderDocument handedOff=ReaderStore.load(root,"handoff");check(handedOff.bookmarked(10)&&handedOff.bookmarked(11)&&!ReaderStore.hasPending(root,"handoff"),"cross-instance revision handoff lost edits");
        File blocked=new File(ReaderStore.file(root,"retry")+".new");
        check(blocked.mkdir(),"failed to create storage fault fixture");
        long retryRevision=ReaderStore.stage(root,"retry",snapshot);
        try{ReaderStore.saveStaged(root,"retry",retryRevision);throw new AssertionError("false success for a failed write");}
        catch(IOException expected){}
        check(ReaderStore.hasPending(root,"retry"),"write failure discarded pending bookmark");
        ReaderStore.Loaded firstRetry=ReaderStore.loadForReader(root,"retry");
        check(firstRetry.writeFailed&&firstRetry.document.bookmarked(8)&&ReaderStore.hasPending(root,"retry"),
                "failed retry hid the warning or discarded the bookmark");
        ReaderDocument secondWindow=firstRetry.document.copy();
        secondWindow.addBookmark(14,"第二窗口添加");
        long latestRevision=ReaderStore.stageIfCurrent(root,"retry",secondWindow,firstRetry.revision);
        check(latestRevision>firstRetry.revision,"second editor could not stage edits");
        check(ReaderStore.stageIfCurrent(root,"retry",firstRetry.document,firstRetry.revision)<0,
                "obsolete first editor overwrote a newer bookmark");
        check(blocked.delete(),"failed to clear storage fault fixture");
        ReaderStore.Loaded finalRetry=ReaderStore.loadForReader(root,"retry");
        check(!finalRetry.writeFailed&&finalRetry.revision==latestRevision&&!ReaderStore.hasPending(root,"retry"),
                "retry did not commit latest metadata");
        check(ReaderStore.load(root,"retry").bookmarked(8)&&ReaderStore.load(root,"retry").bookmarked(14),
                "retry lost an editor's changes");
        ReaderStore.invalidate(root,"retry");
        try{ReaderStore.loadForReader(root,"retry");throw new AssertionError("deleted document kept retrying");}
        catch(IOException expected){}
        ReaderStore.revive(root,"retry");
        ReaderDocument diskState=new ReaderDocument();diskState.addBookmark(20,"磁盘旧状态");ReaderStore.save(root,"load-race",diskState);ReaderStore.Loaded staleLoad=ReaderStore.loadVersioned(root,"load-race");ReaderDocument newerState=staleLoad.document.copy();newerState.addBookmark(21,"另一实例新状态");long winningRevision=ReaderStore.stageIfCurrent(root,"load-race",newerState,staleLoad.revision);check(winningRevision>=0,"新实例无法基于当前修订暂存");final boolean[] stalePublished={false};check(!ReaderStore.runIfCurrent(root,"load-race",staleLoad.revision,()->stalePublished[0]=true)&&!stalePublished[0],"返回较早的异步加载仍发布了旧状态");ReaderDocument staleEdit=staleLoad.document.copy();staleEdit.addBookmark(22,"旧实例编辑");check(ReaderStore.stageIfCurrent(root,"load-race",staleEdit,staleLoad.revision)<0,"基于旧加载的编辑覆盖了新状态");ReaderStore.saveStaged(root,"load-race",winningRevision);ReaderDocument raceWinner=ReaderStore.load(root,"load-race");check(raceWinner.bookmarked(20)&&raceWinner.bookmarked(21)&&!raceWinner.bookmarked(22),"异步加载竞态丢失了新状态");
        ReaderSourceLink source=ReaderSourceLink.selection("doc-1","概率论",8,"随机变量",snapshot.markups(8).get(0).boxes);ReaderSourceLink parsed=ReaderSourceLink.parse(source.toUri());check(parsed.page==8&&parsed.documentName.equals("概率论")&&parsed.quote.equals("随机变量")&&Math.abs(parsed.x-.1f)<.0001f,"source link round trip");try{ReaderSourceLink.parse("https://invalid");throw new AssertionError("foreign source link accepted");}catch(IllegalArgumentException expected){}
        String emoji=String.join("",Collections.nCopies(3000,"🙂"));ReaderSourceLink clipped=new ReaderSourceLink("doc-1",emoji,0,0,0,emoji);check(!Character.isHighSurrogate(clipped.documentName.charAt(clipped.documentName.length()-1))&&!Character.isHighSurrogate(clipped.quote.charAt(clipped.quote.length()-1)),"source truncation split a surrogate pair");
        try{ReaderSourceLink.parse("qingyue://source?doc=a&doc=b&page=0&x=0&y=0&quote=");throw new AssertionError("duplicate field accepted");}catch(IllegalArgumentException expected){}try{ReaderSourceLink.parse("qingyue://source?v=2&doc=a&page=0&x=0&y=0&quote=");throw new AssertionError("future version accepted");}catch(IllegalArgumentException expected){}
        PageLayout layout=new PageLayout(new float[]{1,1,1});double oldTop=layout.top(2);PageLayout calibrated=layout.withHeight(0,2);check(calibrated.height(0)==2&&calibrated.top(2)>oldTop,"page calibration did not shift following pages");
        List<PdfRenderPlan.Tile> tiles=PdfRenderPlan.visible(3,2048,1.5f,.2f,.3f,.4f,.6f);check(!tiles.isEmpty()&&tiles.size()<30,"detail tile plan unbounded");for(PdfRenderPlan.Tile tile:tiles)check(tile.width<=512&&tile.height<=512&&tile.pageLeft()>=0&&tile.pageRight()<=1,"detail tile outside page");check(PdfRenderPlan.renderWidth(1600,1500)==0&&PdfRenderPlan.renderWidth(1000,1800)>=2048,"detail scale selection");
        InkPage.Stroke oldStroke=new InkPage.Stroke(0xff000000,.01f,new float[]{.1f,.1f,.9f,.9f}),newStroke=new InkPage.Stroke(0xff0000ff,.01f,new float[]{.2f,.2f,.8f,.8f});String key="doc-1-8";
        InkStore.save(root,key,Collections.singletonList(oldStroke));InkStore.prepareClear(key,Collections.singletonList(oldStroke));InkStore.pending.put(key,Collections.emptyList());InkStore.save(root,key,Collections.emptyList());check(InkStore.hasClearRecovery(root,key),"clear recovery missing");
        InkStore.pending.put(key,Collections.singletonList(newStroke));InkStore.save(root,key,Collections.singletonList(newStroke));List<InkPage.Stroke> recovery=InkStore.loadClearRecovery(root,key);check(InkPage.sameContent(recovery,Collections.singletonList(oldStroke)),"clear recovery overwritten by new ink");
        InkPage restoredPage=new InkPage(Collections.singletonList(newStroke));
        restoredPage.restoreCleared(recovery);
        List<InkPage.Stroke> merged=restoredPage.strokes();
        check(InkPage.sameContent(merged,Arrays.asList(oldStroke,newStroke)),"restore discarded new ink");
        restoredPage.restoreCleared(InkStore.loadClearRecovery(root,key));
        check(restoredPage.strokes()==merged&&restoredPage.undoDepth()==1,"retry duplicated ink or queued a second undo");
        long recoveryRevision=InkStore.stage(key,merged);check(InkStore.consumeClearRecovery(root,key,recoveryRevision),"clear recovery was superseded");check(InkPage.sameContent(InkStore.load(root,key),merged)&&!InkStore.hasClearRecovery(root,key),"clear recovery consume failed");
        System.out.println("ReaderModuleTest passed: metadata/store/source links, revision-safe async load and cross-instance handoff, corrupt rejection, page calibration, bounded detail tiles, durable clear recovery and post-clear merge.");
    }
}
