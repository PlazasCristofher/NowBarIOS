package com.nowbarios;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Apaga el reproductor de la Now Bar antes de que llegue a dibujarse.
 * Usa transitionAlpha, que Samsung no toca al animar la pildora.
 */
final class NowBar {
    /** vista -> si la dejamos INVISIBLE nosotros */
    private static final Map<View, Boolean> vistas = new WeakHashMap<>();
    private static boolean suprimida;

    /** las demas tarjetas de la Now Bar (modos, llamada, cronometro...) */
    private static final Map<View, Boolean> tarjetas = new WeakHashMap<>();
    private static boolean tactoEnganchado;
    /** pila -> lista completa que Samsung le quiso poner */
    private static final Map<View, List<Object>> listas = new WeakHashMap<>();
    private static Method refrescarPila;
    /** NowBarItem.getNowBarViewStyle() de la musica */
    private static final int ESTILO_MUSICA = 1;
    private static String ultimoArbol = "";
    private static float bajoX, bajoY;

    static void revisarNueva(View v) {
        String n = v.getClass().getName();
        if (n.endsWith(".NowBarCardStackView") && !tactoEnganchado) {
            engancharLista(v.getClass());
            engancharTacto(v.getClass());
        }
        if (n.startsWith("com.samsung.android.app.facewidget.presentation.NowBar")
                && n.endsWith("CardView") && !n.endsWith(".NowBarMediaCardView")) {
            tarjetas.put(v, true);
        }
        if (!n.endsWith(".NowBarMediaCardView") && !n.endsWith(".NowBarMediaExpandPlayerView")) return;
        if (vistas.containsKey(v)) {
            aplicar(v);
            return;
        }
        vistas.put(v, false);
        aplicar(v);
        // un solo vigilante por vista, se quita solo cuando la vista sale de la ventana
        ViewTreeObserver.OnPreDrawListener antes = () -> {
            if (suprimida) aplicar(v);
            return true;
        };
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View x) {
                x.getViewTreeObserver().addOnPreDrawListener(antes);
                aplicar(x);
            }

            @Override
            public void onViewDetachedFromWindow(View x) {
                x.getViewTreeObserver().removeOnPreDrawListener(antes);
            }
        });
        if (v.isAttachedToWindow()) v.getViewTreeObserver().addOnPreDrawListener(antes);
        XposedBridge.log("NowBarIOS: Now Bar controlada " + n);
    }

    /** Hay una tarjeta del sistema abierta que llega hasta donde esta la nuestra? */
    static boolean otraTarjetaEncima(float limite) {
        int[] pos = new int[2];
        for (View v : tarjetas.keySet()) {
            if (!v.isAttachedToWindow() || !v.isShown()) continue;
            try {
                View caja = (View) XposedHelpers.callMethod(v, "getCardViewContainer");
                if (caja == null || !caja.isShown() || caja.getHeight() == 0) continue;
                float alfa = caja.getTransitionAlpha();
                for (Object p = caja; p instanceof View; p = ((View) p).getParent()) {
                    alfa *= ((View) p).getAlpha();
                }
                if (alfa < 0.1f) continue;
                caja.getLocationOnScreen(pos);
                if (pos[1] < limite || abierta(v)) return true;
            } catch (Throwable ignorada) { }
        }
        return false;
    }

    /** Hay alguna tarjeta del sistema en la Now Bar, abierta o cerrada? */
    static boolean hayPildora() {
        for (View v : tarjetas.keySet()) {
            if (!v.isAttachedToWindow() || !v.isShown()) continue;
            try {
                View caja = (View) XposedHelpers.callMethod(v, "getCardViewContainer");
                if (caja != null && caja.isShown() && caja.getHeight() > 0
                        && caja.getAlpha() > 0.1f && v.getAlpha() > 0.1f) return true;
            } catch (Throwable ignorada) { }
        }
        return false;
    }

    /** La marca "expandida" de Samsung cambia apenas empieza la animacion. */
    private static boolean abierta(View v) {
        for (Class<?> c = v.getClass(); c != null; c = c.getSuperclass()) {
            if (!c.getName().equals("com.samsung.android.app.facewidget.presentation.a")) continue;
            try {
                java.lang.reflect.Field f = c.getDeclaredField("i0");
                f.setAccessible(true);
                return f.getBoolean(v);
            } catch (Exception e) {
                return false;
            }
        }
        return false;
    }

    /**
     * Un toque (no un deslizamiento) sobre la Now Bar cuando arriba esta la
     * musica abriria el reproductor de Samsung debajo del nuestro: se cancela.
     */
    private static void engancharTacto(Class<?> pila) {
        if (tactoEnganchado) return;
        tactoEnganchado = true;
        try {
            XposedHelpers.findAndHookMethod(pila, "dispatchTouchEvent", MotionEvent.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            MotionEvent e = (MotionEvent) param.args[0];
                            View stack = (View) param.thisObject;
                            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                                bajoX = e.getRawX();
                                bajoY = e.getRawY();
                                anotarArbol(stack);
                                return;
                            }
                            if (!suprimida || e.getActionMasked() != MotionEvent.ACTION_UP) return;
                            int holgura = ViewConfiguration.get(stack.getContext()).getScaledTouchSlop();
                            if (Math.abs(e.getRawX() - bajoX) > holgura
                                    || Math.abs(e.getRawY() - bajoY) > holgura) return;
                            Object arriba = XposedHelpers.callMethod(stack, "getTopCard");
                            if (arriba != null && arriba.getClass().getName()
                                    .endsWith(".NowBarMediaCardView")) {
                                e.setAction(MotionEvent.ACTION_CANCEL);
                            }
                        }
                    });
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    /** Diagnostico: que hay dentro de la Now Bar (solo si cambio). */
    private static void anotarArbol(View pila) {
        StringBuilder s = new StringBuilder();
        anotar(pila, 0, s);
        if (s.toString().equals(ultimoArbol)) return;
        ultimoArbol = s.toString();
        XposedBridge.log("NowBarIOS: pila Now Bar\n" + s);
    }

    private static void anotar(View v, int nivel, StringBuilder s) {
        int[] pos = new int[2];
        v.getLocationOnScreen(pos);
        for (int i = 0; i < nivel; i++) s.append(' ');
        s.append(v.getClass().getSimpleName()).append(" vis=").append(v.getVisibility())
                .append(" a=").append(v.getAlpha()).append(" ta=").append(v.getTransitionAlpha())
                .append(" y=").append(pos[1]).append(' ').append(v.getWidth()).append('x')
                .append(v.getHeight()).append('\n');
        if (nivel < 3 && v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) anotar(g.getChildAt(i), nivel + 1, s);
        }
    }

    /**
     * La musica no entra en la pila de la Now Bar: esconder solo su tarjeta
     * dejaba la pildora vacia dibujada encima de las demas.
     */
    private static void engancharLista(Class<?> pila) {
        for (Method m : pila.getDeclaredMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if (p.length != 1 || p[0] != CopyOnWriteArrayList.class
                    || m.getReturnType() != void.class) continue;
            m.setAccessible(true);
            refrescarPila = m;
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                @SuppressWarnings("unchecked")
                protected void beforeHookedMethod(MethodHookParam param) {
                    List<Object> todas = (List<Object>) param.args[0];
                    if (todas == null) return;
                    listas.put((View) param.thisObject, new ArrayList<>(todas));
                    if (!suprimida) return;
                    CopyOnWriteArrayList<Object> sinMusica = new CopyOnWriteArrayList<>();
                    for (Object item : todas) {
                        if (!esMusica(item)) sinMusica.add(item);
                    }
                    param.args[0] = sinMusica;
                }
            });
            XposedBridge.log("NowBarIOS: lista de la Now Bar enganchada (" + m.getName() + ")");
            return;
        }
        XposedBridge.log("NowBarIOS: no encontre la lista de la Now Bar");
    }

    private static boolean esMusica(Object item) {
        try {
            return (Integer) XposedHelpers.callMethod(item, "getNowBarViewStyle") == ESTILO_MUSICA;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Arma otra vez las pilas, con o sin la musica segun toque. */
    private static void rearmar() {
        if (refrescarPila == null) return;
        for (Map.Entry<View, List<Object>> e : new ArrayList<>(listas.entrySet())) {
            try {
                refrescarPila.invoke(e.getKey(), new CopyOnWriteArrayList<>(e.getValue()));
            } catch (Throwable t) {
                XposedBridge.log(t);
            }
        }
    }

    static void suprimir(boolean si) {
        boolean cambio = si != suprimida;
        suprimida = si;
        if (cambio) rearmar();
        for (View v : vistas.keySet()) aplicar(v);
    }

    private static void aplicar(View v) {
        if (suprimida) {
            v.setTransitionAlpha(0);
            if (v.getVisibility() == View.VISIBLE) {
                v.setVisibility(View.INVISIBLE);
                vistas.put(v, true);
            }
        } else {
            v.setTransitionAlpha(1);
            if (Boolean.TRUE.equals(vistas.get(v))) {
                v.setVisibility(View.VISIBLE);
                vistas.put(v, false);
            }
        }
    }
}
