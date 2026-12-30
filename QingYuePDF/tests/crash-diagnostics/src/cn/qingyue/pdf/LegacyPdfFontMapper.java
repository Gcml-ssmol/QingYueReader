package cn.qingyue.pdf;

/** Record application startup decisions. Real missing-font PDFs are covered on device. */
final class LegacyPdfFontMapper {
    static int installs;
    static void install(QingYueApplication app){installs++;}
}
