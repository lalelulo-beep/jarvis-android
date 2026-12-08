package fr.kubina.jarvis;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

import java.util.ArrayList;
import java.util.Random;

/**
 * L'hologramme de Jarvis, version 3 :
 * - un globe 3D en fil de fer qui tourne, et qui s'incline quand tu penches le téléphone (parallaxe) ;
 * - des anneaux segmentés, un cœur lumineux et des particules en orbite ;
 * - le vrai spectre de la voix de Jarvis quand il parle, ta voix quand il écoute ;
 * - un texte de bord qui tourne autour (heure, batterie, état) ;
 * - une onde de choc quand tu le touches, et un « glitch » holographique à chaque changement d'état.
 */
public class HologrammeView extends View {

    public enum Etat { DEMARRAGE, REPOS, ECOUTE, REFLEXION, PAROLE, ERREUR }

    private Etat etat = Etat.DEMARRAGE;
    private final Paint trait = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint plein = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ecrit = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path chemin = new Path();
    private final long debut = System.currentTimeMillis();
    private long debutEtat = debut;
    private long dernier = System.nanoTime();
    private float volume = 0f, volumeCible = 0f;
    private float rotation = 0f, rotationGlobe = 0f;
    private float inclinaisonX = 0f, inclinaisonY = 0f, cibleX = 0f, cibleY = 0f;
    private final float[] spectre = new float[48];
    private final float[] spectreCible = new float[48];
    private final ArrayList<float[]> ondes = new ArrayList<>();   // {naissance}
    private String bandeau = "J.A.R.V.I.S  •  SYSTÈMES NOMINAUX  •  ";
    private final float[] pa = new float[60], pr = new float[60], pv = new float[60];

    public HologrammeView(Context c) {
        super(c);
        trait.setStyle(Paint.Style.STROKE);
        trait.setStrokeCap(Paint.Cap.ROUND);
        ecrit.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        ecrit.setLetterSpacing(0.25f);
        Random r = new Random(11);
        for (int i = 0; i < pa.length; i++) {
            pa[i] = r.nextFloat() * 360f;
            pr[i] = 1.02f + r.nextFloat() * 0.45f;
            pv[i] = (r.nextBoolean() ? 1 : -1) * (6f + r.nextFloat() * 34f);
        }
    }

    // ------------------------------------------------------------------ commandes
    public void setEtat(Etat e) {
        if (e != etat) {
            etat = e;
            debutEtat = System.currentTimeMillis();
        }
    }

    public Etat getEtat() {
        return etat;
    }

    public void setNiveauMicro(float rmsDb) {
        volumeCible = Math.max(0f, Math.min(1f, (rmsDb + 2f) / 12f));
    }

    /** Spectre réel de la voix (0..1 par bande), venant du Visualizer du lecteur audio. */
    public void setSpectre(float[] bandes) {
        int n = Math.min(bandes.length, spectreCible.length);
        System.arraycopy(bandes, 0, spectreCible, 0, n);
    }

    /** Inclinaison du téléphone (gravité x/y en m/s²) : le globe se penche avec. */
    public void setInclinaison(float gx, float gy) {
        cibleX = Math.max(-1f, Math.min(1f, gx / 9.81f));
        cibleY = Math.max(-1f, Math.min(1f, (gy - 6.5f) / 9.81f));
    }

    public void setBandeau(String texte) {
        bandeau = texte;
    }

    /** Onde de choc (au toucher). */
    public void onde() {
        ondes.add(new float[]{(System.currentTimeMillis() - debut) / 1000f});
    }

    // ------------------------------------------------------------------ couleurs
    private int couleur() {
        switch (etat) {
            case REFLEXION: return Color.parseColor("#9A86FF");
            case PAROLE: return Color.parseColor("#4FE3FF");
            case ECOUTE: return Color.parseColor("#3DF5C8");
            case ERREUR: return Color.parseColor("#FF5A6E");
            default: return Color.parseColor("#29D3FF");
        }
    }

    private static int a(int c, float alpha) {
        return Color.argb(Math.round(Math.max(0, Math.min(1, alpha)) * 255), Color.red(c), Color.green(c), Color.blue(c));
    }

    // ------------------------------------------------------------------ dessin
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
        inclinaisonX += (cibleX - inclinaisonX) * Math.min(1f, dt * 4f);
        inclinaisonY += (cibleY - inclinaisonY) * Math.min(1f, dt * 4f);
        float energieSpectre = 0f;
        for (int i = 0; i < spectre.length; i++) {
            spectre[i] += (spectreCible[i] - spectre[i]) * Math.min(1f, dt * 18f);
            spectreCible[i] *= 0.92f;
            energieSpectre += spectre[i];
        }
        energieSpectre /= spectre.length;

        float vitesse;
        switch (etat) {
            case REFLEXION: vitesse = 240f; break;
            case ECOUTE: vitesse = 60f + volume * 180f; break;
            case PAROLE: vitesse = 80f + energieSpectre * 200f; break;
            case DEMARRAGE: vitesse = 200f; break;
            default: vitesse = 18f;
        }
        rotation = (rotation + vitesse * dt) % 360f;
        rotationGlobe += dt * (etat == Etat.REFLEXION ? 1.8f : 0.45f);

        float w = getWidth(), h = getHeight();
        float cx = w / 2f + inclinaisonX * w * 0.03f, cy = h / 2f + inclinaisonY * h * 0.03f;
        float R = Math.min(w, h) * 0.36f;
        int coul = couleur();

        float deploiement = etat == Etat.DEMARRAGE ? Math.min(1f, te / 1.5f) : 1f;
        R *= 0.25f + 0.75f * (1f - (float) Math.pow(1f - deploiement, 3));

        float pulse;
        if (etat == Etat.PAROLE) pulse = Math.min(1f, energieSpectre * 2.5f + 0.15f);
        else if (etat == Etat.ECOUTE) pulse = volume;
        else pulse = 0.2f + 0.2f * (float) Math.sin(t * 1.5f);

        // Glitch holographique pendant 0,35 s après chaque changement d'état
        boolean glitch = te < 0.35f && etat != Etat.DEMARRAGE;
        if (glitch) {
            float dec = R * 0.04f * (float) Math.sin(te * 90);
            dessinerTout(c, cx - dec, cy, R, Color.argb(120, 255, 60, 90), t, pulse, 0.5f);
            dessinerTout(c, cx + dec, cy, R, Color.argb(120, 60, 160, 255), t, pulse, 0.5f);
        }
        dessinerTout(c, cx, cy, R, coul, t, pulse, 1f);

        // Ondes de choc
        for (int i = ondes.size() - 1; i >= 0; i--) {
            float age = t - ondes.get(i)[0];
            if (age > 1.2f) { ondes.remove(i); continue; }
            float k = age / 1.2f;
            trait.setColor(a(coul, 0.8f * (1 - k)));
            trait.setStrokeWidth(R * 0.03f * (1 - k) + 1);
            c.drawCircle(cx, cy, R * (0.3f + 1.4f * k), trait);
        }

        // Texte de bord en orbite
        ecrit.setTextSize(R * 0.075f);
        ecrit.setColor(a(coul, 0.75f));
        chemin.reset();
        chemin.addCircle(cx, cy, R * 1.48f, Path.Direction.CW);
        c.save();
        c.rotate(-rotation * 0.25f, cx, cy);
        c.drawTextOnPath(bandeau + bandeau, chemin, 0, 0, ecrit);
        c.restore();

        postInvalidateOnAnimation();
    }

    private void dessinerTout(Canvas c, float cx, float cy, float R, int coul, float t, float pulse, float force) {
        // Halo du cœur
        float rc = R * (0.22f + 0.07f * pulse);
        plein.setShader(new RadialGradient(cx, cy, rc * 3f,
                new int[]{a(Color.WHITE, 0.95f * force), a(coul, 0.7f * force), a(coul, 0.12f * force), Color.TRANSPARENT},
                new float[]{0f, 0.22f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, rc * 3f, plein);
        plein.setShader(null);

        globe(c, cx, cy, R * 0.62f, coul, force, pulse);

        anneau(c, cx, cy, R * 0.80f, R * 0.030f, 10, 22f, rotation * 1.5f, coul, 0.9f * force);
        anneau(c, cx, cy, R * 0.90f, R * 0.012f, 60, 3f, -rotation * 0.8f, coul, (0.45f + 0.4f * pulse) * force);
        anneau(c, cx, cy, R * 1.00f, R * 0.026f, 3, 75f, rotation * 0.6f + 30, coul, 0.85f * force);
        anneau(c, cx, cy, R * 1.10f, R * 0.009f, 120, 1.2f, -rotation * 0.3f, coul, 0.4f * force);

        // Spectre en étoile autour du globe : voix de Jarvis (parole) ou ta voix (écoute)
        if (etat == Etat.PAROLE || etat == Etat.ECOUTE) {
            int n = spectre.length;
            trait.setStrokeWidth(R * 0.022f);
            for (int i = 0; i < n * 2; i++) {
                int b = i < n ? i : 2 * n - 1 - i;
                float v = etat == Etat.PAROLE ? spectre[b]
                        : volume * (0.55f + 0.45f * (float) Math.abs(Math.sin(t * 10 + i * 0.7)));
                double ang = Math.toRadians(i * 180.0 / n + rotation * 0.2);
                float r1 = R * 1.17f, r2 = r1 + R * (0.03f + 0.32f * v);
                trait.setColor(a(coul, (0.35f + 0.6f * v) * force));
                c.drawLine(cx + (float) Math.cos(ang) * r1, cy + (float) Math.sin(ang) * r1,
                        cx + (float) Math.cos(ang) * r2, cy + (float) Math.sin(ang) * r2, trait);
            }
        }

        // Balayage radar (réflexion, démarrage)
        if (etat == Etat.REFLEXION || etat == Etat.DEMARRAGE) {
            float ang = (t * 280f) % 360f;
            rect.set(cx - R * 1.25f, cy - R * 1.25f, cx + R * 1.25f, cy + R * 1.25f);
            for (int k = 0; k < 6; k++) {
                trait.setColor(a(coul, (0.6f - k * 0.1f) * force));
                trait.setStrokeWidth(R * 0.035f);
                c.drawArc(rect, ang - k * 7, 7, false, trait);
            }
        }

        // Particules
        for (int i = 0; i < pa.length; i++) {
            pa[i] = (pa[i] + pv[i] * 0.016f * (etat == Etat.REFLEXION ? 3f : 1f)) % 360f;
            double ang = Math.toRadians(pa[i]);
            float r = R * pr[i] * (1f + 0.06f * pulse);
            plein.setColor(a(coul, (0.35f + 0.5f * (float) Math.abs(Math.sin(t * 1.7 + i))) * force));
            c.drawCircle(cx + (float) Math.cos(ang) * r, cy + (float) Math.sin(ang) * r, R * (0.006f + (i % 4) * 0.003f), plein);
        }
    }

    /** Globe 3D en fil de fer (parallèles et méridiens), incliné selon le téléphone. */
    private void globe(Canvas c, float cx, float cy, float r, int coul, float force, float pulse) {
        double yaw = rotationGlobe;
        double pitch = 0.35 + inclinaisonY * 0.6;
        double roll = inclinaisonX * 0.5;
        float sy = (float) Math.sin(yaw), cyw = (float) Math.cos(yaw);
        float sp = (float) Math.sin(pitch), cp = (float) Math.cos(pitch);
        float sr = (float) Math.sin(roll), cr = (float) Math.cos(roll);
        r *= 1f + 0.05f * pulse;
        trait.setStrokeWidth(Math.max(1.2f, r * 0.012f));
        int pas = 32;
        // parallèles
        for (int lat = -60; lat <= 60; lat += 30) {
            ligneGlobe(c, cx, cy, r, coul, force, true, lat, pas, sy, cyw, sp, cp, sr, cr);
        }
        // méridiens
        for (int lon = 0; lon < 180; lon += 30) {
            ligneGlobe(c, cx, cy, r, coul, force, false, lon, pas, sy, cyw, sp, cp, sr, cr);
        }
    }

    private void ligneGlobe(Canvas c, float cx, float cy, float r, int coul, float force, boolean parallele, int valeur,
                            int pas, float sy, float cyw, float sp, float cp, float sr, float cr) {
        float px = 0, py = 0;
        boolean premier = true;
        for (int i = 0; i <= pas; i++) {
            double u = 2 * Math.PI * i / pas;
            double lat = parallele ? Math.toRadians(valeur) : u;
            double lon = parallele ? u : Math.toRadians(valeur);
            float x = (float) (Math.cos(lat) * Math.cos(lon));
            float y = (float) Math.sin(lat);
            float z = (float) (Math.cos(lat) * Math.sin(lon));
            // rotation autour de Y (lacet)
            float x1 = x * cyw + z * sy, z1 = -x * sy + z * cyw;
            // rotation autour de X (tangage)
            float y2 = y * cp - z1 * sp, z2 = y * sp + z1 * cp;
            // rotation autour de Z (roulis)
            float x3 = x1 * cr - y2 * sr, y3 = x1 * sr + y2 * cr;
            float persp = 1f / (1.9f - z2 * 0.35f);
            float X = cx + x3 * r * persp * 1.9f, Y = cy + y3 * r * persp * 1.9f;
            if (!premier) {
                float profondeur = (z2 + 1f) / 2f;   // 0 = derrière, 1 = devant
                trait.setColor(a(coul, (0.12f + 0.65f * profondeur) * force));
                c.drawLine(px, py, X, Y, trait);
            }
            px = X;
            py = Y;
            premier = false;
        }
    }

    private void anneau(Canvas c, float cx, float cy, float r, float ep, int segments, float longueur,
                        float decalage, int coul, float opacite) {
        rect.set(cx - r, cy - r, cx + r, cy + r);
        float pas = 360f / segments;
        float l = Math.min(longueur, pas * 0.9f);
        // lueur (traits larges et transparents) puis trait net
        trait.setColor(a(coul, opacite * 0.18f));
        trait.setStrokeWidth(ep * 3.2f);
        for (int i = 0; i < segments; i++) c.drawArc(rect, decalage + i * pas, l, false, trait);
        trait.setColor(a(coul, opacite));
        trait.setStrokeWidth(ep);
        for (int i = 0; i < segments; i++) c.drawArc(rect, decalage + i * pas, l, false, trait);
    }
}
