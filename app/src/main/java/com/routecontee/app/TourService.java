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
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import java.io.File;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import java.util.HashSet;
import java.util.Set;
import android.speech.tts.UtteranceProgressListener;


import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Cœur de l'application : suit la position (réelle ou simulée), cherche les lieux
 * intéressants devant la voiture sur Wikipédia et les raconte au bon moment.
 */
public class TourService extends Service implements LocationListener {

    public static final String ACTION_UPDATE = "com.routecontee.app.UPDATE";
    public static final String ACTION_STOP = "com.routecontee.app.STOP";
    public static final String ACTION_PAUSE = "com.routecontee.app.PAUSE";
    public static final String ACTION_RESUME = "com.routecontee.app.RESUME";
    public static final String ACTION_REPLAY = "com.routecontee.app.REPLAY";
    public static final String ACTION_SKIP = "com.routecontee.app.SKIP";
    public static final String EXTRA_SIMULATE = "simulate";
    /** Écouter un seul récit, choisi sur sa fiche. */
    public static final String ACTION_STORY = "com.routecontee.app.STORY";
    public static final String EXTRA_STORY = "story";

    private static final String CHANNEL = "visite";
    private static final int NOTIF_ID = 42;

    private long gapBetweenStories = 15_000;
    /** Sécurité si le moteur vocal ne répond plus ; les plus longs récits durent environ 80 s. */
    private static final long SPEECH_TIMEOUT = 240_000;
    private static final long FOCUS_RETRY_DELAY = 10_000;
    private static final double LOOKAHEAD = 4_000;
    private static final float REFETCH_DISTANCE = 2_000;
    private static final long NETWORK_RETRY_DELAY = 20_000;

    // État lu par l'écran (écrit uniquement sur le thread principal).
    public static volatile boolean running = false;
    public static volatile boolean simulating = false;
    /** Un seul récit écouté depuis sa fiche : pas d'écran de conduite. */
    public static volatile boolean single = false;
    public static volatile boolean paused = false;
    public static volatile boolean narrating = false;
    public static volatile boolean canReplay = false;
    public static volatile boolean voiceMissing = false;
    public static volatile boolean locationOff = false;
    public static volatile String lastStatus = "Prêt. Appuyez sur « Démarrer » avant de prendre la route.";

    /** Service en cours, lu et commandé par l'écran (même processus, thread principal). */
    @SuppressLint("StaticFieldLeak") // remis à null dans onDestroy
    private static TourService current;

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
    private SimulationPlaylist simulationPlaylist;

    private boolean qwenOnly;
    /** Simulation : voix enregistrées incluses dans l'application, sans synthèse sur le téléphone. */
    private boolean recordedVoices;
    /** Visite réelle : récits originaux déclenchés par la position, null si aucun n'est disponible. */
    private StoryTrail trail;
    private List<NarrationLogic.Poi> allStories=new ArrayList<>();
    private Map<Long,StoryCue> cues=new LinkedHashMap<>();
    /** Suite d'enregistrements d'un même récit : annonces puis texte. */
    private final java.util.ArrayDeque<String> pendingRecordings=new java.util.ArrayDeque<>();
    private String nowWhere="";
    /** Petite musique qui prévient qu'un récit commence. */
    static final String MUSIC="musique.ogg";
    /** Voix de synthèse à lancer quand la musique est finie. */
    private Runnable afterMusic;
    private boolean replaying;
    private Jokes jokes;
    private final java.util.Random random=new java.util.Random();
    /** Heure de la prochaine blague, 0 s'il n'y en a pas de prévue. */
    private long jokeAt;
    /** Visite réelle limitée aux récits du conteur : ni Wikipédia, ni voix de synthèse. */
    private boolean storiesOnly;
    private String qwenVoice;
    private QwenPlan qwenPlan;
    private QwenLiveClient qwenLive;
    private int generatingCharacters;
    private NarrationLogic.Poi generatingPoi;
    private long generatingSince;
    /** Récits du conteur enregistrés d'avance pour les départements traversés. */
    private final ExecutorService libraryLoader = Executors.newSingleThreadExecutor();
    private List<Library.Story> library=new ArrayList<>();
    private final Set<Long> libraryIds=new HashSet<>();
    private Location libraryAt;
    private boolean libraryBusy;
    private long libraryRetry;
    private Countdown.Next upNext;
    private long upNextAt=-1000;
    /** Raison du repos de Qwen, vide quand elle calcule. */
    private String qwenPause="";
    private int qwenErrors;
    private final QwenCooling cooling=new QwenCooling();
    private final java.util.ArrayDeque<File> pendingClips=new java.util.ArrayDeque<>();
    private boolean offlineOnly;
    private TripStore.Trip preparedTrip;
    private String voiceProblem = "Voix française indisponible : installez-la puis arrêtez et relancez la visite.";
    private final Set<Long> downloadedIds = new HashSet<>();
    private Location lastLocation;
    private Location lastQueryLocation;
    private long lastQueryFailure = -NETWORK_RETRY_DELAY;
    private boolean queryInFlight = false;
    private float speed = 0f;              // m/s
    private float heading = Float.NaN;     // degrés, 0 = nord
    private String currentUtterance = null;
    private File pendingQwen;
    private String pendingBody;
    private MediaPlayer qwenPlayer;
    private boolean playerReady;
    /** Son prêté quelques secondes à une autre application (Maps, appel) : reprise automatique. */
    private boolean focusHeld;
    /** Pause demandée par l'utilisateur : rien ne démarre avant « Reprendre ». */
    private boolean userPaused;
    private String spokenText = "";
    private int spokenAt;
    private String nowTitle = "";
    private NarrationLogic.Poi nowPoi;
    /** Position demandée pendant l'annonce, appliquée quand le récit est prêt. */
    private int seekWhenReady;
    private StoryTrail outbound;
    private Runnable replay;
    private int serial;
    private MediaSession session;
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
            if(qwenOnly)coolQwen();
            if (lastLocation != null && freshPosition()) {
                maybeFetch(lastLocation);
                maybePrepareQwen();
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
        return simulating ? lastLocation!=null : positionAt > 0 && SystemClock.elapsedRealtime() - positionAt < 20000 && !locationOff;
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
        current = this;
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
        speechAttributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build();
        focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(speechAttributes)
                .setOnAudioFocusChangeListener(this::onAudioFocusChange, main)
                // Une voix baissée sous une autre voix est incompréhensible : on se met en pause.
                .setWillPauseWhenDucked(true)
                .build();
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        long chosen = intent.getLongExtra(EXTRA_STORY, 0);
        if (running && ACTION_STORY.equals(intent.getAction())) { playChosen(chosen); return START_NOT_STICKY; }
        if (control(intent.getAction())) {
            if (!running) stopSelf();
            return START_NOT_STICKY;
        }
        if (PrepareService.running || QwenFiles.running(this)) {stopSelf();return START_NOT_STICKY;}
        if (running) return START_NOT_STICKY; // déjà en cours : on ignore le doublon
        boolean simulate = intent.getBooleanExtra(EXTRA_SIMULATE, false);
        List<NarrationLogic.Poi> stories=null;
        if(simulate) {
            try{stories=loadStories();}
            catch(Exception e){stopWithStatus("Récits de la simulation illisibles : réinstallez l’application.");return START_NOT_STICKY;}
            recordedVoices=hasRecordings(stories);
            allStories=stories;
        }
        if(!simulate) {
            try{
                List<NarrationLogic.Poi> loaded=loadStories();
                if(hasRecordings(loaded)) {
                    allStories=loaded;
                    trail=new StoryTrail(java.util.Arrays.asList(SimulationRoute.MORILLON_SAINTE_HERMINE),loaded);
                    for(NarrationLogic.Poi p:loaded)if(HistoryStore.isTold(this,SimulationStories.visitId(p.id)))trail.remove(p.id);
                }
            }catch(Exception e){trail=null;allStories=new ArrayList<>();} // la visite Wikipédia reste possible
            storiesOnly=trail!=null && !getSharedPreferences("tour-options",0).getBoolean("wikipedia",true);
        }
        qwenOnly=!recordedVoices && !storiesOnly && (QwenFiles.automatic(this) || (simulate && QwenFiles.enabled(this)));
        qwenVoice=QwenFiles.voice(this);
        if(qwenOnly && !QwenFiles.modelsReady(this)) {
            stopWithStatus("Téléchargez le modèle dans Voix Qwen avant de lancer le mode automatique.");return START_NOT_STICKY;
        }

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

        if(!simulate || (recordedVoices && chosen==0))jokes=loadJokes();
        gapBetweenStories = NarrationLogic.pauseMillis(getSharedPreferences("tour-options",0).getInt("pause",0));
        running = true;
        simulating = simulate;
        single = simulate && chosen != 0;
        voiceMissing = false;
        locationOff = false;
        openSession();

        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RouteContee:visite");
        wakeLock.setReferenceCounted(false);
        wakeLock.acquire(10 * 60 * 1000L); // renouvelé par le contrôle périodique
        main.post(watchdog);

        if (!storiesOnly && TripStore.enabled(this)) preparedTrip = TripStore.load(this);
        offlineOnly = preparedTrip != null && TripStore.offlineOnly(this);
        if (preparedTrip != null) {
            for (NarrationLogic.Poi place : preparedTrip.places) {
                downloadedIds.add(place.id);
                if (!HistoryStore.isTold(this, place.id) && !StoryTrail.covers(allStories, place)) candidates.put(place.id, place);
            }
        }
        if(qwenOnly) {
            qwenPlan=new QwenPlan(getSharedPreferences("qwen",0).getFloat("generation-rate-"+qwenVoice,0));
            connectQwen();
        } else if(!recordedVoices && !storiesOnly) initTts();

        if (simulate) {
            List<double[]> route=java.util.Arrays.asList(SimulationRoute.MORILLON_SAINTE_HERMINE);
            // Reprise après le dernier récit entendu ; tout recommence une fois la liste terminée.
            List<NarrationLogic.Poi> remaining=new ArrayList<>(stories);
            remaining.removeIf(p->chosen!=0?p.id!=chosen:HistoryStore.isTold(this,p.id));
            simulationPlaylist=SimulationPlaylist.ordered(remaining.isEmpty()?stories:remaining);
            candidates.clear();
            Location first=new Location("simulation");first.setLatitude(route.get(0)[0]);first.setLongitude(route.get(0)[1]);
            first.setAccuracy(5);first.setSpeed(0);first.setTime(System.currentTimeMillis());
            setStatus(single?"Lecture d’un récit.":"Simulation en lecture continue : Morillon → Sainte-Hermine. Chaque récit attend son tour.");
            onLocationChanged(first);
        } else {
            startLocationUpdates();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        alive = false;
        if (current == this) current = null;
        running = false;
        simulating = false;
        single = false;
        main.removeCallbacksAndMessages(null);
        stopLocationUpdates();
        if (tts != null) {
            tts.setOnUtteranceProgressListener(null);
            tts.stop();
            tts.shutdown();
            tts = null;
        }
        if(qwenLive!=null){qwenLive.close();qwenLive=null;}
        pendingClips.clear();
        pendingQwen = null; pendingBody = null;
        releaseQwenPlayer();
        currentUtterance = null; focusHeld = false; userPaused = false; replay = null;
        if (session != null) { session.release(); session = null; }
        stopForeground(STOP_FOREGROUND_REMOVE);
        abandonFocus();
        network.shutdownNow();
        libraryLoader.shutdownNow();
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
        if (lastLocation == null) setStatus(storiesOnly?"Position trouvée. Les récits du conteur se lanceront en chemin.":"Position trouvée. Recherche des lieux autour de vous…");
        lastLocation = new Location(loc);
        positionAt = now;
        if (trail != null) trail.moveTo(loc.getLatitude(), loc.getLongitude());

        loadLibrary(loc);
        maybeFetch(loc);
        maybePrepareQwen();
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
        if(simulating || storiesOnly)return;
        if (offlineOnly || queryInFlight) return;
        if (SystemClock.elapsedRealtime() - lastQueryFailure < NETWORK_RETRY_DELAY) return;
        if (!freshPosition() || Float.isNaN(heading)) return;
        if (lastQueryLocation != null && distanceSinceQuery < REFETCH_DISTANCE) return;

        final double[] point = Float.isNaN(heading)
                ? new double[]{loc.getLatitude(), loc.getLongitude()}
                : NarrationLogic.project(loc.getLatitude(), loc.getLongitude(), heading, LOOKAHEAD);
        final double[] advance=qwenOnly?NarrationLogic.project(loc.getLatitude(),loc.getLongitude(),heading,
                Math.min(20000,Math.max(LOOKAHEAD,QwenPlan.travelSpeed(speed,simulating)*qwenPlan.secondsAhead()))):point;
        final Location at = new Location(loc);
        queryInFlight = true;
        final double queriedDistance = distanceSinceQuery;
        if (currentUtterance == null && candidates.isEmpty()) setStatus("Recherche des lieux devant vous…");

        try {
            network.execute(() -> {
                List<NarrationLogic.Poi> found = null;
                try {
                    found = WikiClient.fetchAround(point[0], point[1]);
                    if(NarrationLogic.distance(point[0],point[1],advance[0],advance[1])>4000) {
                        try{found.addAll(WikiClient.fetchAround(advance[0],advance[1]));}catch(Exception extra){if(Thread.currentThread().isInterrupted())throw extra;}
                    }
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

    /** Listes puis voix des environs, les plus proches d'abord ; tout reste sur le téléphone. */
    private void loadLibrary(Location loc) {
        long now=SystemClock.elapsedRealtime();
        if(simulating || libraryBusy || now<libraryRetry || (libraryAt!=null && libraryAt.distanceTo(loc)<10_000))return;
        libraryBusy=true;
        final Location at=new Location(loc);
        libraryLoader.execute(()->{
            boolean complete=true;
            try {
                List<Library.Story> found=Library.around(this,at.getLatitude(),at.getLongitude());
                Library.nearestFirst(found,at.getLatitude(),at.getLongitude());
                main.post(()->setLibrary(found));
                int failures=0;
                for(Library.Story s:found) {
                    if(Thread.currentThread().isInterrupted())return;
                    try{Library.fetch(this,s);}
                    catch(java.io.IOException e){complete=false;if(++failures>=3)break;}
                }
            }catch(java.io.IOException e){complete=false;}
            final boolean done=complete;
            main.post(()->{
                libraryBusy=false;
                if(done)libraryAt=at;else libraryRetry=SystemClock.elapsedRealtime()+60_000; // zone blanche : on réessaie
            });
        });
    }
    private void setLibrary(List<Library.Story> found) {
        if(!alive)return;
        library=found;
        libraryIds.clear();
        for(Library.Story s:found)libraryIds.add(s.poi.id);
        candidates.keySet().removeAll(libraryIds); // le conteur remplace la lecture de l'article
        tryNarrate(lastLocation);
    }
    /** Récits téléchargés et pas encore entendus. */
    private List<NarrationLogic.Poi> libraryReady() {
        List<NarrationLogic.Poi> out=new ArrayList<>();
        for(Library.Story s:library)
            if(!HistoryStore.isTold(this,s.poi.id) && Library.ready(this,s) && !StoryTrail.covers(allStories,s.poi))out.add(s.poi);
        return out;
    }
    private void tellLibrary(NarrationLogic.Choice choice) {
        NarrationLogic.Poi p=choice.poi;
        if(!obtainFocus())return;
        if(!HistoryStore.markTold(this,p.id,p.title)) {
            abandonFocus();setStatus("Impossible d’enregistrer l’historique : récit annulé.");return;
        }
        String file=null;
        for(Library.Story s:library)if(s.poi.id==p.id)file=Library.audio(this,s).getPath();
        final String voice=file;
        final List<String> where=Library.position(choice,!Float.isNaN(heading));
        narrate(p,()->{
            String id=newUtterance("livre-"+p.id);
            if(music())pendingRecordings.add(MUSIC);
            if(!replaying)for(String line:where){nowWhere=line;pendingRecordings.add(SimulationStories.recording(line));}
            pendingRecordings.add(voice);
            startRecording(id,pendingRecordings.removeFirst());
        });
    }

    private void finishSimulation() {
        if(currentUtterance==null)stopWithStatus(single?"Récit terminé.":"Simulation terminée : vous avez entendu tous les récits. Relancez-la pour recommencer.");
    }
    private List<NarrationLogic.Poi> loadStories() throws java.io.IOException {
        try(java.io.InputStream in=getAssets().open(SimulationStories.ASSET)) {
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
            byte[] buffer=new byte[8192];int n;
            while((n=in.read(buffer))>0)out.write(buffer,0,n);
            String source=new String(out.toByteArray(),java.nio.charset.StandardCharsets.UTF_8);
            cues=SimulationStories.cues(source);
            return SimulationStories.parse(source);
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
        candidates.values().removeIf(p -> !downloadedIds.contains(p.id) && NarrationLogic.distance(at.getLatitude(), at.getLongitude(), p.lat, p.lon) > (qwenOnly?40000:16000));
        for (NarrationLogic.Poi p : found) {
            if (!HistoryStore.isTold(this, p.id) && !libraryIds.contains(p.id) && !StoryTrail.covers(allStories, p)) candidates.putIfAbsent(p.id, p);
        }
        if (currentUtterance == null) {
            setStatus(candidates.isEmpty()
                    ? "En route… rien de notable juste devant pour l'instant."
                    : "En route… " + (candidates.size() == 1 ? "un lieu repéré" : candidates.size() + " lieux repérés") + " devant vous.");
        }
        maybePrepareQwen();
        tryNarrate(lastLocation);
    }

    // ------------------------------------------------------------------
    // Choix et lecture du récit
    // ------------------------------------------------------------------

    private void tryNarrate(Location loc) {
        if (!alive || !running || loc == null || !freshPosition() || currentUtterance != null || userPaused) return;
        // Les récits enregistrés n'ont besoin d'aucun moteur vocal.
        if (trail == null && !qwenOnly && !recordedVoices && !ttsReady) return;
        if (tellJoke()) return;
        long sinceLast = SystemClock.elapsedRealtime() - lastSpeechEnd;
        if (!simulating && sinceLast < gapBetweenStories) {
            scheduleRecheck(gapBetweenStories - sinceLast + 200);
            return;
        }

        if(trail!=null) {
            NarrationLogic.Poi story=trail.next(heading,speed);
            if(story!=null){tellStory(story);return;}
            NarrationLogic.Choice recorded=library.isEmpty()?null:NarrationLogic.choose(libraryReady(),loc.getLatitude(),loc.getLongitude(),heading,speed);
            if(recorded!=null){tellLibrary(recorded);return;}
            if(storiesOnly || (!qwenOnly && !ttsReady))return;
        }

        // Les lieux remis à zéro ou déjà racontés ailleurs sont réévalués ici.
        candidates.values().removeIf(p -> HistoryStore.isTold(this, p.id));
        NarrationLogic.Choice choice;
        if(simulating) {
            if(simulationPlaylist==null)return;
            NarrationLogic.Poi next=simulationPlaylist.peek();
            if(next==null){finishSimulation();return;}
            if(qwenOnly && !QwenFiles.ready(QwenFiles.story(this,next,qwenVoice))){maybePrepareQwen();return;}
            choice=new NarrationLogic.Choice(next,0,0);
        }else {
            java.util.Collection<NarrationLogic.Poi> eligible=preparedTrip==null?candidates.values():new ArrayList<>(candidates.values());
            if(qwenOnly) {
                List<NarrationLogic.Poi> ready=new ArrayList<>();
                for(NarrationLogic.Poi p:qwenPlan.upcoming(eligible,loc.getLatitude(),loc.getLongitude(),heading,speed,simulating)) {
                    if(!QwenFiles.ready(QwenFiles.story(this,p,qwenVoice)))continue;
                    double d=NarrationLogic.distance(loc.getLatitude(),loc.getLongitude(),p.lat,p.lon);
                    double rel=Float.isNaN(heading)?0:NarrationLogic.angleDiff(NarrationLogic.bearing(loc.getLatitude(),loc.getLongitude(),p.lat,p.lon),heading);
                    boolean complete=true;
                    for(String part:QwenPlan.introParts(new NarrationLogic.Choice(p,d,rel),!Float.isNaN(heading)))if(!QwenFiles.ready(QwenFiles.fragment(this,part,qwenVoice)))complete=false;
                    if(complete)ready.add(p);
                }
                eligible=ready;
            }
            choice = NarrationLogic.choose(eligible,
                    loc.getLatitude(), loc.getLongitude(), heading, speed);
        }
        if (choice == null) return;

        if (!obtainFocus()) return;

        NarrationLogic.Poi p = choice.poi;
        if(simulating)simulationPlaylist.advance();
        else candidates.remove(p.id);
        if (!HistoryStore.markTold(this, p.id, p.title)) {
            abandonFocus();
            setStatus("Impossible d’enregistrer l’historique : récit annulé.");
            return;
        }
        if(recordedVoices) {
            narrate(p,()->startStory(newUtterance("poi-"+p.id),p,single?placeOnly(p):outbound().announceOutbound(p,cues.get(p.id))));return;
        }
        if(qwenOnly) {
            List<File> clips=new ArrayList<>();
            if(!simulating)for(String part:QwenPlan.introParts(choice,!Float.isNaN(heading)))clips.add(QwenFiles.fragment(this,part,qwenVoice));
            clips.add(QwenFiles.story(this,p,qwenVoice));
            narrate(p,()->{
                String id=newUtterance("poi-"+p.id);
                pendingClips.addAll(clips);pendingQwen=pendingClips.removeFirst();
                withMusic(id,()->{
                    main.removeCallbacks(speechTimeout);main.postDelayed(speechTimeout,SPEECH_TIMEOUT);
                    startQwenAudio(id);
                });
            });
            return;
        }
        String intro = simulating?p.title+".":NarrationLogic.intro(choice, !Float.isNaN(heading));
        File preparedAudio = QwenFiles.story(this, p, QwenFiles.voice(this));
        boolean useQwen = QwenFiles.enabled(this) && QwenFiles.ready(preparedAudio);
        String text = intro + (useQwen ? "" : " " + p.text);
        narrate(p, () -> {
            String id = newUtterance("poi-" + p.id);
            pendingQwen = useQwen ? preparedAudio : null;
            pendingBody = useQwen ? p.text : null;
            withMusic(id, () -> speakNow(text, id));
        });
    }
    /** Pas de musique quand on a soi-même demandé le récit : il part tout de suite. */
    private boolean music() {
        return !replaying && !single && getSharedPreferences("tour-options",0).getBoolean("musique",true);
    }
    private void withMusic(String id,Runnable voice) {
        if(!music()){voice.run();return;}
        afterMusic=voice;
        startRecording(id,MUSIC);
    }

    /** Pas de récit pendant un appel ou si un autre son prioritaire joue. */
    private boolean obtainFocus() {
        if (audioManager.getMode() == AudioManager.MODE_NORMAL &&
                audioManager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return true;
        setStatus("Son occupé (appel ?) : récit reporté de quelques secondes.");
        scheduleRecheck(FOCUS_RETRY_DELAY);
        return false;
    }
    /** Récit du conteur pendant une vraie visite. */
    private void tellStory(NarrationLogic.Poi p) {
        if(!obtainFocus())return;
        if(!HistoryStore.markTold(this,SimulationStories.visitId(p.id),p.title)) {
            abandonFocus();setStatus("Impossible d’enregistrer l’historique : récit annulé.");return;
        }
        trail.remove(p.id);
        // Recalculé à chaque écoute : au moment de « Réécouter », le lieu peut être derrière.
        narrate(p,()->startStory(newUtterance("recit-"+p.id),p,trail.announce(p,cues.get(p.id),heading)));
    }

    private Jokes loadJokes() {
        try {
            Jokes loaded=Jokes.parse(StoryBook.read(this,Jokes.ASSET))
                    .recorded(new HashSet<>(java.util.Arrays.asList(getAssets().list(SimulationStories.RECORDINGS))));
            return loaded.all.isEmpty() || loaded.intros.isEmpty()?null:loaded;
        }catch(java.io.IOException e){return null;} // la visite reste complète sans elles
    }
    /** Glisse la blague prévue si le moment est bon. Renvoie vrai si elle a été lancée. */
    private boolean tellJoke() {
        if(jokes==null || jokeAt==0 || SystemClock.elapsedRealtime()<jokeAt)return false;
        android.content.SharedPreferences options=getSharedPreferences("tour-options",0);
        NarrationLogic.Poi next=simulating?nextStory():trail==null?null:trail.upcoming();
        // En vraie visite, un récit qui approche passe avant ; en simulation, pas de blague après le dernier.
        boolean busy=simulating?next==null:next!=null && trail.ahead(next)<Jokes.CLEAR_ROAD;
        if(!options.getBoolean("blagues",true) || busy || !obtainFocus()){jokeAt=0;return false;}
        jokeAt=0;
        Set<String> told=new HashSet<>(options.getStringSet("blagues-dites",new HashSet<>()));
        String joke=jokes.pick(told,random),intro=jokes.intros.get(random.nextInt(jokes.intros.size()));
        options.edit().putStringSet("blagues-dites",told).apply();
        NarrationLogic.Poi p=new NarrationLogic.Poi(Jokes.ID,"Petite blague",0,0,joke,0);
        narrate(p,()->startStory(newUtterance("blague"),p,java.util.Collections.singletonList(intro)));
        return true;
    }

    /** Sans « à droite » ni « à gauche » : le récit est écouté hors de son lieu. */
    private List<String> placeOnly(NarrationLogic.Poi p) { return java.util.Collections.singletonList(cues.get(p.id).place); }

    /** Récit choisi sur sa fiche pendant une visite : il passe avant les autres. */
    private void playChosen(long id) {
        for(NarrationLogic.Poi p:allStories)if(p.id==id) {
            if((simulating && !recordedVoices) || !obtainFocus())return;
            HistoryStore.markTold(this,simulating?id:SimulationStories.visitId(id),p.title);
            silence();
            userPaused=false;
            main.removeCallbacks(recheck);
            if(trail!=null)trail.remove(id);
            if(simulationPlaylist!=null)simulationPlaylist.remove(id);
            narrate(p,()->startStory(newUtterance("choix-"+id),p,placeOnly(p)));
            return;
        }
    }

    // ------------------------------------------------------------------
    // Ce que l'écran affiche
    // ------------------------------------------------------------------

    /** Lieu raconté en ce moment, ou null. */
    static NarrationLogic.Poi story() {
        TourService t=current;
        return t==null || t.currentUtterance==null || t.currentUtterance.startsWith("bienvenue")?null:t.nowPoi;
    }
    /** Où regarder pour le lieu raconté, ou null. */
    static StoryCue.Where where() {
        NarrationLogic.Poi p=story();
        if(p==null)return null;
        if(p.id==Jokes.ID)return new StoryCue.Where("Entre deux récits",0);
        TourService t=current;
        StoryCue cue=t.cues.get(p.id);
        StoryCue.Mode mode=cue==null?StoryCue.Mode.COTE:cue.mode;
        if(t.simulating)return StoryCue.where(mode,t.outbound().onRight(p,1),0);
        if(cue!=null && t.trail!=null)return t.trail.where(p,mode,t.heading);
        return t.lastLocation==null?null:StoryTrail.around(p,mode,t.lastLocation.getLatitude(),t.lastLocation.getLongitude(),t.heading);
    }
    /** Prochain récit du conteur, ou null s'il n'est pas prévisible. */
    static NarrationLogic.Poi nextStory() {
        TourService t=current;
        if(t==null)return null;
        if(t.simulating)return t.simulationPlaylist==null?null:t.simulationPlaylist.peek();
        Countdown.Next up=t.upNext();
        return up!=null?up.poi:t.trail==null?null:t.trail.upcoming();
    }
    /** Prochain récit et attente estimée, ou null si rien n'est encore prévisible. */
    static Countdown.Next countdown() {
        TourService t=current;
        return t==null || t.simulating || t.userPaused?null:t.upNext();
    }
    /** Le plus proche des récits prêts ou en préparation ; recalculé au plus une fois par seconde. */
    private Countdown.Next upNext() {
        long now=SystemClock.elapsedRealtime();
        if(now-upNextAt<1000)return upNext;
        upNextAt=now;upNext=null;
        if(lastLocation==null)return null;
        double lat=lastLocation.getLatitude(),lon=lastLocation.getLongitude();
        double v=freshPosition()?speed:0; // plus de position : à l'arrêt ou dans un tunnel
        double gap=lastSpeechEnd==0?0:Math.max(0,gapBetweenStories-(now-lastSpeechEnd))/1000.0;
        NarrationLogic.Poi story=trail==null?null:trail.upcoming();
        if(story!=null)upNext=new Countdown.Next(story,Math.max(gap,trail.secondsTo(story,v)),false);
        List<NarrationLogic.Poi> recorded=library.isEmpty()?new ArrayList<>():libraryReady(),ready=new ArrayList<>();
        for(NarrationLogic.Poi p:recorded) {
            double road=NarrationLogic.secondsTo(p,lat,lon,heading,v);
            if(!Double.isInfinite(road))upNext=Countdown.Next.sooner(upNext,new Countdown.Next(p,Math.max(gap,road),false));
        }
        boolean storyFirst=story!=null && trail.next(heading,v)!=null;
        NarrationLogic.Choice book=storyFirst?null:NarrationLogic.choose(recorded,lat,lon,heading,v);
        if(book!=null)return upNext=new Countdown.Next(book.poi,gap,false); // déjà à portée : c'est lui le prochain
        if(storiesOnly || (!qwenOnly && !ttsReady))return upNext;
        boolean busy=generatingPoi!=null && generatingCharacters>0 && qwenLive!=null && !qwenLive.idle();
        for(NarrationLogic.Poi p:candidates.values()) {
            if(HistoryStore.isTold(this,p.id))continue;
            double road=NarrationLogic.secondsTo(p,lat,lon,heading,v),work=0;
            if(Double.isInfinite(road))continue;
            boolean preparing=false;
            if(qwenOnly && !QwenFiles.ready(QwenFiles.story(this,p,qwenVoice))) {
                if(!busy || p.id!=generatingPoi.id)continue; // rien n'est encore prévu pour ce lieu
                preparing=true;
                // Premier calcul : rythme encore inconnu, donc pas de promesse.
                work=qwenPlan.rate()<=0?Double.NaN:Math.max(5,(generatingCharacters*qwenPlan.rate()-(now-generatingSince))/1000);
            }
            if(!preparing)ready.add(p);
            upNext=Countdown.Next.sooner(upNext,new Countdown.Next(p,Math.max(gap,Math.max(road,work)),preparing));
        }
        // Plusieurs lieux déjà à portée : même règle que pour la lecture, afin d'annoncer le bon.
        if(upNext!=null && upNext.seconds<=gap && !storyFirst) {
            NarrationLogic.Choice choice=NarrationLogic.choose(ready,lat,lon,heading,v);
            if(choice!=null)upNext=new Countdown.Next(choice.poi,gap,false);
        }
        return upNext;
    }
    /** Mètres avant ce lieu, NaN si inconnus. */
    static double metersTo(NarrationLogic.Poi p) {
        TourService t=current;
        return t==null || t.trail==null?Double.NaN:t.trail.ahead(p);
    }
    /** {latitude, longitude} de la voiture pendant une vraie visite, ou null. */
    static double[] car() {
        TourService t=current;
        return t==null || t.simulating || t.lastLocation==null?null:new double[]{t.lastLocation.getLatitude(),t.lastLocation.getLongitude()};
    }
    /** Avancement du récit en millisecondes ; 0 pendant l'annonce. */
    static int position() {
        TourService t=current;
        if(t==null)return 0;
        return t.inStory()?t.qwenPlayer.getCurrentPosition():t.seekWhenReady;
    }
    /** Durée du récit en millisecondes ; 0 si elle est inconnue (voix du téléphone, annonce). */
    static int duration() {
        TourService t=current;
        return t!=null && t.inStory()?t.qwenPlayer.getDuration():0;
    }
    static void seek(int ms) {
        TourService t=current;
        if(t==null || t.currentUtterance==null || t.qwenPlayer==null)return;
        if(t.inStory())t.qwenPlayer.seekTo(Math.min(ms,Math.max(0,t.qwenPlayer.getDuration()-1000)));
        else if(!t.pendingRecordings.isEmpty()) { // pendant l'annonce : on passe directement au récit
            String body=t.pendingRecordings.getLast();
            t.pendingRecordings.clear();
            t.seekWhenReady=ms;
            t.startRecording(t.currentUtterance,body);
        }
    }
    private boolean inStory() { return qwenPlayer!=null && playerReady && afterMusic==null && pendingRecordings.isEmpty() && pendingClips.isEmpty(); }
    private StoryTrail outbound() {
        if(outbound==null)outbound=new StoryTrail(java.util.Arrays.asList(SimulationRoute.MORILLON_SAINTE_HERMINE),new ArrayList<>());
        return outbound;
    }

    // ------------------------------------------------------------------
    // Pause, reprise, réécoute
    // ------------------------------------------------------------------

    /** Lance un récit et le garde en mémoire pour « Réécouter ». Le focus audio doit déjà être obtenu. */
    private void narrate(NarrationLogic.Poi p,Runnable start) {
        nowPoi=p;nowTitle=p.title;replay=start;focusHeld=false;
        start.run();
        if(currentUtterance!=null)setStatus(nowPlaying());
    }
    /** Identifiant neuf à chaque lecture : un rappel tardif de la précédente est ignoré. */
    private String newUtterance(String base) {
        pendingRecordings.clear();nowWhere="";seekWhenReady=0;afterMusic=null;
        pendingClips.clear();pendingQwen=null;pendingBody=null;
        currentUtterance=base+"#"+(++serial);
        return currentUtterance;
    }
    private boolean held() { return focusHeld || userPaused; }

    private void holdAudio() {
        main.removeCallbacks(speechTimeout);
        if(qwenPlayer!=null) {
            if(playerReady && qwenPlayer.isPlaying())qwenPlayer.pause();
        } else if(tts!=null && currentUtterance!=null) {
            currentUtterance+="~"; // l'arrêt du moteur ne doit pas passer pour une fin de récit
            tts.stop();
        }
    }
    private void continueAudio() {
        if(currentUtterance==null || held())return;
        main.removeCallbacks(speechTimeout);main.postDelayed(speechTimeout,SPEECH_TIMEOUT);
        if(qwenPlayer!=null) {
            if(playerReady){qwenPlayer.seekTo(NarrationLogic.rewind(qwenPlayer.getCurrentPosition()));qwenPlayer.start();}
        } else if(tts!=null)speakNow(NarrationLogic.resumeText(spokenText,spokenAt),currentUtterance);
        setStatus(nowPlaying());
    }
    /** Le repère reste affiché : le passager peut le relire. */
    private String nowPlaying() { return "🔊 "+nowTitle+(nowWhere.isEmpty()?"":"\n👉 "+nowWhere); }

    /** Commandes de l'écran, de la notification et du volant. Renvoie faux si ce n'en est pas une. */
    private boolean control(String action) {
        if(action==null)return false;
        switch(action) {
            case ACTION_PAUSE: if(running)pauseTour();return true;
            case ACTION_RESUME: if(running)resumeTour();return true;
            case ACTION_REPLAY: if(running)replayLast();return true;
            case ACTION_SKIP: if(running)skipStory();return true;
            default:return false;
        }
    }
    private void pauseTour() {
        if(userPaused)return;
        boolean silent=held();
        userPaused=true;focusHeld=false;
        if(currentUtterance!=null && !silent)holdAudio();
        abandonFocus();
        setStatus("⏸ En pause. Appuyez sur « Reprendre » pour continuer.");
    }
    private void resumeTour() {
        if(!held())return;
        if(currentUtterance==null){userPaused=false;setStatus("En route… à l'écoute du prochain lieu.");tryNarrate(lastLocation);return;}
        if(!obtainFocus())return;
        userPaused=false;focusHeld=false;continueAudio();
    }
    private void replayLast() {
        if(replay==null || !obtainFocus())return;
        silence();
        userPaused=false;
        main.removeCallbacks(recheck);
        replaying=true;
        narrate(nowPoi,replay);
        replaying=false;
    }
    private void skipStory() {
        if(currentUtterance==null)return;
        userPaused=false;
        String id=currentUtterance;
        if(tts!=null)tts.stop();
        speechFinished(id,false);
    }
    private void silence() {
        main.removeCallbacks(speechTimeout);
        currentUtterance=null;
        if(tts!=null)tts.stop();
        releaseQwenPlayer();
    }

    private void openSession() {
        session=new MediaSession(this,"RouteContee");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { resumeTour(); }
            @Override public void onPause() { pauseTour(); }
            @Override public void onSkipToNext() { skipStory(); }
            @Override public void onSkipToPrevious() { replayLast(); }
        },main);
    }
    /** Active seulement quand un récit est en jeu : le reste du temps, le volant commande la musique. */
    private void updateSession() {
        if(session==null)return;
        boolean active=currentUtterance!=null || userPaused;
        session.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE,nowTitle.isEmpty()?"Route Contée":nowTitle)
                .putString(MediaMetadata.METADATA_KEY_ARTIST,"Route Contée").build());
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY|PlaybackState.ACTION_PAUSE|PlaybackState.ACTION_PLAY_PAUSE
                        |PlaybackState.ACTION_SKIP_TO_NEXT|PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                .setState(!active?PlaybackState.STATE_STOPPED:held()?PlaybackState.STATE_PAUSED:PlaybackState.STATE_PLAYING,
                        PlaybackState.PLAYBACK_POSITION_UNKNOWN,1f).build());
        if(session.isActive()!=active)session.setActive(active);
    }

    private void connectQwen() {
        generatingCharacters=0;
        qwenLive=new QwenLiveClient(this,qwenVoice,new QwenLiveClient.Listener(){
            public void connected(){if(alive)maybePrepareQwen();}
            public void completed(File file,long millis,String error){
                if(!alive)return;
                if(!error.isEmpty()){restQwen(error,QwenCooling.REST);return;}
                qwenErrors=0;
                if(generatingCharacters>0){qwenPlan.observe(generatingCharacters,millis);getSharedPreferences("qwen",0).edit().putFloat("generation-rate-"+qwenVoice,(float)qwenPlan.rate()).apply();}
                generatingCharacters=0;
                cooling.breathe(QwenCooling.status(TourService.this),SystemClock.elapsedRealtime());
                tryNarrate(lastLocation);maybePrepareQwen();
            }
            public void disconnected(){if(alive)restQwen("Le calcul Qwen s’est interrompu.",QwenCooling.REST);}
        });
        qwenLive.connect();
    }
    /** Trop chaud : le calcul s'arrête, les récits déjà prêts continuent, puis Qwen repart toute seule. */
    private void coolQwen() {
        long now=SystemClock.elapsedRealtime();
        int heat=QwenCooling.status(this);
        boolean before=cooling.resting(),rest=cooling.rest(heat,now);
        boolean said=!qwenPause.isEmpty();
        if(heat>=QwenCooling.SEVERE) {
            qwenPause="Le téléphone refroidit.";
            if(qwenLive!=null){qwenLive.close();qwenLive=null;generatingCharacters=0;}
        }
        if(!rest && qwenLive!=null && QwenFiles.memoryPressure(this)){restQwen("Mémoire du téléphone presque pleine.",QwenCooling.REST);return;}
        if(before && !rest){qwenPause="";if(qwenLive==null)connectQwen();}
        if(said==qwenPause.isEmpty() && currentUtterance==null)setStatus("À l’écoute du prochain lieu.");
    }
    /** Le délai s'allonge si les échecs se répètent, pour ne pas chauffer pour rien. */
    private void restQwen(String reason,long delay) {
        qwenErrors=Math.min(5,qwenErrors+1);
        qwenPause=reason;
        cooling.pause(SystemClock.elapsedRealtime(),delay*qwenErrors);
        if(qwenLive!=null){qwenLive.close();qwenLive=null;}
        generatingCharacters=0;
        if(currentUtterance==null)setStatus("À l’écoute du prochain lieu.");
    }
    private void maybePrepareQwen() {
        if(!alive || !running || !qwenOnly || qwenLive==null || !qwenLive.idle() || !freshPosition())return;
        if(cooling.resting())return;
        if(simulating) {
            NarrationLogic.Poi next=simulationPlaylist==null?null:simulationPlaylist.peek();
            if(next==null)return;
            File file=QwenFiles.story(this,next,qwenVoice);
            if(!QwenFiles.ready(file)) {
                generatingCharacters=next.text.length();
                if(currentUtterance==null)setStatus("Simulation : Qwen prépare "+next.title+". Lecture dès que l’audio est prêt.");
                qwenLive.generate(file,next.text);
            }
            return;
        }
        // Département déjà enregistré : aucun calcul, le téléphone reste froid.
        if(Library.covers(library,lastLocation.getLatitude(),lastLocation.getLongitude()))return;
        List<NarrationLogic.Poi> upcoming=qwenPlan.upcoming(candidates.values(),lastLocation.getLatitude(),lastLocation.getLongitude(),heading,speed,simulating);
        upcoming.removeIf(p->HistoryStore.isTold(this,p.id));
        if(upcoming.isEmpty())return;
        for(String text:QwenPlan.INTROS) {
            File file=QwenFiles.fragment(this,text,qwenVoice);
            if(!QwenFiles.ready(file)){generatingCharacters=0;if(currentUtterance==null)setStatus("Qwen : préparation des introductions…");qwenLive.generate(file,text);return;}
        }
        int stock=0;
        for(NarrationLogic.Poi p:upcoming) {
            File file=QwenFiles.story(this,p,qwenVoice);
            if(QwenFiles.ready(file)){if(++stock>=QwenPlan.STOCK)return;continue;}
            if(!qwenPlan.canPrepare(p,lastLocation.getLatitude(),lastLocation.getLongitude(),heading,speed,simulating))continue;
            generatingCharacters=p.text.length();generatingPoi=p;generatingSince=SystemClock.elapsedRealtime();
            if(currentUtterance==null)setStatus("Qwen prépare la voix : "+p.title);
            qwenLive.generate(file,p.text);return;
        }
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
        // Downloaded narratives can be voiced offline only with a locally installed voice.
        if (preparedTrip != null) {
            Voice local = null;
            Set<Voice> voices = tts.getVoices();
            if (voices != null) for (Voice v : voices) {
                if ("fr".equals(v.getLocale().getLanguage()) && !v.isNetworkConnectionRequired()
                        && (v.getFeatures() == null || !v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))
                        && (local == null || v.getLocale().equals(Locale.FRANCE))) local = v;
            }
            if (local != null && tts.setVoice(local) == TextToSpeech.SUCCESS) {
                // The selected offline voice also works when the online complement is enabled.
            } else if (offlineOnly) {
                voiceMissing = true;
                voiceProblem = "Installez une voix française hors ligne dans Android, puis arrêtez et relancez la visite.";
                setStatus(voiceProblem);
                return;
            }
        }
        tts.setSpeechRate(0.95f);
        tts.setAudioAttributes(speechAttributes);
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { }
            @Override public void onRangeStart(String id, int start, int end, int frame) {
                main.post(() -> { if (id.equals(currentUtterance)) spokenAt = start; });
            }
            @Override public void onDone(String id) { main.post(() -> speechFinished(id, true)); }
            @Override public void onError(String id) { main.post(() -> speechFinished(id)); }
            @Override public void onError(String id, int code) { main.post(() -> speechFinished(id)); }
            @Override public void onStop(String id, boolean interrupted) { main.post(() -> speechFinished(id)); }
        });
        ttsReady = true;
        if (currentUtterance != null) return; // un récit enregistré a déjà commencé

        if (audioManager.getMode() == AudioManager.MODE_NORMAL &&
                audioManager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            speakNow(simulating
                    ? "Simulation lancée. Je vais raconter les lieux du trajet Morillon Sainte-Hermine."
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
        spokenText = text;
        spokenAt = 0;
        main.removeCallbacks(speechTimeout);
        main.postDelayed(speechTimeout, SPEECH_TIMEOUT);
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS) {
            speechFinished(id);
        }
    }

    private void speechFinished(String id) { speechFinished(id, false); }

    private void releaseQwenPlayer() {
        if (qwenPlayer != null) { qwenPlayer.setOnCompletionListener(null); qwenPlayer.setOnErrorListener(null); qwenPlayer.release(); qwenPlayer = null; }
        playerReady = false;
    }
    private void startQwenAudio(String id) {
        File audio = pendingQwen;
        pendingQwen = null;
        releaseQwenPlayer();
        try {
            qwenPlayer = new MediaPlayer();
            qwenPlayer.setAudioAttributes(speechAttributes);
            qwenPlayer.setDataSource(audio.getAbsolutePath());
            qwenPlayer.setOnPreparedListener(player -> {
                if (!alive || !id.equals(currentUtterance)) return;
                playerReady = true;
                if (held()) return;
                main.removeCallbacks(speechTimeout); main.postDelayed(speechTimeout, SPEECH_TIMEOUT);
                player.start();
            });
            qwenPlayer.setOnCompletionListener(player -> speechFinished(id, true));
            qwenPlayer.setOnErrorListener((player, what, extra) -> { fallbackQwen(id); return true; });
            qwenPlayer.prepareAsync();
        } catch (Exception e) { fallbackQwen(id); }
    }
    private boolean hasRecordings(List<NarrationLogic.Poi> stories) {
        try {
            Set<String> files=new HashSet<>(java.util.Arrays.asList(getAssets().list(SimulationStories.RECORDINGS)));
            for(NarrationLogic.Poi p:stories)
                if(!files.contains(SimulationStories.recording(p.text)) || !files.contains(SimulationStories.recording(cues.get(p.id).place)))return false;
            for(String s:StoryCue.allPositions())if(!files.contains(SimulationStories.recording(s)))return false;
            return !stories.isEmpty();
        }catch(java.io.IOException e){return false;}
    }
    private void startStory(String id,NarrationLogic.Poi p,List<String> announce) {
        nowWhere=String.join(" ",announce);
        if(!id.startsWith("blague") && !id.startsWith("choix") && music())pendingRecordings.add(MUSIC);
        for(String s:announce)pendingRecordings.add(SimulationStories.recording(s));
        pendingRecordings.add(SimulationStories.recording(p.text));
        startRecording(id,pendingRecordings.removeFirst());
    }
    private void startRecording(String id,String file) {
        releaseQwenPlayer();
        main.removeCallbacks(speechTimeout);main.postDelayed(speechTimeout,SPEECH_TIMEOUT);
        try {
            qwenPlayer=new MediaPlayer();
            qwenPlayer.setAudioAttributes(speechAttributes);
            if(file.startsWith("/"))qwenPlayer.setDataSource(file); // bibliothèque téléchargée
            else try(android.content.res.AssetFileDescriptor audio=getAssets().openFd(SimulationStories.RECORDINGS+"/"+file)) {
                qwenPlayer.setDataSource(audio.getFileDescriptor(),audio.getStartOffset(),audio.getLength());
            }
            qwenPlayer.setOnPreparedListener(player->{if(alive && id.equals(currentUtterance)){
                playerReady=true;
                if(seekWhenReady>0){player.seekTo(seekWhenReady);seekWhenReady=0;}
                if(!held())player.start();
            }});
            qwenPlayer.setOnCompletionListener(player->speechFinished(id,true));
            qwenPlayer.setOnErrorListener((player,what,extra)->{recordingFailed(id);return true;});
            qwenPlayer.prepareAsync();
        }catch(Exception e){recordingFailed(id);}
    }
    /** La simulation s'arrête au lieu de sauter les récits en silence ; une vraie visite continue. */
    private void recordingFailed(String id) {
        if(!alive)return;
        if(afterMusic!=null){speechFinished(id,true);return;} // sans musique, mais avec le récit
        if(!simulating){speechFinished(id,false);setStatus("Un enregistrement est illisible : récit passé.");return;}
        stopWithStatus("Un enregistrement est illisible : réinstallez l’application.");
    }
    private void fallbackQwen(String id) {
        if (!alive || !id.equals(currentUtterance)) return;
        releaseQwenPlayer();
        if(qwenOnly){pendingClips.clear();pendingQwen=null;pendingBody=null;speechFinished(id,false);setStatus("Audio Qwen illisible : récit interrompu. Aucune voix Android en mode automatique.");return;}
        String body = pendingBody;
        pendingBody = null; pendingQwen = null;
        if (body != null) speakNow(body, id + "-android"); else speechFinished(id, false);
    }
    private void speechFinished(String id, boolean completed) {
        if (!alive || id == null || !id.equals(currentUtterance)) return; // rappel en double ou périmé
        if(completed && afterMusic!=null) {
            Runnable voice=afterMusic;
            afterMusic=null;
            releaseQwenPlayer();
            voice.run();
            return;
        }
        afterMusic=null;
        if(completed && !pendingRecordings.isEmpty()){startRecording(id,pendingRecordings.removeFirst());return;}
        pendingRecordings.clear();
        if(completed && !pendingClips.isEmpty()){pendingQwen=pendingClips.removeFirst();startQwenAudio(id);return;}
        if (completed && pendingQwen != null) { startQwenAudio(id); return; }
        pendingClips.clear();
        pendingQwen = null; pendingBody = null;
        releaseQwenPlayer();
        boolean welcome = id.startsWith("bienvenue"), joke = id.startsWith("blague");
        currentUtterance = null;
        focusHeld = false;
        main.removeCallbacks(speechTimeout);
        long now = SystemClock.elapsedRealtime();
        // Une blague ne rallonge pas la pause en cours : juste cinq secondes pour en rire.
        if (joke) lastSpeechEnd = Math.max(lastSpeechEnd, now - gapBetweenStories + 5_000);
        else lastSpeechEnd = welcome ? now - gapBetweenStories : now;
        long wait = welcome || joke || !completed ? -1 : Jokes.delay(simulating, gapBetweenStories, random);
        jokeAt = wait < 0 ? 0 : now + wait;
        abandonFocus();
        if (lastLocation != null) setStatus("En route… à l'écoute du prochain lieu.");
        scheduleRecheck(simulating || welcome ? 1500 : Math.max(0, gapBetweenStories - (now - lastSpeechEnd)) + 200);
    }

    /** Appel entrant, autre application qui prend le son… */
    private void onAudioFocusChange(int change) {
        if (!alive || currentUtterance == null) return;
        switch (change) {
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
                if (held()) return;
                focusHeld = true;
                holdAudio();
                setStatus("⏸ Pause pendant une annonce ou un appel : le récit reprendra tout seul.");
                break;
            case AudioManager.AUDIOFOCUS_GAIN:
                if (!focusHeld) return;
                focusHeld = false;
                continueAudio();
                break;
            case AudioManager.AUDIOFOCUS_LOSS: // musique ou vidéo lancée par l'utilisateur
                if (simulating) pauseTour();
                else skipStory(); // la visite continue ; « Réécouter » rejoue le récit coupé
                break;
            default:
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
        lastStatus = voiceMissing ? voiceProblem : (!qwenPause.isEmpty() && currentUtterance==null && !held()?qwenPause+" La voix Qwen reprendra toute seule. Les récits déjà prêts continuent.":s);
        if (running && alive && (Build.VERSION.SDK_INT < 33 ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.notify(NOTIF_ID, buildNotification(lastStatus));
        }
        broadcast();
    }

    private void broadcast() {
        paused = held();
        narrating = currentUtterance != null;
        canReplay = replay != null;
        updateSession();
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

        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
                .setContentTitle("Route Contée")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentIntent(openPi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(held() ? action("Reprendre", ACTION_RESUME, 2) : action("Pause", ACTION_PAUSE, 3));
        if (replay != null) builder.addAction(action("Réécouter", ACTION_REPLAY, 4));
        // Trois boutons au plus : « Passer » pendant un récit, « Arrêter » le reste du temps.
        if (currentUtterance != null && !held()) builder.addAction(action("Passer", ACTION_SKIP, 5));
        else builder.addAction(new Notification.Action.Builder((Icon) null, "Arrêter", stopPi).build());
        return builder.build();
    }
    private Notification.Action action(String label, String name, int code) {
        PendingIntent pi = PendingIntent.getService(this, code, new Intent(this, TourService.class).setAction(name),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Action.Builder((Icon) null, label, pi).build();
    }

}
