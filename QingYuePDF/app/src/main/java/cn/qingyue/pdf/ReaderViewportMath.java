package cn.qingyue.pdf;

/** Pure page-anchor geometry for restoring a PDF viewport after a size change. */
final class ReaderViewportMath {
    private ReaderViewportMath() { }
    // Keep transient reading preferences separate from the portable document index.
    // The UUID selects the preferences key. These fields also guard against replacing
    // the file in place, inserting pages or changing the global paging direction.
    static final class SavedPosition {
        final float zoom,x,y;
        SavedPosition(float zoom,float x,float y){this.zoom=zoom;this.x=x;this.y=y;}
        String encode(String hash,long size,int pages,int page,boolean horizontal){
            return "1|"+hash+"|"+size+"|"+pages+"|"+page+"|"+horizontal+"|"+zoom+"|"+x+"|"+y;
        }
        static SavedPosition decode(String value,String hash,long size,int pages,int page,boolean horizontal){
            if(value==null||value.length()>256||page<0||page>=pages)return null;
            String[] parts=value.split("\\|",-1);
            if(parts.length!=9||!"1".equals(parts[0])||!parts[1].equals(hash)
                    ||!parts[2].equals(Long.toString(size))||!parts[3].equals(Integer.toString(pages))
                    ||!parts[4].equals(Integer.toString(page))||!parts[5].equals(Boolean.toString(horizontal)))return null;
            try{
                float z=Float.parseFloat(parts[6]),x=Float.parseFloat(parts[7]),y=Float.parseFloat(parts[8]);
                return z>0&&!Float.isInfinite(z)&&x>=0&&x<=1&&y>=0&&y<=1?new SavedPosition(z,x,y):null;
            }catch(NumberFormatException malformed){return null;}
        }
    }
    static float horizontalAnchor(float pageWidth,float panX){
        return 0.5f-panX/pageWidth;
    }
    static float panX(float pageWidth,float anchorX){return (0.5f-anchorX)*pageWidth;}
    static double verticalAnchor(double scroll,double pageTop,double pageHeight,double viewport){
        return (scroll+viewport/2-pageTop)/pageHeight;
    }
    static double scroll(double pageTop,double pageHeight,double viewport,double anchorY){
        return pageTop+anchorY*pageHeight-viewport/2;
    }
    /** The reader's current-page probe is above center in continuous mode. */
    static double selectionProbe(double viewport){return Math.min(viewport*0.35,0.5);}
    static double selectionAnchor(double scroll,double pageTop,double pageHeight,double viewport){
        return (scroll+selectionProbe(viewport)-pageTop)/pageHeight;
    }
    static double selectionScroll(double pageTop,double pageHeight,double viewport,double anchorY){
        return pageTop+anchorY*pageHeight-selectionProbe(viewport);
    }
    static float horizontalPageAnchor(float pagePixels,float panY){
        return 0.5f-panY/pagePixels;
    }
    static float panY(float pagePixels,float anchorY){return (0.5f-anchorY)*pagePixels;}
}
