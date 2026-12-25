package com.nowbarios;

import android.view.View;
import android.view.ViewTreeObserver;

import java.util.Map;
import java.util.WeakHashMap;

import de.robv.android.xposed.XposedBridge;

/**
 * Apaga el reproductor de la Now Bar antes de que llegue a dibujarse.
 * Usa transitionAlpha, que Samsung no toca al animar la pildora.
 */
final class NowBar {
    /** vista -> si la dejamos INVISIBLE nosotros */
    private static final Map<View, Boolean> vistas = new WeakHashMap<>();
    private static boolean suprimida;

    static void revisarNueva(View v) {
        String n = v.getClass().getName();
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

    static void suprimir(boolean si) {
        suprimida = si;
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
