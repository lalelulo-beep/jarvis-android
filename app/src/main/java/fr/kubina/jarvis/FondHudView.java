package fr.kubina.jarvis;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/** Fond « tête haute » : dégradé nuit, grille fine, ligne de balayage et coins de viseur. */
public class FondHudView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final long debut = System.currentTimeMillis();

    public FondHudView(Context c) {
        super(c);
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float t = (System.currentTimeMillis() - debut) / 1000f;
        float d = getResources().getDisplayMetrics().density;

        p.setShader(new LinearGradient(0, 0, 0, h, new int[]{Color.parseColor("#04070D"), Color.parseColor("#071424"),
                Color.parseColor("#03060B")}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(new RadialGradient(w / 2f, h * 0.30f, w * 0.75f, Color.argb(60, 41, 211, 255), Color.TRANSPARENT,
                Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);

        // Grille en perspective très discrète
        p.setStrokeWidth(1f);
        p.setColor(Color.argb(16, 41, 211, 255));
        float pas = 28 * d;
        float decal = (t * 6 * d) % pas;
        for (float x = 0; x < w; x += pas) c.drawLine(x, 0, x, h, p);
        for (float y = decal; y < h; y += pas) c.drawLine(0, y, w, y, p);

        // Ligne de balayage qui descend doucement
        float y = (t * 60 * d) % (h + 200 * d) - 100 * d;
        p.setShader(new LinearGradient(0, y - 60 * d, 0, y, Color.TRANSPARENT, Color.argb(28, 41, 211, 255), Shader.TileMode.CLAMP));
        c.drawRect(0, y - 60 * d, w, y, p);
        p.setShader(null);

        // Coins de viseur
        p.setColor(Color.argb(110, 41, 211, 255));
        p.setStrokeWidth(2 * d);
        float m = 10 * d, l = 26 * d;
        c.drawLine(m, m, m + l, m, p); c.drawLine(m, m, m, m + l, p);
        c.drawLine(w - m, m, w - m - l, m, p); c.drawLine(w - m, m, w - m, m + l, p);
        c.drawLine(m, h - m, m + l, h - m, p); c.drawLine(m, h - m, m, h - m - l, p);
        c.drawLine(w - m, h - m, w - m - l, h - m, p); c.drawLine(w - m, h - m, w - m, h - m - l, p);

        postInvalidateDelayed(33);
    }
}
