package com.routecontee.app;
import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;
public class QwenTextTest {
    @Test public void shortFrenchTextIsUnchanged(){assertEquals(List.of("Bonjour à toutes et à tous."),QwenText.chunks(" Bonjour à toutes et à tous. "));}
    @Test public void chunksPreserveAllWordsAndStaySmall(){
        String text="Nous longeons une ville ancienne. ".repeat(22).trim();
        List<String> chunks=QwenText.chunks(text);
        assertEquals(text,String.join(" ",chunks));
        for(String chunk:chunks){assertFalse(chunk.isEmpty());assertTrue(chunk.length()<=QwenText.MAX_CHUNK_CHARS);}
    }
    @Test public void veryLongWordIsPreserved(){String text="x".repeat(701);assertEquals(text,String.join("",QwenText.chunks(text)));}
    @Test public void emptyTextProducesNoAudioChunks(){assertTrue(QwenText.chunks("   ").isEmpty());}
    @Test public void unicodePairsAreNotSplit(){
        String text="x".repeat(95)+"🚗"+"y".repeat(170);
        List<String> chunks=QwenText.chunks(text);
        assertEquals(text,String.join("",chunks));
        for(String chunk:chunks)assertFalse(Character.isHighSurrogate(chunk.charAt(chunk.length()-1)));
    }
}
