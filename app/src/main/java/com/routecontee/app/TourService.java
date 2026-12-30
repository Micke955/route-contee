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
 * Cœur de l'application : suit la position GPS réelle, cherche les lieux
 * intéressants devant la voiture sur Wikipédia et les raconte au bon moment.
 */
public class TourService extends Service implements LocationListener {

    public static final String ACTION_UPDATE = "com.routecontee.app.UPDATE";
    public static final String ACTION_STOP = "com.routecontee.app.STOP";
    public static final String ACTION_PAUSE = "com.routecontee.app.PAUSE";
    public static final String ACTION_RESUME = "com.routecontee.app.RESUME";
    public static final String ACTION_REPLAY = "com.routecontee.app.REPLAY";
    public static final String ACTION_SKIP = "com.routecontee.app.SKIP";
    public static final String ACTION_TELL = "com.routecontee.app.TELL";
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
    /** Le réseau et le cache Android servent seulement à amorcer la carte avant le premier GPS. */
    private Location mapHint;
    private boolean listeningMapHint;
    private final LocationListener mapHintListener=new LocationListener(){
        @Override public void onLocationChanged(Location location){
            if(alive&&running&&lastLocation==null)rememberMapHint(location);
        }
        @Override public void onStatusChanged(String provider,int status,Bundle extras){}
        @Override public void onProviderEnabled(String provider){}
        @Override public void onProviderDisabled(String provider){}
    };
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private AudioManager audioManager;
    private AudioFocusRequest focusRequest;
    private AudioAttributes speechAttributes;
    private PowerManager.WakeLock wakeLock;

    private boolean qwenOnly;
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
    private List<Library.Story> library=new ArrayList<>(),country=new ArrayList<>();
    private final Set<Long> libraryIds=new HashSet<>();
    private Location libraryAt;
    /** Dernière position, lue aussi par le téléchargement. */
    private volatile Location latest;
    /** Lieux dont la voix est prête : eux seuls portent un casque sur la carte. */
    private Set<Long> audible=new HashSet<>();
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
    private boolean lastQueryWithHeading;
    private final List<double[]> driven = new ArrayList<>();
    private final List<NarrationLogic.Poi> visited = new ArrayList<>();
    private long lastQueryFailure = -NETWORK_RETRY_DELAY;
    private boolean queryInFlight = false;
    private float speed = 0f;              // m/s
    private float heading = Float.NaN;     // degrés, 0 = nord
    private String currentUtterance = null;
    private File pendingQwen;
    private String pendingBody;
    private MediaPlayer qwenPlayer;
    private final MascotAudio mascotAudio = new MascotAudio();
    private long ttsStartedAt;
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
    private Runnable replay;
    private int serial;
    private MediaSession session;
    private long lastSpeechEnd = 0;
    private final long bornAt = SystemClock.elapsedRealtime();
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
            if (intent != null) Destination.clear(this);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (control(intent.getAction())) {
            if (!running) stopSelf();
            return START_NOT_STICKY;
        }
        if (PrepareService.running) {stopSelf();return START_NOT_STICKY;}
        if (running) return START_NOT_STICKY; // déjà en cours : on ignore le doublon
        // Qwen par défaut. Sans son modèle, ou pendant qu'il s'installe, le conteur enregistré suffit : jamais de voix Android imposée.
        boolean wikipedia=getSharedPreferences("tour-options",0).getBoolean("wikipedia",true),automatic=QwenFiles.automatic(this);
        boolean engine=automatic && QwenFiles.modelsReady(this) && !QwenFiles.running(this);
        qwenOnly = wikipedia && engine;
        storiesOnly = !wikipedia || (automatic && !engine);
        qwenVoice=QwenFiles.voice(this);

        boolean hasLocation = hasFine() || hasCoarse();
        if (!hasLocation) {
            lastStatus = "Autorisez la localisation pour lancer une vraie visite.";
            broadcast();
            stopSelf();
            return START_NOT_STICKY;
        }

        try {
            Notification n = buildNotification("Visite en cours");
            if (Build.VERSION.SDK_INT >= 29) {
                int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK | ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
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

        jokes=loadJokes();
        gapBetweenStories = NarrationLogic.pauseMillis(getSharedPreferences("tour-options",0).getInt("pause",0));
        running = true;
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
                if (!HistoryStore.isTold(this, place.id)) candidates.put(place.id, place);
            }
        }
        if(qwenOnly) {
            qwenPlan=new QwenPlan(getSharedPreferences("qwen",0).getFloat("generation-rate-"+qwenVoice,0));
            connectQwen();
        } else if(!storiesOnly) initTts();

        startLocationUpdates();
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        alive = false;
        if (current == this) current = null;
        running = false;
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
        mascotAudio.close();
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
        loadMapHint();
        try {
            if (hasFine()) {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER,
                        1000L, 0f, this, Looper.getMainLooper());
                listeningGps = true;
                // Un positionnement réseau moins précis aide à montrer la bonne région en intérieur.
                startMapHint();
                if (!locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                    locationOff = true;
                    setStatus("La localisation du téléphone est désactivée. Activez-la pour commencer.");
                } else {
                    setStatus("Recherche du signal GPS…");
                }
            } else if (hasCoarse()) {
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER,
                        5000L, 0f, this, Looper.getMainLooper());
                listeningGps = true;
                setStatus("Localisation approximative seulement : les annonces seront moins précises. "
                        + "Autorisez la position exacte pour un meilleur résultat.");
            }
        } catch (SecurityException | IllegalArgumentException e) {
            setStatus("Localisation indisponible sur ce téléphone.");
        }
    }

    private static long fixAge(Location location){
        return SystemClock.elapsedRealtime()-location.getElapsedRealtimeNanos()/1_000_000L;
    }
    private void rememberMapHint(Location location){
        if(location==null||!location.hasAccuracy())return;
        long age=fixAge(location);
        if(!AtlasLocation.usable(location.getLatitude(),location.getLongitude(),location.getAccuracy(),age))return;
        if(mapHint==null||AtlasLocation.better(age,location.getAccuracy(),fixAge(mapHint),mapHint.getAccuracy()))
            mapHint=new Location(location);
    }
    @SuppressLint("MissingPermission")
    private void loadMapHint(){
        if(locationManager==null||(!hasFine()&&!hasCoarse()))return;
        for(String provider:locationManager.getAllProviders()){
            try{rememberMapHint(locationManager.getLastKnownLocation(provider));}
            catch(SecurityException|IllegalArgumentException ignored){}
        }
    }
    @SuppressLint("MissingPermission")
    private void startMapHint(){
        if(locationManager==null||(!hasFine()&&!hasCoarse()))return;
        try{
            if(locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)){
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER,5000L,0f,mapHintListener,Looper.getMainLooper());
                listeningMapHint=true;
            }
        }catch(SecurityException|IllegalArgumentException ignored){}
    }
    private void stopMapHint(){
        if(locationManager!=null&&listeningMapHint){
            try{locationManager.removeUpdates(mapHintListener);}catch(Exception ignored){}
        }
        listeningMapHint=false;
    }

    private void stopLocationUpdates() {
        stopMapHint();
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
        if(lastLocation==null)rememberMapHint(loc); // une précision insuffisante peut néanmoins situer la carte
        if ((!loc.hasAccuracy() || loc.getAccuracy() > 250
                || now - loc.getElapsedRealtimeNanos() / 1000000L > 20000)) return;
        if (lastLocation != null) {
            float moved = lastLocation.distanceTo(loc);
            long dt = now - positionAt;
            if (moved > Math.max(500, dt / 1000.0 * 80)) return;
            distanceSinceQuery += moved;
            if (!loc.hasSpeed() && dt > 0) speed = moved / (dt / 1000f);
            if (moved > 15) heading = lastLocation.bearingTo(loc);
        }
        if (loc.hasSpeed()) speed = loc.getSpeed();
        if (loc.hasBearing() && speed > 3) heading = loc.getBearing();
        if (lastLocation == null) {
            stopMapHint();
            setStatus(storiesOnly?"Position trouvée. Les récits du conteur se lanceront en chemin.":"Position trouvée. Recherche des lieux autour de vous…");
        }
        lastLocation = new Location(loc);
        latest = lastLocation;
        locationOff = false;
        positionAt = now;
        upNextAt=-1000;
        // Seuls les points réellement reçus par le GPS figurent sur le tracé de la visite.
        if (driven.isEmpty() || NarrationLogic.distance(driven.get(driven.size()-1)[0], driven.get(driven.size()-1)[1],
                loc.getLatitude(),loc.getLongitude()) >= 25) {
            driven.add(new double[]{loc.getLatitude(),loc.getLongitude()});
            if (driven.size()>12000) driven.remove(0);
        }

        loadLibrary(loc);
        Destination.Goal goal = Destination.get(this);
        if (goal != null) { if (Destination.arrived(goal, loc)) Destination.clear(this); else Destination.refresh(this, loc); }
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
        if(storiesOnly)return;
        if (offlineOnly || queryInFlight) return;
        if (SystemClock.elapsedRealtime() - lastQueryFailure < NETWORK_RETRY_DELAY) return;
        if (!freshPosition()) return;
        final boolean withHeading = !Float.isNaN(heading);
        if (lastQueryLocation != null && distanceSinceQuery < REFETCH_DISTANCE
                && (lastQueryWithHeading || !withHeading)) return;

        final double[] point = Float.isNaN(heading)
                ? new double[]{loc.getLatitude(), loc.getLongitude()}
                : NarrationLogic.project(loc.getLatitude(), loc.getLongitude(), heading, LOOKAHEAD);
        final double[] advance=qwenOnly && withHeading?NarrationLogic.project(loc.getLatitude(),loc.getLongitude(),heading,
                Math.min(20000,Math.max(LOOKAHEAD,QwenPlan.travelSpeed(speed,false)*qwenPlan.secondsAhead()))):point;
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
                main.post(() -> onFetchResult(result, at, queriedDistance, withHeading));
            });
        } catch (Exception rejected) { // service en cours d'arrêt
            queryInFlight = false;
        }
    }

    /** Listes puis voix des environs, les plus proches d'abord ; tout reste sur le téléphone. */
    private void loadLibrary(Location loc) {
        long now=SystemClock.elapsedRealtime();
        if(libraryBusy || now<libraryRetry || (libraryAt!=null && libraryAt.distanceTo(loc)<Library.STEP))return;
        libraryBusy=true;
        final Location at=new Location(loc);
        final double toward=heading;
        libraryLoader.execute(()->{
            boolean complete=false;
            try {
                complete=Library.prepare(this,at.getLatitude(),at.getLongitude(),toward,
                        found->main.post(()->setLibrary(found)),()->{Location l=latest;return l!=null && l.distanceTo(at)>=Library.STEP;});
            }catch(java.io.IOException ignored){} // zone blanche : on réessaie
            final boolean done=complete;
            main.post(()->{
                libraryBusy=false;
                if(done)libraryAt=at;
                else if(latest!=null && latest.distanceTo(at)<Library.STEP)libraryRetry=SystemClock.elapsedRealtime()+20_000;
            });
        });
    }
    private void setLibrary(List<Library.Story> found) {
        if(!alive)return;
        library=new ArrayList<>();country=new ArrayList<>();
        for(Library.Story s:found)(Library.regional(s.poi.id)?country:library).add(s);
        upNextAt=-1000;
        libraryIds.clear();
        for(Library.Story s:found)libraryIds.add(s.poi.id);
        candidates.keySet().removeAll(libraryIds); // le conteur remplace la lecture de l'article
        tryNarrate(lastLocation);
    }
    /** Récits téléchargés et pas encore entendus. */
    private List<NarrationLogic.Poi> libraryReady() {
        List<NarrationLogic.Poi> out=new ArrayList<>();
        for(Library.Story s:library)
            if(!HistoryStore.isTold(this,s.poi.id) && Library.ready(this,s))out.add(s.poi);
        return out;
    }
    /** Histoire du pays où l'on roule, prête et pas encore entendue ; null s'il n'y en a plus. */
    private NarrationLogic.Poi countryReady() {
        if(country.isEmpty() || lastLocation==null)return null;
        String home=Library.REGION+Library.home(library,lastLocation.getLatitude(),lastLocation.getLongitude());
        for(Library.Story s:country)
            if(s.department.equals(home) && !HistoryStore.isTold(this,s.poi.id) && Library.ready(this,s))return s.poi;
        return null;
    }
    /** « Raconte-moi quelque chose » : tout de suite, sans attendre un lieu ni la fin du silence. */
    private void tellNow() {
        if(currentUtterance!=null)return;
        userPaused=false;
        if(lastLocation==null) {nothingToTell("J’attends votre position GPS.");return;}
        double lat=lastLocation.getLatitude(),lon=lastLocation.getLongitude();
        List<NarrationLogic.Poi> ready=libraryReady();
        NarrationLogic.Choice here=FreeVisit.choose(ready,lat,lon,heading,speed);
        if(here!=null){tellLibrary(here,false);return;}
        Destination.Goal goal=Destination.get(this);
        NarrationLogic.Choice near=Afar.nearest(ready,lat,lon,heading,speed,goal==null?null:goal.path);
        if(near!=null){tellLibrary(near,true);return;}
        NarrationLogic.Poi story=countryReady();
        if(story!=null){tellLibrary(new NarrationLogic.Choice(story,0,0),true);return;}
        nothingToTell("Je vous ai tout raconté par ici. La suite un peu plus loin !");
    }
    private void nothingToTell(String why) {
        setStatus(why);
        android.widget.Toast.makeText(this,why,android.widget.Toast.LENGTH_LONG).show();
    }
    private void tellLibrary(NarrationLogic.Choice choice,boolean afar) {
        NarrationLogic.Poi p=choice.poi;
        if(!obtainFocus())return;
        if(!HistoryStore.markTold(this,p.id,p.title)) {
            abandonFocus();setStatus("Impossible d’enregistrer l’historique : récit annulé.");return;
        }
        String file=null;
        for(List<Library.Story> l:java.util.Arrays.asList(library,country))
            for(Library.Story s:l)if(s.poi.id==p.id)file=Library.audio(this,s).getPath();
        final String voice=file;
        final List<String> where=Library.regional(p.id)?java.util.Collections.singletonList(StoryCue.REGION[random.nextInt(StoryCue.REGION.length)])
                :afar && Float.isNaN(heading)?java.util.Collections.emptyList():afar?java.util.Collections.singletonList(StoryCue.afar(choice.relativeBearing,choice.distance)):Library.position(choice,!Float.isNaN(heading));
        narrate(p,()->{
            String id=newUtterance("livre-"+p.id);
            if(music())pendingRecordings.add(MUSIC);
            if(!replaying)for(String line:where){nowWhere=line;pendingRecordings.add(SimulationStories.recording(line));}
            pendingRecordings.add(voice);
            startRecording(id,pendingRecordings.removeFirst());
        });
    }

    private void onFetchResult(List<NarrationLogic.Poi> found, Location at, double queriedDistance, boolean withHeading) {
        if (!alive) return;
        queryInFlight = false;
        if (found == null) {
            lastQueryFailure = SystemClock.elapsedRealtime();
            if (currentUtterance == null) {
                setStatus("Pas de réseau pour l'instant. Nouvelle tentative dans 20 secondes…");
            }
            return;
        }
        upNextAt=-1000;
        lastQueryLocation = at;
        lastQueryWithHeading = withHeading;
        distanceSinceQuery = Math.max(0, distanceSinceQuery - queriedDistance);
        candidates.values().removeIf(p -> !downloadedIds.contains(p.id) && NarrationLogic.distance(at.getLatitude(), at.getLongitude(), p.lat, p.lon) > (qwenOnly?40000:16000));
        for (NarrationLogic.Poi p : found) {
            if (!HistoryStore.isTold(this, p.id) && !libraryIds.contains(p.id)) candidates.putIfAbsent(p.id, p);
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
        if (tellJoke()) return;
        long sinceLast = SystemClock.elapsedRealtime() - lastSpeechEnd;
        if (sinceLast < gapBetweenStories) {
            scheduleRecheck(gapBetweenStories - sinceLast + 200);
            return;
        }
        // La bibliothèque nationale est prioritaire, même si aucune voix de synthèse n'est installée.
        NarrationLogic.Choice recorded=FreeVisit.choose(libraryReady(),loc.getLatitude(),loc.getLongitude(),heading,speed);
        if(recorded!=null){tellLibrary(recorded,false);return;}
        if(tellArticle(loc))return;
        // Rien à portée depuis cinq minutes : un lieu à l'écart de la route vaut mieux que le silence.
        long now=SystemClock.elapsedRealtime();
        List<NarrationLogic.Poi> ready=null;
        if(afarWait(now)<=0) {
            NarrationLogic.Choice afar=afar(ready=libraryReady());
            if(afar!=null){tellLibrary(afar,true);return;}
        }
        // Toujours rien : une histoire du pays, valable partout dans le département.
        if(quietWait(now,"pays")>0 || !Afar.calm(ready!=null?ready:libraryReady(),loc.getLatitude(),loc.getLongitude(),heading,speed))return;
        NarrationLogic.Poi story=countryReady();
        if(story!=null)tellLibrary(new NarrationLogic.Choice(story,0,0),true);
    }
    /** Millisecondes avant qu'un récit au loin soit permis. */
    private long afarWait(long now) { return quietWait(now,"loin"); }
    private long quietWait(long now,String option) {
        if(!getSharedPreferences("tour-options",0).getBoolean(option,true))return Long.MAX_VALUE;
        return Math.max(0,Math.max(lastSpeechEnd,bornAt)+Math.max(Afar.AFTER,gapBetweenStories)-now);
    }
    private NarrationLogic.Choice afar(List<NarrationLogic.Poi> recorded) {
        Destination.Goal goal=Destination.get(this);
        return Afar.choose(recorded,lastLocation.getLatitude(),lastLocation.getLongitude(),heading,speed,goal==null?null:goal.path);
    }
    /** Lieu Wikipédia à portée, avec la voix de synthèse. Vrai si son récit est lancé ou tenté. */
    private boolean tellArticle(Location loc) {
        if(storiesOnly || (!qwenOnly && !ttsReady))return false;

        candidates.values().removeIf(p -> HistoryStore.isTold(this,p.id));
        java.util.Collection<NarrationLogic.Poi> eligible=new ArrayList<>(candidates.values());
        if(qwenOnly) {
            List<NarrationLogic.Poi> ready=new ArrayList<>();
            for(NarrationLogic.Poi p:qwenPlan.upcoming(eligible,loc.getLatitude(),loc.getLongitude(),heading,speed,false)) {
                if(!QwenFiles.ready(QwenFiles.story(this,p,qwenVoice)))continue;
                double d=NarrationLogic.distance(loc.getLatitude(),loc.getLongitude(),p.lat,p.lon);
                double rel=Float.isNaN(heading)?0:NarrationLogic.angleDiff(NarrationLogic.bearing(loc.getLatitude(),loc.getLongitude(),p.lat,p.lon),heading);
                boolean complete=true;
                for(String part:QwenPlan.introParts(new NarrationLogic.Choice(p,d,rel),!Float.isNaN(heading)))
                    if(!QwenFiles.ready(QwenFiles.fragment(this,part,qwenVoice)))complete=false;
                if(complete)ready.add(p);
            }
            eligible=ready;
        }
        NarrationLogic.Choice choice=FreeVisit.choose(eligible,loc.getLatitude(),loc.getLongitude(),heading,speed);
        if (choice == null) return false;

        if (!obtainFocus()) return true;

        NarrationLogic.Poi p = choice.poi;
        candidates.remove(p.id);
        if (!HistoryStore.markTold(this, p.id, p.title)) {
            abandonFocus();
            setStatus("Impossible d’enregistrer l’historique : récit annulé.");
            return true;
        }
        if(qwenOnly) {
            List<File> clips=new ArrayList<>();
            for(String part:QwenPlan.introParts(choice,!Float.isNaN(heading)))clips.add(QwenFiles.fragment(this,part,qwenVoice));
            clips.add(QwenFiles.story(this,p,qwenVoice));
            narrate(p,()->{
                String id=newUtterance("poi-"+p.id);
                pendingClips.addAll(clips);pendingQwen=pendingClips.removeFirst();
                withMusic(id,()->{
                    main.removeCallbacks(speechTimeout);main.postDelayed(speechTimeout,SPEECH_TIMEOUT);
                    startQwenAudio(id);
                });
            });
            return true;
        }
        String intro = NarrationLogic.intro(choice, !Float.isNaN(heading));
        File preparedAudio = QwenFiles.story(this, p, QwenFiles.voice(this));
        boolean useQwen = QwenFiles.enabled(this) && QwenFiles.ready(preparedAudio);
        String text = intro + (useQwen ? "" : " " + p.text);
        narrate(p, () -> {
            String id = newUtterance("poi-" + p.id);
            pendingQwen = useQwen ? preparedAudio : null;
            pendingBody = useQwen ? p.text : null;
            withMusic(id, () -> speakNow(text, id));
        });
        return true;
    }
    /** Pas de musique quand on a soi-même demandé le récit : il part tout de suite. */
    private boolean music() {
        return !replaying && getSharedPreferences("tour-options",0).getBoolean("musique",true);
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
        Countdown.Next next=upNext();
        // Une blague ne doit pas faire passer un lieu prêt ou prochain.
        boolean busy=next!=null && NarrationLogic.distance(lastLocation.getLatitude(),lastLocation.getLongitude(),next.poi.lat,next.poi.lon)<Jokes.CLEAR_ROAD;
        if(!options.getBoolean("blagues",true) || busy || !obtainFocus()){jokeAt=0;return false;}
        jokeAt=0;
        Set<String> told=new HashSet<>(options.getStringSet("blagues-dites",new HashSet<>()));
        String joke=jokes.pick(told,random),intro=jokes.intros.get(random.nextInt(jokes.intros.size()));
        options.edit().putStringSet("blagues-dites",told).apply();
        NarrationLogic.Poi p=new NarrationLogic.Poi(Jokes.ID,"Petite blague",0,0,joke,0);
        narrate(p,()->startStory(newUtterance("blague"),p,java.util.Collections.singletonList(intro)));
        return true;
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
        if(Library.regional(p.id))return new StoryCue.Where("Une histoire du pays",0);
        TourService t=current;
        return t.freshPosition()?StoryCue.around(p,StoryCue.Mode.COTE,t.lastLocation.getLatitude(),t.lastLocation.getLongitude(),t.heading):null;
    }
    /** Prochain récit du conteur, ou null s'il n'est pas prévisible. */
    static NarrationLogic.Poi nextStory() {
        TourService t=current;
        if(t==null)return null;
        Countdown.Next up=t.upNext();
        return up!=null?up.poi:null;
    }
    /** Prochain récit et attente estimée, ou null si rien n'est encore prévisible. */
    static Countdown.Next countdown() {
        TourService t=current;
        return t==null || t.userPaused?null:t.upNext();
    }
    /** Le plus proche des récits prêts ou en préparation ; recalculé au plus une fois par seconde. */
    private Countdown.Next upNext() {
        if(!freshPosition())return null;
        long now=SystemClock.elapsedRealtime();
        if(now-upNextAt<1000)return upNext;
        upNextAt=now;upNext=null;
        if(lastLocation==null)return null;
        double lat=lastLocation.getLatitude(),lon=lastLocation.getLongitude();
        double v=freshPosition()?speed:0; // plus de position : à l'arrêt ou dans un tunnel
        double gap=lastSpeechEnd==0?0:Math.max(0,gapBetweenStories-(now-lastSpeechEnd))/1000.0;
        List<NarrationLogic.Poi> recorded=library.isEmpty()?new ArrayList<>():libraryReady(),ready=new ArrayList<>();
        for(NarrationLogic.Poi p:recorded) {
            upNext=Countdown.Next.sooner(upNext,Countdown.Next.nearby(p,lat,lon,heading,v,gap,false));
        }
        NarrationLogic.Choice book=FreeVisit.choose(recorded,lat,lon,heading,v);
        if(book!=null)return upNext=new Countdown.Next(book.poi,gap,false); // déjà à portée : c'est lui le prochain
        // Un récit au loin ne s'annonce que dans la dernière minute : d'ici là, un autre lieu peut mieux convenir.
        long afarWait=afarWait(now);
        if(afarWait<=60_000) {
            NarrationLogic.Choice afar=afar(recorded);
            if(afar!=null)upNext=Countdown.Next.sooner(upNext,new Countdown.Next(afar.poi,Math.max(gap,afarWait/1000.0),false));
        }
        if(storiesOnly || (!qwenOnly && !ttsReady))return upNext;
        boolean busy=generatingPoi!=null && generatingCharacters>0 && qwenLive!=null && !qwenLive.idle();
        for(NarrationLogic.Poi p:candidates.values()) {
            if(HistoryStore.isTold(this,p.id))continue;
            Countdown.Next nearby=Countdown.Next.nearby(p,lat,lon,heading,v,gap,false);
            if(nearby==null)continue;
            double work=0;
            boolean preparing=false;
            if(qwenOnly && !QwenFiles.ready(QwenFiles.story(this,p,qwenVoice))) {
                if(!busy || p.id!=generatingPoi.id)continue; // rien n'est encore prévu pour ce lieu
                preparing=true;
                // Premier calcul : rythme encore inconnu, donc pas de promesse.
                work=qwenPlan.rate()<=0?Double.NaN:Math.max(5,(generatingCharacters*qwenPlan.rate()-(now-generatingSince))/1000);
            }
            if(!preparing)ready.add(p);
            upNext=Countdown.Next.sooner(upNext,new Countdown.Next(p,Math.max(nearby.seconds,work),preparing));
        }
        // Plusieurs lieux déjà à portée : même règle que pour la lecture, afin d'annoncer le bon.
        if(upNext!=null && upNext.seconds<=gap) {
            NarrationLogic.Choice choice=FreeVisit.choose(ready,lat,lon,heading,v);
            if(choice!=null)upNext=new Countdown.Next(choice.poi,gap,false);
        }
        return upNext;
    }
    /** Position et tracé réels de la session en cours ; aucun point de démonstration. */
    /** Cap et lieux réellement connus autour du GPS, sans télécharger de nouveaux récits pour la carte. */
    static double mapHeading() {
        TourService t=current;
        return t==null||!t.freshPosition()?Double.NaN:t.heading;
    }
    /** Vitesse GPS en m/s, uniquement si la position est fraîche. */
    static double mapSpeed() {
        TourService t=current;
        return t==null||!t.freshPosition()||!Float.isFinite(t.speed)?Double.NaN:Math.max(0,t.speed);
    }
    /** Vrai si le récit de ce lieu peut partir tout de suite. */
    static boolean audible(long id) {
        TourService t=current;
        return t!=null && t.audible.contains(id);
    }
    static List<NarrationLogic.Poi> mapNearby() {
        TourService t=current;
        if(t==null||!t.freshPosition())return new ArrayList<>();
        double lat=t.lastLocation.getLatitude(),lon=t.lastLocation.getLongitude();
        Map<Long,NarrationLogic.Poi> nearby=new LinkedHashMap<>();
        Set<Long> audible=new HashSet<>();
        for(Library.Story story:t.library){
            NarrationLogic.Poi p=story.poi;
            if(NarrationLogic.distance(lat,lon,p.lat,p.lon)>10_000)continue;
            nearby.put(p.id,p);
            if(Library.ready(t,story))audible.add(p.id);
        }
        // Un lieu Wikipédia n'apparaît que lorsque sa voix existe : jamais de repère muet.
        if(!t.storiesOnly)for(NarrationLogic.Poi p:t.candidates.values()) {
            if(NarrationLogic.distance(lat,lon,p.lat,p.lon)>10_000)continue;
            if(t.qwenOnly?!QwenFiles.ready(QwenFiles.story(t,p,t.qwenVoice)):!t.ttsReady)continue;
            nearby.putIfAbsent(p.id,p);audible.add(p.id);
        }
        t.audible=audible;
        List<NarrationLogic.Poi> out=new ArrayList<>(nearby.values());
        out.sort(java.util.Comparator.comparingDouble(p->NarrationLogic.distance(lat,lon,p.lat,p.lon)));
        if(out.size()>12)return new ArrayList<>(out.subList(0,12));
        return out;
    }
    /** Carte de secours : dernier point réellement accepté ou estimation réseau/cache Android.
     * En aucun cas cette méthode ne remplace car() ni freshPosition() pour les récits. */
    static AtlasLocation mapFallback(){
        TourService t=current;
        if(t==null)return null;
        if(t.lastLocation!=null){
            Location l=t.lastLocation;
            return new AtlasLocation(l.getLatitude(),l.getLongitude(),l.hasAccuracy()?l.getAccuracy():0,false);
        }
        Location l=t.mapHint;
        if(l==null)return null;
        return AtlasLocation.cached(l.getLatitude(),l.getLongitude(),l.getAccuracy(),fixAge(l),!LocationManager.GPS_PROVIDER.equals(l.getProvider()));
    }
    static double[] car() {
        TourService t=current;
        return t==null || !t.freshPosition()?null:new double[]{t.lastLocation.getLatitude(),t.lastLocation.getLongitude()};
    }
    static List<double[]> driven() {
        return current==null?new ArrayList<>():new ArrayList<>(current.driven);
    }
    static List<NarrationLogic.Poi> visited() {
        return current==null?new ArrayList<>():new ArrayList<>(current.visited);
    }
    /** La mascotte suit la piste effectivement entendue, pas les temps d'attente ni la musique. */
    static int mascotMouth() {
        TourService t = current;
        if (t == null || !running || t.currentUtterance == null || t.held()) return -1;
        if (t.qwenPlayer != null) return t.mascotAudio.mouth(t.qwenPlayer, t.playerReady);
        if (t.ttsStartedAt > 0 && t.tts != null && t.tts.isSpeaking())
            return MascotMotion.fallback(SystemClock.elapsedRealtime() - t.ttsStartedAt);
        return -1;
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
    // ------------------------------------------------------------------
    // Pause, reprise, réécoute
    // ------------------------------------------------------------------

    /** Lance un récit et le garde en mémoire pour « Réécouter ». Le focus audio doit déjà être obtenu. */
    private void narrate(NarrationLogic.Poi p,Runnable start) {
        upNextAt=-1000;
        nowPoi=p;nowTitle=p.title;replay=start;focusHeld=false;
        if(p.id!=Jokes.ID && !Library.regional(p.id) && visited.stream().noneMatch(v->v.id==p.id))visited.add(p);
        start.run();
        if(currentUtterance!=null)setStatus(nowPlaying());
    }
    /** Identifiant neuf à chaque lecture : un rappel tardif de la précédente est ignoré. */
    private String newUtterance(String base) {
        pendingRecordings.clear();nowWhere="";seekWhenReady=0;afterMusic=null;
        pendingClips.clear();pendingQwen=null;pendingBody=null;
        ttsStartedAt=0;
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
            case ACTION_TELL: if(running)tellNow();return true;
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
    /** Secondes : en dessous, le conteur enregistré occupe déjà la route. */
    private static final double RECORDED_SOON=180;
    private void maybePrepareQwen() {
        if(!alive || !running || !qwenOnly || qwenLive==null || !qwenLive.idle() || !freshPosition())return;
        if(cooling.resting())return;
        // Un récit du conteur arrive : aucun calcul, le téléphone reste froid.
        List<NarrationLogic.Poi> recorded=new ArrayList<>();
        for(Library.Story s:library)if(!HistoryStore.isTold(this,s.poi.id))recorded.add(s.poi);
        if(Library.soon(recorded,lastLocation.getLatitude(),lastLocation.getLongitude(),heading,speed,RECORDED_SOON))return;
        List<NarrationLogic.Poi> upcoming=qwenPlan.upcoming(candidates.values(),lastLocation.getLatitude(),lastLocation.getLongitude(),heading,speed,false);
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
            if(!qwenPlan.canPrepare(p,lastLocation.getLatitude(),lastLocation.getLongitude(),heading,speed,false))continue;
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
            @Override public void onStart(String id) { main.post(() -> { if (id.equals(currentUtterance)) ttsStartedAt=SystemClock.elapsedRealtime(); }); }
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
            speakNow("C'est parti. Je vous raconterai les lieux que nous croiserons en chemin.", "bienvenue");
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
        ttsStartedAt=0;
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
        mascotAudio.clear();
        ttsStartedAt=0;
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
            mascotAudio.source(this, audio.getAbsolutePath(), false);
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
            if (!MUSIC.equals(file)) {
                boolean local=file.startsWith("/");
                mascotAudio.source(this, local ? file : SimulationStories.RECORDINGS+"/"+file, !local);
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
    /** Si un enregistrement est illisible, la visite continue. */
    private void recordingFailed(String id) {
        if(!alive)return;
        if(afterMusic!=null){speechFinished(id,true);return;} // sans musique, mais avec le récit
        speechFinished(id,false);setStatus("Un enregistrement est illisible : récit passé.");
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
        long wait = welcome || joke || !completed ? -1 : Jokes.delay(false, gapBetweenStories, random);
        jokeAt = wait < 0 ? 0 : now + wait;
        abandonFocus();
        if (lastLocation != null) setStatus("En route… à l'écoute du prochain lieu.");
        scheduleRecheck(welcome ? 1500 : Math.max(0, gapBetweenStories - (now - lastSpeechEnd)) + 200);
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
                skipStory(); // la visite continue ; « Réécouter » rejoue le récit coupé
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
