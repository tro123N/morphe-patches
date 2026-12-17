package io.github.tro123n.blitzer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.util.Locale;

/**
 * Blitzer.de's voice, vibration and notifications: Android's text-to-speech in German (or English), spoken as
 * navigation guidance so music ducks under it, and silent while Maps' navigation is muted; a short buzz; and a
 * heads-up notification for a warning while Maps is not on the screen.
 */
final class BlitzerVoice {
    private BlitzerVoice() {}

    static final String CHANNEL_WARN = "blitzer_de_warn", CHANNEL_BACKGROUND = "blitzer_de_background";
    private static final int NOTIFY_WARN = 0x5B17;

    private static TextToSpeech tts;
    private static boolean ready;
    private static Cue pending, later, playing;
    private static AudioFocusRequest focus;
    private static int engineGeneration;
    private static long sequence;
    private static String utterance;
    /** "No French voice" said once per start. */
    private static boolean frenchMissingTold;

    private static final AudioAttributes GUIDANCE = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build();

    private static final int ALERT=0, SAMPLE=1, TEST=2, LOST=3, BACK=4;
    private static final long EXPIRY_MS=5000;

    /** Keep the reason for the utterance through both the chime and TTS startup.
     * Check it immediately before playback. All queue/engine state lives on main. */
    private static final class Cue {
        final String text;
        final BlitzerDe.Cam cam;
        final int kind;
        final long at=android.os.SystemClock.elapsedRealtime();
        Cue(int kind,String text,BlitzerDe.Cam cam) {
            this.kind=kind;this.text=text;this.cam=cam;
        }
        boolean valid() {
            long age=android.os.SystemClock.elapsedRealtime()-at;
            if(age<0 || age>EXPIRY_MS || !BlitzerDe.VOICE || Mute.muted()) return false;
            // A deliberate in-settings sample still tests the voice during a temporary mute.
            if(kind==SAMPLE) return !BlitzerWarn.warningActive();
            if(!BlitzerDe.ON || !BlitzerDe.ALERT || !BackgroundMode.allowWarnings() ||
                    BlitzerWarn.countryMuted() || BlitzerDe.MUTED_UNTIL>System.currentTimeMillis()) return false;
            if(kind==ALERT) return BlitzerWarn.audible(cam);
            if(!BlitzerService.running || BlitzerService.stopped || BlitzerWarn.warningActive()) return false;
            if(kind==TEST) return true;
            return Gps.notices && (kind==BACK)==FixPolicy.live(Gps.lastLocation(),android.os.SystemClock.elapsedRealtimeNanos());
        }
    }

    static void warning(BlitzerDe.Cam cam,String text,long delay) {
        queue(new Cue(ALERT,text,cam),delay);
    }

    static void sample(String text,long delay) {
        queue(new Cue(SAMPLE,text,null),delay);
    }

    static void test(String text,long delay) {
        queue(new Cue(TEST,text,null),delay);
    }

    static void position(boolean recovered) {
        if(later!=null || pending!=null || playing!=null) return;
        String text=recovered ? BlitzerDe.t("GPS wieder verfügbar.","GPS restored.")
                : BlitzerDe.t("GPS-Signal verloren. Warnungen pausieren.","GPS signal lost. Alerts paused.");
        queue(new Cue(recovered?BACK:LOST,text,null),0);
    }

    private static void queue(Cue cue,long delay) {
        if(!cue.valid()) return;
        BlitzerDe.MAIN.removeCallbacks(LATER);
        later=null;
        pending=null;
        if(delay<=0) say(cue);
        else {
            later=cue;
            BlitzerDe.MAIN.postDelayed(LATER,delay);
        }
    }

    private static final Runnable LATER=()->{
        Cue cue=later;
        later=null;
        if(cue!=null && cue.valid()) say(cue);
    };
    private static final Runnable START_TIMEOUT=()->{
        if(!ready && tts!=null) resetEngine();
    };
    private static final Runnable SPEECH_TIMEOUT=()->{
        if(utterance!=null) resetEngine();
    };

    /** A passing, withdrawn or now silent warning must not replay over another trip. */
    static void warningEnded() {
        if(later!=null && later.kind==ALERT || pending!=null && pending.kind==ALERT ||
                playing!=null && playing.kind==ALERT) quiet();
    }

    /** Nothing more said. The current announcement stops and any queued one is dropped. */
    static void quiet() {
        BlitzerDe.MAIN.removeCallbacks(LATER);
        later=null;
        pending=null;
        try {
            if(tts!=null && ready) tts.stop();
        } catch(RuntimeException ignored) {}
        release();
    }

    private static void resetEngine() {
        BlitzerDe.MAIN.removeCallbacks(START_TIMEOUT);
        engineGeneration++;
        ready=false;
        pending=null;
        TextToSpeech old=tts;
        tts=null;
        release();
        if(old!=null) try { old.shutdown(); } catch(RuntimeException ignored) {}
    }

    private static void say(Cue cue) {
        Context c=App.context();
        if(c==null) return;
        try {
            if(ready && tts!=null) {
                speak(cue);
                return;
            }
            pending=cue;
            if(tts!=null) return;
            int generation=++engineGeneration;
            // Some engines report failure from inside their constructor, or from a binder thread.
            tts=new TextToSpeech(c.getApplicationContext(),status->
                    BlitzerDe.MAIN.post(()->initialized(generation,status)));
            BlitzerDe.MAIN.postDelayed(START_TIMEOUT,8000L);
        } catch(RuntimeException e) {
            resetEngine();
            BlitzerDe.log("voice: "+e.getClass().getSimpleName());
        }
    }

    private static void initialized(int generation,int status) {
        if(generation!=engineGeneration || tts==null || ready) return;
        BlitzerDe.MAIN.removeCallbacks(START_TIMEOUT);
        if(status!=TextToSpeech.SUCCESS) {
            BlitzerDe.log("voice: text-to-speech not available ("+status+")");
            resetEngine();
            return;
        }
        try {
            tts.setAudioAttributes(GUIDANCE);
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) {}
                @Override public void onDone(String id) { finished(id); }
                @Override public void onError(String id) { finished(id); }
                @Override public void onStop(String id,boolean interrupted) { finished(id); }
            });
            ready=true;
            Cue cue=pending;
            pending=null;
            if(cue!=null) speak(cue);
        } catch(RuntimeException e) {
            resetEngine();
            BlitzerDe.log("voice init: "+e.getClass().getSimpleName());
        }
    }

    /** The voice's language: French with "Français" (German's voice when the phone has no French one), else German or English. */
    private static void language() {
        if (Fr.ON) {
            int r = tts.setLanguage(Locale.FRANCE);
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                BlitzerDe.log("voice: no French voice installed");
                // As said above: the German voice then (whatever the engine had last could be any language).
                tts.setLanguage(Locale.GERMANY);
                if (!frenchMissingTold) {
                    frenchMissingTold = true;
                    Context c = App.context();
                    if (c != null) BlitzerDe.MAIN.post(() -> android.widget.Toast.makeText(c,
                            "Aucune voix française installée – Réglages Android › Synthèse vocale", android.widget.Toast.LENGTH_LONG).show());
                }
            }
            return;
        }
        tts.setLanguage(BlitzerDe.GERMAN ? Locale.GERMANY : Locale.UK);
    }

    private static void speak(Cue cue) {
        Context c=App.context();
        if(c==null || tts==null || !cue.valid()) return;
        language();
        release();
        AudioManager am=(AudioManager)c.getSystemService(Context.AUDIO_SERVICE);
        if(am!=null) {
            AudioFocusRequest request=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(GUIDANCE).build();
            if(am.requestAudioFocus(request)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return;
            focus=request;
        }
        Bundle params=new Bundle();
        params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME,BlitzerDe.VOLUME_PERCENT[BlitzerDe.VOLUME]/100f);
        playing=cue;
        utterance="blitzer-"+(++sequence);
        if(tts.speak(cue.text,TextToSpeech.QUEUE_FLUSH,params,utterance)!=TextToSpeech.SUCCESS) {
            resetEngine();
            return;
        }
        if(cue.kind==LOST) Gps.outageSpoken();
        // A broken TTS provider must not leave the player's audio ducked indefinitely.
        BlitzerDe.MAIN.postDelayed(SPEECH_TIMEOUT,25_000L);
    }

    /** An old onStop from QUEUE_FLUSH must not abandon the next announcement's focus. */
    private static void finished(String id) {
        BlitzerDe.MAIN.post(()->{ if(id!=null && id.equals(utterance)) release(); });
    }

    private static void release() {
        BlitzerDe.MAIN.removeCallbacks(SPEECH_TIMEOUT);
        utterance=null;
        playing=null;
        AudioFocusRequest f=focus;
        focus=null;
        Context c=App.context();
        if(c==null || f==null) return;
        try {
            AudioManager am=(AudioManager)c.getSystemService(Context.AUDIO_SERVICE);
            if(am!=null) am.abandonAudioFocusRequest(f);
        } catch(RuntimeException ignored) {}
    }

    /** A buzz: two long ones for a warning, one short one for the second warning. */
    static void vibrate(boolean shortOne) {
        Context c = App.context();
        if (c == null) return;
        try {
            Vibrator v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) return;
            long[] pattern = shortOne ? new long[]{0, 120} : new long[]{0, 250, 150, 250};
            // As an alarm's: Android drops other vibrations from an app in the background or with the screen off,
            // and where touch vibration is turned down -- the warnings came only now and then.
            android.media.AudioAttributes alarm = new android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_ALARM)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
            v.vibrate(VibrationEffect.createWaveform(pattern, -1), alarm);
        } catch (Throwable t) {
            BlitzerDe.log("vibrate: " + t);
        }
    }

    /** The channels: warnings (heads-up) and the background service's quiet one. */
    static void channels(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        String warnName = "Blitzer.de " + BlitzerDe.t("Warnungen", "warnings"), backName = "Blitzer.de " + BlitzerDe.t("im Hintergrund", "in the background");
        NotificationChannel had = nm.getNotificationChannel(CHANNEL_WARN);
        if (had == null) {
            NotificationChannel warn = new NotificationChannel(CHANNEL_WARN, warnName, NotificationManager.IMPORTANCE_HIGH);
            warn.setSound(null, null);   // the chime and the voice are ours
            warn.enableVibration(false);
            nm.createNotificationChannel(warn);
        } else if (!warnName.contentEquals(had.getName())) {
            // Another language chosen: the name follows (creating it again changes only the name; the user's choices stay).
            nm.createNotificationChannel(new NotificationChannel(CHANNEL_WARN, warnName, had.getImportance()));
        }
        NotificationChannel back = nm.getNotificationChannel(CHANNEL_BACKGROUND);
        if (back == null || !backName.contentEquals(back.getName())) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL_BACKGROUND, backName,
                    back != null ? back.getImportance() : NotificationManager.IMPORTANCE_LOW));
        }
    }

    /** Opens Maps. */
    static PendingIntent openMaps(Context c) {
        Intent open = c.getPackageManager().getLaunchIntentForPackage(c.getPackageName());
        if (open == null) open = new Intent();
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** The language the channels were last made in (by their name's word), null: not yet in this run. */
    private static volatile String channelsFor;

    /** What the warning notification is about now (a camera's id), 0: none. */
    private static long notified, postedAt;
    private static String lastTitle, lastBody;

    /** A warning ([key]: the camera's id) while Maps is not on the screen. */
    static void notify(long key, String title, String text) {
        Context c = App.context();
        if (c == null) return;
        try {
            long now = android.os.SystemClock.elapsedRealtime();
            if (posted && key == notified && now - postedAt < 25_000L
                    && title.equals(lastTitle) && text.equals(lastBody)) return;
            // The channels once per language (not at every fix the warning is written anew: two calls into Android each).
            String lang = BlitzerDe.t("Warnungen", "warnings");
            if (!lang.equals(channelsFor)) {
                channels(c);
                channelsFor = lang;
            }
            // The same warning comes again with each fix (the metres): quietly. Another camera straight after it: the
            // old one goes first, so the new one pops up and sounds as its own (alert-once would keep it silent).
            if (key != notified) {
                NotificationManager old = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
                if (notified != 0 && old != null) old.cancel(NOTIFY_WARN);
                notified = key;
            }
            Notification n = new Notification.Builder(c, CHANNEL_WARN)
                    .setSmallIcon(android.R.drawable.ic_dialog_alert)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setCategory(Notification.CATEGORY_NAVIGATION)
                    .setVisibility(Notification.VISIBILITY_PRIVATE)
                    .setTimeoutAfter(45_000L)
                    .setOnlyAlertOnce(true)
                    .setAutoCancel(true)
                    .setContentIntent(openMaps(c))
                    .build();
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            nm.notify(NOTIFY_WARN, n);
            postedAt = now;
            lastTitle = title;
            lastBody = text;
            posted = true;
        } catch (Throwable t) {
            BlitzerDe.log("notification: " + t);
        }
    }

    /** A warning's notification posted and not taken back yet (true at the start: one may be left from before). */
    private static volatile boolean posted = true;

    static void cancel() {
        // Nothing posted since the last cancel: no call into Android (this comes at every fix while nothing is ahead).
        if (!posted) return;
        posted = false;
        notified = 0;
        postedAt = 0;
        lastTitle = lastBody = null;
        Context c = App.context();
        if (c == null) return;
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(NOTIFY_WARN);
        } catch (Throwable ignored) {
        }
    }
}
