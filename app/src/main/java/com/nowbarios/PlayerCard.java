package com.nowbarios;

import android.content.Context;
import de.robv.android.xposed.XposedHelpers;
import android.view.animation.OvershootInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.WindowManager;
import android.os.PowerManager;
import android.os.Build;
import android.graphics.PixelFormat;
import android.content.Intent;
import android.app.PendingIntent;
import android.app.KeyguardManager;
import android.app.ActivityOptions;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import de.robv.android.xposed.XposedBridge;

/**
 * Tarjeta estilo iOS. El contenedor externo siempre queda "visible" (para poder
 * seguir revisando si hay musica) y muestra u oculta el panel interno.
 */
class PlayerCard extends FrameLayout {

    private final FrameLayout panel;
    private final ImageView caratula;
    private final TextView titulo, artista, transcurrido, restante;
    private final SeekBar barra;
    private final IconButton play;

    private ImageView fondoArte;
    private final GradientDrawable borde = new GradientDrawable();

    private MediaController control;
    private long duracion;
    private boolean arrastrando, reportado, hayMusica, visible;
    private Bitmap arteActual;
    private String cancionActual = "";
    private int vuelta;
    private final List<View> ocultas = new ArrayList<>();

    private static PlayerCard instancia;
    private View ancla;

    /** Crea (una sola vez) una ventana propia para que los toques lleguen directo. */
    static void instalar(View ancla) {
        if (instancia != null) {
            instancia.ancla = ancla;
            return;
        }
        Context c = ancla.getContext().getApplicationContext();
        if (c == null) c = ancla.getContext();
        PlayerCard card = new PlayerCard(c);
        card.ancla = ancla;
        card.setVisibility(GONE);

        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
                2009, // TYPE_KEYGUARD_DIALOG: encima del bloqueo
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.BOTTOM;
        // Subir o bajar la tarjeta: cambia este numero
        p.y = dp(c, 88);
        p.windowAnimations = 0;
        p.setTitle("NowBarIOS");
        c.getSystemService(WindowManager.class).addView(card, p);
        instancia = card;
        XposedBridge.log("NowBarIOS: ventana creada");
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            try {
                boolean bloqueo = enBloqueo();
                if (bloqueo && vuelta++ % 4 == 0) actualizar();
                mostrar(bloqueo && hayMusica);
                if (!bloqueo) vuelta = 0;
            } catch (Throwable t) {
                if (!reportado) {
                    reportado = true;
                    XposedBridge.log(t);
                }
            }
            postDelayed(this, 120);
        }
    };

    /** Solo en el bloqueo: no en AOD, ni al bajar el panel, ni en el PIN. */
    private boolean enBloqueo() {
        if (!getContext().getSystemService(PowerManager.class).isInteractive()) return false;
        if (!getContext().getSystemService(KeyguardManager.class).isKeyguardLocked()) return false;
        if (ancla == null || !ancla.isShown() || ancla.getWindowVisibility() != VISIBLE) return false;
        float alfa = 1;
        for (Object v = ancla; v instanceof View; v = ((View) v).getParent()) {
            alfa *= ((View) v).getAlpha();
        }
        return alfa > 0.6f;
    }

    private void mostrar(boolean si) {
        if (si == visible) return;
        visible = si;
        panel.animate().cancel();
        if (si) {
            setVisibility(VISIBLE);
            panel.setAlpha(0);
            panel.setTranslationY(dp(40));
            panel.setScaleX(0.92f);
            panel.setScaleY(0.92f);
            panel.animate().alpha(1).translationY(0).scaleX(1).scaleY(1)
                    .setDuration(420).setInterpolator(new OvershootInterpolator(0.9f))
                    .withEndAction(null).start();
        } else {
            panel.animate().alpha(0).translationY(dp(24)).setDuration(140)
                    .setInterpolator(new DecelerateInterpolator())
                    .withEndAction(() -> {
                        if (!visible) setVisibility(GONE);
                    }).start();
        }
    }

    private static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    private int dp(float v) {
        return dp(getContext(), v);
    }

    PlayerCard(Context c) {
        super(c);

        int lado = dp(14);
        setPadding(lado, dp(12), lado, dp(12));
        setClipToPadding(false);

        // Tarjeta: caratula difuminada de fondo, velo oscuro y el contenido encima
        final FrameLayout tarjeta = new FrameLayout(c);
        tarjeta.setClipToOutline(true);
        tarjeta.setOutlineProvider(redondo(30));
        tarjeta.setBackgroundColor(0xCC1C1C1E);
        final ImageView arte = new ImageView(c);
        arte.setScaleType(ImageView.ScaleType.CENTER_CROP);
        arte.setAlpha(0.6f);
        fondoArte = arte;
        tarjeta.addView(arte, new LayoutParams(1, 1));
        borde.setCornerRadius(dp(30));
        borde.setColor(0x40000000);
        borde.setStroke(Math.max(1, dp(0.7f)), 0x33FFFFFF);

        panel = tarjeta;
        LinearLayout contenido = new LinearLayout(c);
        contenido.setOrientation(LinearLayout.VERTICAL);
        contenido.setPadding(dp(16), dp(14), dp(16), dp(8));
        contenido.setBackground(borde);
        tarjeta.addView(contenido, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        // El fondo toma el tamano del contenido
        contenido.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            ViewGroup.LayoutParams lp = arte.getLayoutParams();
            if (lp.width != r - l || lp.height != b - t) {
                lp.width = r - l;
                lp.height = b - t;
                arte.post(arte::requestLayout);
            }
        });
        tarjeta.setOnClickListener(v -> abrirApp());
        tarjeta.setOnTouchListener((v, e) -> {
            int accion = e.getActionMasked();
            if (accion == MotionEvent.ACTION_DOWN) {
                v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90).withEndAction(null).start();
            } else if (accion == MotionEvent.ACTION_UP || accion == MotionEvent.ACTION_CANCEL) {
                v.animate().scaleX(1).scaleY(1).setDuration(220)
                        .setInterpolator(new OvershootInterpolator(2)).withEndAction(null).start();
            }
            return false;
        });
        addView(tarjeta, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // Fila superior: caratula + titulo y artista
        LinearLayout arriba = fila(c);
        caratula = new ImageView(c);
        caratula.setScaleType(ImageView.ScaleType.CENTER_CROP);
        caratula.setBackgroundColor(0x33FFFFFF);
        caratula.setClipToOutline(true);
        caratula.setOutlineProvider(redondo(10));
        arriba.addView(caratula, new LinearLayout.LayoutParams(dp(54), dp(54)));

        LinearLayout textos = new LinearLayout(c);
        textos.setOrientation(LinearLayout.VERTICAL);
        titulo = texto(c, 16, Color.WHITE);
        titulo.getPaint().setFakeBoldText(true);
        artista = texto(c, 15, 0xB3FFFFFF);
        textos.addView(titulo);
        textos.addView(artista);
        LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
        lt.leftMargin = dp(12);
        arriba.addView(textos, lt);
        contenido.addView(arriba);

        // Barra de progreso con tiempos
        LinearLayout medio = fila(c);
        transcurrido = texto(c, 11, 0x99FFFFFF);
        restante = texto(c, 11, 0x99FFFFFF);
        barra = new SeekBar(c);
        barra.setMax(10000);
        barra.setThumb(null);
        barra.setSplitTrack(false);
        barra.setMinHeight(dp(5));
        barra.setMaxHeight(dp(5));
        barra.setProgressTintList(ColorStateList.valueOf(Color.WHITE));
        barra.setProgressBackgroundTintList(ColorStateList.valueOf(0x66FFFFFF));
        barra.setPadding(dp(8), dp(8), dp(8), dp(8));
        barra.setOnTouchListener((v, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
            }
            return false;
        });
        barra.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean delUsuario) { }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
                arrastrando = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                arrastrando = false;
                if (control != null && duracion > 0) {
                    control.getTransportControls().seekTo(duracion * s.getProgress() / 10000);
                }
            }
        });
        medio.addView(transcurrido);
        medio.addView(barra, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        medio.addView(restante);
        LinearLayout.LayoutParams lm = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        lm.topMargin = dp(10);
        contenido.addView(medio, lm);

        // Controles
        LinearLayout abajo = fila(c);
        abajo.setGravity(Gravity.CENTER);
        IconButton prev = new IconButton(c, IconButton.ANTERIOR);
        play = new IconButton(c, IconButton.PLAY);
        IconButton next = new IconButton(c, IconButton.SIGUIENTE);
        prev.setOnClickListener(v -> {
            if (control != null) control.getTransportControls().skipToPrevious();
        });
        next.setOnClickListener(v -> {
            if (control != null) control.getTransportControls().skipToNext();
        });
        play.setOnClickListener(v -> {
            if (control == null) return;
            if (sonando(control)) control.getTransportControls().pause();
            else control.getTransportControls().play();
        });
        for (IconButton b : new IconButton[]{prev, play, next}) {
            LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(dp(58), dp(48));
            lb.leftMargin = lb.rightMargin = dp(14);
            abajo.addView(b, lb);
        }
        contenido.addView(abajo, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    private ViewOutlineProvider redondo(final float radio) {
        return new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(radio));
            }
        };
    }

    /** Toque en la tarjeta: abre la app que esta reproduciendo (pide PIN si hay). */
    private void abrirApp() {
        if (control == null) return;
        try {
            PendingIntent pi = control.getSessionActivity();
            if (pi == null) {
                Intent i = getContext().getPackageManager()
                        .getLaunchIntentForPackage(control.getPackageName());
                if (i == null) return;
                pi = PendingIntent.getActivity(getContext(), 0, i, PendingIntent.FLAG_IMMUTABLE);
            }
            ActivityOptions o = ActivityOptions.makeBasic();
            if (Build.VERSION.SDK_INT >= 34) {
                o.setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
            }
            pi.send(getContext(), 0, null, null, null, null, o.toBundle());
            Object wms = XposedHelpers.callStaticMethod(
                    XposedHelpers.findClass("android.view.WindowManagerGlobal", null),
                    "getWindowManagerService");
            XposedHelpers.callMethod(wms, "dismissKeyguard", null, null);
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    private static LinearLayout fila(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private static TextView texto(Context c, int sp, int color) {
        TextView t = new TextView(c);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        removeCallbacks(tick);
        post(tick);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        mostrarNowBar();
        super.onDetachedFromWindow();
    }

    private static boolean sonando(MediaController m) {
        PlaybackState s = m.getPlaybackState();
        return s != null && s.getState() == PlaybackState.STATE_PLAYING;
    }

    /** La sesion que esta sonando; si ninguna, la primera en pausa. */
    private MediaController buscar() {
        MediaSessionManager m = getContext().getSystemService(MediaSessionManager.class);
        MediaController pausada = null;
        for (MediaController c : m.getActiveSessions(null)) {
            if (c.getMetadata() == null || c.getPlaybackState() == null) continue;
            if (sonando(c)) return c;
            if (pausada == null && c.getPlaybackState().getState() == PlaybackState.STATE_PAUSED) {
                pausada = c;
            }
        }
        return pausada;
    }

    private void actualizar() {
        control = buscar();
        hayMusica = control != null;
        if (control == null) {
            mostrarNowBar();
            return;
        }
        ocultarNowBar(ancla.getRootView());

        MediaMetadata md = control.getMetadata();
        PlaybackState st = control.getPlaybackState();
        if (md == null || st == null) return;

        CharSequence nombre = md.getText(MediaMetadata.METADATA_KEY_TITLE);
        boolean cambio = !cancionActual.equals(String.valueOf(nombre));
        cancionActual = String.valueOf(nombre);
        poner(titulo, nombre);
        poner(artista, md.getText(MediaMetadata.METADATA_KEY_ARTIST));
        if (cambio) {
            for (View v : new View[]{titulo, artista}) {
                v.setAlpha(0);
                v.setTranslationX(dp(18));
                v.animate().alpha(1).translationX(0).setDuration(320).start();
            }
        }
        Bitmap b = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        boolean otraImagen = b == null ? arteActual != null : arteActual == null || !b.sameAs(arteActual);
        if (otraImagen) {
            arteActual = b;
            caratula.setImageBitmap(b);
            // Reducirla a 6x6 y estirarla da un difuminado suave y barato
            fondoArte.setImageBitmap(b == null ? null : Bitmap.createScaledBitmap(b, 6, 6, true));
            caratula.setAlpha(0f);
            fondoArte.setAlpha(0f);
            caratula.animate().alpha(1).setDuration(350).start();
            fondoArte.animate().alpha(0.6f).setDuration(600).start();
        }
        // Como en iOS: la caratula se encoge al pausar
        float escala = sonando(control) ? 1f : 0.86f;
        caratula.animate().scaleX(escala).scaleY(escala).setDuration(280).start();
        play.setTipo(sonando(control) ? IconButton.PAUSA : IconButton.PLAY);

        duracion = md.getLong(MediaMetadata.METADATA_KEY_DURATION);
        long pos = st.getPosition();
        if (sonando(control)) {
            pos += (long) ((SystemClock.elapsedRealtime() - st.getLastPositionUpdateTime())
                    * st.getPlaybackSpeed());
        }
        pos = Math.max(0, duracion > 0 ? Math.min(pos, duracion) : pos);
        if (!arrastrando) barra.setProgress(duracion > 0 ? (int) (pos * 10000 / duracion) : 0, !cambio);
        poner(transcurrido, tiempo(pos));
        poner(restante, duracion > 0 ? "-" + tiempo(duracion - pos) : "");
    }

    private static void poner(TextView t, CharSequence s) {
        if (s == null) s = "";
        if (!TextUtils.equals(t.getText(), s)) t.setText(s);
    }

    private static String tiempo(long ms) {
        long s = ms / 1000;
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    /** Esconde el reproductor de la Now Bar (vive en el plugin ClockPack). */
    private void ocultarNowBar(View v) {
        String n = v.getClass().getName();
        if (n.endsWith(".NowBarMediaCardView") || n.endsWith(".NowBarMediaExpandPlayerView")) {
            if (!ocultas.contains(v)) {
                ocultas.add(v);
                XposedBridge.log("NowBarIOS: oculto " + n);
            }
            if (v.getVisibility() == VISIBLE) v.setVisibility(INVISIBLE);
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) ocultarNowBar(g.getChildAt(i));
        }
    }

    private void mostrarNowBar() {
        for (View v : ocultas) v.setVisibility(VISIBLE);
        ocultas.clear();
    }
}
