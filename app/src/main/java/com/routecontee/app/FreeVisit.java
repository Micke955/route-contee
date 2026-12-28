package com.routecontee.app;

import java.util.ArrayList;
import java.util.Collection;

/** Sélection indépendante de tout trajet. Les candidats derrière restent disponibles en cas de demi-tour. */
final class FreeVisit {
    private FreeVisit() {}
    static NarrationLogic.Choice choose(Collection<NarrationLogic.Poi> places, double lat, double lon, double heading, double speed) {
        return NarrationLogic.choose(new ArrayList<>(places), lat, lon, heading, speed);
    }
}
