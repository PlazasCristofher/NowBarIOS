package com.nowbarios;

import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;

public class Hook implements IXposedHookLoadPackage {

    private static final String TAG_CARD = "nowbarios_card";

    @Override
    public void handleLoadPackage(LoadPackageParam lpparam) {
        if (!"com.android.systemui".equals(lpparam.packageName)) return;

        // La capa de accesos directos del bloqueo ocupa toda la pantalla y
        // solo se ve en la pantalla de bloqueo: ahi colgamos la tarjeta.
        XposedHelpers.findAndHookMethod(View.class, "onAttachedToWindow", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                View v = (View) param.thisObject;
                if (!(v instanceof FrameLayout) || !esContenedor(v)) return;
                final FrameLayout host = (FrameLayout) v;
                host.post(() -> agregar(host));
            }
        });
        XposedBridge.log("NowBarIOS: cargado");
    }

    private static boolean esContenedor(View v) {
        if (v.getId() == View.NO_ID) return false;
        try {
            return "keyguard_bottom_shortcut_area"
                    .equals(v.getResources().getResourceEntryName(v.getId()));
        } catch (Exception e) {
            return false;
        }
    }

    private static void agregar(ViewGroup host) {
        try {
            if (host.findViewWithTag(TAG_CARD) != null) return;
            PlayerCard card = new PlayerCard(host.getContext());
            card.setTag(TAG_CARD);
            host.addView(card, PlayerCard.posicion(host.getContext()));
            XposedBridge.log("NowBarIOS: tarjeta agregada");
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }
}
