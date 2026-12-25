package com.nowbarios;

import android.app.ActivityOptions;
import android.app.KeyguardManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Region;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Tarjeta estilo iOS. El contenedor externo siempre queda "visible" (para poder
 * seguir revisando si hay musica) y muestra u oculta el panel interno.
 */
class PlayerCard extends FrameLayout {

    private static final int Y_BASE_DP = 88;   // altura de la tarjeta sobre el borde
    private static final int VENTANA_DP = 700; // espacio libre para animar sin recortes

    private Tarjeta panel;
    private ImageView caratula, grande;
    private TextView titulo, artista, transcurrido, restante;
    private BarraProgreso barra;
    private IconButton prev, play, next;
    private Puntos puntos;
    private LinearLayout textos;
    private Drawable vidrio;
    private boolean regionTactil;

    private Resorte aparece, expandir, arte, prensa, lado;

    private MediaController control;
    private long duracion;
    private boolean reportado, hayMusica, visible, expandida;
    private Bitmap arteActual;
    private String cancionActual = "", descartada;
    private float alfaSistema = 1;
    private long saliendoHasta;
    private boolean oscuro;
    private IconButton salida;
    private final List<View> ocultas = new ArrayList<>();

    private static PlayerCard instancia;
    View ancla;
    private final ViewTreeObserver.OnPreDrawListener alDibujar = () -> {
        revisar();
        return true;
    };

    /** Crea (una sola vez) una ventana propia para que los toques lleguen directo. */
    static void instalar(View ancla) {
        if (instancia != null) {
            instancia.seguir(ancla);
            return;
        }
        Context c = ancla.getContext().getApplicationContext();
        if (c == null) c = ancla.getContext();
        PlayerCard card = new PlayerCard(c);
        card.setVisibility(GONE);
        c.getSystemService(WindowManager.class).addView(card, card.parametros());
        instancia = card;
        card.seguir(ancla);
        XposedBridge.log("NowBarIOS: ventana creada");
    }

    private WindowManager.LayoutParams parametros() {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, dp(VENTANA_DP),
                2009, // TYPE_KEYGUARD_DIALOG: encima del bloqueo
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.BOTTOM;
        p.windowAnimations = 0;
        p.setTitle("NowBarIOS");
        return p;
    }

    private void seguir(View nueva) {
        if (ancla != null) ancla.getViewTreeObserver().removeOnPreDrawListener(alDibujar);
        ancla = nueva;
        ancla.getViewTreeObserver().addOnPreDrawListener(alDibujar);
    }

    /**
     * Solo la tarjeta recibe toques; el resto de la ventana los deja pasar.
     * Es una API oculta, por eso va por reflexion.
     */
    private void limitarToques() {
        try {
            Class<?> tipo = Class.forName("android.view.ViewTreeObserver$OnComputeInternalInsetsListener");
            Object oyente = Proxy.newProxyInstance(PlayerCard.class.getClassLoader(), new Class<?>[]{tipo},
                    (yo, metodo, args) -> {
                        if (metodo.getName().equals("equals")) return yo == args[0];
                        if (metodo.getName().equals("hashCode")) return System.identityHashCode(yo);
                        if (metodo.getName().equals("toString")) return "NowBarIOS";
                        XposedHelpers.callMethod(args[0], "setTouchableInsets", 3); // solo la region
                        Region region = (Region) XposedHelpers.getObjectField(args[0], "touchableRegion");
                        Rect r = new Rect();
                        if (visible && alfaSistema > 0.5f) {
                            int[] pos = new int[2];
                            panel.getLocationInWindow(pos);
                            r.set(pos[0], pos[1], pos[0] + panel.getWidth(), pos[1] + panel.getHeight());
                        }
                        region.set(r);
                        return null;
                    });
            XposedHelpers.callMethod(getViewTreeObserver(), "addOnComputeInternalInsetsListener", oyente);
            regionTactil = true;
        } catch (Throwable t) {
            XposedBridge.log(t);
            // Sin region tactil la ventana grande taparia el bloqueo: se ajusta al contenido
            WindowManager.LayoutParams p = (WindowManager.LayoutParams) getLayoutParams();
            p.height = WindowManager.LayoutParams.WRAP_CONTENT;
            p.y = dp(Y_BASE_DP - 12);
            ((LayoutParams) panel.getLayoutParams()).bottomMargin = 0;
            getContext().getSystemService(WindowManager.class).updateViewLayout(this, p);
        }
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            try {
                if (puedeVerse()) actualizar();
                revisar();
            } catch (Throwable t) {
                if (!reportado) {
                    reportado = true;
                    XposedBridge.log(t);
                }
            }
            postDelayed(this, 250);
        }
    };

    /** El sistema avisa que ya esta desbloqueando: se quita en el acto. */
    void saliendo(boolean si) {
        saliendoHasta = si ? SystemClock.uptimeMillis() + 1500 : 0;
        if (si) {
            Deslizar.reiniciar();
            mostrar(false);
        }
    }

    private boolean puedeVerse() {
        return ancla != null
                && SystemClock.uptimeMillis() > saliendoHasta
                && getContext().getSystemService(PowerManager.class).isInteractive()
                && getContext().getSystemService(KeyguardManager.class).isKeyguardLocked()
                && ancla.isShown() && ancla.getWindowVisibility() == VISIBLE;
    }

    /** Opacidad que el sistema le pone al bloqueo: asi nos desvanecemos a la par. */
    private float alfaBloqueo() {
        float alfa = 1;
        for (Object v = ancla; v instanceof View; v = ((View) v).getParent()) {
            alfa *= ((View) v).getAlpha();
        }
        return alfa;
    }

    boolean enBloqueo() {
        return puedeVerse() && alfaBloqueo() > 0.6f;
    }

    private void revisar() {
        boolean puede = puedeVerse();
        if (!puede) Deslizar.reiniciar();
        else revisarTema();
        float alfa = puede ? alfaBloqueo() : 0;
        mostrar(puede && hayMusica && alfa > 0.02f);
        if (puede && alfa != alfaSistema) {
            alfaSistema = alfa;
            pintar();
        }
    }

    private void mostrar(boolean si) {
        if (si == visible) return;
        visible = si;
        if (si) {
            setVisibility(VISIBLE);
            aparece.fijar(0);
            aparece.ir(1);
        } else {
            expandida = false;
            expandir.fijar(0);
            aparece.fijar(0);
            lado.fijar(0);
            setVisibility(GONE);
        }
    }

    /** Junta todos los resortes en una sola posicion, para que nada se pelee. */
    void pintar() {
        if (panel == null) return;
        float a = aparece.v, avance = Deslizar.avance();
        float alfa = Math.max(0, Math.min(1, a * 1.4f)) * alfaSistema * (1 - avance)
                * Math.max(0, 1 + lado.v / Math.max(1, getWidth()));
        float escala = (0.88f + 0.12f * a) * (1 - 0.1f * avance) * prensa.v;
        panel.setAlpha(alfa);
        panel.setScaleX(escala);
        panel.setScaleY(escala);
        panel.setTranslationX(lado.v);
        panel.setTranslationY((1 - a) * dp(56) + Deslizar.subida.v * 0.7f);
        if (vidrio != null) vidrio.setAlpha((int) (255 * alfa));
    }

    private void aplicarArte() {
        float e = Math.max(0, expandir.v);
        int ancho = Math.min(dp(320), panel.getWidth() - dp(32));
        ViewGroup.LayoutParams g = grande.getLayoutParams();
        g.height = (int) (ancho * e);
        g.width = (int) (ancho * (0.6f + 0.4f * Math.min(1, e)));
        grande.setLayoutParams(g);
        grande.setAlpha(Math.min(1, e * 1.5f));
        grande.setVisibility(e > 0.01f ? VISIBLE : GONE);
        grande.setScaleX(arte.v);
        grande.setScaleY(arte.v);

        float chico = Math.max(0, 1 - e);
        LinearLayout.LayoutParams c = (LinearLayout.LayoutParams) caratula.getLayoutParams();
        c.width = (int) (dp(62) * chico);
        caratula.setLayoutParams(c);
        caratula.setAlpha(Math.min(1, chico));
        caratula.setScaleX(arte.v);
        caratula.setScaleY(arte.v);
        LinearLayout.LayoutParams t = (LinearLayout.LayoutParams) textos.getLayoutParams();
        t.leftMargin = (int) (dp(12) * Math.min(1, chico));
        textos.setLayoutParams(t);
        Deslizar.taparReloj(ancla.getRootView(), Math.max(0, Math.min(1, e)));
    }

    private static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    private int dp(float v) {
        return dp(getContext(), v);
    }

    PlayerCard(Context c) {
        super(c);
        setClipChildren(false);
        setClipToPadding(false);

        aparece = new Resorte(0, 0.5f, 0.74f, v -> pintar());
        prensa = new Resorte(1, 0.35f, 0.62f, v -> pintar());
        lado = new Resorte(0, 0.42f, 0.86f, v -> pintar());
        expandir = new Resorte(0, 0.5f, 0.8f, v -> aplicarArte());
        arte = new Resorte(1, 0.45f, 0.6f, v -> aplicarArte());

        panel = new Tarjeta(c);
        panel.setPadding(dp(16), dp(16), dp(16), dp(8));
        panel.setClipToOutline(true);
        panel.setOutlineProvider(redondo(32));
        panel.setBackgroundColor(0xEBF2F2F4);
        panel.gestos = new Tarjeta.Gestos() {
            @Override
            public void presion(boolean si) {
                prensa.ir(si ? 0.975f : 1);
            }

            @Override
            public void lado(float dx) {
                lado.fijar(dx);
            }

            @Override
            public void soltarLado(float dx, float velocidad) {
                if (dx < -panel.getWidth() * 0.35f || velocidad < -dp(700)) {
                    lado.lanzar(-getWidth() * 1.1f, velocidad);
                    postDelayed(() -> {
                        descartada = cancionActual; // vuelve con la siguiente cancion
                        hayMusica = false;
                        mostrarNowBar();
                        revisar();
                    }, 260);
                } else {
                    lado.lanzar(0, velocidad);
                }
            }
        };

        grande = new ImageView(c);
        grande.setScaleType(ImageView.ScaleType.CENTER_CROP);
        grande.setClipToOutline(true);
        grande.setOutlineProvider(redondo(18));
        grande.setVisibility(GONE);
        grande.setOnClickListener(v -> alternarArte());
        LinearLayout.LayoutParams lg = new LinearLayout.LayoutParams(0, 0);
        lg.gravity = Gravity.CENTER_HORIZONTAL;
        lg.bottomMargin = dp(4);
        panel.addView(grande, lg);

        // Caratula, titulo, artista y la onda
        LinearLayout arriba = fila(c);
        arriba.setClipChildren(false);
        caratula = new ImageView(c);
        caratula.setScaleType(ImageView.ScaleType.CENTER_CROP);
        caratula.setBackgroundColor(0x22000000);
        caratula.setClipToOutline(true);
        caratula.setOutlineProvider(redondo(11));
        caratula.setOnClickListener(v -> alternarArte());
        arriba.addView(caratula, new LinearLayout.LayoutParams(dp(62), dp(62)));
        textos = new LinearLayout(c);
        textos.setOrientation(LinearLayout.VERTICAL);
        titulo = texto(c, 18, 0xFF111111);
        titulo.getPaint().setFakeBoldText(true);
        artista = texto(c, 17, 0x80000000);
        textos.addView(titulo);
        textos.addView(artista);
        LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
        lt.leftMargin = dp(12);
        lt.rightMargin = dp(8);
        arriba.addView(textos, lt);
        puntos = new Puntos(c);
        arriba.addView(puntos, new LinearLayout.LayoutParams(dp(28), dp(24)));
        panel.addView(arriba, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // Barra de progreso con tiempos
        LinearLayout medio = fila(c);
        transcurrido = texto(c, 12, 0x80000000);
        restante = texto(c, 12, 0x80000000);
        transcurrido.setFontFeatureSettings("tnum");
        restante.setFontFeatureSettings("tnum");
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
        medio.addView(barra, new LinearLayout.LayoutParams(0, dp(30), 1));
        medio.addView(restante);
        LinearLayout.LayoutParams lm = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        lm.topMargin = dp(8);
        panel.addView(medio, lm);

        // Controles al centro y salida de audio a la derecha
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
            // responde de una, sin esperar a la app
            play.setTipo(pausar ? IconButton.PLAY : IconButton.PAUSA);
            arte.ir(pausar ? 0.84f : 1f);
            puntos.setSonando(!pausar);
            if (pausar) control.getTransportControls().pause();
            else control.getTransportControls().play();
        });
        salida.setOnClickListener(v -> abrirSalida());
        for (IconButton b : new IconButton[]{prev, play, next}) {
            LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(dp(60), dp(60));
            lb.leftMargin = lb.rightMargin = dp(12);
            centro.addView(b, lb);
        }
        abajo.addView(centro, new LayoutParams(LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        abajo.addView(salida, new LayoutParams(dp(40), dp(44),
                Gravity.END | Gravity.CENTER_VERTICAL));
        panel.addView(abajo, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        panel.setOnClickListener(v -> abrirApp());
        LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        lp.leftMargin = lp.rightMargin = dp(12);
        lp.bottomMargin = dp(Y_BASE_DP);
        lp.topMargin = dp(12);
        addView(panel, lp);
    }

    private void revisarTema() {
        int modo = getContext().getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        boolean noche = modo == Configuration.UI_MODE_NIGHT_YES;
        if (noche == oscuro) return;
        oscuro = noche;
        int fuerte = noche ? 0xFFFFFFFF : 0xFF111111;
        int suave = noche ? 0x99FFFFFF : 0x80000000;
        titulo.setTextColor(fuerte);
        artista.setTextColor(suave);
        transcurrido.setTextColor(suave);
        restante.setTextColor(suave);
        prev.setColor(fuerte);
        play.setColor(fuerte);
        next.setColor(fuerte);
        salida.setColor(suave);
        barra.setOscuro(noche);
        panel.setOscuro(noche);
        puntos.setColor(colorDe(arteActual));
        if (vidrio != null) {
            XposedHelpers.callMethod(vidrio, "setColor", noche ? 0x991C1C1E : 0x8CF6F6F8);
            panel.invalidate();
        } else {
            panel.setBackgroundColor(noche ? 0xEB1C1C1E : 0xEBF2F2F4);
        }
    }

    private void alternarArte() {
        if (arteActual == null) return;
        expandida = !expandida;
        expandir.ir(expandida ? 1 : 0);
    }

    /** Vidrio de verdad si el sistema permite blur; si no, queda casi opaco. */
    private void ponerVidrio() {
        if (vidrio != null) return;
        try {
            if (!getContext().getSystemService(WindowManager.class).isCrossWindowBlurEnabled()) {
                XposedBridge.log("NowBarIOS: blur desactivado en el sistema");
                return;
            }
            Object raiz = XposedHelpers.callMethod(this, "getViewRootImpl");
            Drawable d = (Drawable) XposedHelpers.callMethod(raiz, "createBackgroundBlurDrawable");
            XposedHelpers.callMethod(d, "setBlurRadius", dp(40));
            XposedHelpers.callMethod(d, "setCornerRadius", (float) dp(32));
            XposedHelpers.callMethod(d, "setColor", oscuro ? 0x991C1C1E : 0x8CF6F6F8);
            panel.setBackground(d);
            vidrio = d;
            pintar();
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    /** Selector de salida de audio del sistema (parlante, audifonos...). */
    private void abrirSalida() {
        if (control == null) return;
        Intent i = new Intent("com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG");
        i.setPackage("com.android.systemui");
        i.putExtra("package_name", control.getPackageName());
        getContext().sendBroadcast(i);
    }

    static PlayerCard actual() {
        return instancia;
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
        post(this::ponerVidrio);
        limitarToques();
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
            hayMusica = false;
            descartada = null;
            mostrarNowBar();
            return;
        }
        MediaMetadata md = control.getMetadata();
        PlaybackState st = control.getPlaybackState();
        if (md == null || st == null) return;

        CharSequence nombre = md.getText(MediaMetadata.METADATA_KEY_TITLE);
        boolean cambio = !cancionActual.equals(String.valueOf(nombre));
        boolean primera = cancionActual.isEmpty();
        cancionActual = String.valueOf(nombre);
        hayMusica = !cancionActual.equals(descartada);
        if (!hayMusica) return;
        ocultarNowBar(ancla.getRootView());

        CharSequence quien = md.getText(MediaMetadata.METADATA_KEY_ARTIST);
        if (cambio && !primera && visible) {
            relevo(titulo, nombre, 0);
            relevo(artista, quien, 40);
        } else if (cambio) {
            poner(titulo, nombre);
            poner(artista, quien);
        }

        Bitmap b = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        boolean otraImagen = b == null ? arteActual != null : arteActual == null || !b.sameAs(arteActual);
        if (otraImagen) {
            arteActual = b;
            caratula.setImageBitmap(b);
            grande.setImageBitmap(b);
            puntos.setColor(colorDe(b));
            arte.fijar(0.7f); // la caratula nueva entra con un "pop"
        }
        boolean suena = sonando(control);
        arte.ir(suena ? 1f : 0.84f);
        puntos.setSonando(suena);
        play.setTipo(suena ? IconButton.PAUSA : IconButton.PLAY);

        duracion = md.getLong(MediaMetadata.METADATA_KEY_DURATION);
        long pos = st.getPosition();
        if (suena) {
            pos += (long) ((SystemClock.elapsedRealtime() - st.getLastPositionUpdateTime())
                    * st.getPlaybackSpeed());
        }
        pos = Math.max(0, duracion > 0 ? Math.min(pos, duracion) : pos);
        if (!barra.tocando) {
            barra.setFraccion(duracion > 0 ? (float) pos / duracion : 0);
            tiempos(pos);
        }
    }

    private void tiempos(long pos) {
        poner(transcurrido, tiempo(pos));
        poner(restante, duracion > 0 ? "-" + tiempo(duracion - pos) : "");
    }

    /** El texto viejo sale hacia la izquierda y el nuevo entra por la derecha. */
    private void relevo(TextView t, CharSequence nuevo, long espera) {
        t.animate().alpha(0).translationX(-dp(14)).setStartDelay(espera).setDuration(130)
                .withEndAction(() -> {
                    poner(t, nuevo);
                    t.setTranslationX(dp(20));
                    t.animate().alpha(1).translationX(0).setStartDelay(0).setDuration(300)
                            .withEndAction(null).start();
                }).start();
    }

    /** Color promedio de la caratula, oscurecido, para la onda. */
    private int colorDe(Bitmap b) {
        try {
            if (b == null) return oscuro ? 0x99FFFFFF : 0x66000000;
            Bitmap copia = b.copy(Bitmap.Config.ARGB_8888, false);
            int c = Bitmap.createScaledBitmap(copia, 1, 1, true).getPixel(0, 0);
            float[] hsv = new float[3];
            Color.colorToHSV(c, hsv);
            hsv[1] = Math.min(1, hsv[1] * 1.3f);
            hsv[2] = oscuro ? Math.max(hsv[2], 0.85f) : Math.min(hsv[2], 0.6f);
            if (oscuro) hsv[1] *= 0.6f;
            return Color.HSVToColor(hsv);
        } catch (Throwable t) {
            return 0x66000000;
        }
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
