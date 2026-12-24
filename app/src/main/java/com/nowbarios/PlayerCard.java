package com.nowbarios;

import android.content.Context;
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

    private final LinearLayout panel;
    private final ImageView caratula;
    private final TextView titulo, artista, transcurrido, restante;
    private final SeekBar barra;
    private final IconButton play;

    private MediaController control;
    private long duracion;
    private boolean arrastrando, reportado;
    private final List<View> ocultas = new ArrayList<>();

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            try {
                if (isShown() || getWindowVisibility() == VISIBLE) actualizar();
            } catch (Throwable t) {
                if (!reportado) {
                    reportado = true;
                    XposedBridge.log(t);
                }
            }
            postDelayed(this, 500);
        }
    };

    static FrameLayout.LayoutParams posicion(Context c) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        int lado = dp(c, 16);
        // Subir o bajar la tarjeta: cambia el ultimo numero
        p.setMargins(lado, 0, lado, dp(c, 100));
        return p;
    }

    private static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    private int dp(float v) {
        return dp(getContext(), v);
    }

    PlayerCard(Context c) {
        super(c);

        panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(18), dp(16), dp(18), dp(10));
        GradientDrawable fondo = new GradientDrawable();
        fondo.setColor(0xB81C1C1E);
        fondo.setCornerRadius(dp(30));
        fondo.setStroke(Math.max(1, dp(0.7f)), 0x40FFFFFF);
        panel.setBackground(fondo);
        panel.setClickable(true);
        panel.setVisibility(GONE);
        addView(panel, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // Fila superior: caratula + titulo y artista
        LinearLayout arriba = fila(c);
        caratula = new ImageView(c);
        caratula.setScaleType(ImageView.ScaleType.CENTER_CROP);
        caratula.setBackgroundColor(0x33FFFFFF);
        caratula.setClipToOutline(true);
        caratula.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(10));
            }
        });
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
        panel.addView(arriba);

        // Barra de progreso con tiempos
        LinearLayout medio = fila(c);
        transcurrido = texto(c, 11, 0x99FFFFFF);
        restante = texto(c, 11, 0x99FFFFFF);
        barra = new SeekBar(c);
        barra.setMax(1000);
        barra.setThumb(null);
        barra.setSplitTrack(false);
        barra.setMinHeight(dp(6));
        barra.setMaxHeight(dp(6));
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
                    control.getTransportControls().seekTo(duracion * s.getProgress() / 1000);
                }
            }
        });
        medio.addView(transcurrido);
        medio.addView(barra, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        medio.addView(restante);
        LinearLayout.LayoutParams lm = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        lm.topMargin = dp(10);
        panel.addView(medio, lm);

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
            LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(dp(56), dp(52));
            lb.leftMargin = lb.rightMargin = dp(16);
            abajo.addView(b, lb);
        }
        panel.addView(abajo, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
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
        if (control == null) {
            panel.setVisibility(GONE);
            mostrarNowBar();
            return;
        }
        panel.setVisibility(VISIBLE);
        ocultarNowBar(getRootView());

        MediaMetadata md = control.getMetadata();
        PlaybackState st = control.getPlaybackState();
        if (md == null || st == null) return;

        poner(titulo, md.getText(MediaMetadata.METADATA_KEY_TITLE));
        poner(artista, md.getText(MediaMetadata.METADATA_KEY_ARTIST));
        Bitmap b = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        caratula.setImageBitmap(b);
        play.setTipo(sonando(control) ? IconButton.PAUSA : IconButton.PLAY);

        duracion = md.getLong(MediaMetadata.METADATA_KEY_DURATION);
        long pos = st.getPosition();
        if (sonando(control)) {
            pos += (long) ((SystemClock.elapsedRealtime() - st.getLastPositionUpdateTime())
                    * st.getPlaybackSpeed());
        }
        pos = Math.max(0, duracion > 0 ? Math.min(pos, duracion) : pos);
        if (!arrastrando) barra.setProgress(duracion > 0 ? (int) (pos * 1000 / duracion) : 0);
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
