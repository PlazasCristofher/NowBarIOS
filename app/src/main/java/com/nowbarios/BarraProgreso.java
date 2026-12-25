package com.nowbarios;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.View;

/** Barra de iOS: se engrosa al tocarla y se arrastra desde donde pongas el dedo. */
class BarraProgreso extends View {
    interface Escucha {
        void moviendo(float fraccion);
        void soltada(float fraccion);
    }

    Escucha escucha;
    boolean tocando;
    private float fraccion, xInicial, fraccionInicial;
    private int tinta; // RGB de la barra: negro en claro, blanco en oscuro
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path recorte = new Path();
    private final Resorte grosor = new Resorte(0, 0.32f, 0.75f, v -> invalidate());

    BarraProgreso(Context c) {
        super(c);
    }

    void setOscuro(boolean si) {
        tinta = si ? 0xFFFFFF : 0;
        invalidate();
    }

    void setFraccion(float f) {
        if (tocando || Math.abs(f - fraccion) < 0.0002f) return;
        fraccion = f;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float d = getResources().getDisplayMetrics().density;
        float g = (7 + 7 * grosor.v) * d;
        float margen = (9 - 6 * grosor.v) * d;
        float y = getHeight() / 2f, ancho = getWidth() - 2 * margen;
        recorte.reset();
        recorte.addRoundRect(margen, y - g / 2, margen + ancho, y + g / 2, g / 2, g / 2, Path.Direction.CW);
        int guardado = canvas.save();
        canvas.clipPath(recorte);
        paint.setColor(0x2E000000 | tinta);
        canvas.drawRect(margen, y - g, margen + ancho, y + g, paint);
        paint.setColor((tocando ? 0xD9000000 : 0x8C000000) | tinta);
        canvas.drawRect(margen, y - g, margen + ancho * fraccion, y + g, paint);
        canvas.restoreToCount(guardado);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                tocando = true;
                xInicial = e.getX();
                fraccionInicial = fraccion;
                grosor.ir(1);
                return true;
            case MotionEvent.ACTION_MOVE:
                fraccion = Math.max(0, Math.min(1,
                        fraccionInicial + (e.getX() - xInicial) / Math.max(1, getWidth())));
                if (escucha != null) escucha.moviendo(fraccion);
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                tocando = false;
                grosor.ir(0);
                if (escucha != null && e.getActionMasked() == MotionEvent.ACTION_UP) {
                    escucha.soltada(fraccion);
                }
                return true;
        }
        return false;
    }
}
