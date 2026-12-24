package com.nowbarios;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

/** Los puntitos de la esquina: quietos en pausa, bailan cuando suena. */
class Puntos extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean sonando;

    Puntos(Context c) {
        super(c);
        paint.setColor(0x66000000);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    void setSonando(boolean s) {
        if (s != sonando) {
            sonando = s;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float paso = getWidth() / 6f;
        float medio = getHeight() / 2f;
        paint.setStrokeWidth(paso * 0.55f);
        double t = SystemClock.uptimeMillis() / 130.0;
        for (int i = 0; i < 6; i++) {
            float alto = sonando ? (float) Math.abs(Math.sin(t + i * 1.7)) * medio * 0.75f : 0;
            float x = paso * (i + 0.5f);
            canvas.drawLine(x, medio - alto, x, medio + alto + 0.1f, paint);
        }
        if (sonando && isShown()) postInvalidateDelayed(50);
    }
}
