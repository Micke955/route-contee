package com.routecontee.app;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Récits originaux pendant une vraie visite. La voiture est repérée sur l'itinéraire pilote ;
 * chaque récit se déclenche à son kilomètre, même si le lieu est loin de la route.
 * Hors de l'itinéraire, on revient à la proximité du lieu lui-même.
 */
public final class StoryTrail {
    /** Écart toléré entre la voiture et l'itinéraire (route parallèle, déviation). */
    static final double CORRIDOR = 5_000;
    /** Retard admis : laisse finir le récit précédent quand plusieurs lieux se suivent. */
    static final double LATE = 6_000;
    static final double MIN_LEAD = 2_000;
    private static final double DIRECTION_STEP = 300;

    private static final class Stop {
        final NarrationLogic.Poi poi;
        final double at;
        final boolean outboundOnly;
        Stop(NarrationLogic.Poi poi, double at, boolean outboundOnly) {
            this.poi = poi; this.at = at; this.outboundOnly = outboundOnly;
        }
    }

    private final List<double[]> route;
    private final double[] along;
    private final List<Stop> stops = new ArrayList<>();
    private double lat = Double.NaN, lon = Double.NaN;
    private double position, offset = Double.POSITIVE_INFINITY;
    private double reference = Double.NaN;
    private int direction;

    /** Le premier et le dernier récit parlent du départ et de l'arrivée : ils ne valent qu'à l'aller. */
    public StoryTrail(List<double[]> route, List<NarrationLogic.Poi> stories) {
        this.route = route;
        along = new double[route.size()];
        for (int i = 1; i < along.length; i++) {
            double[] a = route.get(i - 1), b = route.get(i);
            along[i] = along[i - 1] + NarrationLogic.distance(a[0], a[1], b[0], b[1]);
        }
        for (int i = 0; i < stories.size(); i++) {
            NarrationLogic.Poi p = stories.get(i);
            // Le récit de départ se lance dès les premiers mètres, sans attendre la traversée du village.
            stops.add(new Stop(p, i == 0 ? 0 : locate(p.lat, p.lon)[0], i == 0 || i == stories.size() - 1));
        }
    }

    /** {distance depuis le départ, écart à l'itinéraire} en mètres. */
    private double[] locate(double lat, double lon) {
        double sx = 111195 * Math.cos(Math.toRadians(lat)), sy = 111195;
        double best = Double.POSITIVE_INFINITY, at = 0;
        for (int i = 1; i < along.length; i++) {
            double[] a = route.get(i - 1), b = route.get(i);
            double ax = (a[1] - lon) * sx, ay = (a[0] - lat) * sy;
            double dx = (b[1] - a[1]) * sx, dy = (b[0] - a[0]) * sy, den = dx * dx + dy * dy;
            double t = den == 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / den));
            double d = Math.hypot(ax + t * dx, ay + t * dy);
            if (d < best) { best = d; at = along[i - 1] + t * (along[i] - along[i - 1]); }
        }
        return new double[]{at, best};
    }

    public void moveTo(double lat, double lon) {
        this.lat = lat; this.lon = lon;
        double[] here = locate(lat, lon);
        position = here[0]; offset = here[1];
        if (offset > CORRIDOR) { direction = 0; reference = Double.NaN; return; }
        if (Double.isNaN(reference)) reference = position;
        else if (Math.abs(position - reference) >= DIRECTION_STEP) {
            direction = position > reference ? 1 : -1;
            reference = position;
        }
    }

    public boolean onRoute() { return offset <= CORRIDOR; }

    /** Récit à lire maintenant, ou null. Un récit lu doit être retiré avec {@link #remove}. */
    public NarrationLogic.Poi next(double heading, double speed) {
        if (Double.isNaN(lat)) return null;
        if (!onRoute()) {
            List<NarrationLogic.Poi> near = new ArrayList<>();
            for (Stop s : stops) if (!s.outboundOnly) near.add(s.poi);
            NarrationLogic.Choice c = Double.isNaN(heading) ? null : NarrationLogic.choose(near, lat, lon, heading, speed);
            return c == null ? null : c.poi;
        }
        if (direction == 0) return null; // sens de marche encore inconnu
        double lead = Math.max(MIN_LEAD, NarrationLogic.triggerDistance(speed));
        Stop best = null;
        double bestAhead = 0;
        for (Stop s : stops) {
            if (s.outboundOnly && direction < 0) continue;
            double ahead = (s.at - position) * direction;
            if (ahead > lead || ahead < -LATE) continue;
            if (best == null || ahead < bestAhead) { best = s; bestAhead = ahead; } // le plus urgent d'abord
        }
        return best == null ? null : best.poi;
    }

    /** Vrai si le lieu est à droite quand on suit l'itinéraire dans le sens donné (1 aller, -1 retour). */
    boolean onRight(NarrationLogic.Poi p, int way) {
        double at = locate(p.lat, p.lon)[0];
        // Direction générale de la route sur deux kilomètres : un virage isolé ne change pas le côté.
        double[] a = pointAt(at - 1000), b = pointAt(at + 1000), m = pointAt(at);
        double sx = Math.cos(Math.toRadians(p.lat));
        double cross = (p.lon - m[1]) * sx * (b[0] - a[0]) - (p.lat - m[0]) * (b[1] - a[1]) * sx;
        return cross * way > 0;
    }

    private double[] pointAt(double d) {
        d = Math.max(0, Math.min(along[along.length - 1], d));
        int i = 1;
        while (i < along.length - 1 && along[i] < d) i++;
        double step = along[i] - along[i - 1], t = step <= 0 ? 0 : (d - along[i - 1]) / step;
        double[] a = route.get(i - 1), b = route.get(i);
        return new double[]{a[0] + t * (b[0] - a[0]), a[1] + t * (b[1] - a[1])};
    }

    /** Mètres depuis le départ de l'itinéraire. */
    public double along(NarrationLogic.Poi p) { return locate(p.lat, p.lon)[0]; }

    public double length() { return along[along.length - 1]; }

    /** Mètres de route avant le lieu (négatif s'il est dépassé), NaN hors itinéraire ou sens inconnu. */
    public double ahead(NarrationLogic.Poi p) {
        return !onRoute() || direction == 0 ? Double.NaN : (along(p) - position) * direction;
    }

    /** Prochain récit sur l'itinéraire dans le sens de marche, ou null. */
    public NarrationLogic.Poi upcoming() {
        if (Double.isNaN(lat) || !onRoute() || direction == 0) return null;
        Stop best = null;
        for (Stop s : stops) {
            double ahead = (s.at - position) * direction;
            if (ahead < -LATE || (s.outboundOnly && direction < 0)) continue;
            if (best == null || ahead < (best.at - position) * direction) best = s;
        }
        return best == null ? null : best.poi;
    }

    /** Secondes avant le prochain récit ; NaN à l'arrêt ou hors itinéraire. */
    double secondsTo(NarrationLogic.Poi p, double speed) {
        double left = ahead(p) - Math.max(MIN_LEAD, NarrationLogic.triggerDistance(speed));
        return left <= 0 ? 0 : speed > 2 ? left / speed : Double.NaN;
    }

    /** Où regarder maintenant ; null si la position ou le cap manquent. */
    public StoryCue.Where where(NarrationLogic.Poi p, StoryCue.Mode mode, double heading) {
        if (Double.isNaN(lat)) return null;
        double ahead = ahead(p);
        return Double.isNaN(ahead) ? around(p, mode, lat, lon, heading) : StoryCue.where(mode, onRight(p, direction), ahead);
    }

    /** Même chose loin de l'itinéraire : d'après le cap et la distance à vol d'oiseau. */
    static StoryCue.Where around(NarrationLogic.Poi p, StoryCue.Mode mode, double lat, double lon, double heading) {
        if (mode == StoryCue.Mode.LIBRE) return StoryCue.where(mode, false, 0);
        if (Double.isNaN(heading)) return null;
        double rel = NarrationLogic.angleDiff(NarrationLogic.bearing(lat, lon, p.lat, p.lon), heading);
        double d = NarrationLogic.distance(lat, lon, p.lat, p.lon);
        if (Math.abs(rel) < 25) mode = StoryCue.Mode.TRAVERSE;
        return StoryCue.where(mode, rel > 0, Math.abs(rel) > 100 ? -d : d);
    }

    /** Phrases à dire avant le récit, selon la position et le sens de marche actuels. */
    public List<String> announce(NarrationLogic.Poi p, StoryCue cue, double heading) {
        if (onRoute() && direction != 0) return cue.sentences(onRight(p, direction), (locate(p.lat, p.lon)[0] - position) * direction);
        double rel = Double.isNaN(heading) ? 0 : NarrationLogic.angleDiff(NarrationLogic.bearing(lat, lon, p.lat, p.lon), heading);
        double d = NarrationLogic.distance(lat, lon, p.lat, p.lon);
        return cue.sentences(rel > 0, Math.abs(rel) > 100 ? -d : d);
    }

    /** Simulation : à l'aller, à hauteur du lieu. */
    public List<String> announceOutbound(NarrationLogic.Poi p, StoryCue cue) { return cue.sentences(onRight(p, 1), 0); }

    public void remove(long id) { stops.removeIf(s -> s.poi.id == id); }

    /** Vrai si l'article Wikipédia porte sur le lieu d'un récit : on évite de raconter deux fois la même ville. */
    public static boolean covers(List<NarrationLogic.Poi> stories, NarrationLogic.Poi article) {
        String name = article.title.replaceAll("\\s*\\(.*\\)$", "").toLowerCase(Locale.FRENCH);
        if (name.isEmpty()) return false;
        Pattern word = Pattern.compile("(?<![\\p{L}-])" + Pattern.quote(name) + "(?![\\p{L}-])");
        for (NarrationLogic.Poi s : stories)
            if (NarrationLogic.distance(s.lat, s.lon, article.lat, article.lon) < 8_000
                    && word.matcher(s.title.toLowerCase(Locale.FRENCH)).find()) return true;
        return false;
    }
}
