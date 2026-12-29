package com.routecontee.app;

import android.content.Context;
import android.location.Address;
import android.location.Geocoder;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** Recherche d'une destination par son nom, son adresse ou un lien partagé. Hors du thread principal. */
final class Places {
    static final class Spot {
        final String label;
        final double lat, lon;
        Spot(String label, double lat, double lon) { this.label = label; this.lat = lat; this.lon = lon; }
    }
    private Places() { }

    @SuppressWarnings("deprecation") // la version asynchrone n'existe qu'à partir d'Android 13
    static List<Spot> search(Context c, String query) throws IOException {
        List<Spot> out = new ArrayList<>();
        double[] exact = SharedPlace.coordinates(query);
        if (exact != null) { out.add(new Spot(query, exact[0], exact[1])); return out; }
        IOException problem = null;
        if (Geocoder.isPresent()) try {
            List<Address> found = new Geocoder(c.getApplicationContext(), Locale.FRANCE).getFromLocationName(query, 5);
            if (found != null) for (Address a : found) if (a.hasLatitude() && a.hasLongitude())
                out.add(new Spot(a.getAddressLine(0) == null ? query : a.getAddressLine(0), a.getLatitude(), a.getLongitude()));
        } catch (IOException e) { problem = e; }
        if (out.isEmpty()) try {
            // Base Adresse Nationale : secours public, gratuit et sans clé, pour les adresses et communes françaises.
            JSONArray f = new JSONObject(NetClient.get("https://data.geopf.fr/geocodage/search?limit=5&q=" + URLEncoder.encode(query, "UTF-8"))).getJSONArray("features");
            for (int i = 0; i < f.length(); i++) {
                JSONObject p = f.getJSONObject(i).getJSONObject("properties");
                JSONArray at = f.getJSONObject(i).getJSONObject("geometry").getJSONArray("coordinates");
                if (p.optDouble("score", 1) < .4) continue;
                String label = p.optString("label", query), city = p.optString("context");
                out.add(new Spot(city.isEmpty() ? label : label + " · " + city, at.getDouble(1), at.getDouble(0)));
            }
        } catch (IOException e) { if (problem == null) problem = e; }
        catch (org.json.JSONException e) { problem = new IOException("Réponse illisible", e); }
        if (out.isEmpty() && problem != null) throw problem;
        return out;
    }

    /** Lieu partagé depuis Maps ou Waze. */
    static List<Spot> shared(Context c, String text) throws IOException {
        String words = SharedPlace.words(text), url = SharedPlace.link(text), name = "";
        double[] at = url == null ? SharedPlace.coordinates(text) : SharedPlace.coordinates(url), view = null;
        if (at == null && url != null) {
            for (int hop = 0; hop < 6 && SharedPlace.trusted(url); hop++) {
                url = SharedPlace.unwrap(url);
                at = SharedPlace.coordinates(url);
                if (at != null) break;
                if (view == null) view = SharedPlace.view(url);
                if (name.isEmpty()) name = SharedPlace.name(url);
                if (!name.isEmpty() || !SharedPlace.trusted(url)) break;
                String next = redirect(url);
                if (next == null) break;
                url = next;
            }
        }
        List<Spot> out = new ArrayList<>();
        String label = !words.isEmpty() ? words : !name.isEmpty() ? name : "Lieu partagé";
        if (at != null) { out.add(new Spot(label, at[0], at[1])); return out; }
        IOException problem = null;
        for (String query : new String[]{words, name}) if (!query.isEmpty() && out.isEmpty())
            try {
                // Garder le nom partagé : l'adresse seule ne dit pas qu'on va au zoo.
                String title = query.split(",")[0].trim();
                for (Spot s : search(c, query)) out.add(s.label.startsWith(title) ? s : new Spot(title + " · " + s.label, s.lat, s.lon));
            } catch (IOException e) { problem = e; }
        if (out.isEmpty() && view != null) out.add(new Spot(label, view[0], view[1]));
        if (out.isEmpty() && problem != null) throw problem;
        return out;
    }
    private static String redirect(String url) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setInstanceFollowRedirects(false);
        h.setConnectTimeout(10_000);
        h.setReadTimeout(10_000);
        try {
            int code = h.getResponseCode();
            String to = h.getHeaderField("Location");
            return code >= 300 && code < 400 && to != null ? new URL(new URL(url), to).toString() : null;
        } finally { h.disconnect(); }
    }
}
