package com.nowbarios;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/** Pantalla de interruptores. SystemUI los lee al arrancar. */
public class Ajustes extends Activity {
    static final String ARCHIVO = "ajustes", BLOQUEO = "bloqueo", NOTIFICACIONES = "notificaciones",
            ALTURA = "altura";

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        SharedPreferences p;
        boolean compartido = true;
        try {
            // LSPosed lo permite solo con el modulo activo
            p = getSharedPreferences(ARCHIVO, Context.MODE_WORLD_READABLE);
        } catch (SecurityException e) {
            compartido = false;
            p = getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE);
        }

        int m = (int) (24 * getResources().getDisplayMetrics().density);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(m, m, m, m);
        l.setFitsSystemWindows(true);

        interruptor(l, p, "Pantalla de bloqueo", BLOQUEO, m);
        interruptor(l, p, "Panel de notificaciones", NOTIFICACIONES, m);

        deslizador(l, p, m);

        TextView nota = new TextView(this);
        nota.setText(compartido
                ? "Los cambios se aplican al reiniciar SystemUI."
                : "Activa el módulo en LSPosed y vuelve a abrir esta pantalla: ahora los cambios no se aplican.");
        nota.setPadding(0, m, 0, 0);
        l.addView(nota);
        setContentView(l);
    }

    /** Distancia de la tarjeta al borde de abajo, de 40 a 140 (normal 116). */
    private void deslizador(LinearLayout l, SharedPreferences p, int m) {
        TextView t = new TextView(this);
        t.setTextSize(17);
        t.setPadding(0, m, 0, m / 4);
        SeekBar s = new SeekBar(this);
        s.setMax(100);
        s.setProgress(p.getInt(ALTURA, 116) - 40);
        String titulo = "Altura de la tarjeta: ";
        t.setText(titulo + (s.getProgress() + 40));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar b, int v, boolean usuario) {
                t.setText(titulo + (v + 40));
                if (usuario) p.edit().putInt(ALTURA, v + 40).commit();
            }

            @Override
            public void onStartTrackingTouch(SeekBar b) { }

            @Override
            public void onStopTrackingTouch(SeekBar b) { }
        });
        TextView ayuda = new TextView(this);
        ayuda.setText("116 es la normal. Menos la baja. Con cámara y linterna activas no bajes de 95. "
                + "Si hay una píldora en la Now Bar, vuelve sola a la normal.");
        ayuda.setPadding(0, m / 4, 0, 0);
        l.addView(t);
        l.addView(s);
        l.addView(ayuda);
    }

    private void interruptor(LinearLayout l, SharedPreferences p, String texto, String clave, int m) {
        Switch s = new Switch(this);
        s.setText(texto);
        s.setTextSize(17);
        s.setPadding(0, m / 2, 0, m / 2);
        s.setChecked(p.getBoolean(clave, true));
        s.setOnCheckedChangeListener((v, si) -> p.edit().putBoolean(clave, si).commit());
        l.addView(s);
    }
}
