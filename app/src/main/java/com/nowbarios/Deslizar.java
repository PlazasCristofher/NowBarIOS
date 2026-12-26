package com.nowbarios;

import android.app.Dialog;
import android.graphics.Matrix;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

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
    private static float inicio, inicioX;
    private static boolean activo, movido;
    private static final List<View> relojes = new ArrayList<>();
    private static VelocityTracker velocidad;
    private static String reportado = "";

    static void enganchar(ClassLoader cl) {
        engancharBarra(cl);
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

    /**
     * El CC se baja casi siempre desde la barra de estado, que es otra ventana:
     * esos toques no pasan por la del bloqueo.
     */
    private static void engancharBarra(ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod(
                    "com.android.systemui.statusbar.window.StatusBarWindowView", cl,
                    "dispatchTouchEvent", MotionEvent.class, new XC_MethodHook() {
                        private float desde;
                        private boolean avisado;

                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                PlayerCard card = PlayerCard.actual();
                                if (card == null) return;
                                MotionEvent e = (MotionEvent) param.args[0];
                                int que = e.getActionMasked();
                                if (que == MotionEvent.ACTION_DOWN) {
                                    desde = e.getRawY();
                                    avisado = false;
                                } else if (que == MotionEvent.ACTION_MOVE) {
                                    // apenas el dedo empieza a bajar (un toque quieto no cuenta)
                                    if (!avisado && e.getRawY() - desde > 3 && card.enBloqueo()) {
                                        avisado = true;
                                        card.bajando(true);
                                    }
                                } else if (avisado && (que == MotionEvent.ACTION_UP
                                        || que == MotionEvent.ACTION_CANCEL)) {
                                    avisado = false;
                                    card.bajando(false);
                                }
                            } catch (Throwable t) {
                                XposedBridge.log(t);
                            }
                        }
                    });
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    /** Engancha los avisos de SystemUI para esconder la tarjeta apenas empieza el desbloqueo. */
    static void engancharDesbloqueo(ClassLoader cl) {
        String sb = "com.android.systemui.statusbar.";
        aviso(cl, sb + "phone.StatusBarKeyguardViewManager", "keyguardGoingAway");
        aviso(cl, sb + "phone.BiometricUnlockController", "startWakeAndUnlock");
        aviso(cl, sb + "policy.KeyguardStateControllerImpl", "notifyKeyguardGoingAway");
        aviso(cl, "com.android.keyguard.KeyguardUpdateMonitor", "setKeyguardGoingAway");
    }

    /** Cuando SystemUI muestra un dialogo, la tarjeta se entera (salida de audio). */
    static void engancharDialogos() {
        try {
            XposedHelpers.findAndHookMethod(Dialog.class, "show", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    PlayerCard card = PlayerCard.actual();
                    Window w = ((Dialog) param.thisObject).getWindow();
                    if (card != null && w != null) card.dialogoAbierto(w.getDecorView());
                }
            });
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    private static void aviso(ClassLoader cl, String clase, String metodo) {
        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass(clase, cl), metodo, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    PlayerCard card = PlayerCard.actual();
                    if (card == null) return;
                    boolean sale = param.args.length == 0 || !Boolean.FALSE.equals(param.args[0]);
                    card.post(() -> card.saliendo(sale));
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

    /** Borde inferior del reloj en pantalla; el reloj se queda visible siempre. */
    static float fondoReloj(View raiz) {
        if (relojes.isEmpty()) buscarRelojes(raiz);
        float fondo = 0;
        int[] pos = new int[2];
        for (View v : relojes) {
            v.getLocationOnScreen(pos);
            fondo = Math.max(fondo, pos[1] + v.getHeight());
        }
        return fondo;
    }

    private static void aplicar() {
        float a = avance();
        float dy = subida.v * 0.45f, s = 1 - 0.14f * a;
        for (View v : relojes) {
            // setAnimationMatrix se suma encima de la posicion de One UI, sin reemplazarla
            if (Math.abs(dy) < 0.5f && s > 0.999f) {
                v.setAnimationMatrix(null);
            } else {
                Matrix m = new Matrix();
                m.setScale(s, s, v.getWidth() / 2f, v.getHeight() / 2f);
                m.postTranslate(0, dy);
                v.setAnimationMatrix(m);
            }
        }
        PlayerCard card = PlayerCard.actual();
        if (card != null) card.pintar();
    }

    private static void soltarRelojes() {
        for (View v : relojes) {
            v.setAnimationMatrix(null);
        }
        relojes.clear();
    }

    /** Todo vuelve a su sitio (al desbloquear o apagar la pantalla). */
    static void reiniciar() {
        activo = false;
        if (subida.v != 0 || subida.meta != 0) subida.fijar(0);
    }

    private static void tocar(View raiz, MotionEvent e) {
        PlayerCard card = PlayerCard.actual();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                inicio = e.getRawY();
                inicioX = e.getRawX();
                movido = false;
                activo = card != null && card.enBloqueo();
                if (activo) {
                    buscarRelojes(raiz);
                    velocidad = VelocityTracker.obtain();
                    velocidad.addMovement(e);
                }
                break;
            case MotionEvent.ACTION_MOVE: {
                if (!activo) return;
                velocidad.addMovement(e);
                float bajo = e.getRawY() - inicio;
                float umbral = 4 * raiz.getResources().getDisplayMetrics().density;
                if (!movido && bajo > umbral && bajo > Math.abs(e.getRawX() - inicioX)) {
                    card.bajando(true);
                }
                float dy = Math.min(0, bajo);
                if (!movido && dy > -12) return;
                movido = true;
                subida.fijar(dy);
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (card != null) card.bajando(false);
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
        soltarRelojes();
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
