package fr.kubina.jarvis;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.audiofx.Visualizer;
import android.os.BatteryManager;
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
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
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
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Jarvis sur le téléphone, version « hologramme ».
 * Touche l'hologramme (ou appui long sur le bouton du téléphone s'il est l'assistant par défaut) et parle :
 * ta demande part au cerveau de Jarvis, il répond avec sa voix.
 */
public class MainActivity extends Activity implements SensorEventListener {

    private static final int CYAN = Color.parseColor("#29D3FF");
    private static final int TEXTE = Color.parseColor("#DDEBF5");
    private static final int GRIS = Color.parseColor("#6F8396");
    private static final int VERT = Color.parseColor("#3DF5A0");
    private static final int ROUGE = Color.parseColor("#FF5A6E");
    private static final int VERRE = Color.parseColor("#B30B1626");
    private static final int BORD = Color.parseColor("#5529D3FF");
    private static final int DEMANDE_MICRO = 42;
    private static final String[][] RACCOURCIS = {
            {"☀  Météo", "Quel temps fait-il aujourd'hui ?"},
            {"⏰  Rappels", "Quels sont mes rappels ?"},
            {"🖥  Mon PC", "Qu'est-ce qui est ouvert sur mon PC en ce moment ?"},
            {"⏯  Pause", "Mets pause sur la musique"},
            {"🔊  Volume +", "Monte le son de 20"},
            {"🧠  Appris", "Qu'est-ce que tu as appris tout seul récemment ?"},
            {"📰  Actus", "Quelles sont les actualités du jour ?"},
            {"🎨  Image", "Dessine-moi un paysage futuriste de nuit"},
    };

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService reseau = Executors.newSingleThreadExecutor();

    private SharedPreferences prefs;
    private HologrammeView holo;
    private TextView etatHolo, transcription, pointStatut, texteStatut, horloge;
    private LinearLayout fil, reglages;
    private ScrollView defilement;
    private EditText saisie, champAdresse, champCode;

    private SpeechRecognizer oreille;
    private TextToSpeech voixLocale;
    private MediaPlayer lecteur;
    private boolean ecoute = false;
    private boolean conversation = false;
    private boolean enLigne = false;
    private SensorManager capteurs;
    private Visualizer visualiseur;

    // ================================================================== cycle de vie
    @Override
    protected void onCreate(Bundle sauvegarde) {
        super.onCreate(sauvegarde);
        Window w = getWindow();
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.parseColor("#03060B"));
        w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("jarvis", MODE_PRIVATE);
        construireEcran();
        voixLocale = new TextToSpeech(this, s -> {
            if (s == TextToSpeech.SUCCESS) voixLocale.setLanguage(Locale.FRANCE);
        });
        sequenceDemarrage();
        tickHorloge();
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
            ui.postDelayed(this::ecouter, 350);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        capteurs = (SensorManager) getSystemService(SENSOR_SERVICE);
        Sensor gravite = capteurs == null ? null : capteurs.getDefaultSensor(Sensor.TYPE_GRAVITY);
        if (gravite == null && capteurs != null) gravite = capteurs.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (gravite != null) capteurs.registerListener(this, gravite, SensorManager.SENSOR_DELAY_GAME);
    }

    @Override
    protected void onPause() {
        super.onPause();
        conversation = false;
        arreterEcoute();
        if (capteurs != null) capteurs.unregisterListener(this);
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        if (holo != null) holo.setInclinaison(e.values[0], e.values[1]);
    }

    @Override
    public void onAccuracyChanged(Sensor s, int precision) { }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (oreille != null) oreille.destroy();
        if (voixLocale != null) voixLocale.shutdown();
        if (lecteur != null) lecteur.release();
        reseau.shutdownNow();
        ui.removeCallbacksAndMessages(null);
    }

    // ================================================================== écran
    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable verre(int fond, int bord, float rayon) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fond);
        g.setCornerRadius(dp(rayon));
        if (bord != 0) g.setStroke(dp(1), bord);
        return g;
    }

    private TextView libelle(String t, float taille, int couleur, boolean mono) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(taille);
        v.setTextColor(couleur);
        if (mono) {
            v.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            v.setLetterSpacing(0.12f);
        }
        return v;
    }

    private void construireEcran() {
        FrameLayout racine = new FrameLayout(this);
        racine.addView(new FondHudView(this), new FrameLayout.LayoutParams(-1, -1));

        LinearLayout colonne = new LinearLayout(this);
        colonne.setOrientation(LinearLayout.VERTICAL);
        colonne.setPadding(dp(16), dp(34), dp(16), dp(12));
        racine.addView(colonne, new FrameLayout.LayoutParams(-1, -1));

        // --- En-tête : nom, statut, heure, réglages
        LinearLayout entete = new LinearLayout(this);
        entete.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titres = new LinearLayout(this);
        titres.setOrientation(LinearLayout.VERTICAL);
        TextView titre = libelle("J.A.R.V.I.S.", 21, CYAN, true);
        titre.setShadowLayer(dp(10), 0, 0, CYAN);
        titres.addView(titre);
        LinearLayout statut = new LinearLayout(this);
        statut.setGravity(Gravity.CENTER_VERTICAL);
        pointStatut = libelle("●", 10, GRIS, false);
        texteStatut = libelle("  INITIALISATION…", 10, GRIS, true);
        statut.addView(pointStatut);
        statut.addView(texteStatut);
        titres.addView(statut);
        entete.addView(titres, new LinearLayout.LayoutParams(0, -2, 1));
        horloge = libelle("--:--", 14, CYAN, true);
        entete.addView(horloge);
        TextView boutonReglages = libelle("  ⚙", 22, CYAN, false);
        boutonReglages.setOnClickListener(v -> basculerReglages());
        entete.addView(boutonReglages);
        colonne.addView(entete);

        // --- Panneau de réglages (caché)
        reglages = new LinearLayout(this);
        reglages.setOrientation(LinearLayout.VERTICAL);
        reglages.setPadding(dp(14), dp(14), dp(14), dp(14));
        reglages.setBackground(verre(VERRE, BORD, 16));
        reglages.setVisibility(View.GONE);
        reglages.addView(libelle("LIAISON AVEC LE CERVEAU", 11, CYAN, true));
        champAdresse = champ("Adresse (ex. 100.114.230.56:8765)", adresse(), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        champCode = champ("Code secret", code(), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        reglages.addView(champAdresse);
        reglages.addView(champCode);
        LinearLayout boutons = new LinearLayout(this);
        Button enregistrer = bouton("Enregistrer");
        enregistrer.setOnClickListener(v -> enregistrerReglages());
        Button assistant = bouton("Remplacer Gemini / Bixby");
        assistant.setOnClickListener(v -> ouvrirReglagesAssistant());
        LinearLayout.LayoutParams pb = new LinearLayout.LayoutParams(0, -2, 1);
        pb.rightMargin = dp(8);
        boutons.addView(enregistrer, pb);
        boutons.addView(assistant, new LinearLayout.LayoutParams(0, -2, 1.4f));
        reglages.addView(boutons);
        LinearLayout.LayoutParams pr = new LinearLayout.LayoutParams(-1, -2);
        pr.topMargin = dp(10);
        colonne.addView(reglages, pr);

        // --- L'hologramme
        holo = new HologrammeView(this);
        holo.setOnClickListener(v -> {
            vibrer();
            holo.onde();
            if (ecoute) arreterEcoute();
            else if (holo.getEtat() == HologrammeView.Etat.PAROLE) { arreterLecture(); apresParole(); }
            else { conversation = true; ecouter(); }
        });
        holo.setOnLongClickListener(v -> { basculerReglages(); return true; });
        int hauteurHolo = Math.round(getResources().getDisplayMetrics().heightPixels * 0.34f);
        colonne.addView(holo, new LinearLayout.LayoutParams(-1, hauteurHolo));

        etatHolo = libelle("TOUCHE LE RÉACTEUR POUR PARLER", 11, CYAN, true);
        etatHolo.setGravity(Gravity.CENTER);
        colonne.addView(etatHolo, new LinearLayout.LayoutParams(-1, -2));
        transcription = libelle("", 15, TEXTE, false);
        transcription.setGravity(Gravity.CENTER);
        transcription.setTypeface(Typeface.DEFAULT, Typeface.ITALIC);
        transcription.setPadding(dp(8), dp(6), dp(8), dp(2));
        colonne.addView(transcription, new LinearLayout.LayoutParams(-1, -2));

        // --- Conversation
        defilement = new ScrollView(this);
        defilement.setVerticalFadingEdgeEnabled(true);
        defilement.setFadingEdgeLength(dp(24));
        fil = new LinearLayout(this);
        fil.setOrientation(LinearLayout.VERTICAL);
        fil.setPadding(0, dp(6), 0, dp(6));
        defilement.addView(fil);
        colonne.addView(defilement, new LinearLayout.LayoutParams(-1, 0, 1));

        // --- Raccourcis
        HorizontalScrollView barre = new HorizontalScrollView(this);
        barre.setHorizontalScrollBarEnabled(false);
        LinearLayout puces = new LinearLayout(this);
        for (String[] r : RACCOURCIS) {
            TextView puce = libelle(r[0], 13, TEXTE, false);
            puce.setPadding(dp(14), dp(8), dp(14), dp(8));
            puce.setBackground(verre(VERRE, BORD, 18));
            puce.setOnClickListener(v -> { vibrer(); conversation = false; envoyer(r[1]); });
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-2, -2);
            pp.rightMargin = dp(8);
            puces.addView(puce, pp);
        }
        barre.addView(puces);
        LinearLayout.LayoutParams pbarre = new LinearLayout.LayoutParams(-1, -2);
        pbarre.topMargin = dp(6);
        pbarre.bottomMargin = dp(8);
        colonne.addView(barre, pbarre);

        // --- Saisie
        LinearLayout bas = new LinearLayout(this);
        bas.setGravity(Gravity.CENTER_VERTICAL);
        bas.setPadding(dp(6), dp(4), dp(6), dp(4));
        bas.setBackground(verre(VERRE, BORD, 26));
        saisie = new EditText(this);
        saisie.setHint("Écris à Jarvis…");
        saisie.setHintTextColor(GRIS);
        saisie.setTextColor(TEXTE);
        saisie.setBackground(null);
        saisie.setSingleLine(true);
        saisie.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        saisie.setImeOptions(EditorInfo.IME_ACTION_SEND);
        saisie.setPadding(dp(12), dp(8), dp(8), dp(8));
        saisie.setOnEditorActionListener((v, id, ev) -> { envoyerSaisie(); return true; });
        bas.addView(saisie, new LinearLayout.LayoutParams(0, -2, 1));
        TextView envoi = libelle("➤", 20, Color.BLACK, false);
        envoi.setGravity(Gravity.CENTER);
        envoi.setBackground(verre(CYAN, 0, 22));
        envoi.setOnClickListener(v -> { vibrer(); envoyerSaisie(); });
        bas.addView(envoi, new LinearLayout.LayoutParams(dp(44), dp(44)));
        colonne.addView(bas, new LinearLayout.LayoutParams(-1, -2));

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
        e.setBackground(verre(Color.parseColor("#990A1220"), BORD, 12));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(8);
        e.setLayoutParams(p);
        return e;
    }

    private Button bouton(String texte) {
        Button b = new Button(this);
        b.setText(texte);
        b.setAllCaps(false);
        b.setTextColor(CYAN);
        b.setBackground(verre(Color.TRANSPARENT, CYAN, 12));
        return b;
    }

    private void vibrer() {
        holo.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private void basculerReglages() {
        reglages.setVisibility(reglages.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
    }

    private void envoyerSaisie() {
        String t = saisie.getText().toString().trim();
        if (!t.isEmpty()) {
            saisie.setText("");
            conversation = false;
            envoyer(t);
        }
    }

    /** Ajoute une bulle ; celles de Jarvis s'écrivent lettre par lettre. */
    private void ajouterBulle(String texte, boolean moi) {
        LinearLayout carte = new LinearLayout(this);
        carte.setOrientation(LinearLayout.VERTICAL);
        carte.setPadding(dp(14), dp(10), dp(14), dp(10));
        carte.setBackground(moi ? verre(Color.parseColor("#3329D3FF"), Color.parseColor("#9929D3FF"), 16)
                : verre(VERRE, BORD, 16));
        TextView entete = libelle(moi ? "TOI" : "JARVIS", 9, moi ? CYAN : Color.parseColor("#8FB8CC"), true);
        carte.addView(entete);
        TextView corps = libelle("", 15.5f, TEXTE, false);
        corps.setLineSpacing(0, 1.1f);
        carte.addView(corps);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.topMargin = dp(8);
        p.gravity = moi ? Gravity.END : Gravity.START;
        if (moi) p.leftMargin = dp(48); else p.rightMargin = dp(36);
        fil.addView(carte, p);
        carte.setAlpha(0f);
        carte.setTranslationY(dp(12));
        carte.animate().alpha(1f).translationY(0).setDuration(260).setInterpolator(new DecelerateInterpolator()).start();
        if (moi) {
            corps.setText(texte);
            defiler();
        } else {
            machineAEcrire(corps, texte, 0);
        }
    }

    private void machineAEcrire(TextView v, String texte, int n) {
        int pas = Math.max(1, texte.length() / 90);
        int fin = Math.min(texte.length(), n + pas);
        v.setText(texte.substring(0, fin) + (fin < texte.length() ? "▌" : ""));
        defiler();
        if (fin < texte.length()) ui.postDelayed(() -> machineAEcrire(v, texte, fin), 16);
    }

    private void defiler() {
        defilement.post(() -> defilement.fullScroll(View.FOCUS_DOWN));
    }

    private void montrerEtat(String texte) {
        ui.post(() -> etatHolo.setText(texte));
    }

    private void statut(boolean ok, String texte) {
        ui.post(() -> {
            enLigne = ok;
            pointStatut.setTextColor(ok ? VERT : ROUGE);
            texteStatut.setText("  " + texte);
            texteStatut.setTextColor(ok ? Color.parseColor("#9FE8C6") : Color.parseColor("#FF9AA6"));
        });
    }

    private void tickHorloge() {
        String heure = new SimpleDateFormat("HH:mm", Locale.FRANCE).format(new Date());
        horloge.setText(heure);
        int batterie = -1;
        try {
            BatteryManager bm = (BatteryManager) getSystemService(BATTERY_SERVICE);
            batterie = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        } catch (Exception ignored) { }
        holo.setBandeau("J.A.R.V.I.S  •  " + heure + "  •  " + (batterie >= 0 ? "ÉNERGIE " + batterie + "%  •  " : "")
                + (enLigne ? "LIAISON SÉCURISÉE" : "LIAISON PERDUE") + "  •  SYSTÈMES NOMINAUX  •  ");
        ui.postDelayed(this::tickHorloge, 15000);
    }

    // ================================================================== démarrage
    private void sequenceDemarrage() {
        holo.setEtat(HologrammeView.Etat.DEMARRAGE);
        Sons.demarrage();
        montrerEtat("INITIALISATION DES SYSTÈMES…");
        ui.postDelayed(() -> {
            holo.setEtat(HologrammeView.Etat.REPOS);
            if (adresse().isEmpty() || code().isEmpty()) {
                reglages.setVisibility(View.VISIBLE);
                statut(false, "NON CONFIGURÉ");
                montrerEtat("RÈGLE LA LIAISON AVEC TON JARVIS");
                ajouterBulle("Bonjour Alexis. Entre l'adresse de mon cerveau et le code secret pour qu'on se connecte.", false);
            } else {
                montrerEtat("TOUCHE LE RÉACTEUR POUR PARLER");
                verifierLiaison(true);
                traiterIntention(getIntent());
            }
        }, 1600);
    }

    private void verifierLiaison(boolean saluer) {
        reseau.execute(() -> {
            try {
                JSONObject r = requete("GET", "/ping", null);
                statut(true, "EN LIGNE · " + r.optString("nom", "JARVIS").toUpperCase(Locale.FRANCE));
                if (saluer && fil.getChildCount() == 0) ui.post(() -> ajouterBulle(salutation(), false));
            } catch (Exception e) {
                statut(false, "HORS LIGNE");
            }
        });
        ui.postDelayed(() -> verifierLiaison(false), 30000);
    }

    private String salutation() {
        int h = Integer.parseInt(new SimpleDateFormat("H", Locale.FRANCE).format(new Date()));
        String moment = h < 5 ? "Encore debout" : h < 12 ? "Bonjour" : h < 18 ? "Bon après-midi" : "Bonsoir";
        return moment + ", Alexis. Tous les systèmes sont opérationnels. Que puis-je faire pour toi ?";
    }

    // ================================================================== réglages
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
        montrerEtat("CONNEXION AU CERVEAU…");
        holo.setEtat(HologrammeView.Etat.REFLEXION);
        reseau.execute(() -> {
            try {
                JSONObject r = requete("GET", "/ping", null);
                ui.post(() -> {
                    reglages.setVisibility(View.GONE);
                    holo.setEtat(HologrammeView.Etat.REPOS);
                    statut(true, "EN LIGNE · " + r.optString("nom", "JARVIS").toUpperCase(Locale.FRANCE));
                    montrerEtat("TOUCHE LE RÉACTEUR POUR PARLER");
                    ajouterBulle("Liaison établie. Je suis à toi, Alexis.", false);
                });
            } catch (Exception e) {
                ui.post(() -> {
                    holo.setEtat(HologrammeView.Etat.ERREUR);
                    statut(false, "HORS LIGNE");
                    montrerEtat("LIAISON IMPOSSIBLE");
                    ajouterBulle("Connexion impossible : " + e.getMessage(), false);
                    ui.postDelayed(() -> holo.setEtat(HologrammeView.Etat.REPOS), 2500);
                });
            }
        });
    }

    private void ouvrirReglagesAssistant() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
            ajouterBulle("Dans « Appli d'assistant numérique », choisis Jarvis.", false);
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    // ================================================================== oreille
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
        Sons.ecoute();
        holo.setEtat(HologrammeView.Etat.ECOUTE);
        montrerEtat("JE T'ÉCOUTE…");
        transcription.setText("");
        oreille.startListening(i);
    }

    private void arreterEcoute() {
        if (oreille != null && ecoute) oreille.cancel();
        ecoute = false;
        if (holo != null && holo.getEtat() == HologrammeView.Etat.ECOUTE) {
            holo.setEtat(HologrammeView.Etat.REPOS);
            montrerEtat("TOUCHE LE RÉACTEUR POUR PARLER");
        }
    }

    @Override
    public void onRequestPermissionsResult(int requete, String[] permissions, int[] resultats) {
        super.onRequestPermissionsResult(requete, permissions, resultats);
        if (requete == DEMANDE_MICRO && resultats.length > 0 && resultats[0] == PackageManager.PERMISSION_GRANTED) {
            ecouter();
        } else if (requete == DEMANDE_MICRO) {
            ajouterBulle("Sans le micro, je ne peux que lire ce que tu écris.", false);
        }
    }

    private class Ecouteur implements RecognitionListener {
        @Override public void onReadyForSpeech(Bundle b) { }
        @Override public void onBeginningOfSpeech() { }
        @Override public void onRmsChanged(float rms) { holo.setNiveauMicro(rms); }
        @Override public void onBufferReceived(byte[] buf) { }
        @Override public void onEndOfSpeech() { montrerEtat("ANALYSE…"); }
        @Override public void onEvent(int type, Bundle b) { }

        @Override
        public void onPartialResults(Bundle b) {
            ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            if (r != null && !r.isEmpty()) transcription.setText("« " + r.get(0) + " »");
        }

        @Override
        public void onResults(Bundle b) {
            ecoute = false;
            ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            transcription.setText("");
            if (r == null || r.isEmpty() || r.get(0).trim().isEmpty()) {
                conversation = false;
                holo.setEtat(HologrammeView.Etat.REPOS);
                montrerEtat("TOUCHE LE RÉACTEUR POUR PARLER");
                return;
            }
            String t = r.get(0).trim();
            String n = t.toLowerCase(Locale.FRANCE);
            if (n.equals("merci") || n.equals("stop") || n.equals("c'est tout") || n.equals("merci jarvis")) {
                conversation = false;
                ajouterBulle(t, true);
                ajouterBulle("Avec plaisir, Alexis.", false);
                parler("Avec plaisir, Alexis.", "");
                return;
            }
            envoyer(t);
        }

        @Override
        public void onError(int erreur) {
            ecoute = false;
            conversation = false;
            transcription.setText("");
            holo.setEtat(HologrammeView.Etat.REPOS);
            montrerEtat(erreur == SpeechRecognizer.ERROR_NO_MATCH || erreur == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    ? "TOUCHE LE RÉACTEUR POUR PARLER" : "MICRO INDISPONIBLE (" + erreur + ")");
        }
    }

    // ================================================================== cerveau
    private void envoyer(String texte) {
        ajouterBulle(texte, true);
        holo.setEtat(HologrammeView.Etat.REFLEXION);
        montrerEtat("TRAITEMENT EN COURS…");
        reseau.execute(() -> {
            try {
                JSONObject demande = new JSONObject();
                demande.put("texte", texte);
                demande.put("voix", true);
                JSONObject r = requete("POST", "/demande", demande.toString());
                String reponse = r.optString("reponse", "");
                String audio = r.optString("audio_mp3", "");
                statut(true, "EN LIGNE · JARVIS");
                ui.post(() -> {
                    vibrer();
                    Sons.reponse();
                    ajouterBulle(reponse.isEmpty() ? "(pas de réponse)" : reponse, false);
                    parler(reponse, audio);
                });
            } catch (Exception e) {
                statut(false, "HORS LIGNE");
                ui.post(() -> {
                    conversation = false;
                    Sons.erreur();
                    holo.setEtat(HologrammeView.Etat.ERREUR);
                    montrerEtat("LIAISON PERDUE");
                    ajouterBulle("Je n'arrive pas à joindre mon cerveau (" + e.getMessage()
                            + "). Vérifie que Tailscale est allumé sur ton téléphone.", false);
                    ui.postDelayed(() -> { holo.setEtat(HologrammeView.Etat.REPOS); montrerEtat("TOUCHE LE RÉACTEUR POUR PARLER"); }, 3000);
                });
            }
        });
    }

    private JSONObject requete(String methode, String chemin, String corps) throws Exception {
        if (adresse().isEmpty()) throw new Exception("adresse non réglée");
        HttpURLConnection c = (HttpURLConnection) new URL("http://" + adresse() + chemin).openConnection();
        c.setRequestMethod(methode);
        c.setConnectTimeout(6000);
        c.setReadTimeout(180000);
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
        if (statut == 401) throw new Exception("code secret incorrect");
        if (statut >= 400) throw new Exception("erreur " + statut);
        return new JSONObject(tampon.toString("UTF-8"));
    }

    // ================================================================== voix
    private void parler(String texte, String audioBase64) {
        holo.setEtat(HologrammeView.Etat.PAROLE);
        montrerEtat("JARVIS PARLE · TOUCHE POUR COUPER");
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
                brancherSpectre(lecteur.getAudioSessionId());
                lecteur.start();
                return;
            } catch (Exception ignored) {
                // voix du téléphone en secours
            }
        }
        if (voixLocale != null && texte != null && !texte.isEmpty()) {
            voixLocale.speak(texte, TextToSpeech.QUEUE_FLUSH, null, "jarvis");
            ui.postDelayed(this::apresParole, Math.min(15000, 400 + texte.length() * 60L));
        } else {
            apresParole();
        }
    }

    /** Le vrai spectre de la voix de Jarvis anime l'hologramme pendant qu'il parle. */
    private void brancherSpectre(int session) {
        debrancherSpectre();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return;
        try {
            visualiseur = new Visualizer(session);
            visualiseur.setCaptureSize(Math.min(512, Visualizer.getCaptureSizeRange()[1]));
            visualiseur.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                @Override public void onWaveFormDataCapture(Visualizer v, byte[] onde, int taux) { }

                @Override
                public void onFftDataCapture(Visualizer v, byte[] fft, int taux) {
                    int bandes = 48;
                    float[] b = new float[bandes];
                    int n = fft.length / 2;
                    for (int i = 0; i < bandes; i++) {
                        // bandes logarithmiques : plus de détail dans les graves et médiums de la voix
                        int k0 = (int) Math.max(1, Math.pow(n, (double) i / bandes)), k1 = (int) Math.max(k0 + 1, Math.pow(n, (double) (i + 1) / bandes));
                        float m = 0;
                        for (int k = k0; k < k1 && 2 * k + 1 < fft.length; k++) {
                            float re = fft[2 * k], im = fft[2 * k + 1];
                            m = Math.max(m, (float) Math.hypot(re, im));
                        }
                        b[i] = Math.min(1f, (float) (Math.log10(1 + m) / 2.1));
                    }
                    holo.setSpectre(b);
                }
            }, Visualizer.getMaxCaptureRate() / 2, false, true);
            visualiseur.setEnabled(true);
        } catch (Exception e) {
            visualiseur = null;
        }
    }

    private void debrancherSpectre() {
        if (visualiseur != null) {
            try { visualiseur.setEnabled(false); visualiseur.release(); } catch (Exception ignored) { }
            visualiseur = null;
        }
    }

    private void arreterLecture() {
        debrancherSpectre();
        if (lecteur != null) {
            try { lecteur.stop(); } catch (Exception ignored) { }
            lecteur.release();
            lecteur = null;
        }
        if (voixLocale != null) voixLocale.stop();
    }

    private void apresParole() {
        if (holo.getEtat() == HologrammeView.Etat.PAROLE) holo.setEtat(HologrammeView.Etat.REPOS);
        montrerEtat("TOUCHE LE RÉACTEUR POUR PARLER");
        if (conversation && !isFinishing()) ui.postDelayed(this::ecouter, 350);
    }
}
