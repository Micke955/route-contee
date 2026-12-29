package com.routecontee.app;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** « Où allez-vous ? » : emporte les récits de la route, puis ouvre Maps ou Waze sur la même destination. */
public final class DestinationActivity extends Activity {
    private static final int REQ_NEAR = 40, REQ_GO = 41, REQ_SPEECH = 42;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Runnable tick = new Runnable() { public void run() { refresh(); main.postDelayed(this, 1000); } };
    private Ui ui;
    private EditText field;
    private Button search;
    private LinearLayout results, card;
    private TextView message, title, estimate, stories;
    private Location here;
    private boolean asked, waze;
    private int request;

    @Override public void onCreate(Bundle state) {
        Ui.theme(this);
        super.onCreate(state);
        ui = new Ui(this);
        LinearLayout page = ui.page(this);
        page.addView(ui.heading("Où allez-vous ?", 34));
        page.addView(ui.note("Je télécharge les récits de toute la route, puis j’ouvre votre GPS sur la même destination.", 15), ui.wide(8));

        card = ui.column();
        card.setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(12));
        card.setBackground(ui.shape(ui.surface, 20, ui.line));
        title = ui.heading("", 26);
        card.addView(title);
        estimate = ui.strong("", 16);
        card.addView(estimate, ui.wide(8));
        stories = ui.note("", 14);
        card.addView(stories, ui.wide(4));
        Button maps = ui.primary("Y aller avec Maps"), other = ui.secondary("Y aller avec Waze"), remove = ui.quiet("Retirer cette destination");
        maps.setOnClickListener(v -> go(false));
        other.setOnClickListener(v -> go(true));
        remove.setOnClickListener(v -> { Destination.clear(this); refresh(); });
        card.addView(maps, ui.wide(14));
        card.addView(other, ui.wide(8));
        card.addView(remove, ui.wide(4));
        page.addView(card, ui.wide(16));

        field = new EditText(this);
        field.setId(R.id.destination);
        field.setHint("Ville, adresse ou lieu");
        field.setTypeface(ui.body); field.setTextSize(17); field.setTextColor(ui.text); field.setHintTextColor(ui.muted);
        field.setSingleLine(); field.setMinHeight(ui.dp(56));
        field.setBackground(ui.shape(ui.surface, 14, ui.line));
        field.setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10));
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        field.setOnEditorActionListener((v, action, event) -> { search(); return true; });
        page.addView(field, ui.wide(16));
        LinearLayout row = ui.row();
        search = ui.primary("Chercher");
        search.setOnClickListener(v -> search());
        Button speak = ui.secondary("Dicter");
        speak.setOnClickListener(v -> speak());
        row.addView(search, ui.box(0, -2, 2, 0, 0, 8, 0));
        row.addView(speak, ui.box(0, 64, 1, 0, 0, 0, 0));
        page.addView(row, ui.wide(8));
        message = ui.strong("", 15);
        message.setVisibility(View.GONE);
        page.addView(message, ui.wide(12));
        results = ui.column();
        page.addView(results, ui.wide(4));

        page.addView(ui.note("Depuis Maps ou Waze, vous pouvez aussi toucher « Partager » sur un lieu, puis choisir Route Contée.", 14), ui.wide(20));
        Button more = ui.quiet("Préparation avancée : étapes et articles Wikipédia");
        more.setOnClickListener(v -> startActivity(new Intent(this, TripActivity.class)));
        page.addView(more, ui.wide(8));
        page.addView(ui.note("La recherche passe par le service de localisation d’Android ou la Base Adresse Nationale (IGN). Votre position et la destination sont envoyées à OSRM / FOSSGIS pour calculer la route. Données © contributeurs OpenStreetMap. Durée estimée sans les bouchons.", 12), ui.wide(12));

        if (!granted(Manifest.permission.ACCESS_COARSE_LOCATION) && !granted(Manifest.permission.ACCESS_FINE_LOCATION) && state == null)
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_NEAR);
        if (state == null) shared(getIntent());
        refresh();
    }
    @Override protected void onNewIntent(Intent intent) { super.onNewIntent(intent); setIntent(intent); shared(intent); }
    @Override protected void onResume() { super.onResume(); locate(); main.post(tick); }
    @Override protected void onPause() { main.removeCallbacks(tick); super.onPause(); }
    @Override protected void onDestroy() { request++; worker.shutdownNow(); main.removeCallbacksAndMessages(null); super.onDestroy(); }

    private boolean granted(String permission) { return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED; }
    private void say(String text) { message.setText(text); message.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE); }

    private void locate() {
        if (asked) return;
        asked = true;
        Nearby.locate(this, l -> { asked = false; if (l != null) here = l; if (!isDestroyed()) refresh(); });
    }

    private void refresh() {
        double[] car = TourService.car();
        if (car != null) { here = new Location("visite"); here.setLatitude(car[0]); here.setLongitude(car[1]); }
        Destination.Goal g = Destination.get(this);
        card.setVisibility(g == null ? View.GONE : View.VISIBLE);
        if (g == null) return;
        if (here == null) locate();
        Destination.refresh(this, here);
        Ui.put(title, g.name);
        String label = here == null ? null : Destination.label(g, new double[]{here.getLatitude(), here.getLongitude()});
        Ui.put(estimate, label != null ? label.replaceAll(" · (\\d\\d:\\d\\d)$", " · arrivée vers $1") : here == null ? "Recherche de votre position…" : "Calcul de la route…");
        Ui.put(stories, g.stories < 0 ? "Recherche des récits de la route…"
                : g.stories == 0 ? "Aucun récit enregistré sur cette route pour le moment."
                : g.ready ? (g.stories == 1 ? "1 récit prêt, même sans réseau." : g.stories + " récits prêts, même sans réseau.")
                : g.stories + " récits sur la route. Vous pouvez partir : le téléchargement continue.");
    }

    // ---------- choix du lieu ----------

    private void search() {
        String query = field.getText().toString().trim();
        if (query.isEmpty()) { say("Écrivez une ville, une adresse ou un lieu."); return; }
        look("Recherche…", () -> Places.search(this, query), false);
    }
    private void shared(Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) return;
        String text = intent.getStringExtra(Intent.EXTRA_TEXT);
        if (text == null || text.trim().isEmpty()) { say("Ce partage ne contient pas de lieu."); return; }
        final String place = text.length() > 4000 ? text.substring(0, 4000) : text;
        look("Lecture du lieu partagé…", () -> Places.shared(this, place), true);
    }
    private interface Search { List<Places.Spot> run() throws IOException; }
    private void look(String waiting, Search what, boolean single) {
        ((InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(field.getWindowToken(), 0);
        results.removeAllViews();
        say(waiting);
        final int mine = ++request;
        worker.execute(() -> {
            List<Places.Spot> found = new ArrayList<>();
            String problem = "Lieu introuvable. Précisez la ville ou le code postal.";
            try { found = what.run(); }
            catch (IOException e) { problem = "Recherche impossible. Vérifiez la connexion, puis réessayez."; }
            final List<Places.Spot> spots = found;
            final String error = problem;
            main.post(() -> {
                if (isDestroyed() || mine != request) return;
                if (spots.isEmpty()) say(error);
                else if (single && spots.size() == 1) choose(spots.get(0));
                else show(spots);
            });
        });
    }
    private void show(List<Places.Spot> spots) {
        say("Choisissez votre destination :");
        for (Places.Spot s : spots) {
            Button b = ui.secondary(s.label);
            b.setGravity(android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.START);
            b.setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(10));
            b.setOnClickListener(v -> choose(s));
            results.addView(b, ui.wide(8));
        }
    }
    private void choose(Places.Spot s) {
        results.removeAllViews();
        say("");
        field.setText("");
        Destination.set(this, s.label, s.lat, s.lon);
        refresh();
        View scroll = (View) card.getParent().getParent();
        scroll.scrollTo(0, 0);
    }
    private void speak() {
        try {
            startActivityForResult(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR").putExtra(RecognizerIntent.EXTRA_PROMPT, "Où allez-vous ?"), REQ_SPEECH);
        } catch (ActivityNotFoundException e) { say("Dictée absente de ce téléphone : utilisez le micro du clavier."); }
    }
    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != REQ_SPEECH || result != RESULT_OK || data == null) return;
        ArrayList<String> heard = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (heard != null && !heard.isEmpty()) { field.setText(heard.get(0)); search(); }
    }

    // ---------- départ ----------

    private void alert(String text) {
        if (!isFinishing() && !isDestroyed()) new android.app.AlertDialog.Builder(this).setMessage(text).setPositiveButton("Compris", null).show();
    }
    private void go(boolean withWaze) {
        waze = withWaze;
        if (Destination.get(this) == null) { refresh(); return; }
        if (TourService.running) { leave(); return; }
        List<String> needed = new ArrayList<>();
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
            needed.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) needed.add(Manifest.permission.POST_NOTIFICATIONS);
        if (needed.isEmpty()) start(); else requestPermissions(needed.toArray(new String[0]), REQ_GO);
    }
    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] granted) {
        super.onRequestPermissionsResult(code, permissions, granted);
        if (code == REQ_NEAR) locate();
        if (code == REQ_GO) start();
    }
    /** La visite d'abord : c'est elle qui raconte pendant que Maps ou Waze guide. */
    private void start() {
        boolean fine = granted(Manifest.permission.ACCESS_FINE_LOCATION);
        if (!fine && !granted(Manifest.permission.ACCESS_COARSE_LOCATION)) { alert("Autorisez la localisation : sans elle, les récits ne peuvent pas se lancer en route."); return; }
        if (PrepareService.running) { alert("Attendez la fin de la préparation du trajet, ou annulez-la."); return; }
        if (!((LocationManager) getSystemService(LOCATION_SERVICE)).isProviderEnabled(fine ? LocationManager.GPS_PROVIDER : LocationManager.NETWORK_PROVIDER)) {
            alert("Activez la localisation du téléphone, puis réessayez.");
            try { startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)); } catch (ActivityNotFoundException ignored) { }
            return;
        }
        try { startForegroundService(new Intent(this, TourService.class)); }
        catch (Exception e) { alert("Impossible de démarrer la visite. Réessayez."); return; }
        waitForTour(30);
    }
    private void waitForTour(int tries) {
        if (TourService.running) { leave(); return; }
        if (tries == 0) { alert("La visite n’a pas démarré. Réessayez."); return; }
        main.postDelayed(() -> waitForTour(tries - 1), 100);
    }
    private void leave() {
        Destination.Goal g = Destination.get(this);
        if (g != null && navigate(this, g, waze)) finish();
        else alert(waze ? "Waze n’est pas installé sur ce téléphone." : "Maps n’est pas installé sur ce téléphone.");
    }
    static boolean navigate(Activity a, Destination.Goal g, boolean waze) {
        String at = String.format(Locale.US, "%.6f,%.6f", g.lat, g.lon);
        Intent i = waze ? new Intent(Intent.ACTION_VIEW, Uri.parse("https://waze.com/ul?ll=" + at + "&navigate=yes")).setPackage("com.waze")
                : new Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + at + "&mode=d")).setPackage("com.google.android.apps.maps");
        try { a.startActivity(i); return true; }
        catch (ActivityNotFoundException | SecurityException e) { return false; }
    }
}
