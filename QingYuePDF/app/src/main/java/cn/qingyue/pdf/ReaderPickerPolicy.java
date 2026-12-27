package cn.qingyue.pdf;

/** Deliver a reader result only once the same PDF and its sidecar have reopened. */
final class ReaderPickerPolicy {
    enum Decision { WAIT_READER, WAIT_METADATA, REJECT, DELIVER }
    private ReaderPickerPolicy(){}

    // Library metadata edits replace LibraryItem objects but leave the actual PDF unchanged.
    static String fingerprint(String id,String hash,long size,int pages){
        return id+"|"+hash+"|"+size+"|"+pages;
    }

    static Decision decide(String expected,String active,boolean opening,boolean reader,boolean metadata) {
        if(expected==null||!expected.equals(active))return Decision.REJECT;
        if(opening)return Decision.WAIT_READER;
        if(!reader)return Decision.REJECT;
        return metadata?Decision.DELIVER:Decision.WAIT_METADATA;
    }
}
