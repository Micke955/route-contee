package com.routecontee.app;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
final class WikiClient {
    /** Appelé hors du thread principal. Gère la pagination (« continue ») de l'API. */
    static List<NarrationLogic.Poi> fetchAround(double lat, double lon) throws Exception {
        String base = "https://fr.wikipedia.org/w/api.php?action=query&format=json&formatversion=2"
                + "&generator=geosearch"
                + "&ggscoord=" + String.format(Locale.US, "%.5f%%7C%.5f", lat, lon)
                + "&ggsradius=10000&ggslimit=50&ggsnamespace=0"
                + "&prop=extracts%7Cinfo%7Ccoordinates"
                // TextExtracts : 20 extraits maximum par requête en mode introduction.
                + "&exintro=1&explaintext=1&exsentences=6&exlimit=20&colimit=20";

        Map<Long, JSONObject> merged = new LinkedHashMap<>();
        String cont = "";
        for (int page = 0; page < 6; page++) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            JSONObject root = responseWithRetry(base + cont);
            JSONObject query = root.optJSONObject("query");
            JSONArray pages = query == null ? null : query.optJSONArray("pages");
            if (pages != null) {
                for (int i = 0; i < pages.length(); i++) {
                    JSONObject p = pages.getJSONObject(i);
                    long id = p.optLong("pageid", -1);
                    if (id < 0) continue;
                    JSONObject known = merged.get(id);
                    if (known == null) {
                        merged.put(id, p);
                    } else { // une page peut arriver en plusieurs morceaux
                        Iterator<String> keys = p.keys();
                        while (keys.hasNext()) {
                            String k = keys.next();
                            if (!known.has(k)) known.put(k, p.get(k));
                        }
                    }
                }
            }
            JSONObject next = root.optJSONObject("continue");
            if (next == null) break;
            StringBuilder sb = new StringBuilder();
            Iterator<String> keys = next.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                sb.append('&').append(URLEncoder.encode(k, "UTF-8"))
                        .append('=').append(URLEncoder.encode(next.optString(k), "UTF-8"));
            }
            cont = sb.toString();
        }

        List<NarrationLogic.Poi> out = new ArrayList<>();
        for (JSONObject p : merged.values()) {
            JSONArray coords = p.optJSONArray("coordinates");
            if (coords == null || coords.length() == 0) continue;
            String title = p.optString("title", "");
            String extract = p.optString("extract", "");
            int length = p.optInt("length", 0);
            if (!NarrationLogic.isAcceptable(title, length, extract)) continue;
            JSONObject c0 = coords.getJSONObject(0);
            out.add(new NarrationLogic.Poi(p.getLong("pageid"), title,
                    c0.getDouble("lat"), c0.getDouble("lon"),
                    NarrationLogic.clean(extract), length));
        }
        return out;
    }


    private static JSONObject responseWithRetry(String url) throws Exception {
        IOException failure = null;
        for (int attempt = 0; attempt < 4; attempt++) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            try {
                JSONObject response = new JSONObject(NetClient.get(url));
                JSONObject error = response.optJSONObject("error");
                if (error == null) return response;
                String code = error.optString("code");
                if (!code.equals("maxlag") && !code.equals("ratelimited")
                        && !code.equals("cirrussearch-too-busy-error") && !code.equals("readonly")) {
                    throw new IllegalStateException("Wikipédia : " + code);
                }
                failure = new IOException("Wikipédia temporairement occupée (" + code + ")");
            } catch (IOException e) {
                failure = e;
            }
            if (attempt < 3) Thread.sleep((attempt + 1) * 3000L);
        }
        throw failure == null ? new IOException("Wikipédia indisponible") : failure;
    }
}
