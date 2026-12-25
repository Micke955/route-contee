package com.routecontee.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Écran principal : gros boutons utilisables en voiture, état de la visite
 * et historique des lieux racontés (avec lien vers l'article Wikipédia).
 */
public class MainActivity extends Activity {

    private static final int REQ_LOCATION = 1;
    private static final int REQ_NOTIF_SIM = 2;

    private static final int GREEN = Color.rgb(46, 125, 90);
    private static final int RED = Color.rgb(170, 60, 60);
    private static final int BLUE = Color.rgb(60, 80, 120);
    private static final int GREY = Color.rgb(170, 180, 190);
    private static final int AMBER = Color.rgb(255, 200, 90);

    private TextView statusView;
    private Button startButton;
    private Button simButton;
    private LinearLayout controls;
    private Button pauseButton;
    private Button replayButton;
    private Button skipButton;
    private Button tripButton;
    private Button qwenButton;
    private android.widget.Spinner storyPause;
    private TextView tripSummary;
    private Button voiceButton;
    private Button locationButton;
    private android.widget.CheckBox wikipediaBox;
    private LinearLayout historyList;
    private int shownHistorySize = -1;
    private boolean receiverRegistered = false;
    private final android.os.Handler qwenPoll = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable qwenRefresh = new Runnable() { public void run() { refresh(); qwenPoll.postDelayed(this, 2000); } };

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refresh();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        int pad = dp(20);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, dp(36), pad, dp(12));
        root.setBackgroundColor(Color.rgb(18, 22, 28));

        root.addView(text("Route Contée", 32, Color.WHITE, true));
        root.addView(text("Votre guide audio pour la route", 16, GREY, false));

        statusView = text("", 17, AMBER, false);
        statusView.setPadding(0, dp(16), 0, dp(12));
        root.addView(statusView);

        voiceButton = smallButton("Installer la voix française");
        voiceButton.setOnClickListener(v -> openVoiceInstall());
        root.addView(voiceButton);

        locationButton = smallButton("Activer la localisation du téléphone");
        locationButton.setOnClickListener(v -> openSettings(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
        root.addView(locationButton);

        startButton = bigButton();
        startButton.setOnClickListener(v -> {
            if (TourService.running) {
                stopService(new Intent(this, TourService.class));
            } else {
                startRealTour();
            }
        });
        root.addView(startButton, buttonParams());

        controls = new LinearLayout(this);
        pauseButton = controlButton("Pause", () -> TourService.paused ? TourService.ACTION_RESUME : TourService.ACTION_PAUSE);
        replayButton = controlButton("Réécouter", () -> TourService.ACTION_REPLAY);
        skipButton = controlButton("Passer", () -> TourService.ACTION_SKIP);
        root.addView(controls);

        simButton = bigButton();
        simButton.setText("Simulation Morillon → Sainte-Hermine");
        setButtonColor(simButton, BLUE);
        simButton.setOnClickListener(v -> startSimulation());
        root.addView(simButton, buttonParams());

        TextView simNote = text("Lecture continue des lieux Morillon → Sainte-Hermine, sans durée imposée. Sans GPS, "
                + "Récits et voix inclus, sans Internet.", 13, GREY, false);
        simNote.setPadding(0, dp(6), 0, 0);
        root.addView(simNote);

        tripButton = smallButton("Préparer / gérer mon trajet");
        tripButton.setMinHeight(dp(56));
        tripButton.setOnClickListener(v -> startActivity(new Intent(this, TripActivity.class)));
        root.addView(tripButton);
        tripSummary = text("", 14, GREY, false);
        root.addView(tripSummary);
        qwenButton = smallButton("Voix Qwen · préparer sur ce téléphone");
        qwenButton.setMinHeight(dp(56));
        qwenButton.setOnClickListener(v -> startActivity(new Intent(this, QwenActivity.class)));
        root.addView(qwenButton);
        root.addView(text("Pause minimale entre les récits (visite réelle)",14,GREY,false));
        storyPause = new android.widget.Spinner(this);
        storyPause.setAdapter(new android.widget.ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Rapproché · 15 secondes","Équilibré · 1 minute","Tranquille · 3 minutes"}));
        storyPause.setSelection(getSharedPreferences("tour-options",0).getInt("pause",0));
        storyPause.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(android.widget.AdapterView<?> a) { }
            public void onItemSelected(android.widget.AdapterView<?> a,View view,int position,long id) {
                getSharedPreferences("tour-options",0).edit().putInt("pause",position).apply();
            }
        });
        root.addView(storyPause);
        wikipediaBox = new android.widget.CheckBox(this);
        wikipediaBox.setText("Ajouter des lieux Wikipédia entre les récits du conteur");
        wikipediaBox.setTextColor(Color.WHITE);
        wikipediaBox.setTextSize(15);
        wikipediaBox.setMinHeight(dp(48));
        wikipediaBox.setChecked(getSharedPreferences("tour-options",0).getBoolean("wikipedia",true));
        wikipediaBox.setOnCheckedChangeListener((box,on)->getSharedPreferences("tour-options",0).edit().putBoolean("wikipedia",on).apply());
        root.addView(wikipediaBox);
        root.addView(text("Décoché : seulement les récits enregistrés du trajet Morillon ↔ Sainte-Hermine, sans Internet. Ailleurs, l’application reste silencieuse.",13,GREY,false));

        TextView historyTitle = text("Déjà raconté", 19, Color.WHITE, true);
        historyTitle.setPadding(0, dp(20), 0, dp(6));
        root.addView(historyTitle);

        historyList = new LinearLayout(this);
        historyList.setOrientation(LinearLayout.VERTICAL);
        root.addView(historyList);

        TextView attribution = text("Hors récits du conteur, textes tirés de Wikipédia (licence CC BY-SA 4.0). "
                + "Touchez un lieu pour en savoir plus.", 12, GREY, false);
        attribution.setPadding(0, dp(8), 0, 0);
        root.addView(attribution);

        Button reset = smallButton("Oublier les lieux déjà racontés");
        reset.setOnClickListener(v -> confirmReset());
        root.addView(reset);

        ScrollView page = new ScrollView(this);
        page.addView(root);
        setContentView(page);
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter filter = new IntentFilter(TourService.ACTION_UPDATE);
        // Méthode à drapeaux disponible dès Android 8 (minSdk 26) ; le drapeau est ignoré avant Android 13.
        registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        receiverRegistered = true;
        qwenPoll.post(qwenRefresh);
        shownHistorySize = -1; // force le rafraîchissement
        refresh();
    }

    @Override
    protected void onPause() {
        qwenPoll.removeCallbacks(qwenRefresh);
        if (receiverRegistered) {
            unregisterReceiver(receiver);
            receiverRegistered = false;
        }
        super.onPause();
    }

    private void refresh() {
        statusView.setText(QwenFiles.running(this) ? QwenFiles.state(this) : PrepareService.running ? PrepareService.status : TourService.lastStatus);
        TripStore.Trip trip = TripStore.load(this);
        tripSummary.setText(trip == null ? "Aucun trajet téléchargé" : trip.summary()
                + (TripStore.enabled(this) ? (TripStore.offlineOnly(this) ? " · hors ligne uniquement" : " · complément en ligne activé") : " · non utilisé"));
        tripButton.setText(PrepareService.running ? "Voir / annuler le téléchargement" : "Préparer / gérer mon trajet");
        boolean running = TourService.running;
        storyPause.setEnabled(!running);
        wikipediaBox.setEnabled(!running);
        startButton.setText(running
                ? (TourService.simulating ? "Arrêter la simulation" : "Arrêter la visite")
                : "Démarrer la visite");
        setButtonColor(startButton, running ? RED : GREEN);
        simButton.setEnabled(!running && !PrepareService.running && !QwenFiles.running(this));
        startButton.setEnabled(!PrepareService.running && !QwenFiles.running(this));
        simButton.setAlpha(running ? 0.4f : 1f);
        controls.setVisibility(running ? View.VISIBLE : View.GONE);
        pauseButton.setText(TourService.paused ? "Reprendre" : "Pause");
        enable(replayButton, TourService.canReplay);
        enable(skipButton, TourService.narrating);
        voiceButton.setVisibility(TourService.voiceMissing ? View.VISIBLE : View.GONE);
        locationButton.setVisibility(running && TourService.locationOff ? View.VISIBLE : View.GONE);
        refreshHistory();
    }

    private void refreshHistory() {
        List<HistoryStore.Entry> items = HistoryStore.entries(this);
        if (items.size() == shownHistorySize) return; // évite de reconstruire la liste à chaque état
        shownHistorySize = items.size();
        historyList.removeAllViews();
        if (items.isEmpty()) {
            historyList.addView(text("Rien pour l'instant. Les lieux racontés apparaîtront ici.",
                    15, GREY, false));
            return;
        }
        SimpleDateFormat fmt = new SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE);
        int shown = 0;
        for (int i = items.size() - 1; i >= 0 && shown < 300; i--, shown++) {
            HistoryStore.Entry e = items.get(i);
            TextView row = text(fmt.format(new Date(e.time)) + "  " + e.title + "  ↗",
                    16, Color.rgb(200, 215, 230), false);
            row.setPadding(0, dp(10), 0, dp(10));
            row.setOnClickListener(v -> openUrl(e.url()));
            historyList.addView(row);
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
            launch(false);
        } else {
            requestPermissions(needed.toArray(new String[0]), REQ_LOCATION);
        }
    }

    /** Évite de redemander sans fin la position exacte si l'utilisateur a choisi l'approximative. */
    private boolean shouldAskAgain() {
        return shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION);
    }

    private void startSimulation() {
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF_SIM);
        } else {
            launch(true);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQ_NOTIF_SIM) {
            launch(true); // la notification est facultative
            return;
        }
        if (requestCode != REQ_LOCATION) return;
        if (granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            launch(false);
        } else if (granted(Manifest.permission.ACCESS_COARSE_LOCATION)) {
            Toast.makeText(this, "Position approximative : les annonces seront moins précises.",
                    Toast.LENGTH_LONG).show();
            launch(false);
        } else {
            statusView.setText("Sans localisation, seule la simulation est possible. "
                    + "Vous pouvez autoriser la localisation dans les réglages de l'application.");
            new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle("Localisation refusée")
                    .setMessage("Route Contée a besoin de votre position pour savoir quels lieux raconter.")
                    .setPositiveButton("Ouvrir les réglages", (d, w) -> openAppSettings())
                    .setNegativeButton("Plus tard", null)
                    .show();
        }
    }

    private void launch(boolean simulate) {
        if (PrepareService.running || QwenFiles.running(this)) {
            statusView.setText("Attendez la fin de la préparation ou annulez-la.");
            return;
        }
        if (!simulate) {
            LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            String provider = granted(Manifest.permission.ACCESS_FINE_LOCATION)
                    ? LocationManager.GPS_PROVIDER : LocationManager.NETWORK_PROVIDER;
            if (!lm.isProviderEnabled(provider)) {
                TourService.lastStatus = "Activez la localisation puis relancez la visite.";
                statusView.setText(TourService.lastStatus);
                openSettings(Settings.ACTION_LOCATION_SOURCE_SETTINGS);
                return;
            }
        }
        Intent intent = new Intent(this, TourService.class);
        intent.putExtra(TourService.EXTRA_SIMULATE, simulate);
        try {
            startForegroundService(intent); // appelé depuis l'écran visible
            statusView.setText("Démarrage…");
        } catch (Exception e) {
            statusView.setText("Impossible de démarrer la visite. Réessayez.");
        }
    }

    // ---------- actions secondaires ----------

    private void confirmReset() {
        if (TourService.running) {
            Toast.makeText(this, "Arrêtez la visite avant d’effacer l’historique.", Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Oublier l'historique ?")
                .setMessage("Tous les lieux déjà racontés pourront être racontés à nouveau. "
                        + "Cette action est définitive.")
                .setPositiveButton("Oublier", (d, w) -> {
                    if (TourService.running) return;
                    HistoryStore.clear(this);
                    shownHistorySize = -1;
                    refresh();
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

    // ---------- petites aides d'interface ----------

    private boolean granted(String permission) {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button bigButton() {
        Button b = new Button(this);
        b.setTextSize(22);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setGravity(Gravity.CENTER);
        return b;
    }

    private Button controlButton(String label, java.util.function.Supplier<String> action) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(16);
        b.setAllCaps(false);
        b.setMaxLines(1);
        b.setPadding(0, 0, 0, 0);
        b.setTextColor(Color.WHITE);
        setButtonColor(b, BLUE);
        b.setOnClickListener(v -> {
            if (TourService.running) startService(new Intent(this, TourService.class).setAction(action.get()));
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(60), 1);
        lp.setMargins(dp(3), dp(12), dp(3), 0);
        controls.addView(b, lp);
        return b;
    }

    private void enable(Button b, boolean on) {
        b.setEnabled(on);
        b.setAlpha(on ? 1f : 0.4f);
    }

    private Button smallButton(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(AMBER);
        b.setBackgroundColor(Color.TRANSPARENT);
        return b;
    }

    private void setButtonColor(Button b, int color) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(18));
        b.setBackground(bg);
    }

    private LinearLayout.LayoutParams buttonParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(92));
        lp.topMargin = dp(12);
        return lp;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
