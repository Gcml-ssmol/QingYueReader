package cn.qingyue.pdf;

/** Docking leaves room for reading even at the smallest supported tablet width. */
public final class NavigationLayoutTest {
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args){
        for(int width:new int[]{240,320,360,411,480,599})check(!ReaderSidebarLayout.canDock(width)&&ReaderSidebarLayout.width(width)==0,"narrow pane squeezed at "+width);
        for(int width:new int[]{600,720,800,1024,1280,1920}){int rail=ReaderSidebarLayout.width(width);check(rail>=112&&rail<=168,"rail out of bounds");check(width-rail>=480,"reading pane too narrow");check(rail<=width/4,"rail consumes over quarter of reading row");}
        check(ReaderSidebarLayout.width(800)==133&&ReaderSidebarLayout.width(1280)==168,"responsive width decisions");
        check(ReaderSidebarLayout.width(599, 2f) == 0, "large fonts cannot open a rail in a narrow split");
        check(ReaderSidebarLayout.width(673, 2f) > ReaderSidebarLayout.width(673)
                && 673 - ReaderSidebarLayout.width(673, 2f) >= 480, "large labels leave room for the page");
        check(!ReaderSidebarLayout.canDock(850, 190, 1f) && !ReaderSidebarLayout.canDock(673, 270, 2f),
                "short viewports need modal navigation");
        check(ReaderSidebarLayout.canDock(673, 500, 2f), "tablet in portrait can dock at large type");
        System.out.println("NavigationLayoutTest passed: font scale, short windows and minimum reading width.");
    }
}
