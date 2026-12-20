package com.routecontee.app;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import java.io.*;
import java.nio.*;
import java.nio.file.Files;
import java.util.List;
import static org.junit.Assert.*;

public class QwenFilesTest {
    @Rule public TemporaryFolder folder=new TemporaryFolder();
    private File segment(String name,byte[] pcm)throws Exception {
        File f=folder.newFile(name);ByteBuffer b=ByteBuffer.allocate(44+pcm.length).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes("US-ASCII")).putInt(36+pcm.length).put("WAVEfmt ".getBytes("US-ASCII"));
        b.putInt(16).putShort((short)1).putShort((short)1).putInt(24000).putInt(48000).putShort((short)2).putShort((short)16);
        b.put("data".getBytes("US-ASCII")).putInt(pcm.length).put(pcm);Files.write(f.toPath(),b.array());return f;
    }
    @Test public void mergesPcmWithoutEmbeddingIntermediateHeaders()throws Exception {
        File a=segment("a.wav",new byte[]{1,2,3,4}),b=segment("b.wav",new byte[]{5,6});
        File result=new File(folder.getRoot(),"result.wav");QwenFiles.merge(List.of(a,b),result);
        byte[] bytes=Files.readAllBytes(result.toPath());assertEquals(50,bytes.length);
        ByteBuffer view=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(42,view.getInt(4));assertEquals(6,view.getInt(40));assertEquals(24000,view.getInt(24));
        assertArrayEquals(new byte[]{1,2,3,4,5,6},java.util.Arrays.copyOfRange(bytes,44,50));
        assertFalse(new File(result.getPath()+".part").exists());
    }
    @Test public void badSegmentDoesNotReplaceCompletedStory()throws Exception {
        File result=segment("result.wav",new byte[]{7,8});byte[] original=Files.readAllBytes(result.toPath());
        File bad=folder.newFile("bad.wav");Files.write(bad.toPath(),new byte[8]);
        try{QwenFiles.merge(List.of(bad),result);fail("Should reject incomplete header");}catch(IOException expected){}
        assertArrayEquals(original,Files.readAllBytes(result.toPath()));assertFalse(new File(result.getPath()+".part").exists());
    }
    @Test public void emptyGenerationNeverBecomesAReadyStory()throws Exception {
        File result=new File(folder.getRoot(),"empty.wav");
        try{QwenFiles.merge(List.of(),result);fail("Should reject empty audio");}catch(IOException expected){}
        assertFalse(QwenFiles.ready(result));
    }
}
