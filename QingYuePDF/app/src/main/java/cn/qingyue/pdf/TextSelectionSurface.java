package cn.qingyue.pdf;

import android.view.MotionEvent;
import android.view.View;

/** Screen projection shared by PDF text layers, inserted PDF text, and editable notes. */
abstract class TextSelectionSurface {
    final View view;
    TextSelectionSurface(View view){this.view=view;}
    abstract float left();
    abstract float width();
    abstract float top(int page);
    abstract int pageAt(float y);
    abstract boolean night();
    abstract boolean canHold();
    abstract boolean inside(int page,float x,float y);
    abstract void take();
    abstract void pinch(MotionEvent event);
    abstract boolean scroll(float dx,float dy);
    abstract PdfSelectionLayout boxAt(int page,float x,float y);
    void release(){}

    static TextSelectionSurface reader(PdfReaderView pdf){
        return new TextSelectionSurface(pdf){
            float left(){return pdf.selectionLeft();}
            float width(){return pdf.selectionWidth();}
            float top(int page){return pdf.selectionTop(page);}
            int pageAt(float y){return pdf.selectionPageAt(y);}
            boolean night(){return pdf.isNightPageDisplayEnabled();}
            boolean canHold(){return pdf.canHoldText();}
            boolean inside(int page,float x,float y){return pdf.insideSelectionPage(page,x,y);}
            void take(){pdf.takeTextGesture();}
            void pinch(MotionEvent event){pdf.startTextPinch(event);}
            boolean scroll(float dx,float dy){return pdf.scrollForText(dx,dy);}
            PdfSelectionLayout boxAt(int page,float x,float y){
                ReaderDocument.TextBox box=pdf.readingBoxAt(page,(x-left())/width(),(y-top(page))/width());
                return box==null?null:TextBoxGeometry.pdf(box);
            }
        };
    }
    static TextSelectionSurface note(NoteCanvasView note){
        return new TextSelectionSurface(note){
            private NoteDocument.Item item;
            float left(){return note.readingX(item.left());}
            float width(){return note.readingWidth(item);}
            float top(int page){return note.readingY(page,item.top());}
            int pageAt(float y){return note.readingPage(y);}
            boolean night(){return note.isNightPageDisplayEnabled();}
            boolean canHold(){return note.canHoldText();}
            boolean inside(int page,float x,float y){return page>=0;}
            void take(){note.takeTextGesture();}
            void pinch(MotionEvent event){note.startTextPinch(event);}
            boolean scroll(float dx,float dy){return note.scrollForText(dx,dy);}
            PdfSelectionLayout boxAt(int page,float x,float y){
                item=note.readingBoxAt(page,x,y);
                return item==null?null:TextBoxGeometry.note(page,item);
            }
            void release(){item=null;}
        };
    }
}
