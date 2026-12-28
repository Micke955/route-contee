package com.routecontee.app;

import org.junit.Test;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import static org.junit.Assert.*;

public class AtlasVectorTileTest {
    private static byte[] concat(byte[]... parts){
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        for(byte[] b:parts)out.write(b,0,b.length);
        return out.toByteArray();
    }
    private static byte[] var(long value){
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        while((value&~127L)!=0){out.write((int)value&127|128);value>>>=7;}
        out.write((int)value);return out.toByteArray();
    }
    private static byte[] ints(int... values){
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        for(int i:values){byte[] b=var(i);out.write(b,0,b.length);}
        return out.toByteArray();
    }
    private static byte[] field(int number,byte[] content){return concat(var(number*8+2),var(content.length),content);}
    private static byte[] number(int field,int value){return concat(var(field*8),var(value));}
    private static byte[] string(int field,String value){return field(field,value.getBytes(StandardCharsets.UTF_8));}
    private static byte[] value(String v){return field(4,string(1,v));}
    private static byte[] layer(String name,int extent,byte[] feature,byte[] extra){
        return field(3,concat(string(1,name),field(2,feature),extra,number(5,extent),number(15,2)));
    }
    @Test public void projectionRoundTrip(){
        double lat=46.5558,lon=-1.05;
        assertEquals(lat,AtlasProjection.lat(AtlasProjection.y(lat)),1e-8);
        assertEquals(lon,AtlasProjection.lon(AtlasProjection.x(lon)),1e-8);
        assertEquals(4072,AtlasProjection.tile(AtlasProjection.x(lon),13));
    }
    @Test public void projectionWrapsAndClamps(){
        assertEquals(.02,AtlasProjection.relativeX(.01,.99),1e-9);
        assertEquals(.95,AtlasProjection.wrap(-.05),1e-9);
        assertEquals(0,AtlasProjection.tile(AtlasProjection.y(90),14));
        assertEquals(16383,AtlasProjection.tile(AtlasProjection.y(-90),14));
    }
    @Test public void readsFrenchPlaceAndCoordinates() throws IOException{
        byte[] f=concat(field(2,ints(0,0,1,1,2,2)),number(3,1),field(4,ints(9,2048,4096)));
        byte[] props=concat(string(3,"name"),string(3,"name:fr"),string(3,"class"),value("Other"),value("Sainte-Hermine"),value("village"));
        AtlasVectorTile.Feature q=AtlasVectorTile.read(layer("place",4096,f,props)).features().get(0);
        assertEquals("Sainte-Hermine",q.name);assertEquals("village",q.cls);
        assertArrayEquals(new int[]{1024,2048},q.paths.get(0));
    }
    @Test public void readsRoadWithSignedDeltas() throws IOException{
        byte[] f=concat(number(3,2),field(4,ints(9,20,40,18,8,7,3,10)));
        AtlasVectorTile.Feature q=AtlasVectorTile.read(layer("transportation",4096,f,new byte[0])).features().get(0);
        assertArrayEquals(new int[]{10,20,14,16,12,21},q.paths.get(0));
    }
    @Test public void retainsNamedRoadsForStreetZoom() throws IOException{
        byte[] f=concat(field(2,ints(0,0,1,1)),number(3,2),field(4,ints(9,20,40,10,8,7)));
        byte[] props=concat(string(3,"class"),string(3,"ref"),value("primary"),value("D 137"));
        AtlasVectorTile.Feature q=AtlasVectorTile.read(layer("transportation_name",4096,f,props)).features().get(0);
        assertEquals("D 137",q.name);assertEquals("primary",q.cls);
    }
    @Test public void filtersNonTouristPoints() throws IOException{
        byte[] f=concat(field(2,ints(0,0)),number(3,1),field(4,ints(9,4,8)));
        assertTrue(AtlasVectorTile.read(layer("poi",4096,f,concat(string(3,"class"),value("shop")))).features().isEmpty());
        assertEquals(1,AtlasVectorTile.read(layer("poi",4096,f,concat(string(3,"class"),value("castle")))).features().size());
    }
    @Test(expected=IOException.class) public void rejectsTruncatedGeometry() throws IOException{
        AtlasVectorTile.read(layer("water",4096,concat(number(3,2),field(4,ints(9,20))),new byte[0]));
    }
    @Test(expected=IOException.class) public void rejectsInvalidExtent() throws IOException{
        AtlasVectorTile.read(layer("place",0,new byte[0],new byte[0]));
    }
    @Test(expected=IOException.class) public void rejectsTruncatedMessage() throws IOException{
        AtlasVectorTile.read(new byte[]{26,30,1});
    }
}
