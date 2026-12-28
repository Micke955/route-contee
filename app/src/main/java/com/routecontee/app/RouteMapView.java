package com.routecontee.app;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** Atlas géographique interactif. Les marqueurs et le trajet sont indépendants du réseau. */
final class RouteMapView extends View {
    private final Ui ui;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final GestureDetector drag;
    private final ScaleGestureDetector pinch;
    private final Consumer<NarrationLogic.Poi> open;
    private final boolean live;
    private final boolean showMascot;
    private final Bitmap mascot;
    private final AtlasTileStore store;
    private List<double[]> route=Collections.emptyList();
    private List<NarrationLogic.Poi> places=Collections.emptyList();
    private final List<Marker> markers=new ArrayList<>();
    private final List<RectF> occupied=new ArrayList<>();
    private double[] car;
    private double heading=Double.NaN,cx,cy,zoom=13.0;
    private boolean centered,follow=true,needsFit;
    private double startX,startY,targetX,targetY,shownX,shownY;
    private long motionAt;
    private boolean positionSeen,detached;
    private static final long GLIDE=550;
    private static final class Marker{
        final float x,y;final NarrationLogic.Poi poi;
        Marker(float x,float y,NarrationLogic.Poi poi){this.x=x;this.y=y;this.poi=poi;}
    }
    private static final class Caption {
        final AtlasArt.Label label;final float x,y;
        Caption(AtlasArt.Label label,float x,float y){this.label=label;this.x=x;this.y=y;}
    }
    RouteMapView(Ui ui,boolean live,Consumer<NarrationLogic.Poi> open){
        super(ui.c);this.ui=ui;this.live=live;this.open=open;
        showMascot=MascotView.enabled(getContext());
        Bitmap carIcon=null;
        if(showMascot)try(InputStream in=getContext().getAssets().open("mascotte.gif")){
            carIcon=BitmapFactory.decodeStream(in);
        }catch(Exception ignored){}
        mascot=carIcon;store=new AtlasTileStore(getContext(),this::invalidate);
        setBackgroundColor(AtlasArt.PAPER);
        setContentDescription("Atlas des routes et lieux réels. Le trajet doré montre votre position et votre chemin. Les récits sont accessibles sous la carte.");
        drag=new GestureDetector(getContext(),new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onScroll(MotionEvent a,MotionEvent b,float dx,float dy){
                if(!centered||pinch.isInProgress())return false;
                follow=false;double scale=world();cx=AtlasProjection.wrap(cx+dx/scale);
                cy=clamp(cy+dy/scale,0,1);invalidate();return true;
            }
            @Override public boolean onSingleTapUp(MotionEvent e){
                for(Marker m:markers)if(Math.hypot(m.x-e.getX(),m.y-e.getY())<ui.dp(24)){
                    performClick();RouteMapView.this.open.accept(m.poi);return true;}
                return false;
            }
        });
        pinch=new ScaleGestureDetector(getContext(),new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScale(ScaleGestureDetector d){zoom(d.getScaleFactor());return true;}
        });
    }
    @Override protected void onDetachedFromWindow(){
        detached=true;store.close();super.onDetachedFromWindow();
    }
    void update(List<double[]> route,List<NarrationLogic.Poi> places,double[] car,double heading){
        this.route=route;this.places=places;this.heading=heading;
        if(car!=null){
            double x=AtlasProjection.x(car[1]),y=AtlasProjection.y(car[0]);
            if(!positionSeen){targetX=shownX=startX=x;targetY=shownY=startY=y;positionSeen=true;motionAt=0;}
            else if(Math.abs(x-targetX)>1e-10||Math.abs(y-targetY)>1e-10){
                animatePosition(SystemClock.elapsedRealtime());
                startX=shownX;startY=shownY;targetX=x;targetY=y;motionAt=SystemClock.elapsedRealtime();
            }
            if(!centered){cx=x;cy=y;centered=true;}
        }
        this.car=car;
        if(!live&&!centered){needsFit=true;fit();}
        invalidate();
    }
    private boolean animatePosition(long now){
        if(!positionSeen)return false;
        double f=motionAt==0?1:clamp((now-motionAt)/(double)GLIDE,0,1);
        // Interpolation entre deux positions déjà reçues. Aucune extrapolation.
        double smooth=f*f*(3-2*f);
        shownX=AtlasProjection.wrap(startX+AtlasProjection.relativeX(targetX,startX)*smooth);
        shownY=startY+(targetY-startY)*smooth;
        if(f>=1){shownX=targetX;shownY=targetY;}
        return f<1;
    }
    void zoom(double factor){
        if(!Double.isFinite(factor)||factor<=0)return;
        zoom=clamp(zoom+Math.log(factor)/Math.log(2),4,16.3);invalidate();
    }
    void recenter(){
        follow=true;
        if(live){zoom=13.0;if(car!=null){cx=AtlasProjection.x(car[1]);cy=AtlasProjection.y(car[0]);centered=true;}}
        else{needsFit=true;fit();}
        invalidate();
    }
    private void fit(){
        if(!needsFit||getWidth()<=0||getHeight()<=0)return;
        double minX=1,maxX=0,minY=1,maxY=0;boolean any=false;
        for(double[] point:route){double x=AtlasProjection.x(point[1]),y=AtlasProjection.y(point[0]);minX=Math.min(minX,x);maxX=Math.max(maxX,x);minY=Math.min(minY,y);maxY=Math.max(maxY,y);any=true;}
        for(NarrationLogic.Poi q:places){double x=AtlasProjection.x(q.lon),y=AtlasProjection.y(q.lat);minX=Math.min(minX,x);maxX=Math.max(maxX,x);minY=Math.min(minY,y);maxY=Math.max(maxY,y);any=true;}
        needsFit=false;
        if(!any)return;
        cx=(minX+maxX)/2;cy=(minY+maxY)/2;
        double wanted=Math.min(Math.max(100,getWidth()-ui.dp(56))/Math.max(.00006,maxX-minX),
                               Math.max(100,getHeight()-ui.dp(56))/Math.max(.00006,maxY-minY));
        zoom=clamp(Math.log(wanted/ui.dp(256))/Math.log(2),4,14);centered=true;
    }
    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){super.onSizeChanged(w,h,oldw,oldh);fit();}
    @Override public boolean onTouchEvent(MotionEvent e){
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN&&getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
        pinch.onTouchEvent(e);drag.onTouchEvent(e);
        if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL)
            if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
        return true;
    }
    @Override public boolean performClick(){super.performClick();return true;}
    private double world(){return AtlasProjection.worldPixels(zoom,ui.dp(256));}
    private float screenX(double x){return (float)(getWidth()*.5+AtlasProjection.relativeX(x,cx)*world());}
    private float screenY(double y){return (float)(getHeight()*.5+(y-cy)*world());}
    private static double clamp(double v,double a,double b){return Math.max(a,Math.min(b,v));}

    @Override protected void onDraw(Canvas c){
        super.onDraw(c);if(detached)return;
        markers.clear();occupied.clear();
        if(!centered){message(c,live?"Recherche du signal GPS…":"Aucun tracé disponible");return;}
        boolean moving=animatePosition(SystemClock.elapsedRealtime());
        if(live&&follow&&car!=null){cx=shownX;cy=clamp(shownY-getHeight()*.10/world(),0,1);}
        c.drawColor(AtlasArt.PAPER);
        List<Caption> labels=new ArrayList<>();
        int count=drawTiles(c,labels);
        drawRoute(c);
        // Réserver d'abord la place des récits et de la voiture ; les noms de villes ne les recouvrent pas.
        NarrationLogic.Poi next=live?TourService.nextStory():null;
        List<NarrationLogic.Poi> pinPlaces=new ArrayList<>(places);
        if(next!=null){pinPlaces.removeIf(q->q.id==next.id);pinPlaces.add(0,next);}
        for(NarrationLogic.Poi q:pinPlaces){
            float x=screenX(AtlasProjection.x(q.lon)),y=screenY(AtlasProjection.y(q.lat));
            if(!visible(x,y,ui.dp(15)))continue;
            boolean overlap=false;for(Marker m:markers)if(Math.hypot(m.x-x,m.y-y)<ui.dp(32)){overlap=true;break;}
            if(!overlap){markers.add(new Marker(x,y,q));occupied.add(new RectF(x-ui.dp(20),y-ui.dp(35),x+ui.dp(20),y+ui.dp(8)));}
        }
        if(car!=null){
            float x=screenX(shownX),y=screenY(shownY);
            occupied.add(new RectF(x-ui.dp(36),y-ui.dp(56),x+ui.dp(36),y+ui.dp(22)));
        }
        if(next!=null)for(Marker m:markers)if(m.poi.id==next.id){drawNextLabel(c,m);break;}
        labels.sort(Comparator.comparingInt(a->priority(a.label)));
        Set<String> names=new HashSet<>();
        for(Caption a:labels)drawLabel(c,a,names);
        for(Marker m:markers)drawStory(c,m);
        if(car!=null)drawCar(c,screenX(shownX),screenY(shownY));
        if(count==0)message(c,store.loading()?"Chargement de l’atlas…":"Fond de carte indisponible");
        if(live&&car==null)message(c,"Position GPS en attente");
        if(moving&&live&&car!=null)postInvalidateOnAnimation();
    }
    private int drawTiles(Canvas c,List<Caption> labels){
        int z=(int)clamp(Math.floor(zoom+.30),0,14),n=1<<z;
        double scale=world(),tile=scale/n,left=cx-getWidth()/(2*scale),right=cx+getWidth()/(2*scale);
        double top=cy-getHeight()/(2*scale),bottom=cy+getHeight()/(2*scale);
        int x0=(int)Math.floor(left*n),x1=(int)Math.floor(right*n),y0=Math.max(0,(int)Math.floor(top*n)),y1=Math.min(n-1,(int)Math.floor(bottom*n));
        p.setColor(0xFFFFFFFF);p.setStyle(Paint.Style.FILL);
        int drawn=0,requested=0;
        // Tuiles réellement visibles, sans préchargement massif.
        for(int ty=y0;ty<=y1;ty++)for(int tx=x0;tx<=x1;tx++){
            if(requested++>40)break;
            int wrapped=Math.floorMod(tx,n);
            float x=(float)((tx/(double)n-cx)*scale+getWidth()/2.0),
                  y=(float)((ty/(double)n-cy)*scale+getHeight()/2.0);
            RectF dst=new RectF(x,y,x+(float)tile+.35f,y+(float)tile+.35f);
            AtlasArt.Tile t=store.obtain(z,wrapped,ty);
            if(t!=null){
                c.drawBitmap(t.image,null,dst,p);drawn++;
                for(AtlasArt.Label l:t.labels)
                    if(visible(x+(float)tile*l.x,y+(float)tile*l.y,0))labels.add(new Caption(l,x+(float)tile*l.x,y+(float)tile*l.y));
            }else if(z>0){
                // Conserver le parent précédemment affiché pendant le changement de zoom.
                AtlasArt.Tile old=store.cached(z-1,wrapped/2,ty/2);
                if(old!=null){int half=AtlasArt.SIZE/2;Rect src=new Rect((wrapped%2)*half,(ty%2)*half,(wrapped%2+1)*half,(ty%2+1)*half);
                    c.drawBitmap(old.image,src,dst,p);drawn++;}
            }
        }
        return drawn;
    }
    private static int priority(AtlasArt.Label a){
        if(!a.category.equals("place"))return 140+a.rank;
        switch(a.cls){case "city":return 0;case "town":return 10;case "village":return 25;case "hamlet":return 55;default:return 80;}
    }
    private boolean visible(float x,float y,float inset){return x>=inset&&y>=inset&&x<getWidth()-inset&&y<getHeight()-inset;}
    private boolean collision(RectF r){for(RectF old:occupied)if(RectF.intersects(r,old))return true;return false;}
    private void drawLabel(Canvas c,Caption label,Set<String> names){
        AtlasArt.Label a=label.label;float x=label.x,y=label.y;
        if(occupied.size()>55||!visible(x,y,ui.dp(12)))return;
        if(!a.category.equals("place")){
            RectF at=new RectF(x-ui.dp(16),y-ui.dp(32),x+ui.dp(16),y+ui.dp(12));
            if(collision(at))return;occupied.add(at);
            AtlasArt.landmark(c,p,x,y,ui.dp(30),a.category,store.symbols);return;
        }
        if(a.name.isEmpty()||names.contains(a.name))return;
        boolean large=a.cls.equals("city")||a.cls.equals("town");
        p.setTypeface(ui.bold);p.setTextSize(ui.dp(large?15:12));p.setTextAlign(Paint.Align.CENTER);
        String name=a.name;
        if(p.measureText(name)>ui.dp(158)){while(name.length()>2&&p.measureText(name+"…")>ui.dp(158))name=name.substring(0,name.length()-1);name+="…";}
        float width=p.measureText(name)/2+ui.dp(7);
        boolean village=large||a.cls.equals("village");
        RectF r=new RectF(x-width,y-ui.dp(14),x+width,y+ui.dp(7));
        RectF space=new RectF(r.left-ui.dp(3),r.top-ui.dp(village?37:3),r.right+ui.dp(3),r.bottom+ui.dp(3));
        if(r.left<0||r.right>getWidth()||collision(space))return;
        occupied.add(space);names.add(a.name);
        if(village)AtlasArt.landmark(c,p,x,y-ui.dp(13),ui.dp(43),"village",store.symbols);
        fill(0xFFF9EFCF);c.drawRoundRect(r,ui.dp(5),ui.dp(5),p);
        stroke(0xFF92734D,ui.dp(1));c.drawRoundRect(r,ui.dp(5),ui.dp(5),p);
        fill(AtlasArt.INK);c.drawText(name,x,y+ui.dp(1.7f),p);
    }
    private void drawRoute(Canvas c){
        if(route.isEmpty())return;
        Path line=new Path();boolean first=true;
        for(int i=0;i<route.size();i++){
            double[] point=route.get(i);
            // Pendant le glissement, on termine visuellement au point affiché (pas au-delà).
            if(live&&car!=null&&i==route.size()-1&&motionAt>0&&SystemClock.elapsedRealtime()-motionAt<GLIDE
                    && Math.abs(AtlasProjection.x(point[1])-targetX)<1e-9&&Math.abs(AtlasProjection.y(point[0])-targetY)<1e-9)continue;
            float x=screenX(AtlasProjection.x(point[1])),y=screenY(AtlasProjection.y(point[0]));
            if(first){line.moveTo(x,y);first=false;}else line.lineTo(x,y);
        }
        if(live&&car!=null&&!first)line.lineTo(screenX(shownX),screenY(shownY));
        stroke(0xFF915817,ui.dp(7));c.drawPath(line,p);
        stroke(0xFFFBBF24,ui.dp(4.5f));c.drawPath(line,p);
    }
    private void drawNextLabel(Canvas c,Marker m){
        p.setTypeface(ui.bold);p.setTextSize(ui.dp(13));p.setTextAlign(Paint.Align.CENTER);
        String label=m.poi.title;
        while(label.length()>2&&p.measureText(label)>ui.dp(160))label=label.substring(0,label.length()-1);
        if(!label.equals(m.poi.title))label=label.substring(0,label.length()-1)+"…";
        float w=p.measureText(label)/2+ui.dp(9),y=m.y-ui.dp(48);
        RectF r=new RectF(m.x-w,y-ui.dp(13),m.x+w,y+ui.dp(8));
        if(r.left<0||r.right>getWidth()||r.top<0||collision(r))return;
        occupied.add(r);fill(0xFF285A3D);c.drawRoundRect(r,ui.dp(7),ui.dp(7),p);
        stroke(0xFFFFF3D0,ui.dp(1.5f));c.drawRoundRect(r,ui.dp(7),ui.dp(7),p);
        fill(0xFFFFF8E8);c.drawText(label,m.x,y+ui.dp(1),p);
    }
    private void drawStory(Canvas c,Marker m){
        boolean heard=HistoryStore.isTold(getContext(),m.poi.id);
        int color=heard?0xFF285A3D:0xFFAF650E;
        float x=m.x,y=m.y,r=ui.dp(14);
        Path pin=new Path();pin.moveTo(x-r*.8f,y-r);pin.lineTo(x,y+ui.dp(2));pin.lineTo(x+r*.8f,y-r);pin.close();
        fill(0xFFFFF3D0);c.drawCircle(x,y-r-ui.dp(2),r+ui.dp(2),p);c.drawPath(pin,p);
        fill(color);c.drawCircle(x,y-r-ui.dp(2),r,p);c.drawPath(pin,p);
        stroke(0xFFFFF8E8,ui.dp(2));float cy=y-r-ui.dp(2);
        if(heard){Path check=new Path();check.moveTo(x-ui.dp(6),cy);check.lineTo(x-ui.dp(1),cy+ui.dp(5));check.lineTo(x+ui.dp(6),cy-ui.dp(5));c.drawPath(check,p);}
        else{
            c.drawArc(new RectF(x-ui.dp(6),cy-ui.dp(7),x+ui.dp(6),cy+ui.dp(5)),180,180,false,p);
            fill(0xFFFFF8E8);c.drawRoundRect(new RectF(x-ui.dp(8),cy-1,x-ui.dp(4),cy+ui.dp(6)),ui.dp(2),ui.dp(2),p);
            c.drawRoundRect(new RectF(x+ui.dp(4),cy-1,x+ui.dp(8),cy+ui.dp(6)),ui.dp(2),ui.dp(2),p);
        }
    }
    private void drawCar(Canvas c,float x,float y){
        if(!visible(x,y,0))return;
        fill(0x50FBBF24);c.drawCircle(x,y,ui.dp(17),p);
        stroke(0xFFFCF5DF,ui.dp(2));c.drawCircle(x,y,ui.dp(12),p);
        // Indication du cap GPS, voiture toujours à l'endroit pour garder son visage lisible.
        if(Double.isFinite(heading)){
            int save=c.save();c.rotate((float)heading,x,y);
            Path arrow=new Path();arrow.moveTo(x,y-ui.dp(28));arrow.lineTo(x-ui.dp(7),y-ui.dp(15));arrow.lineTo(x+ui.dp(7),y-ui.dp(15));arrow.close();
            fill(0xFF253E56);c.drawPath(arrow,p);stroke(0xFFFCF5DF,ui.dp(1.1f));c.drawPath(arrow,p);c.restoreToCount(save);
        }
        if(showMascot&&mascot!=null){
            p.setStyle(Paint.Style.FILL);p.setColor(0xFFFFFFFF);
            float size=ui.dp(60);c.drawBitmap(mascot,null,new RectF(x-size/2,y-size+ui.dp(6),x+size/2,y+ui.dp(6)),p);
        }else{fill(0xFF244360);c.drawCircle(x,y,ui.dp(8),p);}
    }
    private void message(Canvas c,String message){
        p.setTypeface(ui.bold);p.setTextSize(ui.dp(13));p.setTextAlign(Paint.Align.CENTER);
        float w=Math.min(getWidth()-ui.dp(14),p.measureText(message)+ui.dp(24)),x=getWidth()/2f,y=ui.dp(29);
        RectF r=new RectF(x-w/2,y-ui.dp(15),x+w/2,y+ui.dp(10));fill(0xFFF8EDCD);c.drawRoundRect(r,ui.dp(8),ui.dp(8),p);
        fill(AtlasArt.INK);c.drawText(message,x,y+ui.dp(1),p);
    }
    private void stroke(int color,float width){p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(width);p.setStrokeJoin(Paint.Join.ROUND);p.setStrokeCap(Paint.Cap.ROUND);p.setColor(color);}
    private void fill(int color){p.setStyle(Paint.Style.FILL);p.setColor(color);}
}
