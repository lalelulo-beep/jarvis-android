package fr.kubina.jarvis;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.MediaPlayer;
import android.media.audiofx.Visualizer;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Base64;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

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
 * Jarvis sur le téléphone, version 4 : hologramme plein écran rendu par la puce graphique, interface en verre.
 * Touche l'hologramme ou le gros bouton micro et parle : ta demande part au cerveau de Jarvis, il répond avec sa voix.
 */
public class MainActivity extends Activity implements SensorEventListener {

    private static final int CYAN = Color.parseColor("#3FD8FF");
    private static final int VIOLET = Color.parseColor("#8A7BFF");
    private static final int TEXTE = Color.parseColor("#E8F3FA");
    private static final int DOUX = Color.parseColor("#9DB3C4");
    private static final int GRIS = Color.parseColor("#5F7486");
    private static final int VERT = Color.parseColor("#3DF5A0");
    private static final int ROUGE = Color.parseColor("#FF5A6E");
    private static final int ORANGE = Color.parseColor("#FFB347");
    private static final int VERRE = Color.parseColor("#8C0A1422");
    private static final int VERRE_FORT = Color.parseColor("#E00A1422");
    private static final int BORD = Color.parseColor("#3348D8FF");
    private static final int DEMANDE_MICRO = 42;
    private static final String[][] SUGGESTIONS = {
            {"☀", "Météo", "Le temps aujourd'hui", "Quel temps fait-il aujourd'hui ?"},
            {"◷", "Rappels", "Ce qui t'attend", "Quels sont mes rappels ?"},
            {"▣", "Mon PC", "Ce qui est ouvert", "Qu'est-ce qui est ouvert sur mon PC en ce moment ?"},
            {"♫", "Musique", "Pause / lecture", "Mets pause sur la musique"},
            {"✦", "Actus", "Les infos du jour", "Quelles sont les actualités du jour ?"},
            {"◈", "Appris", "Ses découvertes", "Qu'est-ce que tu as appris tout seul récemment ?"},
    };

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService reseau = Executors.newSingleThreadExecutor();

    private SharedPreferences prefs;
    private FrameLayout racine;
    private HoloGL holo;
    private View zoneHolo;
    private TextView etatHolo, transcription, texteStatut, horloge;
    private View pointStatut;
    private LinearLayout fil, accueil, colonne;
    private HorizontalScrollView barrePuces;
    private ScrollView defilement;
    private EditText saisie, champAdresse, champCode;
    private FrameLayout boutonMicro;
    private IconeView iconeMicro;
    private View anneauMicro;
    private FrameLayout voile;
    private LinearLayout feuille;
    private TextView bulleAttente;
    private TextView diagnostic;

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
        w.setNavigationBarColor(Color.TRANSPARENT);
        w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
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
        holo.onResume();
        capteurs = (SensorManager) getSystemService(SENSOR_SERVICE);
        Sensor gravite = capteurs == null ? null : capteurs.getDefaultSensor(Sensor.TYPE_GRAVITY);
        if (gravite == null && capteurs != null) gravite = capteurs.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (gravite != null) capteurs.registerListener(this, gravite, SensorManager.SENSOR_DELAY_GAME);
    }

    @Override
    protected void onPause() {
        super.onPause();
        holo.onPause();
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

    @Override
    public void onBackPressed() {
        if (voile != null && voile.getVisibility() == View.VISIBLE) fermerReglages();
        else super.onBackPressed();
    }

    // ================================================================== briques de l'interface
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

    private GradientDrawable degrade(int a, int b, float rayon) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{a, b});
        g.setCornerRadius(dp(rayon));
        return g;
    }

    private static int alpha(int c, float a) {
        return Color.argb(Math.round(a * 255), Color.red(c), Color.green(c), Color.blue(c));
    }

    private TextView texte(String t, float taille, int couleur) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(taille);
        v.setTextColor(couleur);
        v.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        return v;
    }

    private TextView etiquette(String t, float taille, int couleur) {
        TextView v = texte(t, taille, couleur);
        v.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        v.setLetterSpacing(0.18f);
        v.setAllCaps(true);
        return v;
    }

    private void vibrer() {
        racine.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    /** Petit effet d'enfoncement au toucher. */
    @SuppressWarnings("ClickableViewAccessibility")
    private void ressort(View v) {
        v.setOnTouchListener((x, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) x.animate().scaleX(0.94f).scaleY(0.94f).setDuration(90).start();
            else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL)
                x.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(new OvershootInterpolator(3f)).start();
            return false;
        });
    }

    private boolean pref(String cle) {
        return prefs.getBoolean(cle, true);
    }

    private void son(Runnable r) {
        if (pref("sons")) r.run();
    }

    // ================================================================== écran
    private void construireEcran() {
        racine = new FrameLayout(this);
        holo = new HoloGL(this);
        racine.addView(holo, new FrameLayout.LayoutParams(-1, -1));

        colonne = new LinearLayout(this);
        colonne.setOrientation(LinearLayout.VERTICAL);
        colonne.setPadding(dp(18), dp(12), dp(18), dp(12));
        racine.addView(colonne, new FrameLayout.LayoutParams(-1, -1));

        // --- En-tête
        LinearLayout entete = new LinearLayout(this);
        entete.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titres = new LinearLayout(this);
        titres.setOrientation(LinearLayout.VERTICAL);
        TextView titre = texte("JARVIS", 22, TEXTE);
        titre.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        titre.setLetterSpacing(0.55f);
        titre.setShadowLayer(dp(12), 0, 0, CYAN);
        titres.addView(titre);
        LinearLayout statut = new LinearLayout(this);
        statut.setGravity(Gravity.CENTER_VERTICAL);
        statut.setPadding(dp(8), dp(3), dp(10), dp(3));
        statut.setBackground(verre(Color.parseColor("#66091520"), BORD, 20));
        pointStatut = new View(this);
        pointStatut.setBackground(verre(GRIS, 0, 4));
        statut.addView(pointStatut, new LinearLayout.LayoutParams(dp(7), dp(7)));
        texteStatut = etiquette("initialisation", 9, DOUX);
        texteStatut.setPadding(dp(6), 0, 0, 0);
        statut.addView(texteStatut);
        LinearLayout.LayoutParams ps = new LinearLayout.LayoutParams(-2, -2);
        ps.topMargin = dp(4);
        titres.addView(statut, ps);
        entete.addView(titres, new LinearLayout.LayoutParams(0, -2, 1));
        horloge = texte("--:--", 15, DOUX);
        horloge.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        horloge.setLetterSpacing(0.1f);
        entete.addView(horloge);
        FrameLayout boutonReglages = new FrameLayout(this);
        boutonReglages.setBackground(verre(VERRE, BORD, 22));
        boutonReglages.addView(new IconeView(this, IconeView.Forme.REGLAGES, TEXTE),
                new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        boutonReglages.setOnClickListener(v -> { vibrer(); ouvrirReglages(); });
        ressort(boutonReglages);
        LinearLayout.LayoutParams pr = new LinearLayout.LayoutParams(dp(42), dp(42));
        pr.leftMargin = dp(12);
        entete.addView(boutonReglages, pr);
        colonne.addView(entete);

        // --- Zone de l'hologramme (transparente : c'est HoloGL, derrière, qui dessine)
        zoneHolo = new View(this);
        zoneHolo.setOnClickListener(v -> appuiHologramme());
        zoneHolo.setOnLongClickListener(v -> { ouvrirReglages(); return true; });
        int hauteur = Math.round(getResources().getDisplayMetrics().heightPixels * 0.36f);
        colonne.addView(zoneHolo, new LinearLayout.LayoutParams(-1, hauteur));

        etatHolo = etiquette("Touche le cœur pour parler", 10.5f, CYAN);
        etatHolo.setGravity(Gravity.CENTER);
        etatHolo.setShadowLayer(dp(8), 0, 0, alpha(CYAN, 0.6f));
        colonne.addView(etatHolo, new LinearLayout.LayoutParams(-1, -2));
        transcription = texte("", 16, TEXTE);
        transcription.setGravity(Gravity.CENTER);
        transcription.setTypeface(Typeface.create("sans-serif-light", Typeface.ITALIC));
        transcription.setPadding(dp(10), dp(4), dp(10), 0);
        colonne.addView(transcription, new LinearLayout.LayoutParams(-1, -2));

        // --- Conversation (ou accueil quand elle est vide)
        FrameLayout milieu = new FrameLayout(this);
        defilement = new ScrollView(this);
        defilement.setVerticalFadingEdgeEnabled(true);
        defilement.setFadingEdgeLength(dp(36));
        defilement.setVerticalScrollBarEnabled(false);
        defilement.setClipToPadding(false);
        fil = new LinearLayout(this);
        fil.setOrientation(LinearLayout.VERTICAL);
        fil.setPadding(0, dp(10), 0, dp(10));
        defilement.addView(fil);
        milieu.addView(defilement, new FrameLayout.LayoutParams(-1, -1));
        accueil = construireAccueil();
        milieu.addView(accueil, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        colonne.addView(milieu, new LinearLayout.LayoutParams(-1, 0, 1));

        // --- Raccourcis (quand la conversation a commencé)
        barrePuces = new HorizontalScrollView(this);
        barrePuces.setHorizontalScrollBarEnabled(false);
        LinearLayout puces = new LinearLayout(this);
        for (String[] s : SUGGESTIONS) {
            TextView puce = texte(s[0] + "  " + s[1], 13, TEXTE);
            puce.setPadding(dp(14), dp(8), dp(14), dp(8));
            puce.setBackground(verre(VERRE, BORD, 18));
            puce.setOnClickListener(v -> { vibrer(); conversation = false; envoyer(s[3]); });
            ressort(puce);
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-2, -2);
            pp.rightMargin = dp(8);
            puces.addView(puce, pp);
        }
        barrePuces.addView(puces);
        barrePuces.setVisibility(View.GONE);
        LinearLayout.LayoutParams pbarre = new LinearLayout.LayoutParams(-1, -2);
        pbarre.bottomMargin = dp(10);
        colonne.addView(barrePuces, pbarre);

        // --- Barre du bas : saisie + gros bouton micro
        LinearLayout bas = new LinearLayout(this);
        bas.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout pilule = new LinearLayout(this);
        pilule.setGravity(Gravity.CENTER_VERTICAL);
        pilule.setPadding(dp(16), dp(2), dp(6), dp(2));
        pilule.setBackground(verre(VERRE_FORT, BORD, 28));
        saisie = new EditText(this);
        saisie.setHint("Écris à Jarvis…");
        saisie.setHintTextColor(GRIS);
        saisie.setTextColor(TEXTE);
        saisie.setTextSize(15.5f);
        saisie.setBackground(null);
        saisie.setSingleLine(true);
        saisie.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        saisie.setImeOptions(EditorInfo.IME_ACTION_SEND);
        saisie.setPadding(0, dp(12), dp(8), dp(12));
        saisie.setOnEditorActionListener((v, id, ev) -> { envoyerSaisie(); return true; });
        pilule.addView(saisie, new LinearLayout.LayoutParams(0, -2, 1));
        FrameLayout boutonEnvoi = new FrameLayout(this);
        boutonEnvoi.setBackground(verre(alpha(CYAN, 0.18f), 0, 20));
        boutonEnvoi.addView(new IconeView(this, IconeView.Forme.ENVOYER, CYAN), new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        boutonEnvoi.setOnClickListener(v -> { vibrer(); envoyerSaisie(); });
        boutonEnvoi.setVisibility(View.GONE);
        pilule.addView(boutonEnvoi, new LinearLayout.LayoutParams(dp(40), dp(40)));
        saisie.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                boutonEnvoi.setVisibility(s.toString().trim().isEmpty() ? View.GONE : View.VISIBLE);
            }
        });
        bas.addView(pilule, new LinearLayout.LayoutParams(0, -2, 1));

        boutonMicro = new FrameLayout(this);
        anneauMicro = new View(this);
        GradientDrawable halo = new GradientDrawable();
        halo.setShape(GradientDrawable.OVAL);
        halo.setColor(Color.TRANSPARENT);
        halo.setStroke(dp(2), alpha(CYAN, 0.7f));
        anneauMicro.setBackground(halo);
        anneauMicro.setAlpha(0f);
        boutonMicro.addView(anneauMicro, new FrameLayout.LayoutParams(-1, -1));
        View disque = new View(this);
        GradientDrawable fondMicro = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{CYAN, VIOLET});
        fondMicro.setShape(GradientDrawable.OVAL);
        disque.setBackground(fondMicro);
        disque.setElevation(dp(8));
        FrameLayout.LayoutParams pd = new FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER);
        boutonMicro.addView(disque, pd);
        iconeMicro = new IconeView(this, IconeView.Forme.MICRO, Color.parseColor("#04101A"));
        iconeMicro.setElevation(dp(9));
        boutonMicro.addView(iconeMicro, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
        boutonMicro.setOnClickListener(v -> appuiHologramme());
        ressort(boutonMicro);
        LinearLayout.LayoutParams pm = new LinearLayout.LayoutParams(dp(68), dp(68));
        pm.leftMargin = dp(10);
        bas.addView(boutonMicro, pm);
        colonne.addView(bas, new LinearLayout.LayoutParams(-1, -2));

        // --- Réglages : feuille qui monte du bas
        voile = new FrameLayout(this);
        voile.setBackgroundColor(Color.parseColor("#B3000000"));
        voile.setVisibility(View.GONE);
        voile.setOnClickListener(v -> fermerReglages());
        feuille = construireReglages();
        FrameLayout.LayoutParams pf = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        voile.addView(feuille, pf);
        racine.addView(voile, new FrameLayout.LayoutParams(-1, -1));

        // --- Bords de l'écran (barre d'état, barre de navigation, clavier)
        racine.setOnApplyWindowInsetsListener((v, ins) -> {
            int haut, basInset;
            if (Build.VERSION.SDK_INT >= 30) {
                Insets b = ins.getInsets(WindowInsets.Type.systemBars());
                Insets k = ins.getInsets(WindowInsets.Type.ime());
                haut = b.top;
                basInset = Math.max(b.bottom, k.bottom);
            } else {
                haut = ins.getSystemWindowInsetTop();
                basInset = ins.getSystemWindowInsetBottom();
            }
            colonne.setPadding(dp(18), haut + dp(10), dp(18), basInset + dp(12));
            feuille.setPadding(dp(22), dp(20), dp(22), basInset + dp(22));
            colonne.post(this::placerHologramme);
            return ins;
        });
        colonne.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> placerHologramme());
        setContentView(racine);
    }

    /** L'hologramme se centre sur sa zone (qui bouge avec le clavier et la barre d'état). */
    private void placerHologramme() {
        if (racine.getHeight() == 0) return;
        float centre = (zoneHolo.getTop() + zoneHolo.getHeight() / 2f) / racine.getHeight();
        float place = Math.min(1f, zoneHolo.getHeight() / (racine.getWidth() * 0.95f));
        holo.placer(centre, Math.max(0.5f, place));
    }

    private LinearLayout construireAccueil() {
        LinearLayout a = new LinearLayout(this);
        a.setOrientation(LinearLayout.VERTICAL);
        a.setPadding(0, 0, 0, dp(12));
        TextView q = texte("Que puis-je faire pour toi ?", 15, DOUX);
        q.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        q.setPadding(dp(4), 0, 0, dp(10));
        a.addView(q);
        for (int ligne = 0; ligne < 3; ligne++) {
            LinearLayout rang = new LinearLayout(this);
            for (int col = 0; col < 2; col++) {
                String[] s = SUGGESTIONS[ligne * 2 + col];
                LinearLayout tuile = new LinearLayout(this);
                tuile.setOrientation(LinearLayout.HORIZONTAL);
                tuile.setGravity(Gravity.CENTER_VERTICAL);
                tuile.setPadding(dp(12), dp(11), dp(10), dp(11));
                tuile.setBackground(verre(VERRE, BORD, 16));
                TextView ic = texte(s[0], 17, CYAN);
                ic.setGravity(Gravity.CENTER);
                ic.setBackground(verre(alpha(CYAN, 0.12f), 0, 12));
                ic.setShadowLayer(dp(6), 0, 0, CYAN);
                tuile.addView(ic, new LinearLayout.LayoutParams(dp(34), dp(34)));
                LinearLayout txt = new LinearLayout(this);
                txt.setOrientation(LinearLayout.VERTICAL);
                txt.setPadding(dp(10), 0, 0, 0);
                TextView t1 = texte(s[1], 14, TEXTE);
                t1.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                txt.addView(t1);
                txt.addView(texte(s[2], 11.5f, GRIS));
                tuile.addView(txt);
                tuile.setOnClickListener(v -> { vibrer(); conversation = false; envoyer(s[3]); });
                ressort(tuile);
                LinearLayout.LayoutParams pt = new LinearLayout.LayoutParams(0, -2, 1);
                if (col == 0) pt.rightMargin = dp(8);
                pt.bottomMargin = dp(8);
                rang.addView(tuile, pt);
            }
            a.addView(rang);
        }
        return a;
    }

    private Switch interrupteur(String titre, String cle) {
        Switch s = new Switch(this);
        s.setText(titre);
        s.setTextColor(TEXTE);
        s.setTextSize(14.5f);
        s.setChecked(pref(cle));
        s.setPadding(0, dp(10), 0, dp(10));
        s.setOnCheckedChangeListener((b, oui) -> prefs.edit().putBoolean(cle, oui).apply());
        return s;
    }

    private TextView boutonTexte(String t, boolean principal) {
        TextView b = texte(t, 14.5f, principal ? Color.parseColor("#04101A") : CYAN);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(14), dp(13), dp(14), dp(13));
        b.setBackground(principal ? degrade(CYAN, VIOLET, 14) : verre(Color.TRANSPARENT, alpha(CYAN, 0.6f), 14));
        ressort(b);
        return b;
    }

    private LinearLayout construireReglages() {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable fond = new GradientDrawable();
        fond.setColor(Color.parseColor("#F20A1220"));
        fond.setCornerRadii(new float[]{dp(26), dp(26), dp(26), dp(26), 0, 0, 0, 0});
        fond.setStroke(dp(1), BORD);
        f.setBackground(fond);
        f.setClickable(true);   // un toucher dans la feuille ne la ferme pas
        View poignee = new View(this);
        poignee.setBackground(verre(GRIS, 0, 3));
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(dp(40), dp(4));
        pp.gravity = Gravity.CENTER_HORIZONTAL;
        pp.bottomMargin = dp(14);
        f.addView(poignee, pp);
        TextView titre = texte("Réglages", 22, TEXTE);
        titre.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        f.addView(titre);

        f.addView(sectionTitre("Liaison avec le cerveau"));
        champAdresse = champ("Adresse (ex. 100.114.230.56:8765)", adresse().isEmpty() ? "100.114.230.56:8765" : adresse(), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        champCode = champ("Code secret", code(), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        f.addView(champAdresse);
        f.addView(champCode);
        LinearLayout boutons = new LinearLayout(this);
        TextView tester = boutonTexte("Tester", false);
        tester.setOnClickListener(v -> { vibrer(); enregistrerReglages(false); });
        TextView enregistrer = boutonTexte("Enregistrer", true);
        enregistrer.setOnClickListener(v -> { vibrer(); enregistrerReglages(true); });
        LinearLayout.LayoutParams pb = new LinearLayout.LayoutParams(0, -2, 1);
        pb.rightMargin = dp(10);
        boutons.addView(tester, pb);
        boutons.addView(enregistrer, new LinearLayout.LayoutParams(0, -2, 1.4f));
        LinearLayout.LayoutParams pbs = new LinearLayout.LayoutParams(-1, -2);
        pbs.topMargin = dp(12);
        f.addView(boutons, pbs);
        diagnostic = texte("", 13, DOUX);
        diagnostic.setPadding(dp(2), dp(10), dp(2), 0);
        diagnostic.setVisibility(View.GONE);
        f.addView(diagnostic);

        f.addView(sectionTitre("Préférences"));
        f.addView(interrupteur("Réponses à voix haute", "voix"));
        f.addView(interrupteur("Conversation continue (il réécoute après avoir répondu)", "continue"));
        f.addView(interrupteur("Sons de l'interface", "sons"));

        f.addView(sectionTitre("Téléphone"));
        TextView assistant = boutonTexte("Utiliser Jarvis à la place de Gemini / Bixby", false);
        assistant.setOnClickListener(v -> ouvrirReglagesAssistant());
        f.addView(assistant);
        TextView version = texte("Jarvis 4.2 · hologramme rendu par la puce graphique", 11, GRIS);
        version.setGravity(Gravity.CENTER);
        version.setPadding(0, dp(16), 0, 0);
        f.addView(version);
        return f;
    }

    private TextView sectionTitre(String t) {
        TextView s = etiquette(t, 10.5f, CYAN);
        s.setPadding(0, dp(20), 0, dp(4));
        return s;
    }

    private EditText champ(String indice, String valeur, int type) {
        EditText e = new EditText(this);
        e.setHint(indice);
        e.setText(valeur);
        e.setInputType(type);
        e.setSingleLine(true);
        e.setTextColor(TEXTE);
        e.setHintTextColor(GRIS);
        e.setTextSize(15);
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        e.setBackground(verre(Color.parseColor("#99050B14"), BORD, 14));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(8);
        e.setLayoutParams(p);
        return e;
    }

    private void ouvrirReglages() {
        if (!adresse().isEmpty()) champAdresse.setText(adresse());
        champCode.setText(code());
        voile.setVisibility(View.VISIBLE);
        voile.setAlpha(0f);
        voile.animate().alpha(1f).setDuration(200).start();
        feuille.post(() -> {
            feuille.setTranslationY(feuille.getHeight());
            feuille.animate().translationY(0).setDuration(320).setInterpolator(new DecelerateInterpolator(2f)).start();
        });
    }

    private void fermerReglages() {
        feuille.animate().translationY(feuille.getHeight()).setDuration(240).start();
        voile.animate().alpha(0f).setDuration(240).withEndAction(() -> voile.setVisibility(View.GONE)).start();
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(voile.getWindowToken(), 0);
    }

    private void envoyerSaisie() {
        String t = saisie.getText().toString().trim();
        if (!t.isEmpty()) {
            saisie.setText("");
            conversation = false;
            envoyer(t);
        }
    }

    private void appuiHologramme() {
        vibrer();
        holo.onde();
        if (ecoute) arreterEcoute();
        else if (holo.getEtat() == HoloGL.Etat.PAROLE) { arreterLecture(); apresParole(); }
        else { conversation = pref("continue"); ecouter(); }
    }

    // ================================================================== conversation
    private String heure() {
        return new SimpleDateFormat("HH:mm", Locale.FRANCE).format(new Date());
    }

    private void cacherAccueil() {
        if (accueil.getVisibility() == View.VISIBLE) {
            accueil.animate().alpha(0f).translationY(dp(20)).setDuration(220)
                    .withEndAction(() -> accueil.setVisibility(View.GONE)).start();
            barrePuces.setVisibility(View.VISIBLE);
            barrePuces.setAlpha(0f);
            barrePuces.animate().alpha(1f).setDuration(300).start();
        }
    }

    /** Ajoute une bulle ; celles de Jarvis s'écrivent lettre par lettre. Renvoie le texte de la bulle. */
    private TextView ajouterBulle(String texte, boolean moi) {
        cacherAccueil();
        LinearLayout bloc = new LinearLayout(this);
        bloc.setOrientation(LinearLayout.VERTICAL);
        bloc.setGravity(moi ? Gravity.END : Gravity.START);

        LinearLayout entete = new LinearLayout(this);
        entete.setGravity(Gravity.CENTER_VERTICAL);
        if (!moi) {
            View point = new View(this);
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(CYAN);
            point.setBackground(d);
            point.setElevation(dp(3));
            entete.addView(point, new LinearLayout.LayoutParams(dp(6), dp(6)));
        }
        TextView qui = etiquette((moi ? "Toi" : "Jarvis") + "  ·  " + heure(), 8.5f, moi ? DOUX : CYAN);
        qui.setPadding(moi ? 0 : dp(6), 0, moi ? dp(4) : 0, dp(4));
        entete.addView(qui);
        bloc.addView(entete);

        TextView corps = texte("", 15.5f, TEXTE);
        corps.setLineSpacing(0, 1.15f);
        corps.setPadding(dp(15), dp(11), dp(15), dp(12));
        GradientDrawable fond;
        if (moi) {
            fond = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{alpha(CYAN, 0.26f), alpha(VIOLET, 0.26f)});
            fond.setCornerRadii(new float[]{dp(20), dp(20), dp(6), dp(6), dp(20), dp(20), dp(20), dp(20)});
            fond.setStroke(dp(1), alpha(CYAN, 0.45f));
        } else {
            fond = new GradientDrawable();
            fond.setColor(VERRE);
            fond.setCornerRadii(new float[]{dp(6), dp(6), dp(20), dp(20), dp(20), dp(20), dp(20), dp(20)});
            fond.setStroke(dp(1), BORD);
        }
        corps.setBackground(fond);
        corps.setOnLongClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Jarvis", corps.getText()));
            vibrer();
            Toast.makeText(this, "Copié", Toast.LENGTH_SHORT).show();
            return true;
        });
        bloc.addView(corps, new LinearLayout.LayoutParams(-2, -2));

        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(12);
        bloc.setPadding(moi ? dp(52) : 0, 0, moi ? 0 : dp(40), 0);
        fil.addView(bloc, p);
        bloc.setAlpha(0f);
        bloc.setTranslationY(dp(14));
        bloc.animate().alpha(1f).translationY(0).setDuration(300).setInterpolator(new DecelerateInterpolator()).start();
        if (moi || texte.isEmpty()) {
            corps.setText(texte);
            defiler();
        } else {
            machineAEcrire(corps, texte, 0);
        }
        return corps;
    }

    /** Bulle « Jarvis réfléchit » avec trois points qui pulsent. */
    private void montrerAttente() {
        retirerAttente();
        bulleAttente = ajouterBulle("", false);
        animerPoints(0);
    }

    private void animerPoints(int n) {
        if (bulleAttente == null) return;
        String[] etapes = {"●  ○  ○", "○  ●  ○", "○  ○  ●", "○  ●  ○"};
        bulleAttente.setText(etapes[n % 4]);
        bulleAttente.setTextColor(alpha(CYAN, 0.9f));
        ui.postDelayed(() -> animerPoints(n + 1), 260);
    }

    private void retirerAttente() {
        if (bulleAttente != null) {
            View bloc = (View) bulleAttente.getParent();
            fil.removeView(bloc);
            bulleAttente = null;
        }
    }

    private void machineAEcrire(TextView v, String texte, int n) {
        int pas = Math.max(1, texte.length() / 90);
        int fin = Math.min(texte.length(), n + pas);
        v.setText(texte.substring(0, fin) + (fin < texte.length() ? "▍" : ""));
        defiler();
        if (fin < texte.length()) ui.postDelayed(() -> machineAEcrire(v, texte, fin), 16);
    }

    private void defiler() {
        defilement.post(() -> defilement.fullScroll(View.FOCUS_DOWN));
    }

    private void montrerEtat(String texte) {
        ui.post(() -> {
            etatHolo.setText(texte);
            int c;
            switch (holo.getEtat()) {
                case ECOUTE: c = Color.parseColor("#3DF5DC"); break;
                case REFLEXION: c = ORANGE; break;
                case ERREUR: c = ROUGE; break;
                case PAROLE: c = Color.parseColor("#9EEBFF"); break;
                default: c = CYAN;
            }
            etatHolo.setTextColor(c);
            etatHolo.setShadowLayer(dp(8), 0, 0, alpha(c, 0.6f));
        });
    }

    private void statut(boolean ok, String texte) {
        ui.post(() -> {
            enLigne = ok;
            pointStatut.setBackground(verre(ok ? VERT : ROUGE, 0, 4));
            texteStatut.setText(texte);
            texteStatut.setTextColor(ok ? Color.parseColor("#A6EFD0") : Color.parseColor("#FFA3AE"));
        });
    }

    private void tickHorloge() {
        horloge.setText(heure());
        ui.postDelayed(this::tickHorloge, 15000);
    }

    /** Le bouton micro respire pendant l'écoute et devient « stop » pendant qu'il parle. */
    private void majBoutonMicro() {
        ui.post(() -> {
            HoloGL.Etat e = holo.getEtat();
            iconeMicro.setForme(e == HoloGL.Etat.PAROLE || ecoute ? IconeView.Forme.STOP : IconeView.Forme.MICRO);
            anneauMicro.animate().cancel();
            if (ecoute) pulsation();
            else anneauMicro.animate().alpha(0f).scaleX(1f).scaleY(1f).setDuration(200).start();
        });
    }

    private void pulsation() {
        if (!ecoute) return;
        anneauMicro.setScaleX(0.85f);
        anneauMicro.setScaleY(0.85f);
        anneauMicro.setAlpha(0.9f);
        anneauMicro.animate().scaleX(1.35f).scaleY(1.35f).alpha(0f).setDuration(900)
                .withEndAction(this::pulsation).start();
    }

    private void etat(HoloGL.Etat e) {
        holo.setEtat(e);
        majBoutonMicro();
    }

    // ================================================================== démarrage
    private void sequenceDemarrage() {
        etat(HoloGL.Etat.DEMARRAGE);
        son(Sons::demarrage);
        montrerEtat("Initialisation des systèmes…");
        ui.postDelayed(() -> {
            etat(HoloGL.Etat.REPOS);
            if (adresse().isEmpty() || code().isEmpty()) {
                statut(false, "non configuré");
                montrerEtat("Règle la liaison avec ton Jarvis");
                ouvrirReglages();
            } else {
                montrerEtat("Touche le cœur pour parler");
                verifierLiaison(true);
                traiterIntention(getIntent());
            }
        }, 1500);
    }

    private void verifierLiaison(boolean saluer) {
        reseau.execute(() -> {
            try {
                long t0 = System.currentTimeMillis();
                JSONObject r = requete("GET", "/ping", null);
                long ms = System.currentTimeMillis() - t0;
                statut(true, "en ligne · " + ms + " ms");
                if (saluer && fil.getChildCount() == 0) ui.post(() -> transcription.setText(salutation()));
            } catch (Exception e) {
                statut(false, "hors ligne");
            }
        });
        ui.postDelayed(() -> verifierLiaison(false), 30000);
    }

    private String salutation() {
        int h = Integer.parseInt(new SimpleDateFormat("H", Locale.FRANCE).format(new Date()));
        String moment = h < 5 ? "Encore debout" : h < 12 ? "Bonjour" : h < 18 ? "Bon après-midi" : "Bonsoir";
        return moment + ", Alexis.";
    }

    // ================================================================== réglages
    private String adresse() {
        return prefs.getString("adresse", "").trim();
    }

    private String code() {
        return prefs.getString("code", "").trim();
    }

    private void enregistrerReglages(boolean fermer) {
        String a = champAdresse.getText().toString().replaceAll("\\s+", "").replaceFirst("^https?://", "")
                .replaceAll("/.*$", "").replace(',', '.').replace(';', ':');
        if (!a.isEmpty() && !a.contains(":")) a = a + ":8765";
        String c = champCode.getText().toString().replaceAll("\\s+", "").toLowerCase(Locale.ROOT)
                .replace('—', '-').replace('–', '-').replace('_', '-');
        prefs.edit().putString("adresse", a).putString("code", c).apply();
        champAdresse.setText(a);
        champCode.setText(c);
        diagnostic.setVisibility(View.VISIBLE);
        diagnostic.setTextColor(DOUX);
        diagnostic.setText("Test de la liaison avec " + a + "…");
        montrerEtat("Connexion au cerveau…");
        etat(HoloGL.Etat.REFLEXION);
        reseau.execute(() -> {
            try {
                long t0 = System.currentTimeMillis();
                requete("GET", "/ping", null);
                long ms = System.currentTimeMillis() - t0;
                ui.post(() -> {
                    etat(HoloGL.Etat.REPOS);
                    statut(true, "en ligne · " + ms + " ms");
                    montrerEtat("Touche le cœur pour parler");
                    diagnostic.setTextColor(VERT);
                    diagnostic.setText("✓ Liaison établie en " + ms + " ms.");
                    Toast.makeText(this, "Liaison établie (" + ms + " ms)", Toast.LENGTH_SHORT).show();
                    if (fermer) fermerReglages();
                });
            } catch (Exception e) {
                ui.post(() -> {
                    etat(HoloGL.Etat.ERREUR);
                    statut(false, "hors ligne");
                    montrerEtat("Liaison impossible");
                    diagnostic.setTextColor(ROUGE);
                    diagnostic.setText("✗ " + explication(e));
                    ui.postDelayed(() -> etat(HoloGL.Etat.REPOS), 2500);
                });
            }
        });
    }

    /** Une erreur réseau traduite en français clair, avec quoi faire. */
    private String explication(Exception e) {
        String m = String.valueOf(e.getMessage());
        String type = e.getClass().getSimpleName();
        if (m.contains("code secret")) return "Le serveur répond, mais le code secret n'est pas le bon. Vérifie-le (avec les tirets).";
        if (m.contains("adresse")) return "Entre l'adresse du serveur.";
        if (type.contains("UnknownHost") || type.contains("MalformedURL"))
            return "Adresse mal écrite (" + adresse() + "). Format attendu : 100.114.230.56:8765";
        if (type.contains("Timeout") || type.contains("Connect") || type.contains("NoRouteToHost") || m.contains("ENETUNREACH")
                || m.contains("EHOSTUNREACH") || m.contains("ECONNREFUSED"))
            return "Le téléphone n'atteint pas le serveur. Vérifie que Tailscale est sur « Connected », et que Jarvis "
                    + "n'est pas exclu dans Tailscale (Réglages de Tailscale → applis exclues). Détail : " + type;
        if (type.contains("Cleartext")) return "Android bloque la connexion non chiffrée (" + m + ").";
        return "Connexion impossible : " + type + " — " + m;
    }

    private void ouvrirReglagesAssistant() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
            Toast.makeText(this, "Dans « Appli d'assistant numérique », choisis Jarvis.", Toast.LENGTH_LONG).show();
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
        numeroReponse++;   // une voix encore en préparation ne doit pas couper ta nouvelle question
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
        son(Sons::ecoute);
        etat(HoloGL.Etat.ECOUTE);
        montrerEtat("Je t'écoute…");
        transcription.setText("");
        oreille.startListening(i);
    }

    private void arreterEcoute() {
        if (oreille != null && ecoute) oreille.cancel();
        ecoute = false;
        if (holo != null && holo.getEtat() == HoloGL.Etat.ECOUTE) {
            etat(HoloGL.Etat.REPOS);
            montrerEtat("Touche le cœur pour parler");
        }
        majBoutonMicro();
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
        @Override public void onEndOfSpeech() { montrerEtat("Analyse…"); }
        @Override public void onEvent(int type, Bundle b) { }

        @Override
        public void onPartialResults(Bundle b) {
            ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            if (r != null && !r.isEmpty()) transcription.setText("« " + r.get(0) + " »");
        }

        @Override
        public void onResults(Bundle b) {
            ecoute = false;
            majBoutonMicro();
            ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            transcription.setText("");
            if (r == null || r.isEmpty() || r.get(0).trim().isEmpty()) {
                conversation = false;
                etat(HoloGL.Etat.REPOS);
                montrerEtat("Touche le cœur pour parler");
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
            etat(HoloGL.Etat.REPOS);
            montrerEtat(erreur == SpeechRecognizer.ERROR_NO_MATCH || erreur == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    ? "Touche le cœur pour parler" : "Micro indisponible (" + erreur + ")");
        }
    }

    // ================================================================== cerveau
    private void envoyer(String texte) {
        numeroReponse++;
        ajouterBulle(texte, true);
        etat(HoloGL.Etat.REFLEXION);
        montrerEtat("Jarvis réfléchit…");
        montrerAttente();
        boolean voix = pref("voix");
        reseau.execute(() -> {
            try {
                JSONObject demande = new JSONObject();
                demande.put("texte", texte);
                demande.put("voix", voix);
                demande.put("voix_separee", true);   // le texte arrive tout de suite, la voix juste après
                long t0 = System.currentTimeMillis();
                JSONObject r = requete("POST", "/demande", demande.toString());
                long ms = System.currentTimeMillis() - t0;
                String reponse = r.optString("reponse", "");
                String audio = r.optString("audio_mp3", "");
                String voixId = r.optString("voix_id", "");
                statut(true, "en ligne · réponse en " + String.format(Locale.FRANCE, "%.1f", ms / 1000f) + " s");
                ui.post(() -> {
                    retirerAttente();
                    vibrer();
                    son(Sons::reponse);
                    ajouterBulle(reponse.isEmpty() ? "(pas de réponse)" : reponse, false);
                    if (!voix) apresParole();
                    else if (!voixId.isEmpty()) attendreVoix(reponse, voixId);
                    else parler(reponse, audio);
                });
            } catch (Exception e) {
                statut(false, "hors ligne");
                ui.post(() -> {
                    retirerAttente();
                    conversation = false;
                    son(Sons::erreur);
                    etat(HoloGL.Etat.ERREUR);
                    montrerEtat("Liaison perdue");
                    ajouterBulle("Je n'arrive pas à joindre mon cerveau. " + explication(e), false);
                    ui.postDelayed(() -> { etat(HoloGL.Etat.REPOS); montrerEtat("Touche le cœur pour parler"); }, 3000);
                });
            }
        });
    }

    private int numeroReponse = 0;

    /** Le texte est déjà affiché : on récupère la voix préparée par le serveur, puis il parle. */
    private void attendreVoix(String reponse, String voixId) {
        int numero = ++numeroReponse;
        etat(HoloGL.Etat.REPOS);
        montrerEtat("Préparation de la voix…");
        reseau.execute(() -> {
            String audio = "";
            try {
                audio = requete("GET", "/voix?id=" + voixId, null).optString("audio_mp3", "");
            } catch (Exception ignored) {
                // la voix du téléphone prendra le relais
            }
            String a = audio;
            ui.post(() -> {
                // entre-temps, tu as peut-être reparlé ou envoyé autre chose : on ne coupe rien
                if (numero != numeroReponse || ecoute || holo.getEtat() == HoloGL.Etat.REFLEXION) return;
                parler(reponse, a);
            });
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
        etat(HoloGL.Etat.PAROLE);
        montrerEtat("Jarvis parle · touche pour couper");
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
        if (holo.getEtat() == HoloGL.Etat.PAROLE || holo.getEtat() == HoloGL.Etat.REFLEXION) etat(HoloGL.Etat.REPOS);
        montrerEtat("Touche le cœur pour parler");
        majBoutonMicro();
        if (conversation && pref("continue") && !isFinishing()) ui.postDelayed(this::ecouter, 350);
    }
}
