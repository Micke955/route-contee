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



    static List<NarrationLogic.Poi> fetchCommunes(List<Municipality> communes, java.util.function.Consumer<String> progress) throws Exception {
        Map<String,Municipality> byCode=new LinkedHashMap<>();
        java.util.Set<String> titles=new java.util.LinkedHashSet<>();
        for(Municipality c:communes){byCode.put(c.code,c);titles.add(c.name);if(!c.department.isEmpty())titles.add(c.name+" ("+c.department+")");}
        List<String> names=new ArrayList<>(titles);
        List<JSONObject> pages=new ArrayList<>();
        java.util.Set<String> ids=new java.util.LinkedHashSet<>();
        for(int start=0;start<names.size();start+=20) {
            progress.accept("Recherche des récits des communes · "+Math.min(start+20,names.size())+" / "+names.size());
            String selected=String.join("|",names.subList(start,Math.min(start+20,names.size())));
            JSONObject root=responseWithRetry("https://fr.wikipedia.org/w/api.php?action=query&format=json&formatversion=2&redirects=1&prop=extracts%7Cinfo%7Ccoordinates%7Cpageprops&exintro=1&explaintext=1&exsentences=6&exlimit=20&colimit=20&titles="+URLEncoder.encode(selected,"UTF-8"));
            JSONObject query=root.optJSONObject("query");JSONArray result=query==null?null:query.optJSONArray("pages");
            if(result==null)continue;
            for(int n=0;n<result.length();n++) {
                JSONObject page=result.getJSONObject(n),props=page.optJSONObject("pageprops");
                if(page.has("missing") || props==null || props.has("disambiguation"))continue;
                String item=props.optString("wikibase_item");
                if(!item.matches("Q[0-9]+") || NarrationLogic.clean(page.optString("extract")).length()<80)continue;
                pages.add(page);ids.add(item);
            }
        }
        List<String> entities=new ArrayList<>(ids);Map<String,Municipality> matched=new LinkedHashMap<>();
        for(int start=0;start<entities.size();start+=20) {
            progress.accept("Vérification des codes INSEE · "+Math.min(start+20,entities.size())+" / "+entities.size());
            String selected=String.join("|",entities.subList(start,Math.min(start+20,entities.size())));
            JSONObject response=responseWithRetry("https://www.wikidata.org/w/api.php?action=wbgetentities&format=json&maxlag=5&props=claims&ids="+URLEncoder.encode(selected,"UTF-8"));
            JSONObject values=response.optJSONObject("entities");if(values==null)continue;
            Iterator<String> keys=values.keys();
            while(keys.hasNext()) {
                String id=keys.next();JSONObject entity=values.getJSONObject(id),claims=entity.optJSONObject("claims");
                JSONArray codes=claims==null?null:claims.optJSONArray("P374");if(codes==null)continue;
                for(int n=0;n<codes.length();n++) {
                    JSONObject claim=codes.getJSONObject(n);if("deprecated".equals(claim.optString("rank")))continue;
                    JSONObject snak=claim.optJSONObject("mainsnak"),value=snak==null?null:snak.optJSONObject("datavalue");
                    Municipality commune=value==null?null:byCode.get(value.optString("value"));
                    if(commune!=null){matched.put(id,commune);break;}
                }
            }
        }
        Map<Long,NarrationLogic.Poi> out=new LinkedHashMap<>();
        for(JSONObject page:pages) {
            Municipality c=matched.get(page.getJSONObject("pageprops").optString("wikibase_item"));if(c==null)continue;
            long id=page.getLong("pageid");c.articleId=id;
            // Prefer the article's town location to an administrative polygon centroid.
            double lat=c.lat,lon=c.lon;JSONArray coords=page.optJSONArray("coordinates");
            if(coords!=null && coords.length()>0) {
                JSONObject point=coords.getJSONObject(0);double a=point.optDouble("lat"),b=point.optDouble("lon");
                if(Double.isFinite(a) && Double.isFinite(b) && Math.abs(a)<=90 && Math.abs(b)<=180){lat=a;lon=b;}
            }
            // Official references are accepted even when the article is short or lacks a geotag.
            out.put(id,new NarrationLogic.Poi(id,page.getString("title"),lat,lon,NarrationLogic.clean(page.optString("extract")),page.optInt("length",1)));
        }
        return new ArrayList<>(out.values());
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
