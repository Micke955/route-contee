package com.routecontee.app;
import java.util.ArrayList;
import java.util.List;
/** Small chunks bound the native decoder working set; no text is discarded. */
public final class QwenText {
    public static final int MAX_CHUNK_CHARS=96;
    private QwenText() { }
    public static List<String> chunks(String text) {
        List<String> result=new ArrayList<>();String remaining=text.trim();
        while(!remaining.isEmpty()) {
            int end=Math.min(MAX_CHUNK_CHARS,remaining.length());
            if(end<remaining.length()) {
                int sentence=-1;
                for(int i=40;i<end;i++) if(NarrationLogic.isSentenceEnd(remaining,i) || remaining.charAt(i)==';' && Character.isWhitespace(remaining.charAt(i+1)))sentence=i+1;
                if(sentence>0)end=sentence;
                else {int space=remaining.lastIndexOf(' ',end);if(space>0)end=space;}
                if(end>0 && Character.isHighSurrogate(remaining.charAt(end-1)))end--;
            }
            result.add(remaining.substring(0,end).trim());remaining=remaining.substring(end).trim();
        }
        return result;
    }
}
