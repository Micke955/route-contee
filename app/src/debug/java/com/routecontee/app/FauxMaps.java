package com.routecontee.app;
import android.content.*;
import android.media.*;
import android.os.*;
/** Demande le son comme une annonce de navigation, pendant quatre secondes. */
public class FauxMaps extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        AudioManager am=(AudioManager)c.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
        int gain=i.getIntExtra("gain",AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
        AudioFocusRequest r=new AudioFocusRequest.Builder(gain)
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE).build())
            .setOnAudioFocusChangeListener(x->{},new Handler(Looper.getMainLooper())).build();
        am.requestAudioFocus(r);
        new Handler(Looper.getMainLooper()).postDelayed(()->am.abandonAudioFocusRequest(r),4000);
    }
}
