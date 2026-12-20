package com.routecontee.app;

/** Trajets de simulation (logique pure, testable sans Android). */
public final class SimulationRoute {

    private SimulationRoute() { }

    /** Couloir approximatif de l'A1. */
    public static final double[][] A1_PARIS_LILLE = {
            {48.8990, 2.3600}, // Porte de la Chapelle
            {48.9245, 2.3602}, // Saint-Denis
            {48.9550, 2.4000},
            {49.0000, 2.5100}, // Roissy
            {49.1000, 2.5550}, // Survilliers
            {49.2050, 2.5650}, // Senlis
            {49.3000, 2.6400}, // Pont-Sainte-Maxence
            {49.4000, 2.7000}, // Compiègne
            {49.5400, 2.7400}, // Ressons-sur-Matz
            {49.7000, 2.7800}, // Roye
            {49.9000, 2.8600}, // Péronne
            {50.1000, 2.8500}, // Bapaume
            {50.2800, 2.8400}, // Arras
            {50.3350, 2.9300},
            {50.4200, 2.9600}, // Hénin-Beaumont
            {50.4900, 3.0000}, // Carvin
            {50.5600, 3.0300}, // Seclin
            {50.6300, 3.0600}  // Lille
    };
}
