package cn.qingyue.pdf;

/** Pixel math uses the measured window, including on live resize. */
final class StudyLayout {
    private StudyLayout() {}
    static boolean dual(int width,int threshold,boolean attached){return attached&&width>=threshold;}
    static int left(int width,int gap,int minimum,float requested){
        int space=Math.max(0,width-gap);
        return Math.round(space*ratio(requested,space,minimum));
    }
    static float ratio(float fraction, int available, int minimum) {
        if (available <= 2 * minimum || Float.isNaN(fraction)) return .5f;
        float edge = minimum / (float) available;
        return Math.max(edge, Math.min(1f - edge, fraction));
    }
}
