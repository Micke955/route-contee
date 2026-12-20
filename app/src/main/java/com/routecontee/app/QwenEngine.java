package com.routecontee.app;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

final class QwenEngine implements AutoCloseable {
    private long pointer;
    QwenEngine(File directory) throws IOException {
        try{System.loadLibrary("route_qwen");pointer=openNative(directory.getAbsolutePath());}
        catch(LinkageError e){throw new IOException("Moteur Qwen indisponible sur ce téléphone",e);}
        if(pointer==0)throw new IOException("Chargement Qwen impossible");
    }
    void generate(String text,String voice,File target) throws IOException {
        generateNative(pointer,text.getBytes(StandardCharsets.UTF_8),voice,target.getAbsolutePath());
    }
    @Override public void close(){if(pointer!=0){closeNative(pointer);pointer=0;}}
    private static native long openNative(String folder) throws IOException;
    private static native void closeNative(long pointer);
    private static native void generateNative(long pointer,byte[] text,String voice,String target) throws IOException;
}
