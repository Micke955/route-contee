package com.routecontee.app;

import static org.junit.Assert.*;
import org.junit.Test;

public class SharedPlaceTest {
    private static void at(double lat, double lon, String text) {
        double[] p = SharedPlace.coordinates(text);
        assertNotNull(text, p);
        assertEquals(lat, p[0], 1e-3); assertEquals(lon, p[1], 1e-3);
    }
    @Test public void readsGoogleLinks() {
        at(47.0822, 2.3990, "https://www.google.com/maps/place/Cath%C3%A9drale/@47.08,2.39,17z/data=!3m1!4b1!4m6!3m5!1s0x47:0x1!8m2!3d47.0822!4d2.3990!16z");
        at(47.0822, 2.3990, "https://maps.google.com/?q=47.0822,2.3990&z=17");
        at(47.0822, 2.3990, "https://www.google.com/maps/search/?api=1&query=47.0822%2C2.3990");
        at(48.8, 2.3, "https://www.google.com/maps/dir/A/B/@47,2,9z/data=!4m9!4m8!1m3!2m2!1d2.1!2d47.1!1m3!2m2!1d2.3!2d48.8");
        assertNull(SharedPlace.coordinates("https://www.google.com/maps/place/Bourges/@47.08,2.39,12z"));
        assertEquals(47.08, SharedPlace.view("https://www.google.com/maps/place/Bourges/@47.08,2.39,12z")[0], 1e-6);
        assertEquals("Bourges 18000", SharedPlace.name("https://www.google.com/maps/place/Bourges+18000/@47.08,2.39,12z"));
        assertEquals("1 Rue Moyenne, 18000 Bourges", SharedPlace.name("https://maps.google.com?q=1+Rue+Moyenne,+18000+Bourges&ftid=0x47:0x1"));
        assertNull(SharedPlace.coordinates("https://maps.google.com?q=1+Rue+Moyenne,+18000+Bourges"));
    }
    @Test public void readsWazeLinksAndPlainCoordinates() {
        at(47.0822, 2.399, "https://waze.com/ul?ll=47.0822%2C2.399&navigate=yes");
        at(42.605, -5.603, "https://waze.com/ul/hezs42");
        at(47.0822, 2.399, "geo:47.0822,2.399?z=12");
        at(47.0822, 2.399, "47.0822, 2.399");
        assertNull(SharedPlace.coordinates("Zoo de Beauval, 41110 Saint-Aignan"));
    }
    @Test public void keepsTheWordsAndTheLink() {
        String text = "Cathédrale Saint-Étienne\nPlace Étienne Dolet, 18000 Bourges\nhttps://maps.app.goo.gl/abc123";
        assertEquals("Cathédrale Saint-Étienne, Place Étienne Dolet, 18000 Bourges", SharedPlace.words(text));
        assertEquals("https://maps.app.goo.gl/abc123", SharedPlace.link(text));
    }
    @Test public void opensOnlyKnownHosts() {
        for (String ok : new String[]{"https://maps.app.goo.gl/x", "https://www.google.fr/maps", "https://consent.google.com/ml?continue=x", "https://www.waze.com/ul?q=a"})
            assertTrue(ok, SharedPlace.trusted(ok));
        for (String no : new String[]{"http://maps.app.goo.gl/x", "https://google.evil.com/x", "https://maps.app.goo.gl.evil.fr/x", "https://www.google.com@evil.fr/", "file:///data"})
            assertFalse(no, SharedPlace.trusted(no));
        assertEquals("https://www.google.com/maps/place/Bourges", SharedPlace.unwrap("https://consent.google.com/ml?continue=https%3A%2F%2Fwww.google.com%2Fmaps%2Fplace%2FBourges&gl=FR"));
    }
}
