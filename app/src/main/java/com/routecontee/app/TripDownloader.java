package com.routecontee.app;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;

final class TripDownloader {
    static final String ROUTER="https://routing.openstreetmap.de/routed-car/route/v1/driving/";
    private TripDownloader() { }
    static TripStore.Trip download(String from,String to,double fromLat,double fromLon,double toLat,double toLon,
                                   Consumer<String> progress) throws Exception {
        progress.accept("Calcul de l’itinéraire routier…");
        String coordinates=String.format(Locale.US,"%.6f,%.6f;%.6f,%.6f",fromLon,fromLat,toLon,toLat);
        JSONObject response=new JSONObject(NetClient.get(ROUTER+coordinates+"?overview=full&geometries=geojson&steps=false"));
        if(!"Ok".equals(response.optString("code"))) throw new IOException("Aucun itinéraire routier trouvé");
        JSONObject route=response.getJSONArray("routes").getJSONObject(0);
        double meters=route.getDouble("distance");
        if(meters>1500000) throw new IOException("Préparez des étapes de moins de 1 500 km");
        JSONArray coordinatesArray=route.getJSONObject("geometry").getJSONArray("coordinates");
        if(coordinatesArray.length()<2 || coordinatesArray.length()>100000) throw new IOException("Tracé inexploitable");
        List<double[]> points=new ArrayList<>();
        for(int i=0;i<coordinatesArray.length();i++) {
            JSONArray p=coordinatesArray.getJSONArray(i);points.add(new double[]{p.getDouble(1),p.getDouble(0)});
        }
        // Keep the full road line for corridor filtering, not a straight line between cities.
        List<double[]> centres=RouteGeometry.sample(points,8000);
        Map<Long,NarrationLogic.Poi> places=new LinkedHashMap<>();
        for(int i=0;i<centres.size();i++) {
            if(Thread.currentThread().isInterrupted()) throw new IOException("Préparation annulée");
            progress.accept("Téléchargement des lieux · "+(i+1)+" / "+centres.size()+" · "+places.size()+" retenus");
            double[] p=centres.get(i);
            for(NarrationLogic.Poi place:WikiClient.fetchAround(p[0],p[1])) {
                if(!places.containsKey(place.id) && RouteGeometry.distanceToRoute(place.lat,place.lon,points)<=4000)
                    places.put(place.id,place);
            }
        }
        if(places.isEmpty()) throw new IOException("Aucun récit trouvé pour ce trajet. Le précédent téléchargement est conservé.");
        return new TripStore.Trip(from,to,meters,System.currentTimeMillis(),new ArrayList<>(places.values()));
    }
}
