package com.nowbarios;

import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** El reloj y la tarjeta siguen al dedo al deslizar y vuelven con un resorte. */
class Deslizar {
    /** Cuanto ha subido el dedo (cero o negativo). */
    static final Resorte subida = new Resorte(0, 0.45f, 0.78f, v -> aplicar());
    /** 0 a 1: la caratula en grande esconde el reloj. */
    static float tapado;

    private static float inicio;
    private static boolean activo, movido, relojEscondido;
    private static final List<View> relojes = new ArrayList<>();
    private static VelocityTracker velocidad;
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

    static float avance() {
        PlayerCard card = PlayerCard.actual();
        if (card == null) return 0;
        float d = card.getResources().getDisplayMetrics().density;
        return Math.max(0, Math.min(1, -subida.v / (360 * d)));
    }

    static void taparReloj(View raiz, float cuanto) {
        if (relojes.isEmpty() && raiz != null && cuanto > 0) buscarRelojes(raiz);
        tapado = cuanto;
        aplicar();
    }

    private static void aplicar() {
        float a = avance();
        for (View v : relojes) {
            v.setTranslationY(subida.v * 0.45f);
            v.setScaleX(1 - 0.14f * a);
            v.setScaleY(1 - 0.14f * a);
            if (tapado > 0 || relojEscondido) v.setAlpha(1 - tapado);
        }
        relojEscondido = tapado > 0;
        PlayerCard card = PlayerCard.actual();
        if (card != null) card.pintar();
    }

    private static void tocar(View raiz, MotionEvent e) {
        PlayerCard card = PlayerCard.actual();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                inicio = e.getRawY();
                movido = false;
                activo = card != null && card.enBloqueo();
                if (activo) {
                    if (tapado == 0) buscarRelojes(raiz);
                    velocidad = VelocityTracker.obtain();
                    velocidad.addMovement(e);
                }
                break;
            case MotionEvent.ACTION_MOVE: {
                if (!activo) return;
                velocidad.addMovement(e);
                float dy = Math.min(0, e.getRawY() - inicio);
                if (!movido && dy > -12) return;
                movido = true;
                subida.fijar(dy);
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!activo) return;
                activo = false;
                if (movido) {
                    velocidad.computeCurrentVelocity(1000);
                    subida.lanzar(0, velocidad.getYVelocity());
                }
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
