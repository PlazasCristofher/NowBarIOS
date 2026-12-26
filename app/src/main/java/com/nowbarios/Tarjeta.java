package com.nowbarios;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.widget.LinearLayout;

/** El panel de vidrio: brillo en el borde, se hunde al tocar y se quita deslizando. */
class Tarjeta extends LinearLayout {
    interface Gestos {
        void presion(boolean si);
        void lado(float dx);
        void soltarLado(float dx, float velocidad);
    }

    Gestos gestos;
    private final Paint borde = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float radio, d;
    private float x0, y0;
    private boolean deslizando, oscuro;
    private VelocityTracker velocidad;

    Tarjeta(Context c) {
        super(c);
        setOrientation(VERTICAL);
        setWillNotDraw(false);
        d = c.getResources().getDisplayMetrics().density;
        radio = 30 * d; // el mismo del recorte de la tarjeta
        borde.setStyle(Paint.Style.STROKE);
        borde.setStrokeWidth(1.4f * d);
    }

    void setOscuro(boolean si) {
        oscuro = si;
        pintarBorde(getWidth(), getHeight());
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        pintarBorde(w, h);
    }

    private void pintarBorde(int w, int h) {
        borde.setShader(new LinearGradient(0, 0, w, h,
                oscuro ? new int[]{0x66FFFFFF, 0x14FFFFFF, 0x0DFFFFFF, 0x40FFFFFF}
                        : new int[]{0xF2FFFFFF, 0x26FFFFFF, 0x1AFFFFFF, 0xBFFFFFFF},
                new float[]{0, 0.3f, 0.7f, 1}, Shader.TileMode.CLAMP));
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        float m = borde.getStrokeWidth() / 2;
        canvas.drawRoundRect(m, m, getWidth() - m, getHeight() - m, radio - m, radio - m, borde);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        seguir(e);
        return deslizando;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        seguir(e);
        if (deslizando) return true;
        return super.onTouchEvent(e);
    }

    private void seguir(MotionEvent e) {
        float x = e.getRawX(), y = e.getRawY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                x0 = x;
                y0 = y;
                deslizando = false;
                velocidad = VelocityTracker.obtain();
                gestos.presion(true);
                break;
            case MotionEvent.ACTION_MOVE: {
                float dx = x - x0;
                int minimo = ViewConfiguration.get(getContext()).getScaledTouchSlop();
                if (!deslizando && dx < -minimo && Math.abs(dx) > Math.abs(y - y0) * 1.5f) {
                    deslizando = true;
                    gestos.presion(false);
                    getParent().requestDisallowInterceptTouchEvent(true);
                    cancelLongPress();
                    setPressed(false);
                }
                if (deslizando) gestos.lado(Math.min(0, dx));
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                gestos.presion(false);
                if (deslizando && velocidad != null) {
                    velocidad.computeCurrentVelocity(1000);
                    gestos.soltarLado(Math.min(0, x - x0), velocidad.getXVelocity());
                }
                deslizando = false;
                break;
        }
        if (velocidad != null) {
            MotionEvent copia = MotionEvent.obtain(e);
            copia.setLocation(x, y);
            velocidad.addMovement(copia);
            copia.recycle();
        }
    }
}
