package com.routecontee.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Rect;
import android.graphics.Region;
import java.util.ArrayList;
import java.util.List;

/** Un atlas dessiné sur les géométries géographiques véritables. Aucun relief ou monument inventé. */
final class AtlasArt {
    static final int SIZE=512, PAPER=0xFFF2E5B6, INK=0xFF493925, WATER=0xFF91B7C7;
    static final class Label {
        final float x,y;final String name,cls,category;final int rank;
        Label(float x,float y,String name,String cls,String category,int rank){
            this.x=x;this.y=y;this.name=name;this.cls=cls;this.category=category;this.rank=rank;
        }
    }
    static final class Tile {
        final Bitmap image;final List<Label> labels;
        Tile(Bitmap image,List<Label> labels){this.image=image;this.labels=labels;}
    }
    /** Quatre illustrations originales transparentes ; bornes calculées une seule fois. */
    static final class Symbols {
        final Bitmap sheet;final Rect[] bounds=new Rect[4];
        Symbols(Bitmap sheet){
            this.sheet=sheet;int hw=sheet.getWidth()/2,hh=sheet.getHeight()/2;
            int[] pixels=new int[hw*hh];
            for(int i=0;i<4;i++){
                int x=(i%2)*hw,y=(i/2)*hh;
                sheet.getPixels(pixels,0,hw,x,y,hw,hh);
                int l=hw,t=hh,r=-1,b=-1;
                for(int j=0;j<pixels.length;j++)if((pixels[j]>>>24)>44){
                    int px=j%hw,py=j/hw;l=Math.min(l,px);r=Math.max(r,px);t=Math.min(t,py);b=Math.max(b,py);
                }
                if(r>=l&&b>=t)bounds[i]=new Rect(x+Math.max(0,l-2),y+Math.max(0,t-2),x+Math.min(hw,r+3),y+Math.min(hh,b+3));
            }
        }
        boolean draw(Canvas c,Paint p,int index,float x,float y,float width,boolean bottom){
            Rect src=bounds[index];if(src==null)return false;
            float height=width*src.height()/src.width(),top=bottom?y-height:y-height/2;
            p.setStyle(Paint.Style.FILL);p.setColor(0xFFFFFFFF);p.setFilterBitmap(true);
            c.drawBitmap(sheet,src,new RectF(x-width/2,top,x+width/2,top+height),p);
            return true;
        }
    }
    static Tile draw(AtlasVectorTile data,int z,int tileX,int tileY,Symbols symbols) {
        // Les tuiles détaillées supportent mieux le zoom de rue, tout en gardant le style à la même échelle.
        int resolution=z>=14?768:SIZE;
        Bitmap bitmap=Bitmap.createBitmap(resolution,resolution,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(bitmap);c.drawColor(PAPER);c.scale(resolution/(float)SIZE,resolution/(float)SIZE);
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStrokeJoin(Paint.Join.ROUND);p.setStrokeCap(Paint.Cap.ROUND);
        // Texture très discrète sans suggérer de fausses courbes de niveau.
        p.setColor(0x0C866C3A);
        for(int y=4;y<SIZE;y+=13)for(int x=4;x<SIZE;x+=15){
            int h=mix(tileX*413+tileY*971+x*13+y*71);
            c.drawCircle(x+((h>>>5)&3),y+(h&3),.7f,p);
        }
        List<AtlasVectorTile.Feature> fs=data.features();
        for(String layer:new String[]{"landuse","landcover","park","water"}) {
            for(AtlasVectorTile.Feature f:fs) {
                if(!layer.equals(f.layer)||f.type!=AtlasVectorTile.POLYGON)continue;
                Path shape=path(f);String s=f.cls+" "+f.sub;int color=0;
                boolean wood=s.contains("wood")||s.contains("forest");
                boolean field=s.contains("farm")||s.contains("orchard")||s.contains("vineyard");
                if(layer.equals("water"))color=WATER;
                else if(wood)color=0xFFBCC68B;
                else if(field)color=0xFFEACD8C;
                else if(s.contains("grass")||s.contains("meadow")||s.contains("park")||s.contains("recreation"))color=0xFFD4D9A4;
                else if(s.contains("residential")||s.contains("commercial")||s.contains("industrial"))color=0xFFE8D1AD;
                else if(s.contains("scrub")||s.contains("wetland"))color=0xFFCED3A7;
                else if(s.contains("sand"))color=0xFFF4E5B9;
                if(color==0)continue;
                p.setStyle(Paint.Style.FILL);p.setColor(color);c.drawPath(shape,p);
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(.8f);p.setColor(layer.equals("water")?0xFF718F97:0x507E7747);c.drawPath(shape,p);
                if(z>=11 && (wood||field)) {
                    RectF bounds=new RectF();shape.computeBounds(bounds,true);
                    int left=Math.max(0,(int)bounds.left),right=Math.min(SIZE,(int)bounds.right);
                    int top=Math.max(0,(int)bounds.top),bottom=Math.min(SIZE,(int)bounds.bottom);
                    if(right-left<12||bottom-top<12)continue;
                    if(field){
                        int save=c.save();c.clipPath(shape);
                        p.setColor(0x398D703E);p.setStrokeWidth(1);
                        for(int x=left-(bottom-top);x<right;x+=11)c.drawLine(x,top,x+bottom-top,bottom,p);
                        c.restoreToCount(save);
                    }else{
                        Region area=new Region();area.setPath(shape,new Region(0,0,SIZE,SIZE));
                        int gap=z>=13?19:24;
                        for(int y=(top/gap)*gap;y<bottom;y+=gap)for(int x=(left/gap)*gap;x<right;x+=gap){
                            int h=mix((tileX*31+x)*213+(tileY*31+y)*271);
                            int px=x+(h&7),py=y+((h>>>3)&7);
                            if(area.contains(px,py)&&area.contains(px+4,py+4)&&area.contains(px-4,py-4))
                                tree(c,p,px,py,(h>>>9&3)*.10f+1,symbols);
                        }
                    }
                }
            }
        }
        for(AtlasVectorTile.Feature f:fs)if(f.layer.equals("waterway")&&f.type==AtlasVectorTile.LINE){
            Path line=path(f);float width=f.cls.equals("river")?5:2;
            stroke(c,p,line,width+1,0xFF819EA5);stroke(c,p,line,width,WATER);
        }
        if(z>=13)for(AtlasVectorTile.Feature f:fs)if(f.layer.equals("building")&&f.type==AtlasVectorTile.POLYGON){
            Path shape=path(f);p.setStyle(Paint.Style.FILL);p.setColor(0xFFC99773);c.drawPath(shape,p);
            stroke(c,p,shape,.8f,0xFF96704B);
        }
        // Des routes crème bordées d'encre, de la plus petite à la plus grande.
        for(int order=0;order<=5;order++){
            for(AtlasVectorTile.Feature f:fs){
                if(!f.layer.equals("transportation")||f.type!=AtlasVectorTile.LINE||roadClass(f)!=order)continue;
                float width=roadWidth(order,z);if(width<=0)continue;
                stroke(c,p,path(f),width+(order==0?1:2.5f),f.bridge.equals("tunnel")?0xFFB6A88A:0xFF987C58);
            }
            for(AtlasVectorTile.Feature f:fs){
                if(!f.layer.equals("transportation")||f.type!=AtlasVectorTile.LINE||roadClass(f)!=order)continue;
                float width=roadWidth(order,z);if(width<=0)continue;
                stroke(c,p,path(f),width,order>=4?0xFFFFF3CA:0xFFFCF5DF);
            }
        }
        List<Label> labels=new ArrayList<>();
        for(AtlasVectorTile.Feature f:fs){
            if(z>=13&&f.layer.equals("transportation_name")&&f.type==AtlasVectorTile.LINE&&!f.name.isEmpty()&&roadClass(f)>=1){
                // Nom au milieu du plus long tronçon, visible seulement à fort zoom.
                double longest=0;float bestX=0,bestY=0;
                for(int[] path:f.paths)for(int i=2;i+1<path.length;i+=2){
                    double length=Math.hypot(path[i]-path[i-2],path[i+1]-path[i-1]);
                    float lx=(path[i]+path[i-2])/(2f*f.extent),ly=(path[i+1]+path[i-1])/(2f*f.extent);
                    if(length>longest&&lx>=0&&lx<1&&ly>=0&&ly<1){longest=length;bestX=lx;bestY=ly;}
                }
                if(longest>f.extent*.035)labels.add(new Label(bestX,bestY,f.name,f.cls,"road",5-roadClass(f)));
                continue;
            }
            if(f.type!=AtlasVectorTile.POINT||f.paths.isEmpty())continue;
            boolean place=f.layer.equals("place"),poi=f.layer.equals("poi")&&z>=13;
            if(!place&&!poi)continue;
            if(place&&f.name.isEmpty())continue;
            if(place&&(f.cls.equals("country")||f.cls.equals("state")||f.cls.equals("continent"))&&z>8)continue;
            if(place&&(f.cls.equals("suburb")||f.cls.equals("neighbourhood")||f.cls.equals("quarter"))&&z<14)continue;
            if(place&&f.cls.equals("hamlet")&&z<13)continue;
            int[] pt=f.paths.get(0);if(pt.length<2)continue;
            float x=pt[0]/(float)f.extent,y=pt[1]/(float)f.extent;
            if(x<0||x>=1||y<0||y>=1)continue;
            labels.add(new Label(x,y,f.name,f.cls,place?"place":f.cls+" "+f.sub,f.rank));
        }
        return new Tile(bitmap,labels);
    }
    private static Path path(AtlasVectorTile.Feature f){
        Path p=new Path();p.setFillType(Path.FillType.EVEN_ODD);
        float k=SIZE/(float)f.extent;
        for(int[] a:f.paths){
            if(a.length<2)continue;p.moveTo(a[0]*k,a[1]*k);
            for(int i=2;i+1<a.length;i+=2)p.lineTo(a[i]*k,a[i+1]*k);
            if(f.type==AtlasVectorTile.POLYGON)p.close();
        }return p;
    }
    private static int roadClass(AtlasVectorTile.Feature f){
        switch(f.cls){
            case "motorway":return 5;case "trunk":return 4;case "primary":return 3;
            case "secondary":return 2;case "tertiary":case "minor":case "service":return 1;
            case "track":case "path":return 0;default:return -1;
        }
    }
    private static float roadWidth(int type,int z){
        if(type<0)return 0;
        if(z<10&&type<3||z<12&&type==0)return 0;
        return new float[]{1.1f,2.4f,4.2f,5.8f,7.2f,8.5f}[type];
    }
    private static void stroke(Canvas c,Paint p,Path path,float width,int color){
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(width);p.setColor(color);c.drawPath(path,p);
    }
    private static int mix(int x){x^=x>>>16;x*=0x7feb352d;x^=x>>>15;x*=0x846ca68b;return x^(x>>>16);}
    private static void tree(Canvas c,Paint p,float x,float y,float s,Symbols symbols){
        if(symbols!=null&&symbols.draw(c,p,0,x,y,23*s,false))return;
        p.setStyle(Paint.Style.FILL);p.setColor(0x567D7443);c.drawOval(new RectF(x-5*s,y+1*s,x+8*s,y+5*s),p);
        p.setColor(0xFF896346);c.drawRect(x-1*s,y,x+1*s,y+5*s,p);
        p.setColor(0xFF5F853D);c.drawCircle(x-3*s,y-1*s,4*s,p);c.drawCircle(x+3*s,y-1*s,4*s,p);c.drawCircle(x,y-5*s,5*s,p);
        p.setColor(0xFFA5B965);c.drawCircle(x-1*s,y-6*s,3*s,p);
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(.65f);p.setColor(0xFF55713C);c.drawCircle(x-3*s,y-1*s,4*s,p);
        p.setStyle(Paint.Style.FILL);
    }
    // Petits pictogrammes génériques inspirés des gravures d'atlas. Pas de représentation d'un édifice réel.
    static void landmark(Canvas c,Paint p,float x,float y,float size,String category,Symbols symbols){
        int kind=category.contains("castle")?2:category.contains("church")||category.contains("place_of_worship")?3:category.equals("village")?1:-1;
        if(kind>=0&&symbols!=null&&symbols.draw(c,p,kind,x,y,size,true))return;
        int saved=c.save();c.translate(x,y);c.scale(size/24f,size/24f);
        p.setStyle(Paint.Style.FILL);p.setColor(0x557A6C44);c.drawOval(new RectF(-12,7,12,11),p);
        boolean castle=category.contains("castle")||category.contains("historic")||category.contains("monument");
        if(castle){
            p.setColor(0xFFE1C99B);c.drawRect(-8,-4,8,7,p);c.drawRect(-11,-9,-5,7,p);c.drawRect(5,-9,11,7,p);
            p.setColor(0xFF675145);roof(c,p,-8,-9,4);roof(c,p,8,-9,4);
            p.setColor(INK);c.drawRect(-1,1,1,7,p);
        }else{
            p.setColor(0xFFE3C99D);c.drawRect(-10,-2,10,7,p);
            p.setColor(0xFFB16A48);roof(c,p,-5,-2,6);roof(c,p,5,-2,6);
            p.setColor(0xFFE3C99D);c.drawRect(-2,-9,2,7,p);
            p.setColor(0xFF66544A);roof(c,p,0,-9,3);
            p.setColor(INK);c.drawRect(-.9f,3,.9f,7,p);
        }
        c.restoreToCount(saved);
    }
    private static void roof(Canvas c,Paint p,float x,float base,float w){
        Path roof=new Path();roof.moveTo(x-w,base);roof.lineTo(x,base-6);roof.lineTo(x+w,base);roof.close();c.drawPath(roof,p);
    }
}
