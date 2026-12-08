package fr.kubina.jarvis;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

/** Petits sons d'interface fabriqués à la volée (aucun fichier) : démarrage, écoute, réponse, erreur. */
public final class Sons {
    private static final int TAUX = 44100;

    private Sons() { }

    /** Montée « mise sous tension » façon armure. */
    public static void demarrage() {
        jouer(balayage(180, 1400, 0.9f, 0.35f), 0.9f);
    }

    /** Double bip clair : il t'écoute. */
    public static void ecoute() {
        short[] a = ton(880, 0.07f, 0.35f), b = ton(1320, 0.09f, 0.35f);
        short[] s = new short[a.length + b.length + 1500];
        System.arraycopy(a, 0, s, 0, a.length);
        System.arraycopy(b, 0, s, a.length + 1500, b.length);
        jouer(s, 0.25f);
    }

    /** Ping doux : la réponse arrive. */
    public static void reponse() {
        jouer(balayage(1200, 900, 0.18f, 0.25f), 0.3f);
    }

    /** Descente grave : problème. */
    public static void erreur() {
        jouer(balayage(400, 160, 0.35f, 0.3f), 0.4f);
    }

    private static short[] ton(double f, float duree, float vol) {
        return balayage(f, f, duree, vol);
    }

    private static short[] balayage(double f1, double f2, float duree, float vol) {
        int n = Math.round(TAUX * duree);
        short[] s = new short[n];
        double phase = 0;
        for (int i = 0; i < n; i++) {
            double k = (double) i / n;
            double f = f1 + (f2 - f1) * k * k;
            phase += 2 * Math.PI * f / TAUX;
            double enveloppe = Math.min(1, i / (TAUX * 0.01)) * Math.pow(1 - k, 1.6);
            double v = Math.sin(phase) * 0.8 + Math.sin(phase * 2.01) * 0.15 + Math.sin(phase * 0.5) * 0.05;
            s[i] = (short) (v * enveloppe * vol * Short.MAX_VALUE);
        }
        return s;
    }

    private static void jouer(short[] s, float secondes) {
        new Thread(() -> {
            try {
                AudioTrack piste = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                        .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(TAUX).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .setBufferSizeInBytes(s.length * 2).build();
                piste.write(s, 0, s.length);
                piste.play();
                Thread.sleep(Math.round(secondes * 1000) + 100);
                piste.release();
            } catch (Exception ignored) {
                // pas de son d'interface : ce n'est pas grave
            }
        }).start();
    }
}
