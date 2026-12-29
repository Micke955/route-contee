package com.routecontee.app;

import java.net.URI;
import java.net.URLDecoder;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Retrouve un lieu dans le texte partagé par Maps, Waze ou une autre application. */
final class SharedPlace {
    private static final String N = "(-?\\d{1,3}(?:\\.\\d+)?)", SEP = "\\s*,\\s*";
    private static final Pattern PIN = Pattern.compile("!3d" + N + "!4d" + N), STOP = Pattern.compile("!1d" + N + "!2d" + N),
            PARAMETER = Pattern.compile("[?&](?:q|ll|query|destination|daddr)=(?:loc:)?" + N + SEP + N + "(?![\\d.])"),
            GEO = Pattern.compile("geo:" + N + SEP + N), PLAIN = Pattern.compile("^\\s*" + N + SEP + N + "\\s*$"),
            VIEW = Pattern.compile("/@" + N + SEP + N), WAZE = Pattern.compile("waze\\.com/ul/h([0-9b-hjkmnp-z]{5,12})"),
            URL = Pattern.compile("https?://\\S+"), NAME = Pattern.compile("/maps/place/([^/@?]+)"),
            QUERY = Pattern.compile("[?&](?:q|query|destination|daddr)=([^&]+)"), CONTINUE = Pattern.compile("[?&]continue=([^&]+)");
    private static final Pattern HOSTS = Pattern.compile("maps\\.app\\.goo\\.gl|goo\\.gl|(?:www\\.|ul\\.)?waze\\.com"
            + "|(?:www\\.|maps\\.|consent\\.)?google\\.(?:com|[a-z]{2}|co\\.[a-z]{2}|com\\.[a-z]{2})");
    private SharedPlace() { }

    private static String decode(String s) {
        try { return URLDecoder.decode(s, "UTF-8"); } catch (Exception e) { return s; }
    }
    private static double[] point(String lat, String lon) {
        double a = Double.parseDouble(lat), b = Double.parseDouble(lon);
        return Math.abs(a) > 90 || Math.abs(b) > 180 || (a == 0 && b == 0) ? null : new double[]{a, b};
    }

    static String link(String text) { Matcher m = URL.matcher(text); return m.find() ? m.group() : null; }
    /** Seuls les liens de Google et de Waze sont ouverts. */
    static boolean trusted(String url) {
        try {
            URI u = new URI(url);
            return "https".equals(u.getScheme()) && u.getHost() != null && u.getUserInfo() == null && HOSTS.matcher(u.getHost()).matches();
        } catch (Exception e) { return false; }
    }
    /** La page de consentement de Google cache le vrai lien. */
    static String unwrap(String url) {
        Matcher m = CONTINUE.matcher(url);
        return url.startsWith("https://consent.google.") && m.find() ? decode(m.group(1)) : url;
    }

    /** Coordonnées exactes du lieu, ou null. */
    static double[] coordinates(String text) {
        Matcher w = WAZE.matcher(text);
        if (w.find()) return geohash(w.group(1));
        String s = decode(text);
        if (s.contains("/maps/dir/")) { // itinéraire : la dernière étape est l'arrivée
            Matcher m = STOP.matcher(s);
            double[] end = null;
            while (m.find()) end = point(m.group(2), m.group(1));
            return end;
        }
        for (Pattern p : new Pattern[]{PIN, PARAMETER, GEO, PLAIN}) {
            Matcher m = p.matcher(s);
            if (m.find()) return point(m.group(1), m.group(2));
        }
        return null;
    }
    /** Centre de la carte affichée : approximatif, en dernier recours. */
    static double[] view(String text) { Matcher m = VIEW.matcher(decode(text)); return m.find() ? point(m.group(1), m.group(2)) : null; }

    /** Nom ou adresse écrit dans un lien, ou vide. */
    static String name(String url) {
        Matcher m = NAME.matcher(url);
        if (m.find()) return decode(m.group(1)).trim();
        m = QUERY.matcher(url);
        return m.find() ? decode(m.group(1)).trim() : "";
    }
    /** Texte partagé sans les liens. */
    static String words(String text) {
        StringBuilder out = new StringBuilder();
        for (String l : URL.matcher(text).replaceAll("").split("\n")) {
            l = l.trim();
            if (!l.isEmpty()) out.append(out.length() > 0 ? ", " : "").append(l);
        }
        return out.length() > 200 ? out.substring(0, 200) : out.toString();
    }

    static double[] geohash(String hash) {
        double[] a = {-90, 90}, o = {-180, 180};
        boolean lon = true;
        for (char c : hash.toCharArray()) {
            int v = "0123456789bcdefghjkmnpqrstuvwxyz".indexOf(c);
            for (int bit = 16; bit > 0; bit >>= 1, lon = !lon) {
                double[] r = lon ? o : a;
                r[(v & bit) != 0 ? 0 : 1] = (r[0] + r[1]) / 2;
            }
        }
        return new double[]{(a[0] + a[1]) / 2, (o[0] + o[1]) / 2};
    }
}
