package fr.kubina.jarvis;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.text.InputType;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Jarvis sur le téléphone : tu parles, ta demande part à Jarvis sur ton PC, il répond avec sa voix.
 * Peut être choisi comme « Appli d'assistant numérique » (à la place de Gemini / Bixby).
 */
public class MainActivity extends Activity {

    private static final int CYAN = Color.parseColor("#29D3FF");
    private static final int TEXTE = Color.parseColor("#DDE7F0");
    private static final int GRIS = Color.parseColor("#7C8A99");
    private static final int DEMANDE_MICRO = 42;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService reseau = Executors.newSingleThreadExecutor();

    private SharedPreferences prefs;
    private TextView etat;
    private LinearLayout fil;
    private ScrollView defilement;
    private Button micro;
    private EditText saisie;
    private LinearLayout reglages;
    private EditText champAdresse, champCode;

    private SpeechRecognizer oreille;
    private TextToSpeech voixLocale;
    private MediaPlayer lecteur;
    private boolean ecoute = false;
    private boolean conversation = false;   // après une réponse, il réécoute (comme sur le PC)

    // ------------------------------------------------------------------ cycle de vie
    @Override
    protected void onCreate(Bundle sauvegarde) {
        super.onCreate(sauvegarde);
        prefs = getSharedPreferences("jarvis", MODE_PRIVATE);
        construireEcran();
        voixLocale = new TextToSpeech(this, statut -> {
            if (statut == TextToSpeech.SUCCESS) voixLocale.setLanguage(Locale.FRANCE);
        });
        if (adresse().isEmpty() || code().isEmpty()) {
            reglages.setVisibility(View.VISIBLE);
            ajouterBulle("Bienvenue ! Mets l'adresse de ton PC et le code secret (Jarvis les a dits au démarrage, "
                    + "ils sont aussi dans telephone_code.txt), puis touche Enregistrer.", false);
        } else {
            traiterIntention(getIntent());
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        traiterIntention(intent);
    }

    private void traiterIntention(Intent intent) {
        String action = intent == null ? null : intent.getAction();
        boolean assistant = Intent.ACTION_ASSIST.equals(action) || Intent.ACTION_VOICE_COMMAND.equals(action);
        if (assistant && !adresse().isEmpty()) {
            conversation = true;
            ui.postDelayed(this::ecouter, 250);   // appui long sur le bouton : il écoute tout de suite
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        conversation = false;
        arreterEcoute();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (oreille != null) oreille.destroy();
        if (voixLocale != null) voixLocale.shutdown();
        if (lecteur != null) lecteur.release();
        reseau.shutdownNow();
    }

    // ------------------------------------------------------------------ écran
    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable cadre(int fond, int bord, int rayon) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fond);
        g.setCornerRadius(dp(rayon));
        if (bord != 0) g.setStroke(dp(1), bord);
        return g;
    }

    private void construireEcran() {
        LinearLayout racine = new LinearLayout(this);
        racine.setOrientation(LinearLayout.VERTICAL);
        racine.setPadding(dp(16), dp(20), dp(16), dp(16));

        LinearLayout entete = new LinearLayout(this);
        entete.setGravity(Gravity.CENTER_VERTICAL);
        TextView titre = new TextView(this);
        titre.setText("J.A.R.V.I.S.");
        titre.setTextColor(CYAN);
        titre.setTextSize(22);
        titre.setTypeface(Typeface.DEFAULT_BOLD);
        titre.setLetterSpacing(0.15f);
        entete.addView(titre, new LinearLayout.LayoutParams(0, -2, 1));
        Button bReglages = new Button(this);
        bReglages.setText("⚙");
        bReglages.setTextColor(CYAN);
        bReglages.setBackground(cadre(Color.TRANSPARENT, 0, 20));
        bReglages.setOnClickListener(v -> reglages.setVisibility(
                reglages.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        entete.addView(bReglages, new LinearLayout.LayoutParams(dp(48), dp(48)));
        racine.addView(entete);

        etat = new TextView(this);
        etat.setTextColor(GRIS);
        etat.setTextSize(13);
        etat.setText("Prêt");
        racine.addView(etat);

        // Réglages : adresse du PC + code secret
        reglages = new LinearLayout(this);
        reglages.setOrientation(LinearLayout.VERTICAL);
        reglages.setVisibility(View.GONE);
        reglages.setPadding(dp(12), dp(12), dp(12), dp(12));
        reglages.setBackground(cadre(Color.parseColor("#0C1422"), Color.parseColor("#1E3A55"), 14));
        champAdresse = champ("Adresse du PC (ex. 192.168.1.20:8765)", adresse(), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        champCode = champ("Code secret (telephone_code.txt)", code(), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        reglages.addView(champAdresse);
        reglages.addView(champCode);
        LinearLayout boutons = new LinearLayout(this);
        Button enregistrer = bouton("Enregistrer");
        enregistrer.setOnClickListener(v -> enregistrerReglages());
        Button assistant = bouton("Mettre Jarvis à la place de Gemini");
        assistant.setOnClickListener(v -> ouvrirReglagesAssistant());
        boutons.addView(enregistrer, new LinearLayout.LayoutParams(0, -2, 1));
        boutons.addView(assistant, new LinearLayout.LayoutParams(0, -2, 2));
        reglages.addView(boutons);
        LinearLayout.LayoutParams pr = new LinearLayout.LayoutParams(-1, -2);
        pr.topMargin = dp(10);
        racine.addView(reglages, pr);

        // Fil de la conversation
        defilement = new ScrollView(this);
        fil = new LinearLayout(this);
        fil.setOrientation(LinearLayout.VERTICAL);
        fil.setPadding(0, dp(8), 0, dp(8));
        defilement.addView(fil);
        racine.addView(defilement, new LinearLayout.LayoutParams(-1, 0, 1));

        // Saisie texte + gros bouton micro
        LinearLayout bas = new LinearLayout(this);
        bas.setGravity(Gravity.CENTER_VERTICAL);
        saisie = champ("Écris à Jarvis…", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        saisie.setImeOptions(EditorInfo.IME_ACTION_SEND);
        saisie.setOnEditorActionListener((v, id, ev) -> {
            String t = saisie.getText().toString().trim();
            if (!t.isEmpty()) {
                saisie.setText("");
                conversation = false;
                envoyer(t);
            }
            return true;
        });
        bas.addView(saisie, new LinearLayout.LayoutParams(0, -2, 1));
        micro = new Button(this);
        micro.setText("🎙");
        micro.setTextSize(26);
        micro.setTextColor(Color.BLACK);
        micro.setBackground(cadre(CYAN, 0, 40));
        micro.setOnClickListener(v -> {
            if (ecoute) {
                arreterEcoute();
            } else {
                conversation = true;
                ecouter();
            }
        });
        LinearLayout.LayoutParams pm = new LinearLayout.LayoutParams(dp(76), dp(76));
        pm.leftMargin = dp(10);
        bas.addView(micro, pm);
        racine.addView(bas);

        setContentView(racine);
    }

    private EditText champ(String indice, String valeur, int type) {
        EditText e = new EditText(this);
        e.setHint(indice);
        e.setText(valeur);
        e.setInputType(type);
        e.setSingleLine(true);
        e.setTextColor(TEXTE);
        e.setHintTextColor(GRIS);
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        e.setBackground(cadre(Color.parseColor("#0C1422"), Color.parseColor("#1E3A55"), 12));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin = dp(8);
        e.setLayoutParams(p);
        return e;
    }

    private Button bouton(String texte) {
        Button b = new Button(this);
        b.setText(texte);
        b.setAllCaps(false);
        b.setTextColor(CYAN);
        b.setBackground(cadre(Color.TRANSPARENT, CYAN, 12));
        return b;
    }

    private void ajouterBulle(String texte, boolean moi) {
        TextView t = new TextView(this);
        t.setText(texte);
        t.setTextSize(16);
        t.setTextColor(moi ? Color.BLACK : TEXTE);
        t.setPadding(dp(14), dp(10), dp(14), dp(10));
        t.setBackground(cadre(moi ? CYAN : Color.parseColor("#101B2B"), moi ? 0 : Color.parseColor("#1E3A55"), 16));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.topMargin = dp(8);
        p.gravity = moi ? Gravity.END : Gravity.START;
        if (moi) p.leftMargin = dp(48); else p.rightMargin = dp(48);
        fil.addView(t, p);
        defilement.post(() -> defilement.fullScroll(View.FOCUS_DOWN));
    }

    private void montrerEtat(String texte) {
        ui.post(() -> etat.setText(texte));
    }

    // ------------------------------------------------------------------ réglages
    private String adresse() {
        return prefs.getString("adresse", "").trim();
    }

    private String code() {
        return prefs.getString("code", "").trim();
    }

    private void enregistrerReglages() {
        String a = champAdresse.getText().toString().trim().replaceFirst("^https?://", "").replaceAll("/+$", "");
        if (!a.isEmpty() && !a.contains(":")) a = a + ":8765";
        prefs.edit().putString("adresse", a).putString("code", champCode.getText().toString().trim()).apply();
        champAdresse.setText(a);
        montrerEtat("Vérification de la connexion…");
        reseau.execute(() -> {
            try {
                JSONObject r = requete("GET", "/ping", null);
                ui.post(() -> {
                    reglages.setVisibility(View.GONE);
                    ajouterBulle("Connecté à " + r.optString("nom", "Jarvis") + " sur ton PC. Touche le micro et parle.", false);
                    montrerEtat("Prêt");
                });
            } catch (Exception e) {
                ui.post(() -> {
                    ajouterBulle("Connexion impossible : " + e.getMessage(), false);
                    montrerEtat("Pas connecté");
                });
            }
        });
    }

    private void ouvrirReglagesAssistant() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
            ajouterBulle("Dans « Appli d'assistant numérique » (ou « Appli assistant par défaut »), choisis Jarvis.", false);
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    // ------------------------------------------------------------------ oreille (reconnaissance vocale du téléphone)
    private void ecouter() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, DEMANDE_MICRO);
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            ajouterBulle("La reconnaissance vocale n'est pas disponible sur ce téléphone. Écris-moi plutôt.", false);
            return;
        }
        arreterLecture();
        if (oreille == null) {
            oreille = SpeechRecognizer.createSpeechRecognizer(this);
            oreille.setRecognitionListener(new Ecouteur());
        }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR");
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L);
        ecoute = true;
        micro.setBackground(cadre(Color.parseColor("#FF5A6E"), 0, 40));
        montrerEtat("Je t'écoute…");
        oreille.startListening(i);
    }

    private void arreterEcoute() {
        if (oreille != null && ecoute) oreille.cancel();
        ecoute = false;
        if (micro != null) micro.setBackground(cadre(CYAN, 0, 40));
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] resultats) {
        super.onRequestPermissionsResult(code, permissions, resultats);
        if (code == DEMANDE_MICRO && resultats.length > 0 && resultats[0] == PackageManager.PERMISSION_GRANTED) {
            ecouter();
        } else if (code == DEMANDE_MICRO) {
            ajouterBulle("Sans le micro, je ne peux que lire ce que tu écris.", false);
        }
    }

    private class Ecouteur implements RecognitionListener {
        @Override public void onReadyForSpeech(Bundle b) { }
        @Override public void onBeginningOfSpeech() { }
        @Override public void onRmsChanged(float rms) { }
        @Override public void onBufferReceived(byte[] buf) { }
        @Override public void onEndOfSpeech() { montrerEtat("…"); }
        @Override public void onEvent(int type, Bundle b) { }

        @Override
        public void onPartialResults(Bundle b) {
            ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            if (r != null && !r.isEmpty()) montrerEtat("« " + r.get(0) + " »");
        }

        @Override
        public void onResults(Bundle b) {
            ecoute = false;
            micro.setBackground(cadre(CYAN, 0, 40));
            ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            if (r == null || r.isEmpty() || r.get(0).trim().isEmpty()) {
                conversation = false;
                montrerEtat("Prêt");
                return;
            }
            String t = r.get(0).trim();
            String n = t.toLowerCase(Locale.FRANCE);
            if (n.equals("merci") || n.equals("stop") || n.equals("c'est tout") || n.equals("merci jarvis")) {
                conversation = false;
                ajouterBulle(t, true);
                montrerEtat("Prêt");
                return;
            }
            envoyer(t);
        }

        @Override
        public void onError(int erreur) {
            ecoute = false;
            micro.setBackground(cadre(CYAN, 0, 40));
            conversation = false;   // silence ou bruit : on arrête la conversation
            if (erreur == SpeechRecognizer.ERROR_NO_MATCH || erreur == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                montrerEtat("Prêt");
            } else {
                montrerEtat("Micro indisponible (erreur " + erreur + ")");
            }
        }
    }

    // ------------------------------------------------------------------ envoi au PC
    private void envoyer(String texte) {
        ajouterBulle(texte, true);
        montrerEtat("Jarvis réfléchit…");
        reseau.execute(() -> {
            try {
                JSONObject demande = new JSONObject();
                demande.put("texte", texte);
                demande.put("voix", true);
                JSONObject r = requete("POST", "/demande", demande.toString());
                String reponse = r.optString("reponse", "");
                String audio = r.optString("audio_mp3", "");
                ui.post(() -> {
                    ajouterBulle(reponse.isEmpty() ? "(pas de réponse)" : reponse, false);
                    montrerEtat("Prêt");
                    parler(reponse, audio);
                });
            } catch (Exception e) {
                ui.post(() -> {
                    conversation = false;
                    ajouterBulle("Je n'arrive pas à joindre ton PC (" + e.getMessage() + "). "
                            + "Il est allumé, avec Jarvis lancé, et tu es sur le même Wi-Fi (ou Tailscale) ?", false);
                    montrerEtat("Pas connecté");
                });
            }
        });
    }

    private JSONObject requete(String methode, String chemin, String corps) throws Exception {
        if (adresse().isEmpty()) throw new Exception("adresse du PC non réglée");
        HttpURLConnection c = (HttpURLConnection) new URL("http://" + adresse() + chemin).openConnection();
        c.setRequestMethod(methode);
        c.setConnectTimeout(5000);
        c.setReadTimeout(120000);
        c.setRequestProperty("Authorization", "Bearer " + code());
        if (corps != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            try (OutputStream o = c.getOutputStream()) {
                o.write(corps.getBytes(StandardCharsets.UTF_8));
            }
        }
        int statut = c.getResponseCode();
        InputStream in = statut >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream tampon = new ByteArrayOutputStream();
        if (in != null) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) tampon.write(buf, 0, n);
            in.close();
        }
        c.disconnect();
        String texte = tampon.toString("UTF-8");
        if (statut == 401) throw new Exception("code secret incorrect");
        if (statut >= 400) throw new Exception("erreur " + statut);
        return new JSONObject(texte);
    }

    // ------------------------------------------------------------------ voix
    private void parler(String texte, String audioBase64) {
        if (audioBase64 != null && !audioBase64.isEmpty()) {
            try {
                File f = new File(getCacheDir(), "reponse.mp3");
                try (FileOutputStream o = new FileOutputStream(f)) {
                    o.write(Base64.decode(audioBase64, Base64.DEFAULT));
                }
                arreterLecture();
                lecteur = new MediaPlayer();
                lecteur.setDataSource(f.getAbsolutePath());
                lecteur.setOnCompletionListener(mp -> apresParole());
                lecteur.prepare();
                lecteur.start();
                montrerEtat("Jarvis parle…");
                return;
            } catch (Exception e) {
                // on passe à la voix du téléphone
            }
        }
        if (voixLocale != null && texte != null && !texte.isEmpty()) {
            voixLocale.speak(texte, TextToSpeech.QUEUE_FLUSH, null, "jarvis");
            ui.postDelayed(this::apresParole, Math.min(15000, 400 + texte.length() * 60L));
        } else {
            apresParole();
        }
    }

    private void arreterLecture() {
        if (lecteur != null) {
            try {
                lecteur.stop();
            } catch (Exception ignored) { }
            lecteur.release();
            lecteur = null;
        }
        if (voixLocale != null) voixLocale.stop();
    }

    private void apresParole() {
        montrerEtat("Prêt");
        if (conversation && !isFinishing()) ui.postDelayed(this::ecouter, 300);   // il réécoute pour la suite
    }
}
