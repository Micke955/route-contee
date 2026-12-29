package com.routecontee.app;

import java.util.Collection;

/** Récit « au loin » : après un long silence, un lieu à l'écart de la route plutôt que rien. */
final class Afar {
    static final long AFTER = 300_000;
    static final double RADIUS = 15_000;
    /** En dessous de 20 km/h environ (parking, bouchon, promenade), on ne va pas chercher de lieux lointains. */
    private static final double MIN_SPEED = 6;
    /** Un récit tout proche passe avant ; un lieu longé par la route choisie sera raconté en arrivant. */
    private static final double SOON = 120, ROADSIDE = 3_000;
    private Afar() { }

    /** @param route route choisie, ou null. @return le lieu le plus proche à l'écart du chemin, ou null. */
    static NarrationLogic.Choice choose(Collection<NarrationLogic.Poi> places, double lat, double lon, double heading, double speed, RoutePath route) {
        if (Double.isNaN(heading) || !(speed >= MIN_SPEED) || Library.soon(places, lat, lon, heading, speed, SOON)) return null;
        NarrationLogic.Choice best = null;
        double left = route == null ? 0 : route.from(lat, lon).meters;
        for (NarrationLogic.Poi p : places) {
            double d = NarrationLogic.distance(lat, lon, p.lat, p.lon);
            if (d > RADIUS || (best != null && d >= best.distance)) continue;
            double rel = NarrationLogic.angleDiff(NarrationLogic.bearing(lat, lon, p.lat, p.lon), heading);
            if (Math.abs(rel) >= 100) continue;
            // Droit sur le chemin : il aura sa place au bon moment.
            if (Double.isFinite(NarrationLogic.secondsTo(p, lat, lon, heading, speed))) continue;
            if (route != null) {
                RoutePath.Left there = route.from(p.lat, p.lon);
                if (there.away < ROADSIDE && there.meters < left) continue;
            }
            best = new NarrationLogic.Choice(p, d, rel);
        }
        return best;
    }
}
