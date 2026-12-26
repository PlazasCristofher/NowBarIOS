package com.nowbarios;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;

import de.robv.android.xposed.XposedBridge;

/**
 * Nuestro reproductor dentro del cuadro clasico de Samsung en el panel de
 * notificaciones. El cuadro recorta con sus propios radios.
 */
class NotiCard extends LinearLayout {
    private static int idCuadro;

    private ViewGroup cuadro;
    private final ImageView caratula;
    private final TextView titulo, artista, transcurrido, restante;
    private final Puntos puntos;
    private final BarraProgreso barra;
    private final LinearLayout medio;
    private final IconButton prev, play, next, salida;
    private MediaController control;
    private long duracion;
    private Bitmap arte;
    private boolean oscuro, reportado;
    private int tinte;
    private long claveFondo, refrescado, ultimoDato;

    static void revisar(View v) {
        if (!(v instanceof FrameLayout) || v.getId() == View.NO_ID) return;
        if (idCuadro == 0) {
            idCuadro = v.getResources().getIdentifier(
                    "sec_qs_media_controls", "id", "com.android.systemui");
        }
        if (v.getId() != idCuadro) return;
        v.post(() -> {
            try {
                ViewGroup g = (ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) {
                    if (g.getChildAt(i) instanceof NotiCard) return;
                }
                g.addView(new NotiCard(g), new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
                XposedBridge.log("NowBarIOS: reproductor de notificaciones puesto");
            } catch (Throwable t) {
                XposedBridge.log(t);
            }
        });
    }

    private NotiCard(ViewGroup cuadro) {
        super(cuadro.getContext());
        this.cuadro = cuadro;
        Context c = getContext();
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(dp(18), dp(4), dp(18), dp(2));
        setClickable(true);
        setOnClickListener(v -> tocarSamsung("sec_qs_media_drag_and_drop"));

        LinearLayout arriba = fila(c);
        caratula = new ImageView(c);
        caratula.setScaleType(ImageView.ScaleType.CENTER_CROP);
        caratula.setClipToOutline(true);
        caratula.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(11));
            }
        });
        arriba.addView(caratula, new LayoutParams(dp(48), dp(48)));
        LinearLayout textos = new LinearLayout(c);
        textos.setOrientation(VERTICAL);
        titulo = texto(c, 15);
        titulo.getPaint().setFakeBoldText(true);
        artista = texto(c, 14);
        textos.addView(titulo);
        textos.addView(artista);
        LayoutParams lt = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
        lt.leftMargin = lt.rightMargin = dp(12);
        arriba.addView(textos, lt);
        puntos = new Puntos(c);
        arriba.addView(puntos, new LayoutParams(dp(26), dp(20)));
        addView(arriba, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        medio = fila(c);
        transcurrido = texto(c, 11);
        restante = texto(c, 11);
        barra = new BarraProgreso(c);
        barra.escucha = new BarraProgreso.Escucha() {
            @Override
            public void moviendo(float f) {
                tiempos((long) (duracion * f));
            }

            @Override
            public void soltada(float f) {
                if (control != null && duracion > 0) {
                    control.getTransportControls().seekTo((long) (duracion * f));
                }
            }
        };
        medio.addView(transcurrido);
        medio.addView(barra, new LayoutParams(0, dp(24), 1));
        medio.addView(restante);
        addView(medio, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        FrameLayout abajo = new FrameLayout(c);
        LinearLayout centro = fila(c);
        prev = new IconButton(c, IconButton.ANTERIOR);
        play = new IconButton(c, IconButton.PLAY);
        next = new IconButton(c, IconButton.SIGUIENTE);
        salida = new IconButton(c, IconButton.SALIDA);
        prev.setOnClickListener(v -> {
            if (control == null) return;
            prev.saltar();
            control.getTransportControls().skipToPrevious();
        });
        next.setOnClickListener(v -> {
            if (control == null) return;
            next.saltar();
            control.getTransportControls().skipToNext();
        });
        play.setOnClickListener(v -> {
            if (control == null) return;
            boolean pausar = sonando(control);
            play.setTipo(pausar ? IconButton.PLAY : IconButton.PAUSA);
            puntos.setSonando(!pausar);
            if (pausar) control.getTransportControls().pause();
            else control.getTransportControls().play();
        });
        // abre el mismo selector de salida de Samsung
        salida.setOnClickListener(v -> tocarSamsung("sec_media_output_area"));
        for (IconButton b : new IconButton[]{prev, play, next}) {
            LayoutParams lb = new LayoutParams(dp(50), dp(42));
            lb.leftMargin = lb.rightMargin = dp(10);
            centro.addView(b, lb);
        }
        abajo.addView(centro, new FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        abajo.addView(salida, new FrameLayout.LayoutParams(dp(32), dp(36),
                Gravity.END | Gravity.CENTER_VERTICAL));
        addView(abajo, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        colores();
        setVisibility(INVISIBLE); // hasta saber que cancion es
    }

    private void alDia() {
        try {
            actualizar();
        } catch (Throwable t) {
            if (!reportado) {
                reportado = true;
                XposedBridge.log(t);
            }
        }
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            try {
                if (cuadro.isShown()) actualizar();
            } catch (Throwable t) {
                if (!reportado) {
                    reportado = true;
                    XposedBridge.log(t);
                }
            }
            postDelayed(this, cuadro.isShown() ? 300 : 800);
        }
    };

    // Mientras estemos visibles, lo de Samsung queda transparente
    private final ViewTreeObserver.OnPreDrawListener antes = () -> {
        boolean nuestro = getVisibility() == VISIBLE;
        // recien abierto el panel: actualizar ya, sin esperar el tick
        if (SystemClock.uptimeMillis() - refrescado > 400) {
            refrescado = SystemClock.uptimeMillis();
            alDia(); // antes de dibujar, para que no asome lo de Samsung
            nuestro = getVisibility() == VISIBLE;
        }
        if (nuestro) fondo();
        for (int i = 0; i < cuadro.getChildCount(); i++) {
            View h = cuadro.getChildAt(i);
            if (h != this) h.setTransitionAlpha(nuestro ? 0 : 1);
        }
        return true;
    };

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().addOnPreDrawListener(antes);
        alDia();
        removeCallbacks(tick);
        post(tick);
    }

    @Override
    protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnPreDrawListener(antes);
        removeCallbacks(tick);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        colores();
    }

    private void colores() {
        oscuro = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        fondo();
        int fuerte = oscuro ? 0xFFFFFFFF : 0xFF111111;
        int suave = oscuro ? 0x99FFFFFF : 0x80000000;
        titulo.setTextColor(fuerte);
        artista.setTextColor(suave);
        transcurrido.setTextColor(suave);
        restante.setTextColor(suave);
        prev.setColor(fuerte);
        play.setColor(fuerte);
        next.setColor(fuerte);
        salida.setColor(suave);
        barra.setOscuro(oscuro);
    }

    /**
     * En el panel: solo translucido, el desenfoque lo pone el panel.
     * En la ventana que sale de la barra de estado: opaco, con un degradado del
     * color de la caratula en la esquina superior izquierda.
     */
    private void fondo() {
        boolean panel = enPanel();
        int base = panel ? (oscuro ? 0x55000000 : 0x80FFFFFF)
                : (oscuro ? 0xFF1C1C1E : 0xFFF2F2F7);
        int color = panel ? 0 : tinte & 0x00FFFFFF;
        long clave = ((long) base << 32) | color;
        if (clave == claveFondo) return;
        claveFondo = clave;
        if (panel || tinte == 0) {
            setBackgroundColor(base);
            return;
        }
        GradientDrawable luz = new GradientDrawable();
        luz.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        luz.setGradientCenter(0, 0);
        luz.setGradientRadius(dp(300));
        luz.setColors(new int[]{(oscuro ? 0x73000000 : 0x59000000) | color, color});
        setBackground(new LayerDrawable(new Drawable[]{new ColorDrawable(base), luz}));
    }

    /** El panel esta abierto si se ve su encabezado con la hora. */
    private boolean enPanel() {
        int id = getResources().getIdentifier("header_clock", "id", "com.android.systemui");
        View v = getRootView().findViewById(id);
        if (v == null || !v.isShown()) return false;
        float alfa = 1;
        while (v != null) {
            alfa *= v.getAlpha() * v.getTransitionAlpha();
            v = v.getParent() instanceof View ? (View) v.getParent() : null;
        }
        return alfa > 0.05f;
    }

    private View deSamsung(String nombre) {
        int id = getResources().getIdentifier(nombre, "id", "com.android.systemui");
        return id == 0 ? null : cuadro.findViewById(id);
    }

    private void tocarSamsung(String nombre) {
        View v = deSamsung(nombre);
        if (v == null) return;
        if (!v.performClick() && v.getParent() instanceof View) ((View) v.getParent()).performClick();
    }

    /** Cada pagina del carrusel es una app: se reconoce por el titulo de Samsung. */
    private MediaController buscar() {
        MediaSessionManager m = (MediaSessionManager)
                getContext().getSystemService(Context.MEDIA_SESSION_SERVICE);
        List<MediaController> todas = m.getActiveSessions(null);
        View encabezado = deSamsung("sec_header_title");
        String visto = encabezado instanceof TextView
                ? ((TextView) encabezado).getText().toString() : "";
        MediaController mejor = null;
        int largo = 0;
        for (MediaController mc : todas) {
            MediaMetadata md = mc.getMetadata();
            CharSequence t = md == null ? null : md.getText(MediaMetadata.METADATA_KEY_TITLE);
            if (t != null && t.length() > largo && visto.contains(t)) {
                mejor = mc;
                largo = t.length();
            }
        }
        if (mejor == null && todas.size() == 1) mejor = todas.get(0);
        return mejor;
    }

    private static boolean sonando(MediaController mc) {
        PlaybackState s = mc.getPlaybackState();
        return s != null && s.getState() == PlaybackState.STATE_PLAYING;
    }

    private void actualizar() {
        refrescado = SystemClock.uptimeMillis();
        MediaController anterior = control;
        control = buscar();
        // al cambiar de cancion el titulo de Samsung tarda: seguimos con la misma app
        if (control == null) control = anterior;
        MediaMetadata md = control == null ? null : control.getMetadata();
        PlaybackState estado = control == null ? null : control.getPlaybackState();
        if (md != null && estado != null) ultimoDato = refrescado;
        if (md == null || estado == null) {
            // un hueco corto al cambiar de cancion no devuelve el de Samsung
            if (getVisibility() == VISIBLE && refrescado - ultimoDato < 1500) return;
            if (getVisibility() != INVISIBLE) {
                setVisibility(INVISIBLE);
                cuadro.invalidate();
            }
            return;
        }
        if (getVisibility() != VISIBLE) setVisibility(VISIBLE);
        medio.setVisibility(cuadro.getHeight() < dp(128) ? GONE : VISIBLE);

        poner(titulo, md.getText(MediaMetadata.METADATA_KEY_TITLE));
        poner(artista, md.getText(MediaMetadata.METADATA_KEY_ARTIST));

        Bitmap b = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        if (b == null ? arte != null : arte == null || !b.sameAs(arte)) {
            arte = b;
            caratula.setImageBitmap(b);
            tinte = b == null ? 0 : colorDe(b);
            puntos.setColor(colorDe(b));
        }

        boolean suena = sonando(control);
        puntos.setSonando(suena);
        play.setTipo(suena ? IconButton.PAUSA : IconButton.PLAY);

        duracion = md.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (barra.tocando) return;
        long pos = estado.getPosition();
        if (suena) {
            pos += (long) ((SystemClock.elapsedRealtime() - estado.getLastPositionUpdateTime())
                    * estado.getPlaybackSpeed());
        }
        pos = Math.max(0, duracion > 0 ? Math.min(pos, duracion) : pos);
        barra.setFraccion(duracion > 0 ? (float) pos / duracion : 0);
        tiempos(pos);
    }

    private int colorDe(Bitmap b) {
        try {
            if (b != null) {
                Bitmap copia = b.copy(Bitmap.Config.ARGB_8888, false);
                int color = Bitmap.createScaledBitmap(copia, 1, 1, true).getPixel(0, 0);
                float[] hsv = new float[3];
                Color.colorToHSV(color, hsv);
                hsv[2] = oscuro ? Math.max(hsv[2], 0.85f) : Math.min(hsv[2], 0.6f);
                return Color.HSVToColor(hsv);
            }
        } catch (Throwable ignored) {
        }
        return oscuro ? 0x99FFFFFF : 0x66000000;
    }

    private void tiempos(long pos) {
        poner(transcurrido, tiempo(pos));
        poner(restante, duracion > 0 ? "-" + tiempo(duracion - pos) : "");
    }

    private static String tiempo(long ms) {
        long s = ms / 1000;
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    private static void poner(TextView t, CharSequence s) {
        if (s == null) s = "";
        if (!TextUtils.equals(t.getText(), s)) t.setText(s);
    }

    private static TextView texto(Context c, int sp) {
        TextView t = new TextView(c);
        t.setTextSize(sp);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setIncludeFontPadding(false);
        t.setFontFeatureSettings("tnum");
        return t;
    }

    private static LinearLayout fila(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
