package fr.kubina.jarvis;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Petites icônes dessinées au trait (aucune image) : micro, envoyer, réglages, stop, clavier, fermer. */
public class IconeView extends View {
    public enum Forme { MICRO, ENVOYER, REGLAGES, STOP, FERMER, COPIER }

    private Forme forme;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path chemin = new Path();
    private final RectF r = new RectF();

    public IconeView(Context c, Forme f, int couleur) {
        super(c);
        forme = f;
        p.setColor(couleur);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
    }

    public void setForme(Forme f) {
        if (f != forme) {
            forme = f;
            invalidate();
        }
    }

    public void setCouleur(int c) {
        p.setColor(c);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), s = Math.min(w, h) * 0.5f, cx = w / 2f, cy = h / 2f;
        p.setStrokeWidth(Math.max(2f, s * 0.13f));
        p.setStyle(Paint.Style.STROKE);
        chemin.reset();
        switch (forme) {
            case MICRO:
                r.set(cx - s * 0.28f, cy - s * 0.62f, cx + s * 0.28f, cy + s * 0.18f);
                c.drawRoundRect(r, s * 0.28f, s * 0.28f, p);
                r.set(cx - s * 0.5f, cy - s * 0.4f, cx + s * 0.5f, cy + s * 0.42f);
                c.drawArc(r, 10, 160, false, p);
                c.drawLine(cx, cy + s * 0.42f, cx, cy + s * 0.66f, p);
                c.drawLine(cx - s * 0.26f, cy + s * 0.66f, cx + s * 0.26f, cy + s * 0.66f, p);
                break;
            case ENVOYER:
                chemin.moveTo(cx - s * 0.55f, cy - s * 0.55f);
                chemin.lineTo(cx + s * 0.6f, cy);
                chemin.lineTo(cx - s * 0.55f, cy + s * 0.55f);
                chemin.lineTo(cx - s * 0.32f, cy);
                chemin.close();
                p.setStyle(Paint.Style.FILL_AND_STROKE);
                c.drawPath(chemin, p);
                break;
            case REGLAGES:
                for (int i = 0; i < 3; i++) {
                    float y = cy + (i - 1) * s * 0.5f, x = cx + (i == 1 ? 0.25f : -0.22f) * s;
                    c.drawLine(cx - s * 0.62f, y, cx + s * 0.62f, y, p);
                    p.setStyle(Paint.Style.FILL);
                    c.drawCircle(x, y, s * 0.16f, p);
                    p.setStyle(Paint.Style.STROKE);
                }
                break;
            case STOP:
                p.setStyle(Paint.Style.FILL);
                r.set(cx - s * 0.36f, cy - s * 0.36f, cx + s * 0.36f, cy + s * 0.36f);
                c.drawRoundRect(r, s * 0.1f, s * 0.1f, p);
                break;
            case FERMER:
                c.drawLine(cx - s * 0.45f, cy - s * 0.45f, cx + s * 0.45f, cy + s * 0.45f, p);
                c.drawLine(cx + s * 0.45f, cy - s * 0.45f, cx - s * 0.45f, cy + s * 0.45f, p);
                break;
            case COPIER:
                r.set(cx - s * 0.5f, cy - s * 0.3f, cx + s * 0.2f, cy + s * 0.6f);
                c.drawRoundRect(r, s * 0.1f, s * 0.1f, p);
                r.set(cx - s * 0.2f, cy - s * 0.6f, cx + s * 0.5f, cy + s * 0.3f);
                c.drawRoundRect(r, s * 0.1f, s * 0.1f, p);
                break;
        }
    }
}
