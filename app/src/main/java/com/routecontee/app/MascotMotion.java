package com.routecontee.app;

/** Les huit poses du GIF original, chacune durant 140 ms. Pas de mouvement de la voiture. */
final class MascotMotion {
    static final int WINDOW_MS = 70;
    static final int MAX_MS = 240_000;
    private MascotMotion() {}

    // -1 : pas de lecture, 0 : silence dans une lecture, 1 : petite ouverture, 2 : grande.
    static int frame(int mouth, long blinkClock) {
        if (mouth < 0) return 0;
        // Un bref clignement, dans un silence entre deux syllabes.
        if (mouth == 0 && Math.floorMod(blinkClock, 4_700L) < 140) return 6;
        return Math.min(mouth, 2);
    }
    static int gifTime(int frame) { return frame * 140 + 70; }

    /** Repli si le moteur ne fournit pas de signal exploitable : animé uniquement pendant la lecture. */
    static int fallback(long positionMs) {
        int[] poses = {0, 1, 2, 1, 0, 2, 1, 1, 0, 1, 2, 1};
        return poses[(int)Math.floorMod(positionMs / WINDOW_MS, (long)poses.length)];
    }

    /** Énergie RMS, par petites fenêtres temporelles, sans lecture sonore. */
    static final class Energy {
        private final double[] sums = new double[MAX_MS / WINDOW_MS + 2];
        private final int[] counts = new int[sums.length];
        private int last = -1;
        void add(long timeUs, float sample) {
            if (timeUs < 0 || timeUs / 1000 >= MAX_MS || !Float.isFinite(sample)) return;
            int at = (int)(timeUs / (WINDOW_MS * 1000L));
            float value = Math.max(-1f, Math.min(1f, sample));
            sums[at] += value * value;
            counts[at]++;
            last = Math.max(last, at);
        }
        byte[] finish() {
            if (last < 0) return new byte[0];
            float[] rms = new float[last + 1];
            float peak = 0;
            for (int i = 0; i <= last; i++) {
                rms[i] = counts[i] == 0 ? 0 : (float)Math.sqrt(sums[i] / counts[i]);
                peak = Math.max(peak, rms[i]);
            }
            float quiet = Math.max(.006f, peak * .12f);
            float loud = Math.max(.025f, peak * .44f);
            byte[] levels = new byte[rms.length];
            for (int i=0; i<levels.length; i++) {
                levels[i] = (byte)(rms[i] < quiet ? 0 : rms[i] < loud ? 1 : 2);
            }
            return levels;
        }
    }

    static int mouth(byte[] levels, int positionMs) {
        int index = Math.max(0, positionMs) / WINDOW_MS;
        return levels != null && index < levels.length ? levels[index] : fallback(positionMs);
    }
}
