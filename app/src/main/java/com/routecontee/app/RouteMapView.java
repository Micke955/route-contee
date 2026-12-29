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
import android.widget.OverScroller;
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
    private final OverScroller fling;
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
    private AtlasLocation fallback;
    private double heading=Double.NaN,speed=Double.NaN,cx,cy,zoom=15.6,zoomGoal=15.6;
    private double bearing,desiredHeading,cos=1,sin=0;
    private double[] zoomAnchor;
    private float anchorDx,anchorDy,lastFocusX,lastFocusY;
    private boolean centered,follow=true,autoZoom=true,northUp,rotateRequested,needsFit,multiTouch;
    private int tileLevel=-1,lastFlingX,lastFlingY;
    private long frameAt;
    private Compass compass;
    private double startX,startY,targetX,targetY,shownX,shownY;
    private long motionAt;
    private boolean positionSeen,detached;
    private static final long GLIDE=800;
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
        if(live){
            // Le fond cartographique ne dépend jamais d'un signal GPS : vue générale par défaut.
            cx=AtlasProjection.x(AtlasLocation.DEFAULT_LON);cy=AtlasProjection.y(AtlasLocation.DEFAULT_LAT);
            zoom=zoomGoal=AtlasLocation.DEFAULT_ZOOM;centered=true;
        }
        setContentDescription("Atlas des routes et lieux réels. Le trajet doré montre votre position et votre chemin. Les récits sont accessibles sous la carte.");
        fling=new OverScroller(getContext());
        drag=new GestureDetector(getContext(),new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){fling.forceFinished(true);return true;}
            @Override public boolean onScroll(MotionEvent a,MotionEvent b,float dx,float dy){
                if(!centered||multiTouch||pinch.isInProgress())return false;
                manualCamera();pan(dx,dy);invalidate();return true;
            }
            @Override public boolean onSingleTapConfirmed(MotionEvent e){
                if(multiTouch)return false;
                for(Marker m:markers)if(Math.hypot(m.x-e.getX(),m.y-e.getY())<ui.dp(24)){
                    performClick();RouteMapView.this.open.accept(m.poi);return true;}
                return false;
            }
            @Override public boolean onDoubleTap(MotionEvent e){
                if(!centered||multiTouch)return false;
                manualCamera();
                anchorDx=e.getX()-getWidth()*.5f;anchorDy=e.getY()-getHeight()*.5f;
                zoomAnchor=AtlasCamera.worldAt(cx,cy,anchorDx,anchorDy,world(),cos,sin);
                zoomGoal=clamp(zoom+1,AtlasCamera.MIN_ZOOM,AtlasCamera.MAX_ZOOM);
                invalidate();return true;
            }
            @Override public boolean onFling(MotionEvent a,MotionEvent b,float vx,float vy){
                if(!centered||multiTouch||follow)return false;
                lastFlingX=lastFlingY=0;
                int limit=ui.dp(1000);
                fling.fling(0,0,(int)-vx,(int)-vy,-limit,limit,-limit,limit);
                postInvalidateOnAnimation();return true;
            }
        });
        pinch=new ScaleGestureDetector(getContext(),new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScaleBegin(ScaleGestureDetector d){
                if(!centered)return false;
                manualCamera();fling.forceFinished(true);
                lastFocusX=d.getFocusX();lastFocusY=d.getFocusY();return true;
            }
            @Override public boolean onScale(ScaleGestureDetector d){
                double factor=d.getScaleFactor();
                if(!Double.isFinite(factor)||factor<=0)return false;
                double[] focus=AtlasCamera.worldAt(cx,cy,lastFocusX-getWidth()*.5,lastFocusY-getHeight()*.5,world(),cos,sin);
                zoom=zoomGoal=clamp(zoom+Math.log(factor)/Math.log(2),AtlasCamera.MIN_ZOOM,AtlasCamera.MAX_ZOOM);
                lastFocusX=d.getFocusX();lastFocusY=d.getFocusY();
                double[] center=AtlasCamera.centerFor(focus[0],focus[1],lastFocusX-getWidth()*.5,lastFocusY-getHeight()*.5,world(),cos,sin);
                cx=center[0];cy=center[1];invalidate();return true;
            }
        });
        // Le détecteur de double-tap gère le zoom lui-même ; pas de zoom rapide en parallèle.
        pinch.setQuickScaleEnabled(false);
    }
    private void manualCamera(){
        follow=false;autoZoom=false;rotateRequested=false;zoomGoal=zoom;zoomAnchor=null;
    }
    private void pan(double dx,double dy){
        double scale=world();
        cx=AtlasProjection.wrap(cx+AtlasCamera.worldDx(dx,dy,cos,sin)/scale);
        cy=clamp(cy+AtlasCamera.worldDy(dx,dy,cos,sin)/scale,0,1);
    }
    /** Boussole tactile : alternance nord fixe et sens de la marche. */
    View compass(){
        if(compass==null)compass=new Compass();
        return compass;
    }
    private void toggleNorth(){
        northUp=!northUp;rotateRequested=true;zoomAnchor=null;
        if(compass!=null)compass.description();
        invalidate();
    }
    private final class Compass extends View{
        private final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
        Compass(){
            super(RouteMapView.this.getContext());
            setFocusable(true);setClickable(true);
            setOnClickListener(v->toggleNorth());description();
        }
        void description(){setContentDescription(northUp?"Nord en haut. Toucher pour suivre le sens de la marche":"Sens de la marche. Toucher pour orienter au nord");}
        @Override protected void onDraw(Canvas c){
            float x=getWidth()/2f,y=getHeight()/2f,r=Math.min(x,y)-ui.dp(1);
            ink.setStyle(Paint.Style.FILL);ink.setColor(0xFF131C31);c.drawCircle(x,y,r,ink);
            int save=c.save();c.rotate((float)-bearing,x,y);
            Path n=new Path();n.moveTo(x,y-ui.dp(17));n.lineTo(x-ui.dp(7),y+ui.dp(2));n.lineTo(x,y-ui.dp(1));n.lineTo(x+ui.dp(7),y+ui.dp(2));n.close();
            ink.setColor(0xFFFBBF24);c.drawPath(n,ink);
            Path south=new Path();south.moveTo(x,y+ui.dp(17));south.lineTo(x-ui.dp(7),y-ui.dp(2));south.lineTo(x+ui.dp(7),y-ui.dp(2));south.close();
            ink.setColor(0xFFF8FAFC);c.drawPath(south,ink);
            c.restoreToCount(save);
            ink.setTypeface(ui.bold);ink.setTextSize(ui.dp(9));ink.setTextAlign(Paint.Align.CENTER);ink.setColor(0xFF131C31);
            c.drawCircle(x,y,ui.dp(6),ink);ink.setColor(0xFFFBBF24);c.drawText("N",x,y+ui.dp(3),ink);
        }
    }
    @Override protected void onDetachedFromWindow(){
        detached=true;fling.forceFinished(true);store.close();super.onDetachedFromWindow();
    }
    void update(List<double[]> route,List<NarrationLogic.Poi> places,double[] car,double heading,double speed,AtlasLocation hint){
        this.route=route;this.places=places;this.heading=heading;this.speed=speed;
        AtlasLocation previous=fallback;
        boolean hadCar=this.car!=null;
        fallback=hint;
        // A l'arrêt le cap GPS est peu fiable : garder le dernier cap de marche.
        if(Double.isFinite(heading)&&Double.isFinite(speed)&&speed>=2.7)desiredHeading=AtlasCamera.wrapAngle(heading);
        if(live&&follow&&autoZoom&&Double.isFinite(speed)){
            double target=AtlasCamera.zoomForSpeed(speed);
            if(Math.abs(target-zoomGoal)>.09)zoomGoal=target;
        }
        if(car!=null){
            double x=AtlasProjection.x(car[1]),y=AtlasProjection.y(car[0]);
            if(!positionSeen||!hadCar){
                targetX=shownX=startX=x;targetY=shownY=startY=y;motionAt=0;
                // Une estimation réseau n'est pas le début du trajet : ne pas interpoler depuis elle.
                if(!positionSeen&&live&&follow){
                    zoom=zoomGoal=AtlasCamera.zoomForSpeed(speed);
                    bearing=northUp?0:desiredHeading;rotation();
                }
                positionSeen=true;
            }
            else if(Math.abs(x-targetX)>1e-10||Math.abs(y-targetY)>1e-10){
                animatePosition(SystemClock.elapsedRealtime());
                startX=shownX;startY=shownY;targetX=x;targetY=y;motionAt=SystemClock.elapsedRealtime();
            }
            if(!centered){cx=x;cy=y;centered=true;}
        }else if(live){
            if(hadCar){
                // Fixer la dernière position vraiment reçue et conserver la caméra en place.
                shownX=targetX;shownY=targetY;motionAt=0;
                if(autoZoom)zoomGoal=zoom;
            }
            // Avant le premier GPS seulement : amorcer la vue sur le cache ou la position réseau.
            if(!positionSeen&&follow&&hint!=null&&(previous==null||hint.lat!=previous.lat||hint.lon!=previous.lon)){
                cx=AtlasProjection.x(hint.lon);cy=AtlasProjection.y(hint.lat);
                bearing=0;rotation();
                if(autoZoom)zoom=zoomGoal=hint.zoom();
                centered=true;
            }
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
        if(!centered||!Double.isFinite(factor)||factor<=0)return;
        fling.forceFinished(true);autoZoom=false;zoomAnchor=null;
        zoomGoal=clamp(zoomGoal+Math.log(factor)/Math.log(2),AtlasCamera.MIN_ZOOM,AtlasCamera.MAX_ZOOM);
        invalidate();
    }
    void recenter(){
        fling.forceFinished(true);follow=true;autoZoom=true;zoomAnchor=null;
        if(live){
            if(car!=null){
                zoomGoal=AtlasCamera.zoomForSpeed(speed);
                cx=AtlasProjection.x(car[1]);cy=AtlasProjection.y(car[0]);
            }else if(fallback!=null){
                zoomGoal=fallback.zoom();cx=AtlasProjection.x(fallback.lon);cy=AtlasProjection.y(fallback.lat);
            }else{
                zoomGoal=AtlasLocation.DEFAULT_ZOOM;cx=AtlasProjection.x(AtlasLocation.DEFAULT_LON);cy=AtlasProjection.y(AtlasLocation.DEFAULT_LAT);
            }
            centered=true;
        }else{needsFit=true;fit();}
        invalidate();
    }
    private void rotation(){
        double a=Math.toRadians(bearing);cos=Math.cos(a);sin=Math.sin(a);
    }
    private boolean animateCamera(long now){
        long dt=frameAt==0?16:Math.min(80,Math.max(1,now-frameAt));frameAt=now;
        boolean moving=false;
        if((live&&follow&&car!=null)||rotateRequested){
            double target=northUp?0:desiredHeading;
            double delta=AtlasCamera.angleDelta(bearing,target);
            if(Math.abs(delta)>.3){
                bearing=AtlasCamera.wrapAngle(bearing+AtlasCamera.smooth(0,delta,dt,280));rotation();moving=true;
            }else{
                bearing=target;rotation();rotateRequested=false;
            }
        }
        if(Math.abs(zoomGoal-zoom)>.005){
            zoom=AtlasCamera.smooth(zoom,zoomGoal,dt,260);moving=true;
        }else zoom=zoomGoal;
        if(zoomAnchor!=null){
            double[] center=AtlasCamera.centerFor(zoomAnchor[0],zoomAnchor[1],anchorDx,anchorDy,world(),cos,sin);
            cx=center[0];cy=center[1];if(zoom==zoomGoal)zoomAnchor=null;
        }
        if(fling.computeScrollOffset()){
            int x=fling.getCurrX(),y=fling.getCurrY();pan(x-lastFlingX,y-lastFlingY);lastFlingX=x;lastFlingY=y;
            moving|=!fling.isFinished();
        }
        if(live&&follow&&car!=null){
            double[] center=AtlasCamera.centerFor(shownX,shownY,0,getHeight()*.15,world(),cos,sin);
            cx=center[0];cy=center[1];
        }
        if(compass!=null)compass.invalidate();
        return moving;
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
        zoom=zoomGoal=clamp(Math.log(wanted/ui.dp(256))/Math.log(2),AtlasCamera.MIN_ZOOM,14);centered=true;
    }
    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){super.onSizeChanged(w,h,oldw,oldh);fit();}
    @Override public boolean onTouchEvent(MotionEvent e){
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN){
            multiTouch=false;if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
        }
        if(e.getActionMasked()==MotionEvent.ACTION_POINTER_DOWN)multiTouch=true;
        pinch.onTouchEvent(e);drag.onTouchEvent(e);
        if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL)
            if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
        return true;
    }
    @Override public boolean performClick(){super.performClick();return true;}
    private double world(){return AtlasProjection.worldPixels(zoom,ui.dp(256));}
    private float screenX(double x,double y){return (float)(getWidth()*.5+AtlasCamera.screenDx(AtlasProjection.relativeX(x,cx),y-cy,cos,sin)*world());}
    private float screenY(double x,double y){return (float)(getHeight()*.5+AtlasCamera.screenDy(AtlasProjection.relativeX(x,cx),y-cy,cos,sin)*world());}
    private static double clamp(double v,double a,double b){return Math.max(a,Math.min(b,v));}

    @Override protected void onDraw(Canvas c){
        super.onDraw(c);if(detached)return;
        markers.clear();occupied.clear();
        if(!centered){message(c,live?"Recherche du signal GPS…":"Aucun tracé disponible");return;}
        long now=SystemClock.elapsedRealtime();
        boolean moving=animatePosition(now);
        moving=animateCamera(now)||moving;
        c.drawColor(AtlasArt.PAPER);
        List<Caption> labels=new ArrayList<>();
        int count=drawTiles(c,labels);
        drawRoute(c);
        // Réserver d'abord la place des récits et de la voiture ; les noms de villes ne les recouvrent pas.
        NarrationLogic.Poi next=live?TourService.nextStory():null;
        List<NarrationLogic.Poi> pinPlaces=new ArrayList<>(places);
        if(next!=null){pinPlaces.removeIf(q->q.id==next.id);pinPlaces.add(0,next);}
        for(NarrationLogic.Poi q:pinPlaces){
            float x=screenX(AtlasProjection.x(q.lon),AtlasProjection.y(q.lat)),y=screenY(AtlasProjection.x(q.lon),AtlasProjection.y(q.lat));
            if(!visible(x,y,ui.dp(15)))continue;
            boolean overlap=false;for(Marker m:markers)if(Math.hypot(m.x-x,m.y-y)<ui.dp(32)){overlap=true;break;}
            if(!overlap){markers.add(new Marker(x,y,q));occupied.add(new RectF(x-ui.dp(20),y-ui.dp(35),x+ui.dp(20),y+ui.dp(8)));}
        }
        if(car!=null){
            float x=screenX(shownX,shownY),y=screenY(shownX,shownY);
            occupied.add(new RectF(x-ui.dp(36),y-ui.dp(56),x+ui.dp(36),y+ui.dp(22)));
        }else if(live&&fallback!=null){
            double wx=AtlasProjection.x(fallback.lon),wy=AtlasProjection.y(fallback.lat);
            float x=screenX(wx,wy),y=screenY(wx,wy);
            occupied.add(new RectF(x-ui.dp(15),y-ui.dp(15),x+ui.dp(15),y+ui.dp(15)));
        }
        if(next!=null)for(Marker m:markers)if(m.poi.id==next.id){drawNextLabel(c,m);break;}
        labels.sort(Comparator.comparingInt(a->priority(a.label)));
        Set<String> names=new HashSet<>();
        for(Caption a:labels)drawLabel(c,a,names);
        for(Marker m:markers)drawStory(c,m);
        if(car!=null)drawCar(c,screenX(shownX,shownY),screenY(shownX,shownY));
        else if(live&&fallback!=null)drawFallback(c,fallback);
        if(count>0)drawScale(c);
        boolean waiting=live&&car==null;
        if(waiting)message(c,TourService.locationOff?"GPS désactivé":fallback!=null?fallback.label():"Recherche du signal GPS…");
        if(count==0)message(c,store.loading()?"Chargement de l’atlas…":"Fond de carte indisponible",waiting?59:29);
        if(moving)postInvalidateOnAnimation();
    }
    private int drawTiles(Canvas c,List<Caption> labels){
        int z=tileLevel=AtlasCamera.tileZoom(zoom,tileLevel),n=1<<z;
        double scale=world(),tile=scale/n;
        double halfX=(Math.abs(cos)*getWidth()+Math.abs(sin)*getHeight())/(2*scale);
        double halfY=(Math.abs(sin)*getWidth()+Math.abs(cos)*getHeight())/(2*scale);
        int x0=(int)Math.floor((cx-halfX)*n),x1=(int)Math.floor((cx+halfX)*n),
            y0=Math.max(0,(int)Math.floor((cy-halfY)*n)),y1=Math.min(n-1,(int)Math.floor((cy+halfY)*n));
        p.setColor(0xFFFFFFFF);p.setStyle(Paint.Style.FILL);
        int drawn=0,requested=0;
        int save=c.save();c.rotate((float)-bearing,getWidth()/2f,getHeight()/2f);
        // Le fond seul tourne : les noms, lieux et la mascotte restent lisibles.
        for(int ty=y0;ty<=y1;ty++)for(int tx=x0;tx<=x1;tx++){
            if(requested++>40)break;
            int wrapped=Math.floorMod(tx,n);
            float x=(float)((tx/(double)n-cx)*scale+getWidth()/2.0),
                  y=(float)((ty/(double)n-cy)*scale+getHeight()/2.0);
            RectF dst=new RectF(x,y,x+(float)tile+.35f,y+(float)tile+.35f);
            AtlasArt.Tile t=store.obtain(z,wrapped,ty);
            if(t!=null){
                c.drawBitmap(t.image,null,dst,p);drawn++;
                tileLabels(labels,t,tx,ty,n,0,0,1);
            }else{
                boolean fallback=false;
                // Zoom avant : utiliser un parent déjà affiché le temps du chargement.
                for(int diff=1;diff<=Math.min(3,z);diff++){
                    int parts=1<<diff,px=wrapped%parts,py=ty%parts;
                    AtlasArt.Tile old=store.cached(z-diff,wrapped/parts,ty/parts);
                    if(old==null)continue;
                    int unit=old.image.getWidth()/parts;
                    Rect src=new Rect(px*unit,py*unit,(px+1)*unit,(py+1)*unit);
                    c.drawBitmap(old.image,src,dst,p);fallback=true;
                    tileLabels(labels,old,tx,ty,n,px,py,parts);break;
                }
                // Zoom arrière : conserver les tuiles fines en cache, même avant le parent.
                if(z<14){
                    float half=(float)tile/2;
                    for(int j=0;j<2;j++)for(int i=0;i<2;i++){
                        AtlasArt.Tile child=store.cached(z+1,wrapped*2+i,ty*2+j);
                        if(child==null)continue;
                        RectF quarter=new RectF(x+i*half,y+j*half,x+(i+1)*half+.35f,y+(j+1)*half+.35f);
                        c.drawBitmap(child.image,null,quarter,p);fallback=true;
                        tileLabels(labels,child,tx*2+i,ty*2+j,n*2,0,0,1);
                    }
                }
                if(fallback)drawn++;
            }
        }
        c.restoreToCount(save);
        return drawn;
    }
    private void tileLabels(List<Caption> labels,AtlasArt.Tile tile,int tx,int ty,int n,int px,int py,int parts){
        for(AtlasArt.Label l:tile.labels){
            double u=l.x*parts-px,v=l.y*parts-py;
            if(u<0||u>=1||v<0||v>=1)continue;
            double wx=(tx+u)/n,wy=(ty+v)/n;
            float x=screenX(wx,wy),y=screenY(wx,wy);
            if(visible(x,y,0))labels.add(new Caption(l,x,y));
        }
    }
    private void drawScale(Canvas c){
        double metersPerPixel=AtlasCamera.metersPerPixel(AtlasProjection.lat(cy),world());
        double meters=AtlasCamera.niceScale(ui.dp(85)*metersPerPixel);
        if(meters<=0)return;
        float x=ui.dp(13),y=getHeight()-ui.dp(39),length=(float)(meters/metersPerPixel);
        if(y<ui.dp(34))return;
        String label=meters>=1000?Math.round(meters/1000)+" km"
                :Math.round(meters)+" m";
        p.setTypeface(ui.bold);p.setTextSize(ui.dp(11));p.setTextAlign(Paint.Align.LEFT);
        RectF background=new RectF(x-ui.dp(5),y-ui.dp(21),x+Math.max(length,p.measureText(label))+ui.dp(5),y+ui.dp(6));
        fill(0xEFFFF4D6);c.drawRoundRect(background,ui.dp(4),ui.dp(4),p);
        fill(AtlasArt.INK);c.drawText(label,x,y-ui.dp(7),p);
        stroke(AtlasArt.INK,ui.dp(1.5f));c.drawLine(x,y,x+length,y,p);c.drawLine(x,y-ui.dp(4),x,y,p);c.drawLine(x+length,y-ui.dp(4),x+length,y,p);
    }
    private static int priority(AtlasArt.Label a){
        if(a.category.equals("road"))return 300+a.rank;
        if(!a.category.equals("place"))return 140+a.rank;
        switch(a.cls){case "city":return 0;case "town":return 10;case "village":return 25;case "hamlet":return 55;default:return 80;}
    }
    private boolean visible(float x,float y,float inset){return x>=inset&&y>=inset&&x<getWidth()-inset&&y<getHeight()-inset;}
    private boolean collision(RectF r){for(RectF old:occupied)if(RectF.intersects(r,old))return true;return false;}
    private void drawLabel(Canvas c,Caption label,Set<String> names){
        AtlasArt.Label a=label.label;float x=label.x,y=label.y;
        if(occupied.size()>55||!visible(x,y,ui.dp(12)))return;
        if(a.category.equals("road")){
            if(zoom<15.15||a.name.isEmpty()||names.contains(a.name))return;
            p.setTypeface(ui.bold);p.setTextSize(ui.dp(10));p.setTextAlign(Paint.Align.CENTER);
            String name=a.name;
            if(p.measureText(name)>ui.dp(130)){while(name.length()>2&&p.measureText(name+"…")>ui.dp(130))name=name.substring(0,name.length()-1);name+="…";}
            float half=p.measureText(name)/2+ui.dp(3);
            RectF at=new RectF(x-half,y-ui.dp(10),x+half,y+ui.dp(6));
            if(collision(at)||at.left<0||at.right>getWidth())return;
            occupied.add(at);names.add(a.name);
            stroke(0xFFF9EFCF,ui.dp(2.5f));c.drawText(name,x,y,p);
            fill(0xFF59472E);c.drawText(name,x,y,p);return;
        }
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
            double wx=AtlasProjection.x(point[1]),wy=AtlasProjection.y(point[0]);
            float x=screenX(wx,wy),y=screenY(wx,wy);
            if(first){line.moveTo(x,y);first=false;}else line.lineTo(x,y);
        }
        if(live&&car!=null&&!first)line.lineTo(screenX(shownX,shownY),screenY(shownX,shownY));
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
        boolean waiting=!heard&&live&&!TourService.audible(m.poi.id); // voix en cours de téléchargement
        int color=heard?0xFF285A3D:waiting?0xFF7C8790:0xFFAF650E;
        float x=m.x,y=m.y,r=ui.dp(14);
        Path pin=new Path();pin.moveTo(x-r*.8f,y-r);pin.lineTo(x,y+ui.dp(2));pin.lineTo(x+r*.8f,y-r);pin.close();
        fill(0xFFFFF3D0);c.drawCircle(x,y-r-ui.dp(2),r+ui.dp(2),p);c.drawPath(pin,p);
        fill(color);c.drawCircle(x,y-r-ui.dp(2),r,p);c.drawPath(pin,p);
        stroke(0xFFFFF8E8,ui.dp(2));float cy=y-r-ui.dp(2);
        if(heard){Path check=new Path();check.moveTo(x-ui.dp(6),cy);check.lineTo(x-ui.dp(1),cy+ui.dp(5));check.lineTo(x+ui.dp(6),cy-ui.dp(5));c.drawPath(check,p);}
        else if(waiting){
            fill(0xFFFFF8E8);
            for(int i=-1;i<=1;i++)c.drawCircle(x+i*ui.dp(6),cy,ui.dp(2),p);
        }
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
            int save=c.save();c.rotate((float)AtlasCamera.angleDelta(bearing,heading),x,y);
            Path arrow=new Path();arrow.moveTo(x,y-ui.dp(28));arrow.lineTo(x-ui.dp(7),y-ui.dp(15));arrow.lineTo(x+ui.dp(7),y-ui.dp(15));arrow.close();
            fill(0xFF253E56);c.drawPath(arrow,p);stroke(0xFFFCF5DF,ui.dp(1.1f));c.drawPath(arrow,p);c.restoreToCount(save);
        }
        if(showMascot&&mascot!=null){
            p.setStyle(Paint.Style.FILL);p.setColor(0xFFFFFFFF);
            float size=ui.dp(60);c.drawBitmap(mascot,null,new RectF(x-size/2,y-size+ui.dp(6),x+size/2,y+ui.dp(6)),p);
        }else{fill(0xFF244360);c.drawCircle(x,y,ui.dp(8),p);}
    }
    /** Un repère neutre, jamais la mascotte de position en temps réel, indique le point de secours. */
    private void drawFallback(Canvas c,AtlasLocation point){
        double wx=AtlasProjection.x(point.lon),wy=AtlasProjection.y(point.lat);
        float x=screenX(wx,wy),y=screenY(wx,wy);
        if(!visible(x,y,0))return;
        double radius=point.accuracy/AtlasCamera.metersPerPixel(point.lat,world());
        if(point.approximate&&Double.isFinite(radius)&&radius>ui.dp(12)&&radius<getWidth()+getHeight()){
            fill(0x28577683);c.drawCircle(x,y,(float)radius,p);
            stroke(0xA05D7481,ui.dp(1));c.drawCircle(x,y,(float)radius,p);
        }
        fill(0xFFF8EDCD);c.drawCircle(x,y,ui.dp(12),p);
        stroke(0xFF586273,ui.dp(2));c.drawCircle(x,y,ui.dp(10),p);
        fill(0xFF586273);c.drawCircle(x,y,ui.dp(5),p);
    }
    private void message(Canvas c,String message){message(c,message,29);}
    private void message(Canvas c,String message,int top){
        p.setTypeface(ui.bold);p.setTextSize(ui.dp(13));p.setTextAlign(Paint.Align.CENTER);
        float avail=Math.max(ui.dp(60),getWidth()-ui.dp(live?70:14));
        String original=message;
        while(message.length()>2&&p.measureText(message+"…")+ui.dp(24)>avail)message=message.substring(0,message.length()-1);
        if(!message.equals(original))message+="…";
        float w=Math.min(avail,p.measureText(message)+ui.dp(24)),x=live?Math.min(getWidth()/2f,(getWidth()-ui.dp(64))/2f):getWidth()/2f,y=ui.dp(top);
        RectF r=new RectF(x-w/2,y-ui.dp(15),x+w/2,y+ui.dp(10));fill(0xFFF8EDCD);c.drawRoundRect(r,ui.dp(8),ui.dp(8),p);
        fill(AtlasArt.INK);c.drawText(message,x,y+ui.dp(1),p);
    }
    private void stroke(int color,float width){p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(width);p.setStrokeJoin(Paint.Join.ROUND);p.setStrokeCap(Paint.Cap.ROUND);p.setColor(color);}
    private void fill(int color){p.setStyle(Paint.Style.FILL);p.setColor(color);}
}
