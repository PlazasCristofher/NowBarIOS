package com.nowbarios;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/** Pantalla de interruptores. SystemUI los lee al arrancar. */
public class Ajustes extends Activity {
    static final String ARCHIVO = "ajustes", BLOQUEO = "bloqueo", NOTIFICACIONES = "notificaciones";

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

        TextView nota = new TextView(this);
        nota.setText(compartido
                ? "Los cambios se aplican al reiniciar SystemUI."
                : "Activa el módulo en LSPosed y vuelve a abrir esta pantalla: ahora los cambios no se aplican.");
        nota.setPadding(0, m, 0, 0);
        l.addView(nota);
        setContentView(l);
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
