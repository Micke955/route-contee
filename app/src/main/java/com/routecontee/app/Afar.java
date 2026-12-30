package com.routecontee.app;

import java.util.Collection;
import java.util.regex.Pattern;

/** Récit « au loin » : après un long silence, un lieu à l'écart de la route plutôt que rien. */
final class Afar {
    static final long AFTER = 300_000;
    static final double RADIUS = 15_000;
    /** En dessous de 20 km/h environ (parking, bouchon, promenade), on ne va pas chercher de lieux lointains. */
    private static final double MIN_SPEED = 6;
    /** Un récit tout proche passe avant ; un lieu longé par la route choisie sera raconté en arrivant. */
    private static final double SOON = 120, ROADSIDE = 3_000;
    /** Tournures d'un récit écrit pour qui passe devant : « vous approchez », « à vos pieds », « Regardez ». */
    private static final Pattern ON_THE_SPOT = Pattern.compile("[Vv]ous (?:approchez|arrivez|entrez|roulez|longez|traversez|franchissez|passez (?:devant|sous|sur|près)|êtes (?:sur|dans|au|à|devant|en face))|[Qq]ue vous (?:voyez|apercevez|longez|traversez|suivez)|[Vv]ous (?:voyez|apercevez|devinez) (?:de|le|la|les|un|une|ces?|cette)\\b|(?:autour|au-dessus|en face|à côté|près) de vous|(?:à|sous) vos (?:pieds|yeux|roues)|devant vous|[Cc]ette route|(?:Regardez|Levez (?:la tête|les yeux)|Observez|Tournez la tête)");
    private Afar() { }

    /** Vrai si le récit suppose qu'on a le lieu sous les yeux : il sonnerait faux à dix kilomètres. */
    static boolean onTheSpot(String text) { return ON_THE_SPOT.matcher(text).find(); }

    /** @param route route choisie, ou null. @return le lieu le plus proche à l'écart du chemin, ou null. */
    static NarrationLogic.Choice choose(Collection<NarrationLogic.Poi> places, double lat, double lon, double heading, double speed, RoutePath route) {
        if (Double.isNaN(heading) || !calm(places, lat, lon, heading, speed)) return null;
        return nearest(places, lat, lon, heading, speed, route);
    }
    /** Vrai si l'on roule et qu'aucun récit n'arrive dans les deux minutes. */
    static boolean calm(Collection<NarrationLogic.Poi> places, double lat, double lon, double heading, double speed) {
        return speed >= MIN_SPEED && !Library.soon(places, lat, lon, heading, speed, SOON);
    }
    /** Le lieu le plus proche à l'écart du chemin, même à l'arrêt ou sans cap connu : pour « Raconte-moi quelque chose ». */
    static NarrationLogic.Choice nearest(Collection<NarrationLogic.Poi> places, double lat, double lon, double heading, double speed, RoutePath route) {
        boolean aimed = !Double.isNaN(heading);
        NarrationLogic.Choice best = null;
        double left = route == null ? 0 : route.from(lat, lon).meters;
        for (NarrationLogic.Poi p : places) {
            double d = NarrationLogic.distance(lat, lon, p.lat, p.lon);
            if (d > RADIUS || (best != null && d >= best.distance)) continue;
            double rel = !aimed ? 0 : NarrationLogic.angleDiff(NarrationLogic.bearing(lat, lon, p.lat, p.lon), heading);
            if (Math.abs(rel) >= 100) continue;
            // Droit sur le chemin : il aura sa place au bon moment.
            if (aimed && Double.isFinite(NarrationLogic.secondsTo(p, lat, lon, heading, speed))) continue;
            if (route != null) {
                RoutePath.Left there = route.from(p.lat, p.lon);
                if (there.away < ROADSIDE && there.meters < left) continue;
            }
            if (onTheSpot(p.text)) continue;
            best = new NarrationLogic.Choice(p, d, rel);
        }
        return best;
    }
}
