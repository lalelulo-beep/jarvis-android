package fr.kubina.jarvis;

import android.content.Context;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import java.util.Random;

/**
 * L'hologramme de Jarvis : un réacteur d'anneaux lumineux qui tournent, respire au repos,
 * réagit à ta voix quand il écoute, tourbillonne quand il réfléchit et pulse quand il parle.
 */
public class HologrammeView extends View {

    public enum Etat { DEMARRAGE, REPOS, ECOUTE, REFLEXION, PAROLE, ERREUR }

    private Etat etat = Etat.DEMARRAGE;
    private final Paint trait = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint plein = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint texte = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final long debut = System.currentTimeMillis();
    private long debutEtat = debut;
    private float volume = 0f;          // niveau du micro (0..1), lissé
    private float volumeCible = 0f;
    private float rotation = 0f;
    private long dernier = System.nanoTime();
    private final float[] particulesAngle = new float[46];
    private final float[] particulesRayon = new float[46];
    private final float[] particulesVitesse = new float[46];

    public HologrammeView(Context c) {
        super(c);
        setLayerType(LAYER_TYPE_SOFTWARE, null);   // pour les flous lumineux
        trait.setStyle(Paint.Style.STROKE);
        trait.setStrokeCap(Paint.Cap.ROUND);
        halo.setStyle(Paint.Style.STROKE);
        halo.setStrokeCap(Paint.Cap.ROUND);
        halo.setMaskFilter(new BlurMaskFilter(18f, BlurMaskFilter.Blur.NORMAL));
        texte.setTextAlign(Paint.Align.CENTER);
        texte.setFakeBoldText(true);
        Random r = new Random(7);
        for (int i = 0; i < particulesAngle.length; i++) {
            particulesAngle[i] = r.nextFloat() * 360f;
            particulesRayon[i] = 0.62f + r.nextFloat() * 0.36f;
            particulesVitesse[i] = (r.nextBoolean() ? 1 : -1) * (8f + r.nextFloat() * 30f);
        }
    }

    public void setEtat(Etat e) {
        if (e != etat) {
            etat = e;
            debutEtat = System.currentTimeMillis();
        }
    }

    public Etat getEtat() {
        return etat;
    }

    /** Niveau du micro en dB (onRmsChanged) : l'hologramme vibre avec ta voix. */
    public void setNiveauMicro(float rmsDb) {
        volumeCible = Math.max(0f, Math.min(1f, (rmsDb + 2f) / 12f));
    }

    private int couleurPrincipale() {
        switch (etat) {
            case REFLEXION: return Color.parseColor("#8C7BFF");
            case PAROLE: return Color.parseColor("#4FE3FF");
            case ECOUTE: return Color.parseColor("#3DF5C8");
            case ERREUR: return Color.parseColor("#FF5A6E");
            default: return Color.parseColor("#29D3FF");
        }
    }

    private static int alpha(int couleur, float a) {
        return Color.argb(Math.round(Math.max(0, Math.min(1, a)) * 255), Color.red(couleur), Color.green(couleur), Color.blue(couleur));
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        long maintenant = System.nanoTime();
        float dt = Math.min(0.05f, (maintenant - dernier) / 1e9f);
        dernier = maintenant;
        float t = (System.currentTimeMillis() - debut) / 1000f;
        float te = (System.currentTimeMillis() - debutEtat) / 1000f;
        volume += (volumeCible - volume) * Math.min(1f, dt * 12f);
        if (etat != Etat.ECOUTE) volumeCible *= 0.9f;

        float vitesse;
        switch (etat) {
            case REFLEXION: vitesse = 220f; break;
            case ECOUTE: vitesse = 70f + volume * 160f; break;
            case PAROLE: vitesse = 90f; break;
            case DEMARRAGE: vitesse = 160f; break;
            default: vitesse = 22f;
        }
        rotation = (rotation + vitesse * dt) % 360f;

        float w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h / 2f;
        float R = Math.min(w, h) * 0.42f;
        int coul = couleurPrincipale();

        // Ouverture : les anneaux se déploient au démarrage
        float deploiement = etat == Etat.DEMARRAGE ? Math.min(1f, te / 1.4f) : 1f;
        float ease = 1f - (float) Math.pow(1f - deploiement, 3);
        R *= 0.35f + 0.65f * ease;

        // Pulsation : respiration au repos, battement à la voix
        float pulse;
        if (etat == Etat.PAROLE) pulse = 0.5f + 0.5f * (float) Math.abs(Math.sin(t * 7.5f)) * (0.6f + 0.4f * (float) Math.sin(t * 2.3f));
        else if (etat == Etat.ECOUTE) pulse = volume;
        else pulse = 0.25f + 0.25f * (float) Math.sin(t * 1.6f);

        // Halo central
        float rc = R * (0.30f + 0.08f * pulse);
        plein.setShader(new RadialGradient(cx, cy, rc * 2.6f,
                new int[]{alpha(Color.WHITE, 0.95f), alpha(coul, 0.75f), alpha(coul, 0.15f), Color.TRANSPARENT},
                new float[]{0f, 0.25f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, rc * 2.6f, plein);
        plein.setShader(null);

        // Cœur hexagonal du réacteur
        trait.setColor(alpha(Color.WHITE, 0.9f));
        trait.setStrokeWidth(R * 0.018f);
        android.graphics.Path hex = new android.graphics.Path();
        for (int i = 0; i < 6; i++) {
            double a = Math.toRadians(60 * i + rotation * 0.4f);
            float x = cx + (float) Math.cos(a) * rc * 0.75f, y = cy + (float) Math.sin(a) * rc * 0.75f;
            if (i == 0) hex.moveTo(x, y); else hex.lineTo(x, y);
        }
        hex.close();
        c.drawPath(hex, trait);

        // Anneaux segmentés (tournent en sens contraires)
        dessinerAnneau(c, cx, cy, R * 0.55f, R * 0.035f, 12, 18f, rotation * 1.6f, coul, 0.95f);
        dessinerAnneau(c, cx, cy, R * 0.70f, R * 0.016f, 48, 4f, -rotation * 0.9f, coul, 0.6f + 0.3f * pulse);
        dessinerAnneau(c, cx, cy, R * 0.84f, R * 0.028f, 3, 70f, rotation * 0.7f + 30, coul, 0.9f);
        dessinerAnneau(c, cx, cy, R * 0.96f, R * 0.010f, 90, 1.6f, -rotation * 0.35f, coul, 0.45f);

        // Onde de voix : un cercle qui se déforme avec le son
        if (etat == Etat.ECOUTE || etat == Etat.PAROLE) {
            android.graphics.Path onde = new android.graphics.Path();
            int n = 120;
            float amp = R * (0.04f + 0.10f * pulse);
            for (int i = 0; i <= n; i++) {
                double a = 2 * Math.PI * i / n;
                float d = (float) (Math.sin(a * 6 + t * 9) * 0.6 + Math.sin(a * 11 - t * 13) * 0.4);
                float r = R * 1.06f + amp * d;
                float x = cx + (float) Math.cos(a) * r, y = cy + (float) Math.sin(a) * r;
                if (i == 0) onde.moveTo(x, y); else onde.lineTo(x, y);
            }
            halo.setColor(alpha(coul, 0.8f));
            halo.setStrokeWidth(R * 0.03f);
            c.drawPath(onde, halo);
            trait.setColor(alpha(coul, 0.95f));
            trait.setStrokeWidth(R * 0.010f);
            c.drawPath(onde, trait);
        }

        // Balayage radar
        if (etat == Etat.REFLEXION || etat == Etat.DEMARRAGE) {
            float a = (t * 260f) % 360f;
            rect.set(cx - R * 1.12f, cy - R * 1.12f, cx + R * 1.12f, cy + R * 1.12f);
            halo.setColor(alpha(coul, 0.7f));
            halo.setStrokeWidth(R * 0.05f);
            c.drawArc(rect, a, 40, false, halo);
        }

        // Particules en orbite
        plein.setColor(alpha(coul, 0.8f));
        for (int i = 0; i < particulesAngle.length; i++) {
            particulesAngle[i] = (particulesAngle[i] + particulesVitesse[i] * dt * (etat == Etat.REFLEXION ? 3f : 1f)) % 360f;
            double a = Math.toRadians(particulesAngle[i]);
            float r = R * (particulesRayon[i] + 0.25f) * (1f + 0.05f * pulse);
            float taille = R * (0.006f + 0.008f * ((i * 37) % 5) / 5f);
            plein.setAlpha(Math.round(120 + 120 * (float) Math.abs(Math.sin(t * 2 + i))));
            c.drawCircle(cx + (float) Math.cos(a) * r, cy + (float) Math.sin(a) * r, taille, plein);
        }

        // Graduations façon viseur
        trait.setColor(alpha(coul, 0.35f));
        trait.setStrokeWidth(R * 0.008f);
        for (int i = 0; i < 4; i++) {
            double a = Math.toRadians(90 * i + 45);
            float r1 = R * 1.18f, r2 = R * 1.28f;
            c.drawLine(cx + (float) Math.cos(a) * r1, cy + (float) Math.sin(a) * r1,
                    cx + (float) Math.cos(a) * r2, cy + (float) Math.sin(a) * r2, trait);
        }

        postInvalidateOnAnimation();
    }

    private void dessinerAnneau(Canvas c, float cx, float cy, float r, float epaisseur, int segments, float longueur,
                                float decalage, int coul, float opacite) {
        rect.set(cx - r, cy - r, cx + r, cy + r);
        float pas = 360f / segments;
        halo.setColor(alpha(coul, opacite * 0.55f));
        halo.setStrokeWidth(epaisseur * 2.4f);
        trait.setColor(alpha(coul, opacite));
        trait.setStrokeWidth(epaisseur);
        for (int i = 0; i < segments; i++) {
            float a = decalage + i * pas;
            c.drawArc(rect, a, Math.min(longueur, pas * 0.92f), false, halo);
            c.drawArc(rect, a, Math.min(longueur, pas * 0.92f), false, trait);
        }
    }
}
