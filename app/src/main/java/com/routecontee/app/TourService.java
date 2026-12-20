package com.routecontee.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Cœur de l'application : suit la position (réelle ou simulée), cherche les lieux
 * intéressants devant la voiture sur Wikipédia et les raconte au bon moment.
 */
public class TourService extends Service implements LocationListener {

    public static final String ACTION_UPDATE = "com.routecontee.app.UPDATE";
    public static final String ACTION_STOP = "com.routecontee.app.STOP";
    public static final String EXTRA_SIMULATE = "simulate";

    private static final String CHANNEL = "visite";
    private static final int NOTIF_ID = 42;

    private static final long GAP_BETWEEN_STORIES = 15_000;
    private static final long FOCUS_RETRY_DELAY = 10_000;
    private static final double LOOKAHEAD = 4_000;
    private static final float REFETCH_DISTANCE = 2_000;
    private static final long NETWORK_RETRY_DELAY = 20_000;

    // État lu par l'écran (écrit uniquement sur le thread principal).
    public static volatile boolean running = false;
    public static volatile boolean simulating = false;
    public static volatile boolean voiceMissing = false;
    public static volatile boolean locationOff = false;
    public static volatile String lastStatus = "Prêt. Appuyez sur « Démarrer » avant de prendre la route.";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private final Map<Long, NarrationLogic.Poi> candidates = new LinkedHashMap<>();
    private final Runnable recheck = () -> tryNarrate(this.lastLocation);

    /** Faux dès que le service est détruit : les tâches en retard ne font plus rien. */
    private volatile boolean alive = false;

    private LocationManager locationManager;
    private boolean listeningGps = false;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private AudioManager audioManager;
    private AudioFocusRequest focusRequest;
    private AudioAttributes speechAttributes;
    private PowerManager.WakeLock wakeLock;
    private Simulator simulator;

    private Location lastLocation;
    private Location lastQueryLocation;
    private long lastQueryFailure = -NETWORK_RETRY_DELAY;
    private boolean queryInFlight = false;
    private float speed = 0f;              // m/s
    private float heading = Float.NaN;     // degrés, 0 = nord
    private String currentUtterance = null;
    private long lastSpeechEnd = 0;
    private double distanceSinceQuery = 0;
    private long positionAt = 0;
    private boolean preserveStatus = false;
    private final Runnable watchdog = new Runnable() {
        @Override public void run() {
            if (!alive || !running) return;
            // Renouvelé à chaque passage, AVANT expiration : sinon le téléphone pourrait
            // s'endormir et ce contrôle ne tournerait plus pour le reprendre.
            if (wakeLock != null) wakeLock.acquire(10 * 60 * 1000L);
            if (lastLocation != null && freshPosition()) {
                maybeFetch(lastLocation);
                tryNarrate(lastLocation);
            }
            main.postDelayed(this, 2000);
        }
    };
    private final Runnable speechTimeout = () -> {
        if (tts != null) tts.stop();
        speechFinished(currentUtterance);
    };
    private boolean freshPosition() {
        return positionAt > 0 && SystemClock.elapsedRealtime() - positionAt < 20000 && !locationOff;
    }
    private void stopWithStatus(String message) {
        preserveStatus = true;
        lastStatus = message;
        stopSelf();
    }

    // ------------------------------------------------------------------
    // Cycle de vie
    // ------------------------------------------------------------------

    @Override
    public void onCreate() {
        super.onCreate();
        alive = true;
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
        speechAttributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build();
        focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(speechAttributes)
                .setOnAudioFocusChangeListener(this::onAudioFocusChange, main)
                .build();
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (running) return START_NOT_STICKY; // déjà en cours : on ignore le doublon

        boolean simulate = intent != null && intent.getBooleanExtra(EXTRA_SIMULATE, false);
        boolean hasLocation = hasFine() || hasCoarse();
        if (!simulate && !hasLocation) {
            lastStatus = "Autorisez la localisation pour lancer une vraie visite.";
            broadcast();
            stopSelf();
            return START_NOT_STICKY;
        }

        try {
            Notification n = buildNotification(simulate ? "Simulation en cours" : "Visite en cours");
            if (Build.VERSION.SDK_INT >= 29) {
                int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK;
                if (!simulate) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
                startForeground(NOTIF_ID, n, type);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Exception e) {
            preserveStatus = true;
            lastStatus = "Impossible de démarrer la visite : vérifiez la localisation puis réessayez.";
            broadcast();
            stopSelf();
            return START_NOT_STICKY;
        }

        running = true;
        simulating = simulate;
        voiceMissing = false;
        locationOff = false;

        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RouteContee:visite");
        wakeLock.setReferenceCounted(false);
        wakeLock.acquire(10 * 60 * 1000L); // renouvelé par le contrôle périodique
        main.post(watchdog);

        initTts();

        if (simulate) {
            simulator = new Simulator(l -> onLocationChanged(l),
                    () -> stopWithStatus("Simulation terminée : arrivée à Lille."));
            simulator.start(main);
            setStatus("Simulation : départ de Paris par l'A1 (tracé approximatif, Internet nécessaire)…");
        } else {
            startLocationUpdates();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        alive = false;
        running = false;
        simulating = false;
        main.removeCallbacksAndMessages(null);
        stopLocationUpdates();
        if (simulator != null) simulator.stop();
        if (tts != null) {
            tts.setOnUtteranceProgressListener(null);
            tts.stop();
            tts.shutdown();
            tts = null;
        }
        currentUtterance = null;
        stopForeground(STOP_FOREGROUND_REMOVE);
        abandonFocus();
        network.shutdownNow();
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        if (!preserveStatus) lastStatus = "Visite arrêtée.";
        broadcast();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ------------------------------------------------------------------
    // Position réelle
    // ------------------------------------------------------------------

    private boolean hasFine() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasCoarse() {
        return checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    // Les permissions sont vérifiées juste avant chaque appel (hasFine / hasCoarse).
    @SuppressLint("MissingPermission")
    private void startLocationUpdates() {
        locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);
        try {
            if (hasFine()) {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER,
                        3000L, 25f, this, Looper.getMainLooper());
                listeningGps = true;
                if (!locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                    locationOff = true;
                    setStatus("La localisation du téléphone est désactivée. Activez-la pour commencer.");
                } else {
                    setStatus("Recherche du signal GPS…");
                }
            } else if (hasCoarse()) {
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER,
                        5000L, 50f, this, Looper.getMainLooper());
                listeningGps = true;
                setStatus("Localisation approximative seulement : les annonces seront moins précises. "
                        + "Autorisez la position exacte pour un meilleur résultat.");
            }
        } catch (SecurityException | IllegalArgumentException e) {
            setStatus("Localisation indisponible sur ce téléphone.");
        }
    }

    private void stopLocationUpdates() {
        if (locationManager != null && listeningGps) {
            try {
                locationManager.removeUpdates(this);
            } catch (Exception ignored) { }
        }
        listeningGps = false;
    }

    @Override
    public void onLocationChanged(Location loc) {
        if (!alive || !running || loc == null) return;
        long now = SystemClock.elapsedRealtime();
        if (!simulating && (!loc.hasAccuracy() || loc.getAccuracy() > 250
                || now - loc.getElapsedRealtimeNanos() / 1000000L > 20000)) return;
        if (lastLocation != null) {
            float moved = lastLocation.distanceTo(loc);
            long dt = now - positionAt;
            if (moved > Math.max(500, dt / 1000.0 * 80) && !simulating) return;
            distanceSinceQuery += moved;
            if (!loc.hasSpeed() && dt > 0) speed = moved / (dt / 1000f);
            if (moved > 15) heading = lastLocation.bearingTo(loc);
        }
        if (loc.hasSpeed()) speed = loc.getSpeed();
        if (loc.hasBearing() && speed > 3) heading = loc.getBearing();
        if (lastLocation == null) setStatus("Position trouvée. Recherche des lieux autour de vous…");
        lastLocation = new Location(loc);
        positionAt = now;

        maybeFetch(loc);
        tryNarrate(loc);
    }

    // Obligatoires avant Android 10 (méthodes abstraites), sinon plantage.
    @Override
    public void onStatusChanged(String provider, int status, Bundle extras) { }

    @Override
    public void onProviderEnabled(String provider) {
        if (!alive) return;
        locationOff = false;
        setStatus("Localisation activée. Recherche du signal…");
    }

    @Override
    public void onProviderDisabled(String provider) {
        if (!alive) return;
        locationOff = true;
        setStatus("La localisation du téléphone est désactivée. Activez-la pour continuer.");
    }

    // ------------------------------------------------------------------
    // Recherche des lieux (Wikipédia)
    // ------------------------------------------------------------------

    private void maybeFetch(Location loc) {
        if (queryInFlight) return;
        if (SystemClock.elapsedRealtime() - lastQueryFailure < NETWORK_RETRY_DELAY) return;
        if (!freshPosition() || Float.isNaN(heading)) return;
        if (lastQueryLocation != null && distanceSinceQuery < REFETCH_DISTANCE) return;

        final double[] point = Float.isNaN(heading)
                ? new double[]{loc.getLatitude(), loc.getLongitude()}
                : NarrationLogic.project(loc.getLatitude(), loc.getLongitude(), heading, LOOKAHEAD);
        final Location at = new Location(loc);
        queryInFlight = true;
        final double queriedDistance = distanceSinceQuery;
        if (currentUtterance == null && candidates.isEmpty()) setStatus("Recherche des lieux devant vous…");

        try {
            network.execute(() -> {
                List<NarrationLogic.Poi> found = null;
                try {
                    found = fetchAround(point[0], point[1]);
                } catch (Exception e) {
                    found = null;
                }
                final List<NarrationLogic.Poi> result = found;
                main.post(() -> onFetchResult(result, at, queriedDistance));
            });
        } catch (Exception rejected) { // service en cours d'arrêt
            queryInFlight = false;
        }
    }

    private void onFetchResult(List<NarrationLogic.Poi> found, Location at, double queriedDistance) {
        if (!alive) return;
        queryInFlight = false;
        if (found == null) {
            lastQueryFailure = SystemClock.elapsedRealtime();
            if (currentUtterance == null) {
                setStatus("Pas de réseau pour l'instant. Nouvelle tentative dans 20 secondes…");
            }
            return;
        }
        lastQueryLocation = at;
        distanceSinceQuery = Math.max(0, distanceSinceQuery - queriedDistance);
        candidates.values().removeIf(p -> NarrationLogic.distance(at.getLatitude(), at.getLongitude(), p.lat, p.lon) > 16000);
        for (NarrationLogic.Poi p : found) {
            if (!HistoryStore.isTold(this, p.id)) candidates.putIfAbsent(p.id, p);
        }
        if (currentUtterance == null) {
            setStatus(candidates.isEmpty()
                    ? "En route… rien de notable juste devant pour l'instant."
                    : "En route… " + candidates.size() + " lieu(x) repéré(s) devant vous.");
        }
        tryNarrate(lastLocation);
    }

    /** Appelé hors du thread principal. Gère la pagination (« continue ») de l'API. */
    private List<NarrationLogic.Poi> fetchAround(double lat, double lon) throws Exception {
        String base = "https://fr.wikipedia.org/w/api.php?action=query&format=json&formatversion=2"
                + "&generator=geosearch"
                + "&ggscoord=" + String.format(Locale.US, "%.5f%%7C%.5f", lat, lon)
                + "&ggsradius=10000&ggslimit=20&ggsnamespace=0"
                + "&prop=extracts%7Cinfo%7Ccoordinates"
                // TextExtracts : 20 extraits maximum par requête en mode introduction.
                + "&exintro=1&explaintext=1&exsentences=6&exlimit=20&colimit=20";

        Map<Long, JSONObject> merged = new LinkedHashMap<>();
        String cont = "";
        for (int page = 0; page < 4; page++) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            JSONObject root = new JSONObject(httpGet(base + cont));
            if (root.has("error")) throw new IOException("Erreur de l’API Wikipédia");
            JSONObject query = root.optJSONObject("query");
            JSONArray pages = query == null ? null : query.optJSONArray("pages");
            if (pages != null) {
                for (int i = 0; i < pages.length(); i++) {
                    JSONObject p = pages.getJSONObject(i);
                    long id = p.optLong("pageid", -1);
                    if (id < 0) continue;
                    JSONObject known = merged.get(id);
                    if (known == null) {
                        merged.put(id, p);
                    } else { // une page peut arriver en plusieurs morceaux
                        Iterator<String> keys = p.keys();
                        while (keys.hasNext()) {
                            String k = keys.next();
                            if (!known.has(k)) known.put(k, p.get(k));
                        }
                    }
                }
            }
            JSONObject next = root.optJSONObject("continue");
            if (next == null) break;
            StringBuilder sb = new StringBuilder();
            Iterator<String> keys = next.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                sb.append('&').append(URLEncoder.encode(k, "UTF-8"))
                        .append('=').append(URLEncoder.encode(next.optString(k), "UTF-8"));
            }
            cont = sb.toString();
        }

        List<NarrationLogic.Poi> out = new ArrayList<>();
        for (JSONObject p : merged.values()) {
            JSONArray coords = p.optJSONArray("coordinates");
            if (coords == null || coords.length() == 0) continue;
            String title = p.optString("title", "");
            String extract = p.optString("extract", "");
            int length = p.optInt("length", 0);
            if (!NarrationLogic.isAcceptable(title, length, extract)) continue;
            JSONObject c0 = coords.getJSONObject(0);
            out.add(new NarrationLogic.Poi(p.getLong("pageid"), title,
                    c0.getDouble("lat"), c0.getDouble("lon"),
                    NarrationLogic.clean(extract), length));
        }
        return out;
    }

    private static String httpGet(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestProperty("User-Agent",
                "RouteContee/0.2 (application Android de guide audio routier; https://github.com/Micke955)");
        c.setConnectTimeout(10_000);
        c.setReadTimeout(15_000);
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new IOException("HTTP " + code);
            StringBuilder body = new StringBuilder();
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (Thread.currentThread().isInterrupted()) throw new IOException("Requête annulée");
                    body.append(line);
                    if (body.length() > 3000000) throw new IOException("Réponse excessive");
                }
            }
            return body.toString();
        } finally {
            c.disconnect();
        }
    }

    // ------------------------------------------------------------------
    // Choix et lecture du récit
    // ------------------------------------------------------------------

    private void tryNarrate(Location loc) {
        if (!alive || !running || loc == null || !freshPosition() || !ttsReady || currentUtterance != null) return;
        long sinceLast = SystemClock.elapsedRealtime() - lastSpeechEnd;
        if (sinceLast < GAP_BETWEEN_STORIES) {
            scheduleRecheck(GAP_BETWEEN_STORIES - sinceLast + 200);
            return;
        }

        // Les lieux remis à zéro ou déjà racontés ailleurs sont réévalués ici.
        candidates.values().removeIf(p -> HistoryStore.isTold(this, p.id));
        NarrationLogic.Choice choice = NarrationLogic.choose(candidates.values(),
                loc.getLatitude(), loc.getLongitude(), heading, speed);
        if (choice == null) return;

        // Pas de récit pendant un appel ou si un autre son prioritaire joue.
        if (audioManager.getMode() != AudioManager.MODE_NORMAL ||
                audioManager.requestAudioFocus(focusRequest) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            setStatus("Son occupé (appel ?) : récit reporté de quelques secondes.");
            scheduleRecheck(FOCUS_RETRY_DELAY);
            return;
        }

        NarrationLogic.Poi p = choice.poi;
        candidates.remove(p.id);
        if (!HistoryStore.markTold(this, p.id, p.title)) {
            abandonFocus();
            setStatus("Impossible d’enregistrer l’historique : récit annulé.");
            return;
        }
        String text = NarrationLogic.intro(choice, !Float.isNaN(heading)) + " " + p.text;
        setStatus("🔊 Lecture : " + p.title);
        speakNow(text, "poi-" + p.id);
    }

    private void scheduleRecheck(long delay) {
        main.removeCallbacks(recheck);
        main.postDelayed(recheck, delay);
    }

    private void initTts() {
        tts = new TextToSpeech(getApplicationContext(), status -> main.post(() -> onTtsInit(status)));
    }

    private void onTtsInit(int status) {
        if (!alive || tts == null) return;
        if (status != TextToSpeech.SUCCESS) {
            voiceMissing = true;
            setStatus("Synthèse vocale indisponible : vérifiez la voix puis arrêtez et relancez la visite.");
            return;
        }
        int res = tts.setLanguage(Locale.FRANCE);
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            voiceMissing = true;
            setStatus("Voix française manquante : installez-la puis arrêtez et relancez la visite.");
            return; // on ne lit pas en anglais par erreur
        }
        tts.setSpeechRate(0.95f);
        tts.setAudioAttributes(speechAttributes);
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { }
            @Override public void onDone(String id) { main.post(() -> speechFinished(id)); }
            @Override public void onError(String id) { main.post(() -> speechFinished(id)); }
            @Override public void onError(String id, int code) { main.post(() -> speechFinished(id)); }
            @Override public void onStop(String id, boolean interrupted) { main.post(() -> speechFinished(id)); }
        });
        ttsReady = true;

        if (audioManager.getMode() == AudioManager.MODE_NORMAL &&
                audioManager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            speakNow(simulating
                    ? "Simulation lancée. Je vais raconter les lieux du trajet Paris Lille."
                    : "C'est parti. Je vous raconterai les lieux que nous croiserons en chemin.",
                    "bienvenue");
        } else {
            tryNarrate(lastLocation);
        }
    }

    /** Le focus audio doit déjà être obtenu. */
    private void speakNow(String text, String id) {
        if (tts == null) {
            abandonFocus();
            return;
        }
        currentUtterance = id;
        main.removeCallbacks(speechTimeout);
        main.postDelayed(speechTimeout, 120000);
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS) {
            speechFinished(id);
        }
    }

    private void speechFinished(String id) {
        if (!alive || id == null || !id.equals(currentUtterance)) return; // rappel en double ou périmé
        currentUtterance = null;
        main.removeCallbacks(speechTimeout);
        lastSpeechEnd = SystemClock.elapsedRealtime();
        abandonFocus();
        if (lastLocation != null) setStatus("En route… à l'écoute du prochain lieu.");
        scheduleRecheck(GAP_BETWEEN_STORIES + 200);
    }

    /** Appel entrant, autre application qui prend le son… */
    private void onAudioFocusChange(int change) {
        if (!alive) return;
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            if (tts != null && currentUtterance != null) {
                String id = currentUtterance;
                tts.stop();
                speechFinished(id); // ne dépend pas d’un callback du moteur
            }
        }
    }

    private void abandonFocus() {
        if (audioManager != null && focusRequest != null) {
            audioManager.abandonAudioFocusRequest(focusRequest);
        }
    }

    // ------------------------------------------------------------------
    // Notification et communication avec l'écran
    // ------------------------------------------------------------------

    private void setStatus(String s) {
        lastStatus = voiceMissing ? "Voix française indisponible : installez-la puis arrêtez et relancez la visite." : s;
        if (running && alive && (Build.VERSION.SDK_INT < 33 ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.notify(NOTIF_ID, buildNotification(lastStatus));
        }
        broadcast();
    }

    private void broadcast() {
        sendBroadcast(new Intent(ACTION_UPDATE).setPackage(getPackageName()));
    }

    private void createChannel() {
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Visite guidée",
                NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("Affiche la visite en cours");
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(ch);
    }

    private Notification buildNotification(String text) {
        Intent open = new Intent(this, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stopPi = PendingIntent.getService(this, 1,
                new Intent(this, TourService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        return new Notification.Builder(this, CHANNEL)
                .setContentTitle("Route Contée")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentIntent(openPi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder((Icon) null, "Arrêter", stopPi).build())
                .build();
    }

    // ------------------------------------------------------------------
    // Simulation Paris → Lille (positions fictives internes, le GPS du
    // téléphone n'est jamais remplacé)
    // ------------------------------------------------------------------

    static final class Simulator {
        static final double[][] ROUTE = SimulationRoute.A1_PARIS_LILLE;
        /** Vitesse annoncée au moteur : 130 km/h (l'anticipation se calcule là-dessus). */
        static final float REPORTED_SPEED = 130f / 3.6f;
        /** Déplacement réel par seconde : 130 km/h accéléré 3 fois. */
        static final double STEP = REPORTED_SPEED * 3;

        private final Consumer<Location> sink;
        private final Runnable onFinish;
        private Handler handler;
        private int seg = 0;
        private double pos = 0;
        private boolean stopped = false;

        Simulator(Consumer<Location> sink, Runnable onFinish) {
            this.sink = sink;
            this.onFinish = onFinish;
        }

        void start(Handler h) {
            handler = h;
            handler.post(tick);
        }

        void stop() {
            stopped = true;
            if (handler != null) handler.removeCallbacks(tick);
        }

        private final Runnable tick = new Runnable() {
            @Override
            public void run() {
                if (stopped) return;
                double remaining = STEP;
                while (true) {
                    if (seg >= ROUTE.length - 1) {
                        stopped = true;
                        onFinish.run();
                        return;
                    }
                    double len = segLength(seg);
                    if (pos + remaining <= len) {
                        pos += remaining;
                        break;
                    }
                    remaining -= (len - pos);
                    pos = 0;
                    seg++;
                }
                double[] a = ROUTE[seg];
                double[] b = ROUTE[seg + 1];
                double f = pos / segLength(seg);

                Location l = new Location("simulation");
                l.setLatitude(a[0] + (b[0] - a[0]) * f);
                l.setLongitude(a[1] + (b[1] - a[1]) * f);
                l.setSpeed(REPORTED_SPEED);
                l.setBearing((float) NarrationLogic.bearing(a[0], a[1], b[0], b[1]));
                l.setAccuracy(5);
                l.setTime(System.currentTimeMillis());
                sink.accept(l);
                handler.postDelayed(this, 1000);
            }
        };

        private static double segLength(int i) {
            return NarrationLogic.distance(ROUTE[i][0], ROUTE[i][1], ROUTE[i + 1][0], ROUTE[i + 1][1]);
        }
    }
}
