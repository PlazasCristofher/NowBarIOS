package com.nowbarios;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** El reloj y la tarjeta siguen al dedo al deslizar en el bloqueo. */
class Deslizar {
    private static float inicio;
    private static boolean activo, movido;
    private static final List<View> relojes = new ArrayList<>();
    private static String reportado = "";

    static void enganchar(ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod(
                    "com.android.systemui.shade.NotificationShadeWindowView", cl,
                    "dispatchTouchEvent", MotionEvent.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                tocar((View) param.thisObject, (MotionEvent) param.args[0]);
                            } catch (Throwable t) {
                                XposedBridge.log(t);
                            }
                        }
                    });
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    private static void tocar(View raiz, MotionEvent e) {
        PlayerCard card = PlayerCard.actual();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                inicio = e.getRawY();
                movido = false;
                activo = card != null && card.enBloqueo();
                if (activo) buscarRelojes(raiz);
                break;
            case MotionEvent.ACTION_MOVE: {
                if (!activo) return;
                float dy = Math.min(0, e.getRawY() - inicio);
                if (!movido && dy > -12) return;
                movido = true;
                float avance = Math.min(1, -dy / (raiz.getHeight() * 0.4f));
                for (View v : relojes) {
                    v.animate().cancel();
                    v.setTranslationY(dy * 0.45f);
                    v.setScaleX(1 - 0.15f * avance);
                    v.setScaleY(1 - 0.15f * avance);
                }
                card.arrastre(dy);
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!activo || !movido) return;
                activo = false;
                for (View v : relojes) {
                    v.animate().translationY(0).scaleX(1).scaleY(1).setDuration(420)
                            .setInterpolator(new OvershootInterpolator(1.4f)).start();
                }
                card.soltar();
                break;
        }
    }

    private static void buscarRelojes(View raiz) {
        relojes.clear();
        StringBuilder nombres = new StringBuilder();
        buscar(raiz, raiz.getHeight(), nombres);
        if (!nombres.toString().equals(reportado)) {
            reportado = nombres.toString();
            XposedBridge.log("NowBarIOS: relojes ->" + (reportado.isEmpty() ? " ninguno" : reportado));
        }
    }

    private static void buscar(View v, int alto, StringBuilder nombres) {
        if (!v.isShown()) return;
        String nombre = v.getClass().getSimpleName();
        if (v.getId() != View.NO_ID) {
            try {
                nombre += "#" + v.getResources().getResourceEntryName(v.getId());
            } catch (Exception ignorada) { }
        }
        String n = nombre.toLowerCase(Locale.ROOT);
        boolean parece = n.contains("clock") || n.contains("keyguardstatus") || n.contains("facewidgetcontainer");
        boolean excluir = n.contains("blur") || n.contains("status_bar") || n.contains("header")
                || n.contains("date_buttons") || n.contains("indicator");
        if (parece && !excluir && v.getHeight() > 0 && v.getHeight() < alto / 2) {
            int[] pos = new int[2];
            v.getLocationOnScreen(pos);
            if (pos[1] < alto / 2) {
                relojes.add(v);
                nombres.append(' ').append(nombre);
                return;
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) buscar(g.getChildAt(i), alto, nombres);
        }
    }
}
