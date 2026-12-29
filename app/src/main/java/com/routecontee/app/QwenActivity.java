package com.routecontee.app;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.media.*;
import android.os.*;
import android.widget.*;
import java.io.*;

public final class QwenActivity extends Activity {
    private TextView status,summary;
    private Button download,test,generate,listen,clear;
    private Spinner voices;
    private CheckBox enabled,automatic;
    private MediaPlayer preview;
    private AudioFocusRequest focus;
    private String pendingMode;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable refresh=new Runnable(){public void run(){render();handler.postDelayed(this,2000);}};
    private Ui ui;
    private TextView text(LinearLayout page,String value,int size){return ui.label(page,value,size);}
    private Button button(LinearLayout page,String value){return ui.action(page,value);}
    private void style(CheckBox box){box.setTypeface(ui.body);box.setTextSize(16);box.setTextColor(ui.text);box.setMinHeight(ui.dp(48));}
    @Override public void onCreate(Bundle state){
        Ui.theme(this);super.onCreate(state);ui=new Ui(this);LinearLayout page=ui.page(this);
        text(page,"Avancé · Voix Qwen",27);
        text(page,"Préparez les voix sur ce téléphone, avant le départ. Commencez par un essai court. Les récits déjà enregistrés de la bibliothèque gardent leur voix actuelle.",16);
        download=button(page,"1. Télécharger / reprendre le modèle · 860 Mo");download.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Télécharger Qwen ?").setMessage("Environ 860 Mo depuis Hugging Face. Privilégiez le Wi-Fi et gardez au moins 1,5 Go libres. Une interruption permet de reprendre le téléchargement.").setNegativeButton("Annuler",null).setPositiveButton("Télécharger",(d,w)->launch("download")).show());
        text(page,"Les timbres Ryan et Serena lisent le français, mais leur accent de France n’est pas garanti.",15);
        text(page,"Voix du récit en français",18);voices=new Spinner(this);voices.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"Ryan · homme","Serena · femme"}));voices.setMinimumHeight(ui.dp(48));voices.setSelection("serena".equals(QwenFiles.voice(this))?1:0);page.addView(voices);
        voices.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onNothingSelected(android.widget.AdapterView<?> a){}public void onItemSelected(android.widget.AdapterView<?> a,android.view.View v,int p,long id){getSharedPreferences("qwen",0).edit().putString("voice",p==1?"serena":"ryan").apply();}});
        test=button(page,"2. Générer un essai court");test.setOnClickListener(v->launch("test"));
        listen=button(page,"Écouter l’essai");listen.setOnClickListener(v->playPreview());
        generate=button(page,"3. Générer / reprendre les voix du trajet");generate.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Préparer les voix Qwen ?").setMessage("À faire chez vous, la veille par exemple : téléphone branché, posé à l’air libre, sans coque. Le calcul fait des pauses quand le téléphone chauffe, puis reprend tout seul. Le temps restant s’affiche. Selon le nombre de récits, cela peut durer plusieurs heures. Les récits déjà terminés pour cette voix seront réutilisés. Vous pouvez arrêter puis reprendre.").setNegativeButton("Annuler",null).setPositiveButton("Générer",(d,w)->launch("trip")).show());
        button(page,"Arrêter le téléchargement ou le calcul").setOnClickListener(v->stopService(new Intent(this,QwenService.class)));
        enabled=new CheckBox(this);enabled.setText("Utiliser les récits Qwen déjà prêts pendant la visite");style(enabled);enabled.setChecked(QwenFiles.enabled(this));page.addView(enabled);
        enabled.setOnCheckedChangeListener((b,v)->getSharedPreferences("qwen",0).edit().putBoolean("enabled",v).apply());
        automatic=new CheckBox(this);automatic.setText("Qwen à la place de la voix Android · calculer en route ce qui manque");style(automatic);automatic.setChecked(QwenFiles.automatic(this));page.addView(automatic);
        automatic.setOnCheckedChangeListener((b,v)->{getSharedPreferences("qwen",0).edit().putBoolean(QwenFiles.AUTOMATIC,v).apply();if(v)enabled.setChecked(true);});
        summary=text(page,"",16);
        LinearLayout details=ui.column();
        Button detailToggle=button(page,"Afficher les détails techniques");
        details.setVisibility(android.view.View.GONE);page.addView(details,ui.wide(8));
        status=text(details,"",15);
        detailToggle.setOnClickListener(v->{boolean show=details.getVisibility()!=android.view.View.VISIBLE;details.setVisibility(show?android.view.View.VISIBLE:android.view.View.GONE);detailToggle.setText(show?"Masquer les détails techniques":"Afficher les détails techniques");});
        text(details,"En mode automatique, Qwen prépare les prochains récits et toutes les introductions sur ce téléphone. L’avance visée commence à 5 minutes et augmente selon le temps de calcul mesuré, jusqu’à 30 minutes. Les huit fragments d’introduction sont générés une fois par voix : le premier démarrage peut donc être long. Le côté et la distance sont choisis au moment de la lecture. Un seul calcul à la fois, sans bloquer le GPS. Un récit prêt trop tard est ignoré ; il n’y a pas de voix Android en secours dans ce mode. Quand le téléphone chauffe, Qwen fait une pause puis reprend toute seule. Pour chauffer le moins possible en voiture, générez les voix du trajet avant de partir. Sans mode automatique, les récits prêts peuvent encore être lus avec les introductions et le secours Android.",15);
        clear=button(details,"Supprimer le modèle et les audios Qwen");clear.setOnClickListener(v->new AlertDialog.Builder(this).setMessage("Supprimer environ 860 Mo de modèles et les audios Qwen ? Les textes du trajet et l’historique sont conservés.").setNegativeButton("Annuler",null).setPositiveButton("Supprimer",(d,w)->{if(!busy()){QwenFiles.deleteFiles(QwenFiles.models(this));QwenFiles.deleteFiles(QwenFiles.audio(this));enabled.setChecked(false);automatic.setChecked(false);render();}}).show());
        text(details,"Modèle Qwen3-TTS 0.6B CustomVoice quantifié : Apache 2.0. Moteur qwen3-tts.cpp / GGML : MIT. L’application télécharge les fichiers publics du modèle sur Hugging Face ; les textes et la voix sont ensuite traités uniquement sur votre téléphone.",14);
        button(details,"Licences du moteur et du modèle").setOnClickListener(v->{try(InputStream in=getAssets().open("qwen-notices.txt")){java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();byte[] buffer=new byte[4096];int n;while((n=in.read(buffer))!=-1)out.write(buffer,0,n);String t=new String(out.toByteArray(),java.nio.charset.StandardCharsets.UTF_8);new AlertDialog.Builder(this).setTitle("Licences Qwen").setMessage(t).setPositiveButton("Fermer",null).show();}catch(Exception ignored){}});
    }
    private boolean busy(){return QwenFiles.running(this) || TourService.running || PrepareService.running;}
    private void launch(String mode){
        if(busy())return;stopPreview();pendingMode=mode;
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},30);return;}
        begin();
    }
    private void begin(){if(pendingMode==null || busy())return;String mode=pendingMode;pendingMode=null;try{startForegroundService(new Intent(this,QwenService.class).putExtra("mode",mode).putExtra("voice",QwenFiles.voice(this)));}catch(Exception e){status.setText("Impossible de lancer Qwen.");}}
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] result){super.onRequestPermissionsResult(code,p,result);if(code==30)begin();}
    private void render(){
        boolean busy=busy();TripStore.Trip trip=TripStore.load(this);boolean ready=QwenFiles.modelsReady(this);
        download.setEnabled(!busy && !ready);test.setEnabled(!busy && ready);generate.setEnabled(!busy && ready && trip!=null);
        voices.setEnabled(!busy);clear.setEnabled(!busy);enabled.setEnabled(!busy);automatic.setEnabled(!busy);
        listen.setEnabled(!busy && QwenFiles.ready(new File(QwenFiles.audio(this),"sample-"+QwenFiles.voice(this)+".wav")));
        summary.setText(QwenFiles.running(this)?"Préparation en cours. Vous pouvez suivre son avancement dans les détails.":ready?"Modèle prêt : vous pouvez générer un essai.":"Commencez par télécharger le modèle, puis faites un essai.");
        status.setText((ready?"Modèle installé · mémoire réduite":"Modèle non installé")+"\n"+QwenFiles.memoryStatus(this)+"\n"+QwenFiles.readyCount(this,trip)+" / "+(trip==null?0:trip.places.size())+" récits prêts pour la voix choisie\n"+(TourService.running && QwenFiles.automatic(this)?TourService.lastStatus:QwenFiles.state(this)));
    }
    private void playPreview(){
        stopPreview();AudioManager audio=(AudioManager)getSystemService(AUDIO_SERVICE);
        AudioAttributes attrs=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
        focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attrs).setOnAudioFocusChangeListener(change->{if(change<0)stopPreview();}).build();
        if(audio.requestAudioFocus(focus)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED){focus=null;return;}
        try {preview=new MediaPlayer();preview.setAudioAttributes(attrs);preview.setDataSource(new File(QwenFiles.audio(this),"sample-"+QwenFiles.voice(this)+".wav").getPath());preview.setOnPreparedListener(MediaPlayer::start);preview.setOnCompletionListener(p->stopPreview());preview.setOnErrorListener((p,a,b)->{stopPreview();return true;});preview.prepareAsync();}
        catch(Exception e){stopPreview();status.setText("Essai audio illisible : régénérez-le.");}
    }
    private void stopPreview(){if(preview!=null){preview.release();preview=null;}if(focus!=null){((AudioManager)getSystemService(AUDIO_SERVICE)).abandonAudioFocusRequest(focus);focus=null;}}
    @Override protected void onResume(){super.onResume();handler.post(refresh);}
    @Override protected void onPause(){handler.removeCallbacks(refresh);stopPreview();super.onPause();}
}
