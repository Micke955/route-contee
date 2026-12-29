package com.routecontee.app;

import static org.junit.Assert.*;
import org.junit.Test;

public class DownloadsTest {
    @Test public void readsTheTripCounter() {
        Downloads.Step s = Downloads.trip("Téléchargement des lieux · 3 / 12 · 40 retenus");
        assertEquals("3 / 12", s.detail);
        assertEquals(.25f, s.part, 1e-6);
        assertEquals(0f, Downloads.trip("Calcul de l’itinéraire routier…").part, 0);
    }
    @Test public void modelIsMeasuredInMegabytes() {
        Downloads.Step s = Downloads.model(430_000_000L, 860_000_000L);
        assertEquals("430 / 860 Mo", s.detail);
        assertEquals(.5f, s.part, 1e-6);
        assertEquals("Vérification du modèle Qwen", Downloads.model(860_000_000L, 860_000_000L).label);
    }
    @Test public void storiesNeverDivideByZero() {
        Downloads.Step s = Downloads.stories(0, 0);
        assertEquals(1f, s.part, 0);
        Downloads.finished(s);
    }
}
