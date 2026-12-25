package com.nowbarios;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

import java.util.Random;

/** Onda de musica: barras que respiran despacio; en pausa quedan como puntos. */
class Puntos extends View {
    private static final int N = 6;
    private static final long CAMBIO_MS = 420; // mas grande = mas lenta

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random azar = new Random();
    private final float[] alto = new float[N], meta = new float[N];
    private boolean sonando;
    private long ultimoCambio, anterior;

    Puntos(Context c) {
        super(c);
        paint.setColor(0x66000000);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    void setColor(int color) {
        paint.setColor(color);
        invalidate();
    }

    void setSonando(boolean s) {
        if (s != sonando) {
            sonando = s;
            ultimoCambio = 0;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        long ahora = SystemClock.uptimeMillis();
        float dt = anterior == 0 ? 16 : Math.min(ahora - anterior, 50);
        anterior = ahora;
        if (ahora - ultimoCambio > CAMBIO_MS) {
            ultimoCambio = ahora;
            for (int i = 0; i < N; i++) {
                float centro = 1 - Math.abs(i - 2.5f) / 4f;
                meta[i] = sonando ? (0.15f + 0.85f * azar.nextFloat()) * centro : 0;
            }
        }
        float paso = getWidth() / (float) N, medio = getHeight() / 2f;
        paint.setStrokeWidth(paso * 0.5f);
        float suave = 1 - (float) Math.exp(-dt / 170f);
        boolean quieto = true;
        for (int i = 0; i < N; i++) {
            alto[i] += (meta[i] - alto[i]) * suave;
            if (alto[i] > 0.01f) quieto = false;
            float x = paso * (i + 0.5f), h = alto[i] * medio * 0.8f;
            canvas.drawLine(x, medio - h, x, medio + h + 0.1f, paint);
        }
        if ((sonando || !quieto) && isShown()) postInvalidateOnAnimation();
    }
}
