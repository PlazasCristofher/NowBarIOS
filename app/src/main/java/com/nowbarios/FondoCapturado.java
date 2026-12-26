package com.nowbarios;

import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.util.DisplayMetrics;
import android.view.View;

import de.robv.android.xposed.XposedBridge;

/**
 * Blur "capturado": el fondo de bloqueo se difumina una sola vez y la tarjeta
 * pinta el pedazo que tiene detras. No necesita live blur.
 */
class FondoCapturado extends Drawable {
    private static final int ESCALA = 8;

    private final View vista;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final int[] pos = new int[2];
    private final Rect destino = new Rect();
    private Bitmap borroso;
    private int idFondo = Integer.MIN_VALUE, tinte, anchoPantalla, altoPantalla;

    private final int radio;

    FondoCapturado(View vista) {
        this(vista, 5);
    }

    FondoCapturado(View vista, int radio) {
        this.radio = radio;
        this.vista = vista;
        ColorMatrix m = new ColorMatrix();
        m.setSaturation(1.35f);
        paint.setColorFilter(new ColorMatrixColorFilter(m));
    }

    void setTinte(int color) {
        tinte = color;
        invalidateSelf();
    }

    /** Vuelve a capturar solo si cambio el fondo. Devuelve false si no se pudo leer. */
    boolean capturar() {
        try {
            Context c = vista.getContext();
            WallpaperManager w = WallpaperManager.getInstance(c);
            int id = w.getWallpaperId(WallpaperManager.FLAG_LOCK);
            int which = id >= 0 ? WallpaperManager.FLAG_LOCK : WallpaperManager.FLAG_SYSTEM;
            if (id < 0) id = w.getWallpaperId(which);
            DisplayMetrics dm = new DisplayMetrics();
            vista.getDisplay().getRealMetrics(dm);
            if (borroso != null && id == idFondo && dm.widthPixels == anchoPantalla) return true;

            Drawable d = w.getDrawable(which);
            if (d == null) d = w.getDrawable();
            if (d == null || d.getIntrinsicWidth() <= 0) return borroso != null;
            anchoPantalla = dm.widthPixels;
            altoPantalla = dm.heightPixels;
            int an = anchoPantalla / ESCALA, al = altoPantalla / ESCALA;
            Bitmap b = Bitmap.createBitmap(an, al, Bitmap.Config.ARGB_8888);
            // igual que se ve: llenando la pantalla y centrado
            float s = Math.max((float) an / d.getIntrinsicWidth(), (float) al / d.getIntrinsicHeight());
            int fw = Math.round(d.getIntrinsicWidth() * s), fh = Math.round(d.getIntrinsicHeight() * s);
            Rect antes = d.copyBounds();
            d.setBounds((an - fw) / 2, (al - fh) / 2, (an + fw) / 2, (al + fh) / 2);
            d.draw(new Canvas(b));
            d.setBounds(antes);
            difuminar(b, radio, 3);
            borroso = b;
            idFondo = id;
            invalidateSelf();
            return true;
        } catch (Throwable t) {
            XposedBridge.log(t);
            return borroso != null;
        }
    }

    /** Desenfoque de caja, varias pasadas (se parece a uno gaussiano). */
    private static void difuminar(Bitmap b, int radio, int pasadas) {
        int w = b.getWidth(), h = b.getHeight();
        int[] a = new int[w * h], tmp = new int[w * h];
        b.getPixels(a, 0, w, 0, 0, w, h);
        for (int i = 0; i < pasadas; i++) {
            pasada(a, tmp, w, h, radio, 1, w);
            pasada(tmp, a, h, w, radio, w, 1);
        }
        b.setPixels(a, 0, w, 0, 0, w, h);
    }

    private static void pasada(int[] de, int[] a, int largo, int lineas, int radio,
                               int paso, int salto) {
        int n = radio * 2 + 1;
        for (int l = 0; l < lineas; l++) {
            int base = l * salto, r = 0, g = 0, b = 0;
            for (int k = -radio; k <= radio; k++) {
                int c = de[base + Math.max(0, Math.min(largo - 1, k)) * paso];
                r += (c >> 16) & 255;
                g += (c >> 8) & 255;
                b += c & 255;
            }
            for (int x = 0; x < largo; x++) {
                a[base + x * paso] = 0xFF000000 | (r / n << 16) | (g / n << 8) | (b / n);
                int sale = de[base + Math.max(0, x - radio) * paso];
                int entra = de[base + Math.min(largo - 1, x + radio + 1) * paso];
                r += ((entra >> 16) & 255) - ((sale >> 16) & 255);
                g += ((entra >> 8) & 255) - ((sale >> 8) & 255);
                b += (entra & 255) - (sale & 255);
            }
        }
    }

    @Override
    public void draw(Canvas canvas) {
        if (borroso != null) {
            vista.getLocationOnScreen(pos);
            destino.set(-pos[0], -pos[1], anchoPantalla - pos[0], altoPantalla - pos[1]);
            canvas.drawBitmap(borroso, null, destino, paint);
        }
        canvas.drawColor(tinte);
    }

    @Override
    public void setAlpha(int alpha) {
    }

    @Override
    public void setColorFilter(ColorFilter cf) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
