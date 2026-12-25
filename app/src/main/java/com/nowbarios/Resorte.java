package com.nowbarios;

import android.view.Choreographer;

/** Animacion con fisica de resorte, como las de iOS: se puede interrumpir sin saltos. */
class Resorte implements Choreographer.FrameCallback {
    interface AlCambiar { void valor(float v); }

    float v, meta;
    private float velocidad;
    private final float k, c;
    private final AlCambiar salida;
    private boolean corriendo;
    private long anterior;

    /** respuesta: segundos que "dura"; amortiguado: 1 = sin rebote. */
    Resorte(float inicial, float respuesta, float amortiguado, AlCambiar salida) {
        v = meta = inicial;
        double w = 2 * Math.PI / respuesta;
        k = (float) (w * w);
        c = (float) (2 * amortiguado * w);
        this.salida = salida;
    }

    void ir(float destino) {
        if (destino == meta && !corriendo && v == meta) return;
        meta = destino;
        arrancar();
    }

    void lanzar(float destino, float velocidadInicial) {
        velocidad = velocidadInicial;
        meta = destino;
        arrancar();
    }

    /** Pone el valor de una vez (mientras el dedo arrastra). */
    void fijar(float valor) {
        if (corriendo) Choreographer.getInstance().removeFrameCallback(this);
        corriendo = false;
        v = meta = valor;
        velocidad = 0;
        salida.valor(v);
    }

    private void arrancar() {
        if (corriendo) return;
        corriendo = true;
        anterior = 0;
        Choreographer.getInstance().postFrameCallback(this);
    }

    @Override
    public void doFrame(long ahora) {
        float dt = anterior == 0 ? 1 / 90f : Math.min((ahora - anterior) / 1e9f, 1 / 30f);
        anterior = ahora;
        while (dt > 0) {
            float paso = Math.min(dt, 0.004f);
            velocidad += (-k * (v - meta) - c * velocidad) * paso;
            v += velocidad * paso;
            dt -= paso;
        }
        float margen = Math.max(0.001f, Math.abs(meta) * 0.001f);
        if (Math.abs(v - meta) < margen && Math.abs(velocidad) < margen * 20) {
            v = meta;
            velocidad = 0;
            corriendo = false;
        } else {
            Choreographer.getInstance().postFrameCallback(this);
        }
        salida.valor(v);
    }
}
