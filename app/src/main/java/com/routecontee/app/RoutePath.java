package com.routecontee.app;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Route calculée jusqu'à la destination : ce qu'il reste à parcourir depuis n'importe quel point. */
final class RoutePath {
    /** Points gardés tous les 50 m environ : assez fin pour l'estimation, léger à enregistrer. */
    private static final double THIN = 50;
    final double[] lat, lon, meters, seconds; // distances et durées cumulées depuis le départ

    static final class Left {
        final double away, meters, seconds;
        Left(double away, double meters, double seconds) { this.away = away; this.meters = meters; this.seconds = seconds; }
    }

    RoutePath(double[] lat, double[] lon, double[] meters, double[] seconds) {
        if (lat.length < 2 || lon.length != lat.length || meters.length != lat.length || seconds.length != lat.length)
            throw new IllegalArgumentException("Tracé inexploitable");
        this.lat = lat; this.lon = lon; this.meters = meters; this.seconds = seconds;
    }

    /** @param durations durée de chaque segment, ou null : la durée totale est alors répartie selon la distance. */
    static RoutePath of(List<double[]> points, double[] durations, double totalMeters, double totalSeconds) {
        int n = points.size();
        if (n < 2) throw new IllegalArgumentException("Tracé inexploitable");
        boolean detailed = durations != null && durations.length == n - 1;
        double[] m = new double[n], s = new double[n];
        for (int i = 1; i < n; i++) {
            double[] a = points.get(i - 1), b = points.get(i);
            m[i] = m[i - 1] + NarrationLogic.distance(a[0], a[1], b[0], b[1]);
            s[i] = detailed ? s[i - 1] + durations[i - 1] : m[i];
        }
        double fm = m[n - 1] > 0 ? totalMeters / m[n - 1] : 1, fs = s[n - 1] > 0 ? totalSeconds / s[n - 1] : 1;
        List<double[]> kept = new ArrayList<>();
        double last = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < n; i++) {
            if (i > 0 && i < n - 1 && m[i] - last < THIN) continue;
            last = m[i];
            kept.add(new double[]{points.get(i)[0], points.get(i)[1], m[i] * fm, s[i] * fs});
        }
        double[][] c = new double[4][kept.size()];
        for (int i = 0; i < kept.size(); i++) for (int k = 0; k < 4; k++) c[k][i] = kept.get(i)[k];
        return new RoutePath(c[0], c[1], c[2], c[3]);
    }

    List<double[]> points() {
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < lat.length; i++) out.add(new double[]{lat[i], lon[i]});
        return out;
    }

    /** Reste à parcourir depuis l'endroit de la route le plus proche de ce point. */
    Left from(double a, double o) {
        double kx = 111195 * Math.cos(Math.toRadians(a)), ky = 111195, best = Double.POSITIVE_INFINITY, m = 0, s = 0;
        int n = lat.length;
        for (int i = 1; i < n; i++) {
            double ax = (lon[i - 1] - o) * kx, ay = (lat[i - 1] - a) * ky, dx = (lon[i] - lon[i - 1]) * kx, dy = (lat[i] - lat[i - 1]) * ky;
            double d = dx * dx + dy * dy, t = d == 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / d));
            double away = Math.hypot(ax + t * dx, ay + t * dy);
            if (away < best) {
                best = away;
                m = meters[i - 1] + t * (meters[i] - meters[i - 1]);
                s = seconds[i - 1] + t * (seconds[i] - seconds[i - 1]);
            }
        }
        return new Left(best, meters[n - 1] - m, seconds[n - 1] - s);
    }

    static String duration(double seconds) {
        long min = Math.max(1, Math.round(seconds / 60));
        return min < 60 ? min + " min" : min / 60 + " h " + String.format(Locale.FRANCE, "%02d", min % 60);
    }
    static String distance(double meters) {
        return meters < 9_950 ? String.format(Locale.FRANCE, "%.1f km", meters / 1000) : Math.round(meters / 1000) + " km";
    }
}
