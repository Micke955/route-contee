package com.routecontee.app;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Tracé GPS parcouru ou tracé calculé pour un trajet réellement préparé. Aucun parcours par défaut. */
final class RouteMapView extends View {
    private final Ui ui;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final GestureDetector drag;
    private final ScaleGestureDetector pinch;
    private final Consumer<NarrationLogic.Poi> open;
    private List<double[]> route=new ArrayList<>();
    private List<NarrationLogic.Poi> places=new ArrayList<>();
    private final List<float[]> markers=new ArrayList<>();
    private double[] car;
    private double centerLat,centerLon,spanLat,spanLon,zoom=1,shiftX,shiftY;
    RouteMapView(Ui ui, Consumer<NarrationLogic.Poi> open) {
        super(ui.c);this.ui=ui;this.open=open;
        setContentDescription("Tracé réel et lieux de la visite. La liste donne les mêmes informations.");
        drag=new GestureDetector(getContext(),new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onScroll(MotionEvent a,MotionEvent b,float dx,float dy){shiftX-=dx;shiftY-=dy;invalidate();return true;}
            @Override public boolean onSingleTapUp(MotionEvent e){
                for(float[] m:markers)if(Math.hypot(m[1]-e.getX(),m[2]-e.getY())<ui.dp(24)){
                    performClick();RouteMapView.this.open.accept(places.get((int)m[0]));return true;
                }
                return false;
            }
        });
        pinch=new ScaleGestureDetector(getContext(),new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScale(ScaleGestureDetector d){zoom(d.getScaleFactor());return true;}
        });
    }
    void update(List<double[]> route,List<NarrationLogic.Poi> places,double[] car){
        this.route=route;this.places=places;this.car=car;invalidate();
    }
    void zoom(double factor){zoom=Math.max(.5,Math.min(32,zoom*factor));invalidate();}
    void recenter(){zoom=1;shiftX=shiftY=0;invalidate();}
    @Override public boolean onTouchEvent(MotionEvent e){
        pinch.onTouchEvent(e);drag.onTouchEvent(e);return true;
    }
    @Override public boolean performClick(){super.performClick();return true;}
    private double scale;
    private float x(double lon){return (float)(getWidth()/2.0+(lon-centerLon)*scale*Math.cos(Math.toRadians(centerLat))+shiftX);}
    private float y(double lat){return (float)(getHeight()/2.0-(lat-centerLat)*scale+shiftY);}
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);markers.clear();
        List<double[]> bounds=new ArrayList<>(route);
        for(NarrationLogic.Poi p:places)bounds.add(new double[]{p.lat,p.lon});
        if(car!=null)bounds.add(car);
        if(bounds.isEmpty())return;
        double minLat=90,maxLat=-90,minLon=180,maxLon=-180;
        for(double[] p:bounds){minLat=Math.min(minLat,p[0]);maxLat=Math.max(maxLat,p[0]);minLon=Math.min(minLon,p[1]);maxLon=Math.max(maxLon,p[1]);}
        centerLat=(minLat+maxLat)/2;centerLon=(minLon+maxLon)/2;
        spanLat=Math.max(.012,maxLat-minLat);spanLon=Math.max(.012,maxLon-minLon)*Math.max(.15,Math.cos(Math.toRadians(centerLat)));
        scale=Math.max(1,Math.min((getWidth()-ui.dp(42))/spanLon,(getHeight()-ui.dp(42))/spanLat))*zoom;
        if(route.size()>1){
            Path line=new Path();boolean first=true;
            for(double[] p:route){if(first){line.moveTo(x(p[1]),y(p[0]));first=false;}else line.lineTo(x(p[1]),y(p[0]));}
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeJoin(Paint.Join.ROUND);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeWidth(ui.dp(4));paint.setColor(ui.amber);c.drawPath(line,paint);
        }
        paint.setStyle(Paint.Style.FILL);paint.setTextAlign(Paint.Align.CENTER);paint.setTypeface(ui.bold);paint.setTextSize(ui.dp(13));
        for(int i=0;i<places.size();i++){
            NarrationLogic.Poi p=places.get(i);float px=x(p.lon),py=y(p.lat);
            if(px<ui.dp(12)||px>getWidth()-ui.dp(12)||py<ui.dp(12)||py>getHeight()-ui.dp(12))continue;
            boolean overlap=false;for(float[] m:markers)if(Math.hypot(m[1]-px,m[2]-py)<ui.dp(29)){overlap=true;break;}
            if(overlap)continue;
            markers.add(new float[]{i,px,py});paint.setColor(HistoryStore.isTold(getContext(),p.id)?ui.green:ui.amber);c.drawCircle(px,py,ui.dp(13),paint);
            paint.setColor(HistoryStore.isTold(getContext(),p.id)?0xFFF8FAFC:ui.onAmber);c.drawText(String.valueOf(i+1),px,py+ui.dp(5),paint);
        }
        if(car!=null){paint.setColor(0xFFF8FAFC);c.drawCircle(x(car[1]),y(car[0]),ui.dp(10),paint);paint.setColor(0xFF1D4ED8);c.drawCircle(x(car[1]),y(car[0]),ui.dp(7),paint);}
    }
}
