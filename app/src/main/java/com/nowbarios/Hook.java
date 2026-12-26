package com.nowbarios;

import android.view.View;
import android.widget.FrameLayout;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;

public class Hook implements IXposedHookLoadPackage {

    @Override
    public void handleLoadPackage(LoadPackageParam lpparam) {
        if (!"com.android.systemui".equals(lpparam.packageName)) return;

        XSharedPreferences p = new XSharedPreferences("com.nowbarios", Ajustes.ARCHIVO);
        PlayerCard.altura = p.getInt(Ajustes.ALTURA, PlayerCard.altura);
        if (p.getBoolean(Ajustes.BLOQUEO, true)) bloqueo(lpparam);
        if (p.getBoolean(Ajustes.NOTIFICACIONES, true)) {
            XposedHelpers.findAndHookMethod(View.class, "onAttachedToWindow", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    NotiCard.revisar((View) param.thisObject);
                }
            });
        }
        XposedBridge.log("NowBarIOS: cargado");
    }

    private void bloqueo(LoadPackageParam lpparam) {
        // La capa de accesos directos del bloqueo ocupa toda la pantalla y
        // solo se ve en la pantalla de bloqueo: ahi colgamos la tarjeta.
        XposedHelpers.findAndHookMethod(View.class, "onAttachedToWindow", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                View v = (View) param.thisObject;
                NowBar.revisarNueva(v);
                if (!(v instanceof FrameLayout) || !esContenedor(v)) return;
                v.post(() -> {
                    try {
                        PlayerCard.instalar(v);
                    } catch (Throwable t) {
                        XposedBridge.log(t);
                    }
                });
            }
        });
        Deslizar.enganchar(lpparam.classLoader);
        Deslizar.engancharDesbloqueo(lpparam.classLoader);
        Deslizar.engancharDialogos();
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
}
