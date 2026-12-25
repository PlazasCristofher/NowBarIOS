package com.nowbarios;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.CornerPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import android.view.animation.PathInterpolator;

/** Botones dibujados a mano, con las animaciones de iOS. */
class IconButton extends View {
    static final int ANTERIOR = 0, PLAY = 1, PAUSA = 2, SIGUIENTE = 3, SALIDA = 4;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Resorte encoger, brillo;
    private int tipo, tipoAntes;
    private float cambio = 1, salto = 1;

    IconButton(Context c, int tipo) {
        super(c);
        this.tipo = tipoAntes = tipo;
        paint.setColor(tipo == SALIDA ? 0x80000000 : 0xFF111111);
        encoger = new Resorte(1, 0.32f, 0.6f, v -> {
            setScaleX(v);
            setScaleY(v);
        });
        brillo = new Resorte(0, 0.3f, 1f, v -> invalidate());
        setClickable(true);
    }

    void setColor(int color) {
        paint.setColor(color);
        invalidate();
    }

    void setTipo(int t) {
        if (t == tipo) return;
        tipoAntes = tipo;
        tipo = t;
        animar(260, f -> cambio = f);
    }

    /** Las flechas "avanzan" al cambiar de cancion. */
    void saltar() {
        animar(420, f -> salto = f);
    }

    private interface Paso { void en(float f); }

    private void animar(int ms, Paso p) {
        ValueAnimator a = ValueAnimator.ofFloat(0, 1);
        a.setDuration(ms);
        a.setInterpolator(new PathInterpolator(0.25f, 0.9f, 0.3f, 1f));
        a.addUpdateListener(x -> {
            p.en((float) x.getAnimatedValue());
            invalidate();
        });
        a.start();
    }

    @Override
    protected void drawableStateChanged() {
        super.drawableStateChanged();
        if (encoger == null) return;
        boolean p = isPressed();
        encoger.ir(p ? 0.82f : 1f);
        brillo.ir(p ? 1f : 0f);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float x = getWidth() / 2f, y = getHeight() / 2f;
        float lado = Math.min(getWidth(), getHeight());
        float s = lado * (tipo == SALIDA ? 0.6f : 0.62f);
        if (brillo.v > 0.01f) {
            int tinta = paint.getColor() & 0x00FFFFFF; // halo del mismo tono del icono
            halo.setColor((int) (Math.min(1, brillo.v) * 30) << 24 | tinta);
            canvas.drawCircle(x, y, lado / 2f, halo);
        }
        paint.setPathEffect(new CornerPathEffect(s * 0.08f));
        if (tipo == PLAY || tipo == PAUSA) {
            if (cambio < 1) icono(canvas, tipoAntes, x, y, s, 1 - cambio);
            icono(canvas, tipo, x, y, s, cambio);
        } else if (tipo == SALIDA) {
            salida(canvas, x, y, s);
        } else {
            flechas(canvas, x, y, s, tipo == SIGUIENTE ? 1 : -1);
        }
    }

    private void icono(Canvas canvas, int cual, float x, float y, float s, float f) {
        int guardado = canvas.save();
        float e = 0.4f + 0.6f * f;
        canvas.scale(e, e, x, y);
        int base = paint.getAlpha();
        paint.setAlpha((int) (base * f));
        path.reset();
        if (cual == PLAY) {
            triangulo(x - s * 0.36f, y, s * 0.84f, s);
        } else {
            float r = s * 0.07f;
            path.addRoundRect(x - s * 0.36f, y - s / 2, x - s * 0.09f, y + s / 2, r, r, Path.Direction.CW);
            path.addRoundRect(x + s * 0.09f, y - s / 2, x + s * 0.36f, y + s / 2, r, r, Path.Direction.CW);
        }
        canvas.drawPath(path, paint);
        paint.setAlpha(base);
        canvas.restoreToCount(guardado);
    }

    private void flechas(Canvas canvas, float x, float y, float s, int dir) {
        float w = s * 0.62f, h = s * 0.72f, izq = x - w;
        int guardado = canvas.save();
        if (dir < 0) canvas.scale(-1, 1, x, y);
        if (salto >= 1) {
            flecha(canvas, izq, y, w, h, 1, 255);
            flecha(canvas, x, y, w, h, 1, 255);
        } else {
            // la de adelante se encoge, la de atras ocupa su lugar y entra otra
            flecha(canvas, x + w * salto * 0.5f, y, w, h, 1 - salto, (int) (255 * (1 - salto)));
            flecha(canvas, izq + w * salto, y, w, h, 1, 255);
            flecha(canvas, izq, y, w, h, salto, (int) (255 * salto));
        }
        canvas.restoreToCount(guardado);
    }

    private void flecha(Canvas canvas, float izq, float y, float w, float h, float e, int alfa) {
        path.reset();
        triangulo(izq, y, w * e, h * e);
        int base = paint.getAlpha();
        paint.setAlpha(base * alfa / 255);
        canvas.drawPath(path, paint);
        paint.setAlpha(base);
    }

    private void salida(Canvas canvas, float x, float y, float s) {
        paint.setPathEffect(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(s * 0.08f);
        float cy = y - s * 0.08f;
        for (float r : new float[]{s * 0.22f, s * 0.42f, s * 0.62f}) {
            canvas.drawArc(x - r, cy - r, x + r, cy + r, 140, 260, false, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        path.reset();
        path.moveTo(x, cy + s * 0.12f);
        path.lineTo(x + s * 0.36f, cy + s * 0.62f);
        path.lineTo(x - s * 0.36f, cy + s * 0.62f);
        path.close();
        canvas.drawPath(path, paint);
    }

    private void triangulo(float izq, float y, float ancho, float alto) {
        path.moveTo(izq, y - alto / 2);
        path.lineTo(izq + ancho, y);
        path.lineTo(izq, y + alto / 2);
        path.close();
    }
}
