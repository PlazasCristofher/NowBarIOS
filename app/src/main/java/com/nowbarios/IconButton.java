package com.nowbarios;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Botones dibujados a mano para no depender de recursos ni de emojis. */
class IconButton extends View {
    static final int ANTERIOR = 0, PLAY = 1, PAUSA = 2, SIGUIENTE = 3;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private int tipo;

    IconButton(Context c, int tipo) {
        super(c);
        this.tipo = tipo;
        paint.setColor(Color.WHITE);
        setClickable(true);
    }

    void setTipo(int t) {
        if (t != tipo) {
            tipo = t;
            invalidate();
        }
    }

    @Override
    protected void drawableStateChanged() {
        super.drawableStateChanged();
        boolean p = isPressed();
        animate().scaleX(p ? 0.75f : 1f).scaleY(p ? 0.75f : 1f).alpha(p ? 0.6f : 1f)
                .setDuration(p ? 80 : 260)
                .setInterpolator(new android.view.animation.OvershootInterpolator(p ? 0 : 3))
                .start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float s = Math.min(getWidth(), getHeight()) * 0.55f;
        float x = getWidth() / 2f, y = getHeight() / 2f;
        path.reset();
        if (tipo == PLAY) {
            triangulo(x - s * 0.35f, y, s * 0.8f, s);
        } else if (tipo == PAUSA) {
            path.addRoundRect(x - s * 0.36f, y - s / 2, x - s * 0.1f, y + s / 2, 4, 4, Path.Direction.CW);
            path.addRoundRect(x + s * 0.1f, y - s / 2, x + s * 0.36f, y + s / 2, 4, 4, Path.Direction.CW);
        } else if (tipo == SIGUIENTE) {
            triangulo(x - s * 0.6f, y, s * 0.6f, s * 0.75f);
            triangulo(x, y, s * 0.6f, s * 0.75f);
        } else {
            triangulo(x + s * 0.6f, y, -s * 0.6f, s * 0.75f);
            triangulo(x, y, -s * 0.6f, s * 0.75f);
        }
        canvas.drawPath(path, paint);
    }

    private void triangulo(float izq, float y, float ancho, float alto) {
        path.moveTo(izq, y - alto / 2);
        path.lineTo(izq + ancho, y);
        path.lineTo(izq, y + alto / 2);
        path.close();
    }
}
