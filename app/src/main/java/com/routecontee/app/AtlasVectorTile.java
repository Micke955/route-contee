package com.routecontee.app;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Lecteur borné du format ouvert Mapbox Vector Tile (protobuf), sans dépendance externe. */
final class AtlasVectorTile {
    static final int POINT=1, LINE=2, POLYGON=3;
    static final int MAX_BYTES=8*1024*1024;
    private static final int MAX_FEATURES=24_000, MAX_COMMANDS=300_000;
    static final class Feature {
        final String layer, cls, sub, name, bridge;
        final int type, extent, rank;
        final List<int[]> paths;
        Feature(String layer,String cls,String sub,String name,String bridge,int type,int extent,int rank,List<int[]> paths) {
            this.layer=layer;this.cls=cls;this.sub=sub;this.name=name;this.bridge=bridge;this.type=type;
            this.extent=extent;this.rank=rank;this.paths=paths;
        }
    }
    private final List<Feature> items;
    private AtlasVectorTile(List<Feature> items) {this.items=Collections.unmodifiableList(items);}
    List<Feature> features(){return items;}
    private static boolean wanted(String n){
        switch(n){
            case "landcover": case "landuse": case "park": case "water": case "waterway":
            case "transportation": case "transportation_name": case "building": case "place": case "poi": case "water_name":
                return true;
            default:return false;
        }
    }
    static AtlasVectorTile read(byte[] bytes) throws IOException {
        if(bytes.length>MAX_BYTES)throw new IOException("Tuile trop volumineuse");
        Reader r=new Reader(bytes,0,bytes.length);List<Feature> out=new ArrayList<>();
        while(r.more()){
            int tag=r.tag();
            if(tag==26)layer(r.message(),out);else r.skip(tag&7);
            if(out.size()>MAX_FEATURES)throw new IOException("Trop d'objets");
        }
        return new AtlasVectorTile(out);
    }
    private static void layer(Reader r,List<Feature> output)throws IOException {
        String name="";int extent=4096;
        List<Reader> features=new ArrayList<>();List<String> keys=new ArrayList<>(),values=new ArrayList<>();
        while(r.more()){
            int tag=r.tag();
            switch(tag){
                case 10:name=r.string();break;
                case 18:features.add(r.message());if(features.size()>MAX_FEATURES)throw new IOException("Trop d'objets");break;
                case 26:keys.add(r.string());break;
                case 34:values.add(value(r.message()));break;
                case 40:extent=r.uint();break;
                default:r.skip(tag&7);
            }
        }
        if(!wanted(name))return;
        if(extent<256||extent>32768)throw new IOException("Étendue de tuile invalide");
        int commands=0;
        for(Reader f:features){
            Feature item=feature(f,name,extent,keys,values);
            if(item==null)continue;
            for(int[] path:item.paths)commands+=path.length;
            if(commands>MAX_COMMANDS*2)throw new IOException("Géométrie trop complexe");
            output.add(item);
        }
    }
    private static String value(Reader r)throws IOException{
        String v="";
        while(r.more()){
            int t=r.tag();
            if(t==10)v=r.string();
            else if(t==32||t==40||t==56)v=Long.toString(r.var());
            else if(t==48){long n=r.var();v=Long.toString((n>>>1)^-(n&1));}
            else r.skip(t&7);
        }
        return v;
    }
    private static Feature feature(Reader r,String layer,int extent,List<String> keys,List<String> values)throws IOException{
        int type=0;Ints tags=new Ints(),geometry=new Ints();
        while(r.more()){
            int tag=r.tag();
            if(tag==18){Reader list=r.message();while(list.more())tags.add(list.uint());}
            else if(tag==16)tags.add(r.uint());
            else if(tag==24)type=r.uint();
            else if(tag==34){Reader g=r.message();while(g.more())geometry.add(g.uint());}
            else if(tag==32)geometry.add(r.uint());
            else r.skip(tag&7);
        }
        if(type<POINT||type>POLYGON||geometry.size==0)return null;
        String cls="",sub="",name="",local="",bridge="",ref="";int rank=99;
        for(int i=0;i+1<tags.size;i+=2){
            int k=tags.a[i],v=tags.a[i+1];
            if(k<0||v<0||k>=keys.size()||v>=values.size())continue;
            String value=values.get(v);
            switch(keys.get(k)){
                case "class":cls=value;break;
                case "subclass":sub=value;break;
                case "name":name=value;break;
                case "name:fr":local=value;break;
                case "ref":ref=value;break;
                case "brunnel":bridge=value;break;
                case "rank":try{rank=Integer.parseInt(value);}catch(NumberFormatException ignored){}break;
            }
        }
        if(!local.isEmpty())name=local;
        if(name.isEmpty()&&layer.equals("transportation_name"))name=ref;
        if(name.length()>160)name=name.substring(0,160);
        if("poi".equals(layer)){
            String category=cls+" "+sub;
            // Pictogrammes illustratifs uniquement pour des objets touristiques effectivement cartographiés.
            if(!(category.contains("castle")||category.contains("historic")||category.contains("monument")||
                 category.contains("museum")||category.contains("attraction")||category.contains("church")||
                 category.contains("place_of_worship")||category.contains("viewpoint")))return null;
        }
        List<int[]> paths=geometry(type,geometry);
        if(paths.isEmpty())return null;
        return new Feature(layer,cls,sub,name,bridge,type,extent,rank,paths);
    }
    private static List<int[]> geometry(int type,Ints g)throws IOException{
        int x=0,y=0,i=0;Ints path=new Ints();List<int[]> paths=new ArrayList<>();
        while(i<g.size){
            int command=g.a[i++],id=command&7,count=command>>>3;
            if(count<=0||count>MAX_COMMANDS)throw new IOException("Commande de géométrie invalide");
            if(id==1||id==2){
                if(count>(g.size-i)/2)throw new IOException("Géométrie tronquée");
                for(int at=0;at<count;at++){
                    x=coordinate(x,g.a[i++]);y=coordinate(y,g.a[i++]);
                    if(id==1 && path.size>0){paths.add(path.copy());path=new Ints();}
                    path.add(x);path.add(y);
                    if(type==POINT){paths.add(path.copy());path=new Ints();}
                }
            }else if(id==7){
                if(path.size>0){paths.add(path.copy());path=new Ints();}
            }else throw new IOException("Commande de géométrie inconnue");
            if(paths.size()>MAX_FEATURES)throw new IOException("Trop de chemins");
        }
        if(path.size>0)paths.add(path.copy());
        return paths;
    }
    private static int coordinate(int x,int v)throws IOException{
        long n=(long)x+((v>>>1)^-(v&1));
        if(Math.abs(n)>1_000_000)throw new IOException("Coordonnée hors limites");
        return (int)n;
    }
    private static final class Ints {
        int[] a=new int[16];int size;
        void add(int v)throws IOException{if(size>=MAX_COMMANDS)throw new IOException("Géométrie trop grande");
            if(size==a.length)a=Arrays.copyOf(a,Math.min(MAX_COMMANDS,a.length*2));a[size++]=v;}
        int[] copy(){return Arrays.copyOf(a,size);}
    }
    private static final class Reader {
        final byte[] bytes;int p;final int end;
        Reader(byte[] bytes,int start,int end){this.bytes=bytes;this.p=start;this.end=end;}
        boolean more(){return p<end;}
        long var()throws IOException{
            long v=0;
            for(int i=0;i<10;i++){
                if(p>=end)throw new IOException("Protobuf tronqué");int b=bytes[p++]&255;
                if(i==9 && (b&254)!=0)throw new IOException("Varint trop grand");
                v|=(long)(b&127)<<(7*i);
                if((b&128)==0)return v;
            }throw new IOException("Varint trop grand");
        }
        int uint()throws IOException{long v=var();if(v<0||v>0xffffffffL)throw new IOException("Entier trop grand");return (int)v;}
        int tag()throws IOException{int tag=uint();if(tag<=0)throw new IOException("Champ invalide");return tag;}
        Reader message()throws IOException{int n=uint();if(n<0||n>end-p)throw new IOException("Message tronqué");Reader r=new Reader(bytes,p,p+n);p+=n;return r;}
        String string()throws IOException{Reader r=message();return new String(bytes,r.p,r.end-r.p,StandardCharsets.UTF_8);}
        void skip(int wire)throws IOException{
            switch(wire){case 0:var();return;case 1:advance(8);return;case 2:message();return;case 5:advance(4);return;default:throw new IOException("Type protobuf non supporté");}
        }
        void advance(int n)throws IOException{if(n<0||n>end-p)throw new IOException("Champ tronqué");p+=n;}
    }
}
