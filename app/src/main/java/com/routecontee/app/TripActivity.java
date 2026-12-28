package com.routecontee.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Address;
import android.location.Geocoder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class TripActivity extends Activity {
    private EditText from,to,via;
    private final List<EditText> stepFields=new ArrayList<>();
    private LinearLayout stepsBox;
    private Button addStep;
    private CheckBox pilot;
    private TextView progress,summary;
    private Button prepare,clear,browse,towns;
    private CheckBox enabled,offline;
    private boolean resolving,rendering;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Runnable tick=new Runnable(){public void run(){render();main.postDelayed(this,1000);}};
    private Ui ui;
    private TextView label(LinearLayout page,String text,int size) { return ui.label(page,text,size); }
    private Button button(LinearLayout page,String text) { return ui.action(page,text); }
    private EditText field(LinearLayout parent,String hint,int id) {
        EditText v=new EditText(this);v.setId(id);v.setHint(hint);v.setTypeface(ui.body);v.setTextColor(ui.text);v.setHintTextColor(ui.muted);v.setMinHeight(ui.dp(52));
        v.setTextSize(16);v.setSingleLine();v.setBackground(ui.shape(ui.surface,14,ui.line));v.setPadding(ui.dp(12),ui.dp(10),ui.dp(12),ui.dp(10));v.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_WORDS);parent.addView(v,ui.wide(8));return v;
    }
    private void style(CheckBox box) {box.setTypeface(ui.body);box.setTextSize(16);box.setTextColor(ui.text);box.setMinHeight(ui.dp(48));}
    @Override public void onCreate(Bundle state) {
        Ui.theme(this);super.onCreate(state);ui=new Ui(this);
        LinearLayout page=ui.page(this);
        label(page,"Préparer mon trajet",28);
        label(page,"Téléchargez les récits avant de partir. Un trajet enregistré à la fois, jusqu’à 1 500 km.",16);
        from=field(page,"Départ : ville, pays",R.id.trip_from);to=field(page,"Destination : ville, pays",R.id.trip_to);
        if(state==null){from.setText("Morillon, France");to.setText("Sainte-Hermine, France");}
        via=field(page,"Étapes facultatives, séparées par ;",R.id.trip_via);
        via.setVisibility(android.view.View.GONE);via.setSaveEnabled(false);
        stepsBox=ui.column();page.addView(stepsBox,ui.wide(8));
        addStep=button(page,"Ajouter une étape");addStep.setOnClickListener(v->addStep(""));
        label(page,"Jusqu’à six étapes facultatives. Une étape en ville peut imposer un détour dans son centre.",14);
        if(state!=null){ArrayList<String> saved=state.getStringArrayList("steps");if(saved!=null)for(String value:saved)addStep(value);}
        pilot=new CheckBox(this);pilot.setId(R.id.trip_pilot);pilot.setText("Parcours pilote Morillon → Sainte-Hermine, par la N145 et la D942");style(pilot);page.addView(pilot);
        pilot.setOnCheckedChangeListener((b,v)->{if(v){from.setText("Morillon, France");to.setText("Sainte-Hermine, France");via.setText("");stepFields.clear();stepsBox.removeAllViews();}render();});
        label(page,"Le parcours pilote impose deux passages sur des routes près de Guéret et du Dorat, sans imposer leurs centres-villes. Le calcul reste celui d’OSRM : ce n’est pas une importation du tracé ni du trafic Google Maps.",14);
        prepare=ui.primary("Préparer le trajet");page.addView(prepare,ui.wide(16));prepare.setOnClickListener(v->{
            if(PrepareService.running){stopService(new Intent(this,PrepareService.class));return;}
            if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},20);
            else resolve();
        });
        progress=label(page,"",16);summary=label(page,"",19);
        enabled=new CheckBox(this);enabled.setText("Utiliser les récits de ce trajet pendant la visite");style(enabled);page.addView(enabled);
        enabled.setOnCheckedChangeListener((b,v)->{if(!rendering)TripStore.setEnabled(this,v);});
        offline=new CheckBox(this);offline.setText("Hors ligne uniquement : aucune recherche pendant la visite");style(offline);page.addView(offline);
        offline.setOnCheckedChangeListener((b,v)->{if(!rendering)TripStore.setOfflineOnly(this,v);});
        label(page,"Sans ce dernier choix, les récits téléchargés sont utilisés et la recherche en ligne complète les lieux. Pour écouter sans réseau, installez aussi une voix française hors ligne dans Android.",15);
        browse=button(page,"Voir les récits téléchargés");browse.setOnClickListener(v->showPlaces());
        towns=button(page,"Voir les communes repérées");towns.setOnClickListener(v->showCommunes());
        clear=button(page,"Supprimer le trajet téléchargé");clear.setOnClickListener(v->new AlertDialog.Builder(this).setMessage("Supprimer le trajet et ses récits ? L’historique des lieux entendus sera conservé.").setNegativeButton("Annuler",null).setPositiveButton("Supprimer",(d,w)->{if(!TourService.running && !PrepareService.running && !QwenFiles.running(this)){TripStore.clear(this);render();}}).show());
        button(page,"Réglages de la voix française").setOnClickListener(v->{try{startActivity(new Intent("com.android.settings.TTS_SETTINGS"));}catch(Exception e){startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS));}});
        label(page,"La préparation envoie les villes au service de localisation Android, les points de passage à OSRM/FOSSGIS et des points du parcours à Wikipédia. Les communes sont référencées par l’API Géo publique ; les récits associés sont vérifiés avec les codes INSEE de Wikidata. Les récits sont stockés sur ce téléphone. La recherche dépend de la disponibilité de ces services publics.",14);
        label(page,"Itinéraires OSRM / FOSSGIS · Données © contributeurs OpenStreetMap (ODbL). Référentiel administratif : API Géo (Insee / données géographiques ouvertes, dont OpenStreetMap). Correspondances Wikidata : CC0. Récits Wikipédia (CC BY-SA 4.0), abrégés pour l’oral. Le nombre téléchargé n’est pas le nombre garanti de récits entendus.",14);
        button(page,"OpenStreetMap · consulter / corriger la carte").setOnClickListener(v->open("https://www.openstreetmap.org"));
    }
    private void syncSteps(){List<String> values=new ArrayList<>();for(EditText field:stepFields)if(!field.getText().toString().trim().isEmpty())values.add(field.getText().toString().trim());via.setText(String.join(";",values));}
    private void addStep(String value){
        if(stepFields.size()>=6)return;
        LinearLayout row=ui.row();
        EditText field=new EditText(this);field.setTypeface(ui.body);field.setTextSize(16);field.setTextColor(ui.text);field.setHintTextColor(ui.muted);field.setSingleLine();field.setMinHeight(ui.dp(52));field.setBackground(ui.shape(ui.surface,14,ui.line));field.setPadding(ui.dp(12),ui.dp(10),ui.dp(12),ui.dp(10));field.setText(value);
        stepFields.add(field);field.setHint("Étape "+stepFields.size()+" : ville");row.addView(field,ui.box(0,-2,1,0,0,8,0));
        Button remove=ui.quiet("Retirer");remove.setContentDescription("Retirer cette étape");row.addView(remove,ui.box(-2,52,0,0,0,0,0));
        remove.setOnClickListener(v->{stepFields.remove(field);stepsBox.removeView(row);syncSteps();for(int i=0;i<stepFields.size();i++)stepFields.get(i).setHint("Étape "+(i+1)+" : ville");if(addStep!=null)addStep.setEnabled(stepFields.size()<6);});
        field.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence t,int a,int c,int f){}public void onTextChanged(CharSequence t,int a,int b,int c){syncSteps();}public void afterTextChanged(android.text.Editable e){}});
        stepsBox.addView(row,ui.wide(8));syncSteps();if(addStep!=null)addStep.setEnabled(stepFields.size()<6);
    }
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);ArrayList<String> values=new ArrayList<>();for(EditText field:stepFields)values.add(field.getText().toString());out.putStringArrayList("steps",values);}
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] result){super.onRequestPermissionsResult(code,p,result);if(code==20)resolve();}
    private void resolve() {
        if(resolving || TourService.running || PrepareService.running || QwenFiles.running(this))return;
        final String a=from.getText().toString().trim(),b=to.getText().toString().trim();
        final boolean usePilot=pilot.isChecked();
        final List<String> queries=new ArrayList<>();
        if(!usePilot)for(String q:via.getText().toString().split(";"))if(!q.trim().isEmpty())queries.add(q.trim());
        if(a.isEmpty() || b.isEmpty()){progress.setText("Renseignez le départ et la destination.");return;}
        if(queries.size()>6){progress.setText("Six étapes au maximum.");return;}
        resolving=true;render();progress.setText("Recherche des villes et étapes…");
        worker.execute(()->{
            try {
                List<Address> starts=geocode(a),ends=geocode(b);
                List<List<Address>> options=new ArrayList<>();
                for(String query:queries)options.add(geocode(query));
                main.post(()->{
                    if(isFinishing() || isDestroyed())return;
                    choose("Choisir le départ",starts,start->choose("Choisir la destination",ends,end->{
                        List<Address> selected=new ArrayList<>();
                        if(usePilot){
                            Address first=new Address(Locale.FRANCE);first.setLatitude(46.183395);first.setLongitude(1.872810);first.setAddressLine(0,"N145 près de Guéret");
                            Address second=new Address(Locale.FRANCE);second.setLatitude(46.213272);second.setLongitude(1.079346);second.setAddressLine(0,"D942 près du Dorat");
                            selected.add(first);selected.add(second);confirmDownload(start,end,selected);
                        }else chooseSteps(start,end,options,0,selected);
                    }));
                });
            }catch(Exception e){main.post(()->{resolving=false;if(!isDestroyed()){render();progress.setText("Recherche impossible : "+e.getMessage());}});}
        });
    }
    private void chooseSteps(Address start,Address end,List<List<Address>> options,int at,List<Address> selected) {
        if(at==options.size()){confirmDownload(start,end,selected);return;}
        choose("Étape "+(at+1)+" / "+options.size(),options.get(at),choice->{selected.add(choice);chooseSteps(start,end,options,at+1,selected);});
    }
    private void confirmDownload(Address start,Address end,List<Address> stops) {
        resolving=false;String fromLabel=addressLabel(start),toLabel=addressLabel(end);
        List<String> labels=new ArrayList<>();for(Address step:stops)labels.add(addressLabel(step));String viaLabel=String.join(" → ",labels);
        new AlertDialog.Builder(this).setTitle("Préparer ce trajet ?")
            .setMessage(fromLabel+" → "+toLabel+(viaLabel.isEmpty()?"":"\nVia "+viaLabel)+"\nItinéraire OSRM et sélection de récits près du tracé. Le référentiel des communes est téléchargé au premier usage. La préparation peut prendre plusieurs minutes.")
            .setNegativeButton("Annuler",(d,w)->render())
            .setPositiveButton("Télécharger",(d,w)->startDownload(start,end,fromLabel,toLabel,stops,viaLabel)).show();
        render();
    }
    @SuppressWarnings("deprecation")
    private List<Address> geocode(String query) throws IOException {
        // Coordinates also work on devices without an Android geocoding backend.
        String[] parts=query.split(",");
        if(parts.length==2) try {
            double lat=Double.parseDouble(parts[0].trim()),lon=Double.parseDouble(parts[1].trim());
            if(!Double.isFinite(lat) || !Double.isFinite(lon) || Math.abs(lat)>90 || Math.abs(lon)>180)throw new IOException("Coordonnées invalides");
            Address address=new Address(Locale.FRANCE);address.setLatitude(lat);address.setLongitude(lon);address.setAddressLine(0,query);
            List<Address> result=new ArrayList<>();result.add(address);return result;
        }catch(NumberFormatException ignored) { }
        if(!Geocoder.isPresent())throw new IOException("Service de recherche de villes absent. Utilisez latitude,longitude.");
        List<Address> result=new Geocoder(getApplicationContext(),Locale.FRANCE).getFromLocationName(query,5);
        if(result==null || result.isEmpty())throw new IOException("Ville introuvable. Précisez le pays.");
        return result;
    }
    private String addressLabel(Address a){return a.getAddressLine(0)!=null?a.getAddressLine(0):a.getLatitude()+", "+a.getLongitude();}
    private void choose(String title,List<Address> addresses,java.util.function.Consumer<Address> selected) {
        String[] labels=new String[addresses.size()];for(int i=0;i<labels.length;i++)labels[i]=addressLabel(addresses.get(i));
        new AlertDialog.Builder(this).setTitle(title).setItems(labels,(d,w)->selected.accept(addresses.get(w)))
                .setNegativeButton("Annuler",(d,w)->{resolving=false;render();})
                .setOnCancelListener(d->{resolving=false;render();}).show();
    }
    private void startDownload(Address a,Address b,String aLabel,String bLabel,List<Address> stops,String viaLabel) {
        if(TourService.running || PrepareService.running || QwenFiles.running(this))return;
        Intent i=new Intent(this,PrepareService.class).putExtra("from",aLabel).putExtra("to",bLabel)
                .putExtra("a",a.getLatitude()).putExtra("b",a.getLongitude()).putExtra("c",b.getLatitude()).putExtra("d",b.getLongitude());
        double[] points=new double[stops.size()*2];for(int n=0;n<stops.size();n++){points[n*2]=stops.get(n).getLatitude();points[n*2+1]=stops.get(n).getLongitude();}
        i.putExtra("viaPoints",points).putExtra("viaLabel",viaLabel);
        try{startForegroundService(i);}catch(Exception e){progress.setText("Impossible de démarrer la préparation.");}
    }
    private void render() {
        boolean busy=resolving || PrepareService.running || TourService.running || QwenFiles.running(this);
        prepare.setEnabled(!resolving && !TourService.running && !QwenFiles.running(this));prepare.setText(PrepareService.running?"Annuler le téléchargement":"Préparer le trajet");
        if(!resolving)progress.setText(PrepareService.status);
        TripStore.Trip trip=TripStore.load(this);
        summary.setText(trip==null?"Aucun trajet téléchargé.":trip.summary()+"\nEnregistré le "+DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT,Locale.FRANCE).format(new Date(trip.savedAt)));
        rendering=true;enabled.setChecked(trip!=null && TripStore.enabled(this));offline.setChecked(TripStore.offlineOnly(this));rendering=false;
        enabled.setEnabled(!busy && trip!=null);offline.setEnabled(!busy && trip!=null);clear.setEnabled(!busy && trip!=null);browse.setEnabled(trip!=null);
        addStep.setEnabled(!busy && !pilot.isChecked() && stepFields.size()<6);for(EditText field:stepFields)field.setEnabled(!busy && !pilot.isChecked());
        for(int i=0;i<stepsBox.getChildCount();i++){LinearLayout row=(LinearLayout)stepsBox.getChildAt(i);row.getChildAt(1).setEnabled(!busy && !pilot.isChecked());}
        from.setEnabled(!busy && !pilot.isChecked());to.setEnabled(!busy && !pilot.isChecked());via.setEnabled(!busy && !pilot.isChecked());pilot.setEnabled(!busy);towns.setEnabled(trip!=null && trip.referenceCount>0);
    }
    private void showPlaces() {
        TripStore.Trip trip=TripStore.load(this);if(trip==null)return;
        String[] labels=new String[trip.places.size()];for(int i=0;i<labels.length;i++)labels[i]=trip.places.get(i).title;
        new AlertDialog.Builder(this).setTitle(labels.length+" récits disponibles").setItems(labels,(d,w)->{
            NarrationLogic.Poi p=trip.places.get(w);
            new AlertDialog.Builder(this).setTitle(p.title).setMessage(p.text+"\n\nSource : Wikipédia, texte abrégé (CC BY-SA 4.0).")
                .setPositiveButton("Article et auteurs",(dialog,which)->open("https://fr.wikipedia.org/?curid="+p.id))
                .setNegativeButton("Fermer",null).show();
        }).setNegativeButton("Fermer",null).show();
    }
    private void showCommunes() {
        TripStore.Trip trip=TripStore.load(this);if(trip==null)return;
        String[] names=new String[trip.communes.size()];for(int i=0;i<names.length;i++){Municipality c=trip.communes.get(i);names[i]=c.name+" ("+c.department+")"+(c.articleId>0?" · récit associé":" · référencée");}
        String date=DateFormat.getDateInstance(DateFormat.SHORT,Locale.FRANCE).format(new Date(trip.referenceDate));
        new AlertDialog.Builder(this).setTitle(trip.communes.size()+" communes proches du tracé")
            .setItems(names,(d,w)->{
                Municipality c=trip.communes.get(w);
                String message="Code INSEE : "+c.code+"\nDépartement : "+c.department+"\nCentre à moins de 4 km du tracé calculé. Cela ne signifie pas que la route entre dans son territoire.\nRéférentiel : "+trip.referenceCount+" communes, consulté le "+date+".\n"+(c.articleId>0?"Récit Wikipédia associé par le code INSEE dans Wikidata.":"Aucun récit associé au code INSEE n’a été trouvé. Aucun texte n’est inventé.");
                AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle(c.name).setMessage(message).setNegativeButton("Fermer",null);
                if(c.articleId>0)dialog.setPositiveButton("Lire le récit",(a,b)->{
                    for(NarrationLogic.Poi place:trip.places)if(place.id==c.articleId){new AlertDialog.Builder(this).setTitle(place.title).setMessage(place.text+"\nSource : Wikipédia, texte abrégé (CC BY-SA 4.0).")
                        .setPositiveButton("Article et auteurs",(f,g)->open("https://fr.wikipedia.org/?curid="+place.id)).setNegativeButton("Fermer",null).show();break;}
                });
                dialog.show();
            }).setNegativeButton("Fermer",null).show();
    }
    private void open(String url){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(Exception ignored){}}
    @Override protected void onResume(){super.onResume();main.post(tick);}
    @Override protected void onPause(){main.removeCallbacks(tick);super.onPause();}
    @Override protected void onDestroy(){worker.shutdownNow();main.removeCallbacksAndMessages(null);super.onDestroy();}
}
