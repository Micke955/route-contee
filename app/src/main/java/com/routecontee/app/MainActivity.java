package com.routecontee.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Tous les écrans de la visite : accueil, trajet, conduite, fiche d'un récit et réglages.
 * En roulant, l'écran ne montre que le lieu, où regarder et trois gros boutons.
 */
public class MainActivity extends Activity {

    private static final int REQ_LOCATION = 1, REQ_NEARBY = 2;
    private static final String READY = "Prêt.";

    private enum Screen { ACCUEIL, EXPLORER, TRAJET, CONDUITE, FICHE, REGLAGES }

    private Ui ui;
    private StoryBook book;
    private FrameLayout content;
    private LinearLayout nav;
    private Screen screen = Screen.ACCUEIL;
    private String shown = "";  // état dessiné : l'écran n'est reconstruit que s'il change
    private boolean wasRunning;
    private boolean receiverRegistered = false;

    // Vues mises à jour sans reconstruire l'écran ; nulles quand l'écran ne les a pas.
    private TextView statusView, whereView, noteView, elapsed, total, nextView, countView, tripSummary;
    private final Countdown countdown = new Countdown();
    private ImageView arrow, pauseIcon;
    private TextView pauseLabel;
    private Button pauseButton, startButton, listenHome, voiceButton, locationButton, tripButton;
    private View replayButton, skipButton, progressBox;
    private SeekBar seek;
    private boolean seeking;
    private RouteMapView map;
    private DownloadBar downloads;
    private View goalBox;
    private TextView goalTime, goalName;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable slow = new Runnable() { public void run() { refresh(); handler.postDelayed(this, 2000); } };
    private final Runnable fast = new Runnable() { public void run() { tick(); handler.postDelayed(this, 500); } };

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refresh();
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        Ui.theme(this);
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ui = new Ui(this);
        book = StoryBook.get(this);
        wasRunning = TourService.running;
        if (state != null) {
            screen = Screen.valueOf(state.getString("screen", Screen.ACCUEIL.name()));
            if(screen==Screen.FICHE)screen=Screen.ACCUEIL; // état d’une version précédente
        } else if (TourService.running) screen = Screen.TRAJET;

        LinearLayout root = ui.landscape ? new LinearLayout(this) : ui.column();
        root.setBackgroundColor(ui.back);
        content = new FrameLayout(this);
        downloads = new DownloadBar(ui);
        LinearLayout body = ui.column();
        body.addView(content, ui.box(-1, 0, 1, 0, 0, 0, 0));
        body.addView(downloads, ui.box(-1, -2, 0, 0, 0, 0, 0));
        nav = ui.landscape ? ui.column() : new LinearLayout(this);
        nav.setBackgroundColor(ui.surface);
        if (ui.landscape) {
            root.addView(nav, ui.box(76, -1, 0, 0, 0, 0, 0));
            root.addView(body, ui.box(0, -1, 1, 0, 0, 0, 0));
        } else {
            root.addView(body, ui.box(-1, 0, 1, 0, 0, 0, 0));
            root.addView(nav, ui.box(-1, 76, 0, 0, 0, 0, 0));
        }
        setContentView(root);
        String requested = getIntent().getStringExtra("screen");
        if (state == null && requested != null) {
            try { screen = Screen.valueOf(requested); } catch (IllegalArgumentException ignored) { }
        }
        show(screen);
        if (state == null) askLocationOnce();
    }

    /** Première ouverture : la position sert à télécharger les récits des environs avant même de démarrer. */
    private void askLocationOnce() {
        android.content.SharedPreferences options = getSharedPreferences("tour-options", 0);
        if (options.getBoolean("position-demandee", false)) return;
        options.edit().putBoolean("position-demandee", true).apply();
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) requestPermissions(new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_NEARBY);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String requested = intent.getStringExtra("screen");
        if (requested != null) try { show(Screen.valueOf(requested)); } catch (IllegalArgumentException ignored) { }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("screen", screen.name());
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter filter = new IntentFilter(TourService.ACTION_UPDATE);
        // Méthode à drapeaux disponible dès Android 8 (minSdk 26) ; le drapeau est ignoré avant Android 13.
        registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        receiverRegistered = true;
        handler.post(slow);
        handler.post(fast);
        Nearby.refresh(this);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(slow);
        handler.removeCallbacks(fast);
        if (receiverRegistered) {
            unregisterReceiver(receiver);
            receiverRegistered = false;
        }
        super.onPause();
    }

    @SuppressLint("GestureBackNavigation") // toujours appelé avec targetSdk 34
    @Override
    public void onBackPressed() {
        if (screen == Screen.ACCUEIL) super.onBackPressed();
        else show(Screen.ACCUEIL);
    }

    // ---------- navigation ----------

    private void show(Screen next) {
        if(next==Screen.FICHE)next=Screen.ACCUEIL;
        screen = next;
        draw();
        refresh();
    }

    private String wanted() {
        if (screen == Screen.TRAJET) {
            // Le déplacement du véhicule ou un nouveau récit ne recréent pas la carte.
            if(TourService.running)return "trajet-live";
            TripStore.Trip prepared=TripStore.load(this);
            return "trajet"+(prepared==null?"":prepared.savedAt);
        }
        if (screen != Screen.CONDUITE) return screen.name();
        if (!TourService.running) return "arret";
        NarrationLogic.Poi p = TourService.story();
        if (p != null) return "recit" + p.id;
        p = TourService.nextStory();
        return "entre" + (p == null ? "" : p.id) + TourService.locationOff + TourService.voiceMissing;
    }

    private void draw() {
        shown = wanted();
        statusView = whereView = noteView = elapsed = total = nextView = countView = tripSummary = pauseLabel = null;
        arrow = pauseIcon = null;
        pauseButton = startButton = listenHome = voiceButton = locationButton = tripButton = null;
        replayButton = skipButton = progressBox = null;
        seek = null; seeking = false; map = null; goalBox = null;
        content.removeAllViews();
        View view;
        switch (screen) {
            case TRAJET: view = trip(); break;
            case CONDUITE: view = shown.startsWith("recit") ? drive(TourService.story()) : shown.startsWith("entre") ? between() : parked(); break;
            case REGLAGES: view = settings(); break;
            default: view = home();
        }
        content.addView(view, new FrameLayout.LayoutParams(-1, -1));
        drawNav();
    }

    private void drawNav() {
        boolean driving = shown.startsWith("recit") || shown.startsWith("entre");
        downloads.quiet(driving);
        nav.setVisibility(driving ? View.GONE : View.VISIBLE); // rien de superflu en roulant
        ui.bars(this, driving ? ui.back : ui.surface);
        nav.removeAllViews();
        navItem("Accueil", R.drawable.nav_accueil, Screen.ACCUEIL);
        navItem("Explorer", R.drawable.rc_explorer, Screen.EXPLORER);
        navItem("Trajet", R.drawable.nav_trajet, Screen.TRAJET);
        navItem("Réglages", R.drawable.nav_reglages, Screen.REGLAGES);
    }

    private void navItem(String label, int icon, Screen target) {
        boolean on = screen == target;
        LinearLayout item = ui.column();
        item.setGravity(Gravity.CENTER);
        item.addView(ui.icon(icon, 26, on ? ui.amber : ui.muted));
        TextView t = on ? ui.strong(label, 11) : ui.note(label, 11);
        t.setPadding(0, ui.dp(4), 0, 0);
        item.addView(t, ui.box(-2, -2, 0, 0, 0, 0, 0));
        item.setBackground(ui.press(null, 14));
        item.setSelected(on);
        item.setFocusable(true);
        item.setOnClickListener(v -> { if (target == Screen.EXPLORER) explore(""); else show(target); });
        nav.addView(item, ui.landscape ? ui.box(-1, 0, 1, 0, 0, 0, 0) : ui.box(0, -1, 1, 0, 0, 0, 0));
    }

    // ---------- 1. accueil ----------

    private void explore(String department) {
        startActivity(new Intent(this, LibraryActivity.class).putExtra("department", department));
    }

    private View home() {
        LinearLayout page = ui.column();
        page.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(24));
        LinearLayout brand = ui.row();
        brand.addView(ui.icon(R.drawable.logo, 40, 0));
        LinearLayout wordmark = ui.column();
        wordmark.addView(ui.heading("Route Contée", 28));
        wordmark.addView(ui.note("HORIZON AUTOMOBILE", 10));
        brand.addView(wordmark, ui.box(0, -2, 1, 10, 0, 0, 0));
        page.addView(brand);

        LinearLayout intro = ui.column();
        LinearLayout hero = ui.row();
        LinearLayout copy = ui.column();
        copy.addView(ui.note("VOTRE COMPAGNON DE ROUTE", 11));
        copy.addView(ui.heading("Installez-vous.\nOn vous raconte.", ui.landscape ? 30 : 32), ui.wide(8));
        hero.addView(copy, ui.box(0, -2, 1.15f, 0, 0, 8, 0));
        hero.addView(ui.illustration(0, 22), ui.box(0, ui.landscape ? 140 : 166, .85f, 0, 0, 0, 0));
        intro.addView(hero, ui.wide(16));
        startButton = ui.primary("");
        startButton.setOnClickListener(v -> { if (TourService.running) show(Screen.TRAJET); else startRealTour(); });
        listenHome = ui.secondary("");
        listenHome.setOnClickListener(v -> { if (TourService.running) confirmStop(); else explore(""); });
        intro.addView(startButton, ui.wide(12));
        Button where = ui.secondary("Où allez-vous ?");
        where.setOnClickListener(v -> startActivity(new Intent(this, DestinationActivity.class)));
        intro.addView(where, ui.wide(8));
        intro.addView(listenHome, ui.wide(8));
        intro.addView(ui.note("96 départements à explorer.\nDes récits gratuits, à emporter sans réseau.", 13), ui.wide(12));
        statusView = ui.strong("", 14);
        intro.addView(statusView, ui.wide(6));
        problems(intro);

        LinearLayout discovery = ui.column();
        LinearLayout heading = ui.row();
        heading.addView(ui.heading("Explorer la France", 26), ui.box(0, -2, 1, 0, 0, 0, 0));
        Button all = ui.quiet("Tout voir");
        all.setTextColor(ui.sun ? 0xFF7C4200 : ui.amber);
        all.setOnClickListener(v -> explore(""));
        heading.addView(all);
        discovery.addView(heading, ui.wide(12));
        LinearLayout departments = new LinearLayout(this);
        String[] codes = {"18", "74", "85"}, names = {"Cher", "Haute-Savoie", "Vendée"};
        for (int i = 0; i < codes.length; i++) {
            final String code = codes[i];
            LinearLayout card = ui.column();
            card.setMinimumHeight(ui.dp(48));
            card.addView(ui.illustration(Illustration.forDepartment(code), 18), ui.box(-1, ui.landscape ? 84 : 96, 0, 0, 0, 0, 0));
            card.addView(ui.heading(names[i], 20), ui.wide(6));
            card.addView(ui.note("Découvrir", 11), ui.wide(2));
            card.setBackground(ui.press(null, 18));
            card.setFocusable(true);
            card.setContentDescription("Explorer " + names[i]);
            card.setOnClickListener(v -> explore(code));
            departments.addView(card, ui.box(0, -2, 1, i == 0 ? 0 : 8, 0, 0, 0));
        }
        discovery.addView(departments, ui.wide(10));
        tripSummary = ui.note("", 13);
        discovery.addView(tripSummary, ui.wide(8));
        if (ui.landscape) {
            LinearLayout halves = new LinearLayout(this);
            halves.addView(intro, ui.box(0, -2, 1.15f, 0, 0, 20, 0));
            halves.addView(discovery, ui.box(0, -2, 1, 0, 0, 0, 0));
            page.addView(halves);
        } else { page.addView(intro); page.addView(discovery); }
        return scroll(page);
    }

    /** Boutons d'aide, visibles seulement quand il manque quelque chose. */
    private void problems(LinearLayout page) {
        voiceButton = ui.secondary("Installer la voix française");
        voiceButton.setOnClickListener(v -> openVoiceInstall());
        page.addView(voiceButton, ui.wide(8));
        locationButton = ui.secondary("Activer la localisation du téléphone");
        locationButton.setOnClickListener(v -> openSettings(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
        page.addView(locationButton, ui.wide(8));
    }

    private ScrollView scroll(View page) {
        ScrollView s = new ScrollView(this);
        s.setFillViewport(true);
        s.addView(page);
        return s;
    }

    // ---------- 2. trajet ----------

    /** En visite libre : GPS, récits de la session et lieux réellement connus à proximité. */
    private List<NarrationLogic.Poi> itineraryPlaces() {
        if (!TourService.running) {
            TripStore.Trip trip=TripStore.load(this);
            return trip==null?new ArrayList<>():new ArrayList<>(trip.places);
        }
        List<NarrationLogic.Poi> places=TourService.visited();
        NarrationLogic.Poi next=TourService.nextStory();
        if(next!=null && places.stream().noneMatch(p->p.id==next.id))places.add(next);
        for(NarrationLogic.Poi p:TourService.mapNearby())
            if(places.stream().noneMatch(q->q.id==p.id))places.add(p);
        return places;
    }

    private View trip() {
        LinearLayout page=ui.column();
        boolean live=TourService.running;
        TripStore.Trip trip=TripStore.load(this);
        LinearLayout top=ui.row();
        top.setGravity(Gravity.CENTER_VERTICAL);top.setPadding(ui.dp(14),0,ui.dp(12),0);
        top.addView(ui.icon(R.drawable.logo,38,0));
        top.addView(ui.heading("Trajet",32),ui.box(0,-2,1,10,0,0,0));
        Button exit=ui.quiet("Accueil");
        exit.setOnClickListener(v->show(Screen.ACCUEIL));
        top.addView(exit,ui.box(-2,48,0,0,0,0,0));
        if(!live)page.addView(top,ui.box(-1,56,0,0,0,0,0)); // en visite, la carte prend tout l'écran
        if(!live&&trip==null){
            LinearLayout body=ui.column();body.setPadding(ui.dp(20),ui.dp(20),ui.dp(20),ui.dp(24));
            body.addView(ui.heading("Visite libre",34));
            body.addView(ui.note("Démarrez une visite pour afficher votre position sur l’atlas, sans renseigner de destination.",16),ui.wide(12));
            Button visit=ui.primary("Démarrer la visite");visit.setOnClickListener(v->startRealTour());body.addView(visit,ui.wide(16));
            Button where=ui.secondary("Où allez-vous ?");where.setOnClickListener(v->startActivity(new Intent(this,DestinationActivity.class)));body.addView(where,ui.wide(8));
            page.addView(body);return scroll(page);
        }
        List<NarrationLogic.Poi> places=itineraryPlaces();
        List<double[]> line=live?TourService.driven():trip.route;
        if(!live){
            LinearLayout sub=ui.row();sub.setGravity(Gravity.CENTER_VERTICAL);
            sub.setPadding(ui.dp(14),0,ui.dp(12),0);sub.setBackgroundColor(ui.surface);
            sub.addView(ui.strong("Trajet préparé",15),ui.box(0,-2,1,0,0,0,0));
            Button mapStories=ui.quiet("Récits ("+places.size()+")");
            mapStories.setOnClickListener(v->showMapStories());sub.addView(mapStories,ui.box(-2,48,0,0,0,0,0));
            page.addView(sub,ui.box(-1,48,0,0,0,0,0));
        }

        FrameLayout frame=new FrameLayout(this);
        map=new RouteMapView(ui,live,this::showPlace);
        frame.addView(map,new FrameLayout.LayoutParams(-1,-1));
        map.update(line,places,TourService.car(),TourService.mapHeading(),TourService.mapSpeed(),TourService.mapFallback());
        LinearLayout controls=ui.landscape?ui.row():ui.column();controls.setGravity(Gravity.CENTER);
        Button plus=atlasControl("+","Zoom avant"),minus=atlasControl("−","Zoom arrière"),recenter=atlasControl("◎","Recentrer la carte");
        plus.setOnClickListener(v->map.zoom(1.6));minus.setOnClickListener(v->map.zoom(1/1.6));recenter.setOnClickListener(v->map.recenter());
        controls.addView(plus,ui.box(50,50,0,0,0,ui.landscape?6:0,ui.landscape?0:6));
        controls.addView(minus,ui.box(50,50,0,0,0,ui.landscape?6:0,ui.landscape?0:6));
        controls.addView(recenter,ui.box(50,50,0,0,0,0,0));
        FrameLayout.LayoutParams ctrl=new FrameLayout.LayoutParams(-2,-2,Gravity.END|Gravity.BOTTOM);
        ctrl.setMargins(0,0,ui.dp(10),ui.dp(ui.landscape?35:50));frame.addView(controls,ctrl);
        if(live){
            View compass=map.compass();
            FrameLayout.LayoutParams cp=new FrameLayout.LayoutParams(ui.dp(50),ui.dp(50),Gravity.END|Gravity.TOP);
            cp.setMargins(0,ui.dp(8),ui.dp(10),0);frame.addView(compass,cp);
        }
        TextView credit=ui.note("OpenFreeMap · © OpenMapTiles · © OpenStreetMap",10);
        credit.setTextColor(0xFF493925);credit.setBackgroundColor(0xF5FFF4D6);credit.setPadding(ui.dp(5),ui.dp(4),ui.dp(5),ui.dp(4));
        credit.setOnClickListener(v->openUrl("https://www.openstreetmap.org/copyright"));
        FrameLayout.LayoutParams credits=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.START);
        credits.setMargins(ui.dp(4),0,ui.dp(4),ui.dp(4));frame.addView(credit,credits);
        if(live){
            android.widget.ImageButton back=new android.widget.ImageButton(this);
            back.setImageResource(R.drawable.nav_conduite);back.setColorFilter(ui.onAmber);
            back.setScaleType(ImageView.ScaleType.FIT_CENTER);
            back.setPadding(ui.dp(14),ui.dp(14),ui.dp(14),ui.dp(14));
            back.setBackground(ui.press(ui.shape(ui.amber,28,0),28));
            back.setContentDescription("Revenir à la conduite");
            back.setOnClickListener(v->show(Screen.CONDUITE));
            // Au-dessus de l'échelle et des crédits de la carte.
            FrameLayout.LayoutParams at=new FrameLayout.LayoutParams(ui.dp(56),ui.dp(56),Gravity.START|Gravity.BOTTOM);
            at.setMargins(ui.dp(10),0,0,ui.dp(72));frame.addView(back,at);
            goalBox=goalBox();
            FrameLayout.LayoutParams top2=new FrameLayout.LayoutParams(-2,-2,Gravity.START|Gravity.TOP);
            top2.setMargins(ui.dp(10),ui.dp(8),ui.dp(70),0);frame.addView(goalBox,top2);updateGoal();
            page.addView(frame,ui.box(-1,0,1,0,0,0,0));
            return page;
        }
        LinearLayout panel=ui.column();panel.setPadding(ui.dp(14),ui.dp(12),ui.dp(14),ui.dp(10));
        panel.setBackground(ui.shape(ui.surface,20,ui.line));
        panel.addView(ui.strong(trip.summary(),17));
        if(line.isEmpty())panel.addView(ui.note("Tracé non enregistré. Les récits restent disponibles.",13),ui.wide(5));
        Button prepare=ui.secondary("Gérer le trajet");prepare.setOnClickListener(v->startActivity(new Intent(this,TripActivity.class)));panel.addView(prepare,ui.wide(8));
        if(ui.landscape){
            LinearLayout row=ui.row();row.addView(frame,ui.box(0,-1,1,0,0,8,0));
            row.addView(panel,ui.box(250,-2,0,0,0,8,0));page.addView(row,ui.box(-1,0,1,0,0,0,0));
        }else{
            page.addView(frame,ui.box(-1,0,1,0,0,0,0));page.addView(panel,ui.wide(0));
        }
        return page;
    }
    /** Durée, distance et arrivée vers la destination choisie ; rien sans destination. */
    private View goalBox(){
        LinearLayout box=ui.column();box.setPadding(ui.dp(14),ui.dp(8),ui.dp(14),ui.dp(8));
        box.setBackground(ui.press(ui.shape(0xFF131C31,16,0),16));
        goalTime=ui.strong("",15);goalTime.setTextColor(0xFFFBBF24);box.addView(goalTime);
        goalName=ui.note("",11);goalName.setTextColor(0xFFB8C6D9);goalName.setSingleLine();
        goalName.setEllipsize(android.text.TextUtils.TruncateAt.END);box.addView(goalName);
        box.setMinimumHeight(ui.dp(48));box.setFocusable(true);
        box.setOnClickListener(v->{
            Destination.Goal g=Destination.get(this);if(g==null)return;
            String[] choices={"Ouvrir dans Maps","Ouvrir dans Waze","Changer de destination","Retirer la destination"};
            new AlertDialog.Builder(this).setTitle(g.name).setItems(choices,(d,i)->{
                if(i<2){if(!DestinationActivity.navigate(this,g,i==1))Toast.makeText(this,(i==1?"Waze":"Maps")+" n’est pas installé.",Toast.LENGTH_LONG).show();}
                else if(i==2)startActivity(new Intent(this,DestinationActivity.class));
                else{Destination.clear(this);updateGoal();}
            }).setNegativeButton("Fermer",null).show();
        });
        return box;
    }
    private void updateGoal(){
        if(goalBox==null)return;
        Destination.Goal g=Destination.get(this);
        double[] car=TourService.car();
        // Sans GPS, la carte affiche déjà un message à cet endroit.
        goalBox.setVisibility(g==null||car==null?View.GONE:View.VISIBLE);
        if(g==null||car==null)return;
        String label=Destination.label(g,car);
        Ui.put(goalTime,label==null?"Calcul de la route…":label);
        Ui.put(goalName,g.name);
    }
    private Button atlasControl(String label,String description){
        Button b=ui.secondary(label);b.setTextSize(27);b.setPadding(0,0,0,0);b.setMinWidth(0);
        b.setBackground(ui.press(ui.shape(0xFF131C31,28,0),28));b.setTextColor(0xFFFBBF24);
        b.setContentDescription(description);return b;
    }
    private void showMapStories(){
        List<NarrationLogic.Poi> items=itineraryPlaces();
        if(items.isEmpty()){new AlertDialog.Builder(this).setTitle("Récits").setMessage("Aucun récit proche pour le moment.").setPositiveButton("Fermer",null).show();return;}
        String[] names=new String[items.size()];
        for(int i=0;i<names.length;i++){NarrationLogic.Poi p=items.get(i);names[i]=p.title+" · "+(HistoryStore.isTold(this,p.id)?"Écouté":"À écouter");}
        new AlertDialog.Builder(this).setTitle("Récits de la carte").setItems(names,(d,i)->showPlace(items.get(i))).setNegativeButton("Fermer",null).show();
    }
    private void showPlace(NarrationLogic.Poi p){
        new AlertDialog.Builder(this).setTitle(p.title).setMessage(p.text)
                .setPositiveButton("Fermer",null).show();
    }

    // ---------- 3. conduite ----------

    private LinearLayout driveTop() {
        LinearLayout top = ui.row();
        Button quit = ui.quiet("Quitter la visite");
        quit.setOnClickListener(v -> confirmStop());
        Button route = ui.quiet("Voir le trajet");
        route.setOnClickListener(v -> show(Screen.TRAJET));
        top.addView(quit);
        top.addView(new View(this), ui.box(0, 1, 1, 0, 0, 0, 0));
        top.addView(route);
        return top;
    }

    private View drive(NarrationLogic.Poi p) {
        StoryBook.Entry e = book.find(p.id);
        String name = e == null ? p.title.replaceAll("\\s*\\(.*\\)$", "") : e.name;
        LinearLayout look = directionBlock();
        TextView title = ui.heading(name, ui.landscape ? 34 : 44);
        title.setGravity(Gravity.CENTER);
        // Le nom entier reste accessible ; la vue adapte sa taille à l’espace, sans ellipses.
        title.setContentDescription(name);
        LinearLayout page = drivingPage();
        if (ui.landscape) {
            LinearLayout halves = new LinearLayout(this);
            halves.addView(look, ui.box(MascotView.enabled(this) ? 206 : 156, -1, 0, 0, 0, 16, 0));
            LinearLayout what = ui.column();
            what.addView(title, ui.box(-1, 0, 1, 0, 0, 0, 0));
            what.addView(progress(e), ui.box(-1, -2, 0, 0, 0, 0, 4));
            what.addView(drivingCommands(), ui.box(-1, 96, 0, 0, 0, 0, 0));
            halves.addView(what, ui.box(0, -1, 1, 0, 0, 0, 0));
            page.addView(halves, ui.box(-1, 0, 1, 0, 4, 0, 0));
        } else {
            LinearLayout center = ui.column();
            center.setGravity(Gravity.CENTER);
            center.addView(look, ui.box(-1, 0, .45f, 0, 0, 0, 8));
            center.addView(title, ui.box(-1, 0, .55f, 0, 0, 0, 0));
            page.addView(center, ui.box(-1, 0, 1, 0, 8, 0, 0));
            page.addView(progress(e), ui.box(-1, -2, 0, 0, 0, 0, 8));
            page.addView(drivingCommands(), ui.box(-1, 96, 0, 0, 0, 0, 0));
        }
        return page;
    }

    private LinearLayout drivingPage() {
        LinearLayout page = ui.column();
        page.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(8));
        page.addView(driveTop(), ui.box(-1, 48, 0, 0, 0, 0, 0));
        return page;
    }

    private LinearLayout directionBlock() {
        LinearLayout look = ui.column();
        look.setGravity(Gravity.CENTER);
        arrow = ui.icon(R.drawable.rc_autour, 0, ui.sun ? ui.text : 0xFFFBBF24);
        if (MascotView.enabled(this)) {
            LinearLayout visual = ui.row();
            visual.setGravity(Gravity.CENTER);
            visual.addView(arrow, ui.box(ui.landscape ? 92 : 104, -1, 0, 0, 0, 0, 0));
            visual.addView(new MascotView(this, TourService::mascotMouth),
                    ui.box(ui.landscape ? 102 : 140, -1, 0, 8, 0, 0, 0));
            look.addView(visual, ui.box(-1, 0, 1, 0, 0, 0, 8));
        } else {
            look.addView(arrow, ui.box(ui.landscape ? 92 : 104, 0, 1, 0, 0, 0, 8));
        }
        whereView = ui.strong("", ui.landscape ? 22 : 25);
        whereView.setTextColor(ui.sun ? ui.text : 0xFFFBBF24);
        whereView.setGravity(Gravity.CENTER);
        look.addView(whereView, ui.wide(0));
        return look;
    }

    private LinearLayout drivingCommands() {
        LinearLayout commands = ui.row();
        replayButton = command("Réécouter", R.drawable.ic_relire, false, TourService.ACTION_REPLAY);
        View pause = command("Pause", R.drawable.ic_pause, true, null);
        pauseIcon = (ImageView) ((LinearLayout) pause).getChildAt(0);
        pauseLabel = (TextView) ((LinearLayout) pause).getChildAt(1);
        skipButton = command("Passer", R.drawable.ic_passer, false, TourService.ACTION_SKIP);
        commands.addView(replayButton, ui.box(0, 96, 1, 0, 0, 8, 0));
        commands.addView(pause, ui.box(0, 96, 1, 0, 0, 8, 0));
        commands.addView(skipButton, ui.box(0, 96, 1, 0, 0, 0, 0));
        return commands;
    }

    private View command(String label, int icon, boolean main, String action) {
        LinearLayout b = ui.column();
        b.setGravity(Gravity.CENTER);
        b.addView(ui.icon(icon, 30, main ? ui.onAmber : ui.text));
        TextView t = ui.strong(label, 14);
        t.setTextColor(main ? ui.onAmber : ui.text);
        t.setMaxLines(1);
        t.setGravity(Gravity.CENTER);
        // Rétrécit si le téléphone est réglé sur un très gros texte.
        t.setAutoSizeTextTypeUniformWithConfiguration(12, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        b.addView(t, ui.box(-1, 30, 0, 2, 4, 2, 0));
        b.setBackground(ui.press(main ? ui.shape(0xFFFBBF24, 20, 0) : ui.shape(ui.surface, 20, ui.line), 22));
        b.setFocusable(true);
        b.setOnClickListener(v -> command(action != null ? action : TourService.paused ? TourService.ACTION_RESUME : TourService.ACTION_PAUSE));
        return b;
    }

    private void command(String action) {
        if (TourService.running) startService(new Intent(this, TourService.class).setAction(action));
    }

    /** Barre d'avancement ; masquée quand la voix du téléphone ne donne pas de durée. */
    private View progress(StoryBook.Entry e) {
        LinearLayout box = ui.column();
        progressBox = box;
        seek = ui.seekBar();
        seek.setMax(e == null ? 0 : e.seconds * 1000);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar s) { seeking = true; }
            @Override public void onStopTrackingTouch(SeekBar s) { seeking = false; TourService.seek(s.getProgress()); }
            @Override public void onProgressChanged(SeekBar s, int at, boolean user) {
                if (!user) return;
                elapsed.setText(StoryBook.clock(at));
                if (!seeking) TourService.seek(at); // clavier ou lecteur d'écran
            }
        });
        box.addView(seek, ui.box(-1, 48, 0, 0, 0, 0, 0));
        LinearLayout times = ui.row();
        elapsed = ui.note("0:00", 11);
        noteView = ui.strong("", 11);
        noteView.setGravity(Gravity.CENTER);
        noteView.setMaxLines(1);
        total = ui.note("", 11);
        times.addView(elapsed);
        times.addView(noteView, ui.box(0, -2, 1, 8, 0, 8, 0));
        times.addView(total);
        times.setPadding(ui.dp(2), 0, ui.dp(2), 0);
        box.addView(times);
        if (screen == Screen.CONDUITE && ui.sun) {
            elapsed.setTextColor(0xFF334155); total.setTextColor(0xFF334155);
            noteView.setTextColor(0xFF334155);
        }
        return box;
    }

    // ---------- 4. entre deux récits ----------

    private View between() {
        LinearLayout page = drivingPage();
        boolean gps = TourService.locationOff;
        NarrationLogic.Poi upcoming = TourService.nextStory();
        LinearLayout symbol = ui.column(); symbol.setGravity(Gravity.CENTER);
        if (gps || upcoming == null) {
            ImageView mark = ui.icon(gps ? R.drawable.rc_gps_coupe : R.drawable.logo, 64, gps ? ui.text : 0);
            symbol.addView(mark, ui.box(64, 72, 0, 0, 0, 0, 8));
        } else {
            TextView upcomingLabel = ui.note("Prochain récit", 13); upcomingLabel.setGravity(Gravity.CENTER);
            symbol.addView(upcomingLabel, ui.wide(0));
        }
        countView = ui.heading("", ui.landscape ? 38 : 52);
        countView.setTextColor(ui.sun ? 0xFF7C4200 : ui.amber); countView.setGravity(Gravity.CENTER);
        symbol.addView(countView, ui.wide(6));
        nextView = ui.heading("", ui.landscape ? 32 : 38); nextView.setGravity(Gravity.CENTER);
        noteView = ui.note("", ui.landscape ? 12 : 14); noteView.setGravity(Gravity.CENTER);
        if (ui.sun) noteView.setTextColor(0xFF334155);
        if (ui.landscape) {
            LinearLayout halves = new LinearLayout(this);
            halves.addView(symbol, ui.box(156, -1, 0, 0, 0, 16, 0));
            LinearLayout right = ui.column(); right.setGravity(Gravity.CENTER);
            right.addView(nextView, ui.box(-1, 0, 1, 0, 0, 0, 0));
            right.addView(noteView, ui.wide(4));
            halves.addView(right, ui.box(0, -1, 1, 0, 0, 0, 0));
            page.addView(halves, ui.box(-1, 0, 1, 0, 8, 0, 12));
        } else {
            LinearLayout calm = ui.column(); calm.setGravity(Gravity.CENTER);
            calm.addView(symbol, ui.wide(0)); calm.addView(nextView, ui.wide(12)); calm.addView(noteView, ui.wide(12));
            page.addView(calm, ui.box(-1, 0, 1, 0, 8, 0, 12));
        }
        Button tell = ui.secondary("Raconte-moi quelque chose");
        tell.setTextSize(17);
        tell.setOnClickListener(v -> command(TourService.ACTION_TELL));
        page.addView(tell, ui.box(-1, 60, 0, 0, 0, 0, 10));
        page.addView(drivingCommands(), ui.box(-1, 96, 0, 0, 0, 0, 0));
        return page;
    }

    private View parked() {
        LinearLayout page = ui.column();
        page.setGravity(Gravity.CENTER);
        page.setPadding(ui.dp(20), ui.dp(20), ui.dp(20), ui.dp(20));
        page.addView(ui.heading("Prêt à prendre la route ?", 40), ui.wide(0));
        page.addView(ui.text("Pendant la visite, cet écran montre le lieu raconté, de quel côté regarder et trois gros boutons. "
                + "Lancez-la avant de partir.", 17), ui.wide(12));
        Button go = ui.primary("Démarrer la visite");
        go.setOnClickListener(v -> startRealTour());
        page.addView(go, ui.wide(24));
        Button listen = ui.secondary("Écouter sans rouler");
        listen.setOnClickListener(v -> explore(""));
        page.addView(listen, ui.wide(10));
        return scroll(page);
    }

    private void confirmStop() {
        new AlertDialog.Builder(this)
                .setTitle("Arrêter la visite ?")
                .setMessage("Les récits déjà écoutés restent mémorisés.")
                .setPositiveButton("Arrêter", (d, w) -> { Destination.clear(this); stopService(new Intent(this, TourService.class)); show(Screen.ACCUEIL); })
                .setNegativeButton("Continuer", null)
                .show();
    }

    // ---------- 6. réglages ----------

    private View settings() {
        android.content.SharedPreferences options = getSharedPreferences("tour-options", 0);
        LinearLayout first = ui.column(), second = ui.column();
        first.addView(ui.heading("Affichage", 24), ui.wide(16));
        first.addView(choices(new String[]{"Sombre", "Plein soleil"}, ui.sun ? 1 : 0, true, at -> {
            options.edit().putBoolean("soleil", at == 1).apply();
            recreate();
        }), ui.wide(10));

        first.addView(toggle(options, "Mascotte du conteur", "mascotte"), ui.wide(8));
        first.addView(ui.note("La voiture parle pendant les récits. Désactivez-la pour un écran fixe.", 13), ui.wide(4));

        boolean free = !TourService.running;
        first.addView(ui.heading("Pause entre les récits", 24), ui.wide(24));
        first.addView(choices(new String[]{"15 s", "1 min", "3 min"}, options.getInt("pause", 0), free,
                at -> { options.edit().putInt("pause", at).apply(); draw(); refresh(); }), ui.wide(10));
        first.addView(toggle(options, "Petite musique avant chaque récit", "musique"), ui.wide(16));
        first.addView(toggle(options, "Blagues entre les récits", "blagues"), ui.wide(8));
        first.addView(ui.note("De temps en temps, au hasard, avec la voix du conteur. Jamais juste avant un lieu à voir.", 14), ui.wide(0));
        first.addView(toggle(options, "Récits au loin après 5 minutes de silence", "loin"), ui.wide(16));
        first.addView(ui.note("Un lieu à l’écart de votre route, jusqu’à 15 km. Vous ne le verrez pas toujours.", 14), ui.wide(0));
        first.addView(toggle(options, "Histoires du pays quand la route est calme", "pays"), ui.wide(16));
        first.addView(ui.note("Une légende, un plat, un personnage du département, après 5 minutes de silence.", 14), ui.wide(0));
        Switch wiki = toggle(options, "Ajout de lieux Wikipédia", "wikipedia");
        ui.enable(wiki, free);
        first.addView(wiki, ui.wide(16));
        first.addView(ui.note(free ? "Pour les lieux que le conteur n’a pas enregistrés, avec Qwen une fois son modèle installé. Désactivé : seulement les récits du conteur."
                : "La pause et Wikipédia se changent quand la visite est arrêtée.", 14), ui.wide(0));

        first.addView(ui.heading("Trajet et voix", 24), ui.wide(24));
        tripSummary = ui.note("", 14);
        first.addView(tripSummary, ui.wide(8));
        tripButton = ui.secondary("Préparer un autre trajet");
        tripButton.setOnClickListener(v -> startActivity(new Intent(this, TripActivity.class)));
        first.addView(tripButton, ui.wide(10));
        Button books = ui.secondary("Bibliothèque du conteur");
        books.setOnClickListener(v -> startActivity(new Intent(this, LibraryActivity.class)));
        first.addView(books, ui.wide(10));
        Button qwen = ui.secondary("Avancé · Voix Qwen");
        qwen.setOnClickListener(v -> startActivity(new Intent(this, QwenActivity.class)));
        first.addView(qwen, ui.wide(10));

        second.addView(ui.heading("Historique des récits écoutés", 24), ui.wide(ui.landscape ? 16 : 28));
        List<HistoryStore.Entry> told = HistoryStore.entries(this);
        if (told.isEmpty()) second.addView(ui.note("Aucun récit écouté pour le moment.", 15), ui.wide(8));
        for (int i = told.size() - 1, n = 0; i >= 0 && n < 300; i--, n++) second.addView(history(told.get(i)));
        if (!told.isEmpty()) {
            Button reset = ui.secondary("Oublier les récits écoutés");
            reset.setOnClickListener(v -> confirmReset());
            second.addView(reset, ui.wide(16));
        }
        second.addView(ui.note("Textes de la bibliothèque écrits d’après Wikipédia, autres lieux lus dans Wikipédia (licence CC BY-SA 4.0). Tracé : © contributeurs OpenStreetMap (ODbL).", 13), ui.wide(20));
        Button fonts = ui.quiet("Licences des polices");
        fonts.setOnClickListener(v -> {
            try { new AlertDialog.Builder(this).setTitle("Licences des polices").setMessage(StoryBook.read(this, "licences-polices.txt")).setPositiveButton("Fermer", null).show(); }
            catch (IOException ignored) { }
        });
        second.addView(fonts, ui.box(-2, -2, 0, 0, 0, 0, 0));
        Button credits = ui.quiet("Crédits des images et de la carte");
        credits.setOnClickListener(v -> {
            try { new AlertDialog.Builder(this).setTitle("Crédits visuels").setMessage(StoryBook.read(this, "design-credits.txt")).setPositiveButton("Fermer", null).show(); }
            catch (IOException ignored) { }
        });
        second.addView(credits, ui.wide(0));

        LinearLayout page = ui.column();
        page.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(26));
        page.addView(ui.heading("Réglages", 34));
        if (ui.landscape) {
            LinearLayout halves = new LinearLayout(this);
            halves.addView(first, ui.box(0, -2, 1, 0, 0, 16, 0));
            halves.addView(second, ui.box(0, -2, 1, 16, 0, 0, 0));
            page.addView(halves);
        } else {
            page.addView(first);
            page.addView(second);
        }
        return scroll(page);
    }

    private Switch toggle(android.content.SharedPreferences options, String label, String key) {
        Switch s = new Switch(this);
        s.setText(label);
        s.setTypeface(ui.bold);
        s.setTextSize(16);
        s.setTextColor(ui.text);
        s.setMinHeight(ui.dp(56));
        s.setChecked(options.getBoolean(key, true));
        s.setOnCheckedChangeListener((b, on) -> options.edit().putBoolean(key, on).apply());
        return s;
    }

    private View choices(String[] labels, int chosen, boolean enabled, java.util.function.IntConsumer pick) {
        LinearLayout row = ui.row();
        for (int i = 0; i < labels.length; i++) {
            int at = i;
            Button b = ui.secondary(labels[i]);
            b.setTextSize(16);
            if (i == chosen) {
                b.setTextColor(ui.onAmber);
                b.setBackground(ui.press(ui.shape(ui.amber, 14, 0), 14));
                b.setContentDescription(labels[i] + ", choisi");
            }
            b.setOnClickListener(v -> { if (at != chosen) pick.accept(at); });
            ui.enable(b, enabled);
            row.addView(b, ui.box(0, -2, 1, i == 0 ? 0 : 8, 0, 0, 0));
        }
        return row;
    }

    private View history(HistoryStore.Entry h) {
        StoryBook.Entry e = SimulationStories.isStory(h.id) ? book.find(h.id) : null;
        LinearLayout row = ui.row();
        row.setMinimumHeight(ui.dp(48));
        row.addView(ui.text(e == null ? h.title : e.name, 16), ui.box(0, -2, 1, 0, 0, 12, 0));
        row.addView(ui.note(new java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.FRANCE).format(new java.util.Date(h.time)), 14));
        row.setBackground(ui.press(null, 8));
        row.setFocusable(true);
        row.setOnClickListener(v -> { if (e != null) startActivity(new Intent(this,LibraryActivity.class).putExtra("department",Library.INCLUDED).putExtra("story",e.poi.id)); else openUrl(h.url()); });
        return row;
    }

    // ---------- mise à jour ----------

    /** Message à lire sur l'accueil. */
    private void say(String message) {
        TourService.lastStatus = message;
        if (screen != Screen.ACCUEIL) Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        refresh();
    }

    private void refresh() {
        boolean running = TourService.running;
        if (running != wasRunning) {
            wasRunning = running;
            if (running) { show(Screen.TRAJET); return; }
            if (!running && screen == Screen.CONDUITE) { show(Screen.ACCUEIL); return; }
        }
        if (!wanted().equals(shown)) draw();

        boolean qwen = QwenFiles.running(this), busy = PrepareService.running || qwen;
        if (statusView != null) {
            String s = qwen ? QwenFiles.state(this) : PrepareService.running ? PrepareService.status : TourService.lastStatus;
            boolean useful = !running && !s.isEmpty() && !s.startsWith(READY);
            statusView.setText(s);
            statusView.setVisibility(useful ? View.VISIBLE : View.GONE);
        }
        if (startButton != null) {
            startButton.setText(running ? "Revenir à la carte" : "Démarrer la visite");
            listenHome.setText(running ? "Arrêter la visite" : "Écouter sans rouler");
            ui.enable(startButton, !PrepareService.running); // le conteur n'attend pas l'installation de Qwen
            ui.enable(listenHome, !busy);
        }
        if (voiceButton != null) voiceButton.setVisibility(TourService.voiceMissing ? View.VISIBLE : View.GONE);
        if (locationButton != null) locationButton.setVisibility(running && TourService.locationOff ? View.VISIBLE : View.GONE);
        if (tripSummary != null) {
            TripStore.Trip trip = TripStore.load(this);
            boolean used = trip != null && TripStore.enabled(this), home = screen == Screen.ACCUEIL;
            tripSummary.setText(trip == null ? "Aucun autre trajet téléchargé." : home ? "Aussi prêt : " + trip.from + " → " + trip.to + " · " + trip.places.size() + " récits"
                    : trip.summary() + (used ? (TripStore.offlineOnly(this) ? "\nHors ligne uniquement" : "\nComplété en ligne") : "\nNon utilisé"));
            tripSummary.setVisibility(home && !used ? View.GONE : View.VISIBLE);
        }
        if (tripButton != null) tripButton.setText(PrepareService.running ? "Voir ou annuler le téléchargement" : "Préparation avancée d’un trajet");
        tick();
    }

    /** Ce qui bouge pendant la lecture : avancement, côté, distance. */
    private void tick() {
        if (screen == Screen.CONDUITE && !wanted().equals(shown)) { draw(); }
        boolean paused = TourService.paused;
        if (whereView != null) {
            StoryCue.Where w = TourService.where();
            Ui.put(whereView, w == null ? "" : w.label.replace("à ", "à\u00a0"));
            int a = w == null ? 0 : w.arrow;
            String label = w == null ? "" : w.label;
            int icon = label.startsWith("Derrière") ? R.drawable.rc_derriere : a == -1 ? R.drawable.rc_gauche
                    : a == 1 ? R.drawable.rc_droite : a == 2 ? R.drawable.rc_devant : R.drawable.rc_autour;
            if (arrow.getTag() == null || !arrow.getTag().equals(icon)) { arrow.setImageResource(icon); arrow.setTag(icon); }
        }
        if (pauseLabel != null && !(paused ? "Reprendre" : "Pause").contentEquals(pauseLabel.getText())) {
            Ui.put(pauseLabel, paused ? "Reprendre" : "Pause");
            pauseIcon.setImageResource(paused ? R.drawable.ic_lecture : R.drawable.ic_pause);
        }
        if (pauseButton != null) Ui.put(pauseButton, paused ? "Reprendre" : "Pause");
        if (replayButton != null) ui.enable(replayButton, TourService.canReplay);
        if (skipButton != null) ui.enable(skipButton, TourService.narrating);
        if (nextView != null) {
            NarrationLogic.Poi p = TourService.nextStory();
            StoryBook.Entry e = p == null ? null : book.find(p.id);
            Countdown.Next up = TourService.countdown();
            String name = e != null ? e.name : p == null ? "" : p.title.replaceAll("\\s*\\(.*\\)$", "");
            Ui.put(nextView, TourService.locationOff ? "GPS désactivé" : p == null ? "Le conteur reste à l’écoute." : name);
            String count = TourService.locationOff ? "" : countdown.show(up, android.os.SystemClock.elapsedRealtime());
            Ui.put(countView, count);
            countView.setVisibility(count.isEmpty() ? View.GONE : View.VISIBLE);
            String s = paused ? "Visite en pause" : TourService.locationOff ? "À réactiver à l’arrêt."
                    : TourService.voiceMissing ? "La voix française est à préparer à l’arrêt."
                    : p == null ? "La visite continue. Le prochain lieu viendra à vous."
                    : up != null && up.preparing ? "La voix se prépare."
                    : count.isEmpty() ? "Le récit se déclenchera à l’approche du lieu." : "Temps estimé à votre vitesse actuelle.";
            Ui.put(noteView, s);
            noteView.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
        }
        updateGoal();
        if (map != null && TourService.running) {
            List<NarrationLogic.Poi> places=itineraryPlaces();
            map.update(TourService.driven(),places,TourService.car(),TourService.mapHeading(),TourService.mapSpeed(),TourService.mapFallback());
        }
        if (seek == null) return;

        int length = TourService.duration();
        if (length > 0) seek.setMax(length);
        progressBox.setVisibility(seek.getMax() > 0 ? View.VISIBLE : View.INVISIBLE);
        Ui.put(total, StoryBook.clock(seek.getMax()));
        Ui.put(noteView, paused ? "En pause" : "");
        if (!seeking) {
            seek.setProgress(TourService.position() / 1000 * 1000);
            Ui.put(elapsed, StoryBook.clock(TourService.position()));
        }
    }

    // ---------- démarrage ----------

    private void startRealTour() {
        boolean fine = granted(Manifest.permission.ACCESS_FINE_LOCATION);
        boolean coarse = granted(Manifest.permission.ACCESS_COARSE_LOCATION);
        List<String> needed = new ArrayList<>();
        if (!fine) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
            needed.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (needed.isEmpty() || (coarse && !shouldAskAgain())) {
            launch();
        } else {
            requestPermissions(needed.toArray(new String[0]), REQ_LOCATION);
        }
    }

    /** Évite de redemander sans fin la position exacte si l'utilisateur a choisi l'approximative. */
    private boolean shouldAskAgain() {
        return shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQ_NEARBY) { Nearby.refresh(this); return; }
        if (requestCode != REQ_LOCATION) return;
        if (granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            launch();
        } else if (granted(Manifest.permission.ACCESS_COARSE_LOCATION)) {
            Toast.makeText(this, "Position approximative : les annonces seront moins précises.",
                    Toast.LENGTH_LONG).show();
            launch();
        } else {
            say("Sans localisation, vous pouvez seulement écouter sans rouler. "
                    + "Autorisez la localisation dans les réglages de l'application.");
            new AlertDialog.Builder(this)
                    .setTitle("Localisation refusée")
                    .setMessage("Route Contée a besoin de votre position pour savoir quels lieux raconter.")
                    .setPositiveButton("Ouvrir les réglages", (d, w) -> openAppSettings())
                    .setNegativeButton("Plus tard", null)
                    .show();
        }
    }

    private void launch() {
        if (PrepareService.running) {
            say("Attendez la fin de la préparation ou annulez-la.");
            return;
        }
        {
            LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            String provider = granted(Manifest.permission.ACCESS_FINE_LOCATION)
                    ? LocationManager.GPS_PROVIDER : LocationManager.NETWORK_PROVIDER;
            if (!lm.isProviderEnabled(provider)) {
                say("Activez la localisation puis relancez la visite.");
                openSettings(Settings.ACTION_LOCATION_SOURCE_SETTINGS);
                return;
            }
        }
        Intent intent = new Intent(this, TourService.class);
        try {
            startForegroundService(intent); // appelé depuis l'écran visible
        } catch (Exception e) {
            say("Impossible de démarrer la visite. Réessayez.");
        }
    }

    // ---------- actions secondaires ----------

    private void confirmReset() {
        if (TourService.running) {
            Toast.makeText(this, "Arrêtez la visite avant d’effacer l’historique.", Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Oublier l'historique ?")
                .setMessage("Tous les lieux déjà racontés pourront être racontés à nouveau. "
                        + "Cette action est définitive.")
                .setPositiveButton("Oublier", (d, w) -> {
                    if (TourService.running) return;
                    HistoryStore.clear(this);
                    show(Screen.REGLAGES);
                    Toast.makeText(this, "Historique effacé", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void openVoiceInstall() {
        try {
            startActivity(new Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA));
        } catch (ActivityNotFoundException e) {
            openSettings("com.android.settings.TTS_SETTINGS");
        }
    }

    private void openAppSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null)));
        } catch (ActivityNotFoundException ignored) { }
    }

    private void openSettings(String action) {
        try {
            startActivity(new Intent(action));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Réglage introuvable sur ce téléphone.", Toast.LENGTH_SHORT).show();
        }
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Aucun navigateur disponible.", Toast.LENGTH_SHORT).show();
        }
    }

    private boolean granted(String permission) {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }
}
