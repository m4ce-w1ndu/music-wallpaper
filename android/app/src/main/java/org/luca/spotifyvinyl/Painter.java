package org.luca.spotifyvinyl;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;

/** Disegna su bitmap i pezzi con testo (voci attorno al vinile). */
final class Painter {
    static final int FG = Color.rgb(0xee, 0xf2, 0xf7);
    static final int DIM = Color.argb(140, 0xee, 0xf2, 0xf7);
    final Typeface archivo, inter500, inter700;

    Painter(Context c) {
        archivo = Typeface.createFromAsset(c.getAssets(), "fonts/archivo-black.ttf");
        inter500 = new Typeface.Builder(c.getAssets(), "fonts/inter.ttf").setFontVariationSettings("'wght' 500").build();
        inter700 = new Typeface.Builder(c.getAssets(), "fonts/inter.ttf").setFontVariationSettings("'wght' 700").build();
    }

    /** Bitmap + dove sta il contenuto (per ancorarlo come l'elemento HTML: origine a sinistra, a metà altezza). */
    static final class Item {
        Bitmap bmp; float padL, padT, w, h;
    }

    TextPaint text(Typeface tf, float size, int color) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        p.setTypeface(tf); p.setTextSize(size); p.setColor(color);
        return p;
    }

    static String fit(String s, TextPaint p, float w) {
        return TextUtils.ellipsize(s == null ? "" : s, p, Math.max(w, 10), TextUtils.TruncateAt.END).toString();
    }

    /** Copertina con angoli arrotondati e ombra. */
    static void thumb(Canvas c, Bitmap art, float x, float y, float size, float r, float S) {
        Paint sh = new Paint(Paint.ANTI_ALIAS_FLAG);
        sh.setColor(Color.argb(153, 0, 0, 0));
        sh.setMaskFilter(new BlurMaskFilter(Math.max(1, 6 * S), BlurMaskFilter.Blur.NORMAL));
        c.drawRoundRect(new RectF(x, y + 2 * S, x + size, y + size + 2 * S), r, r, sh);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        if (art == null) { p.setColor(0xff222222); c.drawRoundRect(new RectF(x, y, x + size, y + size), r, r, p); return; }
        BitmapShader bs = new BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        float sc = size / Math.min(art.getWidth(), art.getHeight());
        Matrix m = new Matrix();
        m.setScale(sc, sc);
        m.postTranslate(x - (art.getWidth() * sc - size) / 2, y - (art.getHeight() * sc - size) / 2);
        bs.setLocalMatrix(m);
        p.setShader(bs);
        c.drawRoundRect(new RectF(x, y, x + size, y + size), r, r, p);
    }

    /**
     * Voce con miniatura + righe di testo (NOW PLAYING / PROSSIMO / ultimi ascoltati).
     * Dimensioni in px CSS del desktop, moltiplicate per S.
     */
    Item entry(Bitmap art, float thumbCss, String label, float labelCss, String title, float titleCss,
               String artist, float artistCss, float maxTitlePx, float S) {
        float pad = 14 * S, gap = (thumbCss >= 50 ? 12 : 10) * S;
        float th = art != null ? thumbCss * S : 0;
        TextPaint lp = label != null ? text(inter700, labelCss * S, DIM) : null;
        if (lp != null) lp.setLetterSpacing(2.5f / labelCss);
        TextPaint tp = text(archivo, titleCss * S, FG);
        TextPaint ap = text(inter500, artistCss * S, DIM);
        String t = fit(title, tp, maxTitlePx), a = fit(artist, ap, maxTitlePx);
        float lh = lp != null ? labelCss * S * 1.25f : 0, thh = titleCss * S * 1.15f, ahh = artistCss * S * 1.3f;
        float textW = Math.max(tp.measureText(t), ap.measureText(a));
        if (lp != null) textW = Math.max(textW, lp.measureText(label));
        float textH = lh + thh + ahh;
        float w = th + (th > 0 ? gap : 0) + textW, h = Math.max(th, textH);
        Item it = new Item();
        it.padL = pad; it.padT = pad; it.w = w; it.h = h;
        it.bmp = Bitmap.createBitmap((int) Math.ceil(w + 2 * pad), (int) Math.ceil(h + 2 * pad), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(it.bmp);
        if (th > 0) thumb(c, art, pad, pad + (h - th) / 2, th, 6 * S, S);
        float x = pad + th + (th > 0 ? gap : 0), y = pad + (h - textH) / 2;
        int shadow = Color.argb(204, 0, 0, 0);
        if (lp != null) { y += lh; c.drawText(label, x, y - lh * 0.22f, lp); }
        tp.setShadowLayer(7 * S, 0, 0, shadow);
        y += thh; c.drawText(t, x, y - thh * 0.2f, tp);
        ap.setShadowLayer(5 * S, 0, 0, Color.argb(150, 0, 0, 0));
        y += ahh; c.drawText(a, x, y - ahh * 0.25f, ap);
        return it;
    }

}
