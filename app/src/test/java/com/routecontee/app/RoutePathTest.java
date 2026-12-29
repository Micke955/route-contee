package com.routecontee.app;

import static org.junit.Assert.*;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class RoutePathTest {
    private static final List<double[]> LINE = Arrays.asList(new double[]{47, 2}, new double[]{47.1, 2}, new double[]{47.2, 2});

    @Test public void remainingUsesTheDurationOfEachPart() {
        RoutePath p = RoutePath.of(LINE, new double[]{300, 900}, 24_000, 1200);
        RoutePath.Left start = p.from(47, 2), middle = p.from(47.1, 2.001), end = p.from(47.2, 2);
        assertEquals(24_000, start.meters, 1); assertEquals(1200, start.seconds, 1);
        assertEquals(12_000, middle.meters, 20); assertEquals(900, middle.seconds, 1);
        assertEquals(76, middle.away, 2);
        assertEquals(0, end.meters, 1); assertEquals(0, end.seconds, 1);
    }
    @Test public void withoutDetailTheDurationFollowsTheDistance() {
        assertEquals(600, RoutePath.of(LINE, null, 24_000, 1200).from(47.1, 2).seconds, 1);
    }
    @Test public void labels() {
        assertEquals("29 min", RoutePath.duration(29 * 60 + 10));
        assertEquals("1 h 05", RoutePath.duration(65 * 60));
        assertEquals("1 min", RoutePath.duration(3));
        assertEquals("37 km", RoutePath.distance(37_100));
        assertEquals("3,2 km", RoutePath.distance(3_200));
    }
}
