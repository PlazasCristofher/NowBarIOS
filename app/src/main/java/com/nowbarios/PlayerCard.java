package com.nowbarios;

import android.app.ActivityOptions;
import android.app.KeyguardManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.IntentFilter;
import android.content.BroadcastReceiver;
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

    private static final int Y_BASE_DP = 116;   // altura de la tarjeta sobre el borde
    /** altura elegida en los ajustes para cuando no hay pildora abajo */
    static int altura = Y_BASE_DP;
    private Resorte corre;
    private static final int VENTANA_DP = 780; // espacio libre para animar sin recortes

    private Tarjeta panel;
    private ImageView caratula, grande;
    private TextView titulo, artista, transcurrido, restante;
    private BarraProgreso barra;
    private IconButton prev, play, next;
    private Puntos puntos;
    private LinearLayout textos;
    private FrameLayout cajaTitulo, cajaArtista;
    private float destinoX, destinoY, radio;
    private Drawable vidrio;
    private boolean regionTactil;

    private Resorte aparece, expandir, arte, prensa, lado, cede;
    private boolean cediendo;

    private MediaController control;
    private long duracion;
    private boolean reportado, hayMusica, visible, expandida;
    private Bitmap arteActual;
    private String cancionActual = "", descartada;
    private float alfaSistema = 1;
    private long saliendoHasta;
    private boolean oscuro;
    private IconButton salida;

    // razones temporales para estar oculto
    private boolean bajando, trasBajar, dialogoVisto;
    private long esperaHasta, salidaDesde;
    private View dialogo;

    // estado en memoria: solo se vuelve a leer cuando la app avisa un cambio
    private boolean sucio = true;
    private PlaybackState estado;
    private int vuelta;
    private long bloqueoLeido;
    private boolean bloqueado;
    private final List<MediaController> escuchados = new ArrayList<>();
    private final MediaController.Callback cambios = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState s) {
            marcar();
        }

        @Override
        public void onMetadataChanged(MediaMetadata m) {
            marcar();
        }

        @Override
        public void onSessionDestroyed() {
            marcar();
        }
    };
    private final MediaSessionManager.OnActiveSessionsChangedListener sesiones = this::escuchar;
    private final List<View> ocultas = new ArrayList<>();

    private static PlayerCard instancia;
    private View fondoTotal;
    private FondoCapturado imagenTotal;
    private Drawable vidrioTotal;
    private long refrescado;
    private float limite;
    // algo tapo el bloqueo (CC, panel): no volver hasta que este quieto y completo
    private boolean tapado;
    private float alfaAnterior = 1;
    private long completoDesde;
    private long quiereDesde;
    private long ultimoDato;
    View ancla;
    private final ViewTreeObserver.OnPreDrawListener alDibujar = () -> {
        revisar();
        // al volver a encender, la barra se pone al dia en el primer cuadro
        if (SystemClock.uptimeMillis() - refrescado > 400) refrescar();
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
        IntentFilter pantalla = new IntentFilter(Intent.ACTION_SCREEN_ON);
        pantalla.addAction(Intent.ACTION_SCREEN_OFF);
        c.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context x, Intent i) {
                card.refrescar();
                card.marcar();
            }
        }, pantalla);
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

    /** Posicion actual de la cancion, sin esperar al siguiente tick. */
    private void refrescar() {
        refrescado = SystemClock.uptimeMillis();
        if (control == null || !hayMusica) return;
        PlaybackState ahora = control.getPlaybackState();
        if (ahora != null) estado = ahora;
        progreso();
    }

    /**
     * El fondo difuminado del modo expandido. Va dentro de la ventana del
     * bloqueo, por detras de todo, para que el reloj quede encima.
     */
    private void ponerFondoTotal(float alfa) {
        if (alfa < 0.01f) {
            if (fondoTotal != null) fondoTotal.setVisibility(GONE);
            return;
        }
        if (ancla == null || !(ancla.getRootView() instanceof ViewGroup)) return;
        ViewGroup raiz = (ViewGroup) ancla.getRootView();
        if (fondoTotal == null) fondoTotal = new View(raiz.getContext());
        if (fondoTotal.getParent() != raiz) {
            if (fondoTotal.getParent() != null) ((ViewGroup) fondoTotal.getParent()).removeView(fondoTotal);
            raiz.addView(fondoTotal, 0, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            vidrioTotal = null; // el blur en vivo pertenece a una ventana concreta
        }
        if (ponerVidrioTotal()) {
            vidrioTotal.setAlpha((int) (255 * Math.min(1, alfa)));
            fondoTotal.setAlpha(1);
            fondoTotal.setVisibility(VISIBLE);
            return;
        }
        if (imagenTotal == null) {
            imagenTotal = new FondoCapturado(fondoTotal, 9);
            imagenTotal.setTinte(0x26000000);
        }
        if (fondoTotal.getBackground() != imagenTotal) fondoTotal.setBackground(imagenTotal);
        if (fondoTotal.getVisibility() != VISIBLE) {
            // sin imagen no se muestra nada: se queda el fondo normal
            if (fondoTotal.getDisplay() != null && !imagenTotal.capturar()) return;
            fondoTotal.setVisibility(VISIBLE);
        }
        if (fondoTotal.getDisplay() != null) imagenTotal.capturar();
        fondoTotal.setAlpha(alfa);
    }

    /**
     * Blur en vivo de lo que hay detras de la ventana del bloqueo (el fondo,
     * tambien si es animado). Falso si el sistema no permite blur.
     */
    private boolean ponerVidrioTotal() {
        try {
            if (!getContext().getSystemService(WindowManager.class).isCrossWindowBlurEnabled()) {
                vidrioTotal = null;
                return false;
            }
            if (vidrioTotal == null) {
                Object raiz = XposedHelpers.callMethod(fondoTotal, "getViewRootImpl");
                if (raiz == null) return false;
                Drawable d = (Drawable) XposedHelpers.callMethod(raiz, "createBackgroundBlurDrawable");
                XposedHelpers.callMethod(d, "setBlurRadius", dp(80));
                XposedHelpers.callMethod(d, "setColor", 0x33000000);
                vidrioTotal = d;
            }
            if (fondoTotal.getBackground() != vidrioTotal) fondoTotal.setBackground(vidrioTotal);
            return true;
        } catch (Throwable t) {
            XposedBridge.log(t);
            return false;
        }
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
                        if (visible && alfaSistema > 0.5f && !cediendo) {
                            int[] pos = new int[2];
                            panel.getLocationInWindow(pos);
                            r.set(pos[0], pos[1], pos[0] + panel.getWidth(), pos[1] + panel.getHeight());
                        }
                        region.set(r);
                        if (!r.isEmpty() && expandida) {
                            Rect g = new Rect();
                            grande.getHitRect(g);
                            region.union(g);
                        }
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
            boolean puede = false;
            try {
                puede = puedeVerse();
                // la cancion se lee aunque no se vea: asi la Now Bar ya esta apagada al bloquear
                if (sucio) {
                    sucio = false;
                    releer();
                    NowBar.suprimir(hayMusica);
                }
                if (puede) actualizar();
                revisar();
            } catch (Throwable t) {
                if (!reportado) {
                    reportado = true;
                    XposedBridge.log(t);
                }
            }
            postDelayed(this, puede ? 250 : 800);
        }
    };

    private void marcar() {
        sucio = true;
        removeCallbacks(tick);
        post(tick);
    }

    private void escuchar(List<MediaController> lista) {
        for (MediaController c : escuchados) c.unregisterCallback(cambios);
        escuchados.clear();
        if (lista != null) {
            for (MediaController c : lista) {
                c.registerCallback(cambios, getHandler());
                escuchados.add(c);
            }
        }
        marcar();
    }

    /** Gesto hacia abajo (Control Center): se quita de inmediato. */
    void bajando(boolean si) {
        if (si == bajando) return;
        bajando = si;
        if (si) {
            trasBajar = true;
            mostrar(false);
        } else {
            esperaHasta = SystemClock.uptimeMillis() + 350;
        }
    }

    /** Llego el dialogo de salida de audio: volvemos cuando se cierre. */
    void dialogoAbierto(View decor) {
        if (salidaDesde == 0 || SystemClock.uptimeMillis() - salidaDesde > 2000) return;
        dialogo = decor;
        dialogoVisto = true;
    }

    private boolean tapadaPorSalida() {
        if (salidaDesde == 0) return false;
        long hace = SystemClock.uptimeMillis() - salidaDesde;
        if (hace < 900) return true;
        if (dialogoVisto) {
            if (dialogo.isAttachedToWindow()) return true;
        } else if (!ancla.hasWindowFocus() && hace < 60000) {
            return true; // el panel no es un dialogo nuestro, pero algo tiene el foco
        }
        olvidarSalida();
        return false;
    }

    private void olvidarSalida() {
        salidaDesde = 0;
        dialogo = null;
        dialogoVisto = false;
    }

    /** El sistema avisa que ya esta desbloqueando: se quita en el acto. */
    void saliendo(boolean si) {
        saliendoHasta = si ? SystemClock.uptimeMillis() + 1500 : 0;
        if (si) {
            Deslizar.reiniciar();
            mostrar(false);
        }
    }

    private boolean puedeVerse() {
        if (ancla == null) return false;
        long ahora = SystemClock.uptimeMillis();
        // preguntar el bloqueo cruza procesos: no hacerlo en cada cuadro
        if (ahora - bloqueoLeido > 100) {
            bloqueoLeido = ahora;
            bloqueado = getContext().getSystemService(PowerManager.class).isInteractive()
                    && getContext().getSystemService(KeyguardManager.class).isKeyguardLocked();
        }
        return bloqueado && ahora > saliendoHasta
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
        if (!puede) {
            Deslizar.reiniciar();
            bajando = trasBajar = false;
            olvidarSalida();
        } else {
            revisarTema();
        }
        float alfa = puede ? alfaBloqueo() : 0;
        if (visible && panel.getHeight() > 0) {
            // borde inferior de la tarjeta sin contar animaciones; se recuerda al ocultarla
            int[] pos = new int[2];
            getLocationOnScreen(pos);
            limite = pos[1] + panel.getBottom() - dp(4);
        }
        // el bloqueo se esta desvaneciendo y no es por el gesto de desbloquear
        // con el CC abierto One UI oculta el bloqueo un momento: eso no borra la marca
        if (!bloqueado) tapado = false;
        else if (!puede) tapado = true;
        else if (bajando || (alfa < 0.9f && alfa < alfaAnterior - 0.001f
                && Deslizar.avance() < 0.02f)) tapado = true;
        alfaAnterior = puede ? alfa : 1;
        if (tapado) {
            // la animacion de One UI rebota: un pico no basta, tiene que quedarse
            long ahora = SystemClock.uptimeMillis();
            if (alfa < 0.97f || bajando) completoDesde = 0;
            else if (completoDesde == 0) {
                completoDesde = ahora;
                postDelayed(this::revisar, 210); // sin esperar al siguiente tick
            }
            else if (ahora - completoDesde >= 200) {
                tapado = false;
                quiereDesde = completoDesde; // ese rato ya cuenta, no se espera dos veces
            }
        }
        boolean si = puede && hayMusica && alfa > 0.02f && !tapado && !bajando && !tapadaPorSalida();
        if (si && trasBajar) {
            // despues del gesto solo vuelve si el bloqueo quedo completo otra vez
            si = alfa > 0.9f && SystemClock.uptimeMillis() > esperaHasta;
            if (si) trasBajar = false;
        }
        if (puede && alfa != alfaSistema) {
            alfaSistema = alfa;
            if (visible) pintar();
        }
        // una tarjeta abierta de la Now Bar (No molestar, etc.) tiene prioridad:
        // nos quitamos con una animacion corta y volvemos igual
        boolean tapada = si && limite > 0 && NowBar.otraTarjetaEncima(limite);
        boolean yaVisible = visible;
        // para aparecer tiene que poder verse un rato seguido: un destello no basta
        if (!si) quiereDesde = 0;
        else if (!visible) {
            long ahora = SystemClock.uptimeMillis();
            if (quiereDesde == 0) {
                quiereDesde = ahora;
                postDelayed(this::revisar, 210);
            }
            if (ahora - quiereDesde < 200) si = false;
        }
        // con una pildora de la Now Bar abajo se vuelve a la altura normal
        float correr = 0;
        if (regionTactil && altura != Y_BASE_DP
                && !(altura < Y_BASE_DP && NowBar.hayPildora())) {
            correr = dp(Y_BASE_DP - altura);
        }
        if (si && !yaVisible) corre.fijar(correr);
        else if (si && corre.meta != correr) {
            corre.ir(correr);
            if (expandida) medirDestino();
        }
        mostrar(si);
        if (si && (tapada != cediendo || !yaVisible)) {
            cediendo = tapada;
            if (yaVisible) cede.ir(tapada ? 1 : 0);
            else cede.fijar(tapada ? 1 : 0);
        }
    }

    private void mostrar(boolean si) {
        if (si && !visible) {
            ponerBlurCapturado();
            refrescar();
        }
        if (!si) ponerFondoTotal(0);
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
        float c = Math.max(0, Math.min(1, cede.v));
        alfa *= 1 - c;
        float escala = (0.88f + 0.12f * a) * (1 - 0.1f * avance) * prensa.v * (1 - 0.06f * c);
        panel.setAlpha(alfa);
        panel.setScaleX(escala);
        panel.setScaleY(escala);
        panel.setTranslationX(lado.v);
        panel.setTranslationY((1 - a) * dp(56) + Deslizar.subida.v * 0.7f + c * dp(36) + corre.v);
        if (vidrio != null) vidrio.setAlpha((int) (255 * alfa));
        // al moverse la tarjeta, el pedazo de fondo que muestra cambia
        else if (capturado != null) panel.invalidate();
        moverArte();
    }

    /** Donde va la caratula grande: centrada entre el reloj y la tarjeta. */
    private void medirDestino() {
        int pantalla = getContext().getResources().getDisplayMetrics().heightPixels;
        int[] yo = new int[2];
        getLocationOnScreen(yo);
        float reloj = Deslizar.fondoReloj(ancla.getRootView());
        reloj = Math.max(pantalla * 0.18f, Math.min(pantalla * 0.3f, reloj));
        float arriba = reloj - yo[1] + dp(18);
        float abajo = panel.getTop() + corre.meta - dp(18);
        int tam = (int) Math.max(dp(120), Math.min(getWidth() - dp(56), abajo - arriba));
        destinoX = getWidth() / 2f;
        destinoY = (arriba + abajo) / 2f;
        ViewGroup.LayoutParams g = grande.getLayoutParams();
        g.width = g.height = tam;
        grande.setLayoutParams(g);
    }

    /** Solo mueve y escala: no re-acomoda nada, por eso va fluido. */
    private void moverArte() {
        if (grande == null) return;
        float e = expandir.v;
        // cada cuadro de la animacion, no solo cuando se mueve la tarjeta
        ponerFondoTotal(Math.max(0, Math.min(1, e)) * panel.getAlpha());
        boolean volando = expandida || e > 0.005f;
        grande.setVisibility(volando ? VISIBLE : GONE);
        caratula.setAlpha(volando ? 0f : 1f);
        caratula.setScaleX(arte.v);
        caratula.setScaleY(arte.v);
        centrar(cajaTitulo, titulo, e);
        centrar(cajaArtista, artista, e);
        if (!volando) return;

        float tam = grande.getLayoutParams().width;
        float chico = dp(54);
        float x0 = panel.getLeft() + panel.getPaddingLeft() + chico / 2;
        float y0 = panel.getTop() + panel.getPaddingTop() + chico / 2;
        float escala = Math.max(0.05f, (chico + (tam - chico) * e) / tam * arte.v);
        float x = x0 + (destinoX - x0) * e + panel.getTranslationX();
        float y = y0 + (destinoY - y0) * e + panel.getTranslationY();
        grande.setScaleX(escala);
        grande.setScaleY(escala);
        grande.setTranslationX(x - tam * escala / 2);
        grande.setTranslationY(y - tam * escala / 2);
        grande.setAlpha(panel.getAlpha());
        float nuevo = (dp(11) + dp(5) * Math.max(0, Math.min(1, e))) / escala;
        if (Math.abs(nuevo - radio) > 0.5f) {
            radio = nuevo;
            grande.invalidateOutline();
        }
    }

    /** Titulo y artista pasan de la izquierda al centro al agrandar la caratula. */
    private void centrar(FrameLayout caja, TextView t, float e) {
        float ancho = Math.min(caja.getWidth(), t.getPaint().measureText(t.getText().toString()));
        float centro = (panel.getWidth() - panel.getPaddingLeft() - panel.getPaddingRight()) / 2f;
        caja.setTranslationX((centro - textos.getLeft() - ancho / 2) * e);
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
        cede = new Resorte(0, 0.24f, 1f, v -> pintar());
        corre = new Resorte(0, 0.45f, 0.9f, v -> pintar());
        expandir = new Resorte(0, 0.5f, 0.82f, v -> moverArte());
        arte = new Resorte(1, 0.45f, 0.6f, v -> moverArte());

        panel = new Tarjeta(c);
        panel.setPadding(dp(14), dp(14), dp(14), dp(6));
        panel.setClipToOutline(true);
        panel.setOutlineProvider(redondo(30));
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
                        NowBar.suprimir(false);
                        revisar();
                    }, 260);
                } else {
                    lado.lanzar(0, velocidad);
                }
            }
        };

        // Caratula, titulo, artista y la onda
        LinearLayout arriba = fila(c);
        arriba.setClipChildren(false);
        caratula = new ImageView(c);
        caratula.setScaleType(ImageView.ScaleType.CENTER_CROP);
        caratula.setBackgroundColor(0x22000000);
        caratula.setClipToOutline(true);
        caratula.setOutlineProvider(redondo(11));
        caratula.setOnClickListener(v -> alternarArte());
        arriba.addView(caratula, new LinearLayout.LayoutParams(dp(54), dp(54)));
        textos = new LinearLayout(c);
        textos.setOrientation(LinearLayout.VERTICAL);
        titulo = texto(c, 16, 0xFF111111);
        titulo.getPaint().setFakeBoldText(true);
        artista = texto(c, 15, 0x80000000);
        textos.setClipChildren(false);
        cajaTitulo = new FrameLayout(c);
        cajaTitulo.addView(titulo);
        cajaArtista = new FrameLayout(c);
        cajaArtista.addView(artista);
        textos.addView(cajaTitulo, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        textos.addView(cajaArtista, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
        lt.leftMargin = dp(12);
        lt.rightMargin = dp(8);
        arriba.addView(textos, lt);
        puntos = new Puntos(c);
        arriba.addView(puntos, new LinearLayout.LayoutParams(dp(26), dp(20)));
        panel.addView(arriba, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // Barra de progreso con tiempos
        LinearLayout medio = fila(c);
        transcurrido = texto(c, 11, 0x80000000);
        restante = texto(c, 11, 0x80000000);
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
        medio.addView(barra, new LinearLayout.LayoutParams(0, dp(26), 1));
        medio.addView(restante);
        LinearLayout.LayoutParams lm = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        lm.topMargin = dp(6);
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
            LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(dp(52), dp(50));
            lb.leftMargin = lb.rightMargin = dp(12);
            centro.addView(b, lb);
        }
        abajo.addView(centro, new LayoutParams(LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        abajo.addView(salida, new LayoutParams(dp(34), dp(38),
                Gravity.END | Gravity.CENTER_VERTICAL));
        panel.addView(abajo, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        panel.setOnClickListener(v -> abrirApp());
        LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        lp.leftMargin = lp.rightMargin = dp(18);
        lp.bottomMargin = dp(Y_BASE_DP);
        lp.topMargin = dp(12);
        addView(panel, lp);

        grande = new ImageView(c);
        grande.setScaleType(ImageView.ScaleType.CENTER_CROP);
        grande.setClipToOutline(true);
        grande.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radio);
            }
        });
        grande.setPivotX(0);
        grande.setPivotY(0);
        grande.setVisibility(GONE);
        grande.setOnClickListener(v -> alternarArte());
        addView(grande, new LayoutParams(0, 0, Gravity.TOP | Gravity.LEFT));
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
        ponerBlurCapturado();
    }

    private void alternarArte() {
        if (arteActual == null || !regionTactil) return;
        if (!expandida && expandir.v < 0.01f) medirDestino();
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
            XposedHelpers.callMethod(d, "setCornerRadius", (float) dp(30));
            XposedHelpers.callMethod(d, "setColor", oscuro ? 0x991C1C1E : 0x8CF6F6F8);
            panel.setBackground(d);
            vidrio = d;
            pintar();
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    private FondoCapturado capturado;

    /**
     * Sin live blur (vidrio) la tarjeta usa el fondo de bloqueo ya difuminado.
     * Si no se puede leer, queda el color casi opaco de siempre.
     */
    private void ponerBlurCapturado() {
        if (vidrio != null || getDisplay() == null) return;
        if (capturado == null) capturado = new FondoCapturado(panel);
        if (capturado.capturar()) {
            capturado.setTinte(oscuro ? 0x801C1C1E : 0x73F6F6F8);
            if (panel.getBackground() != capturado) panel.setBackground(capturado);
        } else {
            panel.setBackgroundColor(oscuro ? 0xEB1C1C1E : 0xEBF2F2F4);
        }
    }

    /** Selector de salida de audio del sistema (parlante, audifonos...). */
    private void abrirSalida() {
        if (control == null) return;
        Intent i = new Intent("com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG");
        i.setPackage("com.android.systemui");
        i.putExtra("package_name", control.getPackageName());
        olvidarSalida();
        salidaDesde = SystemClock.uptimeMillis();
        mostrar(false);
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
        try {
            MediaSessionManager m = getContext().getSystemService(MediaSessionManager.class);
            m.addOnActiveSessionsChangedListener(sesiones, null, getHandler());
            escuchar(m.getActiveSessions(null));
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
        removeCallbacks(tick);
        post(tick);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        getContext().getSystemService(MediaSessionManager.class)
                .removeOnActiveSessionsChangedListener(sesiones);
        for (MediaController c : escuchados) c.unregisterCallback(cambios);
        escuchados.clear();
        NowBar.suprimir(false);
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
            PlaybackState s = c.getPlaybackState();
            if (s == null) continue;
            if (s.getState() == PlaybackState.STATE_PLAYING) return c;
            if (pausada == null && s.getState() == PlaybackState.STATE_PAUSED) pausada = c;
        }
        return pausada;
    }

    private void actualizar() {
        if (++vuelta % 20 == 0) sucio = true; // por si algun aviso se pierde
        if (!hayMusica) return;
        // por si la Now Bar ya existia antes de cargar el modulo
        if (vuelta % 4 == 0) buscarNowBar(ancla.getRootView());
        progreso();
    }

    private void releer() {
        MediaController nuevo = buscar();
        MediaMetadata datos = nuevo == null ? null : nuevo.getMetadata();
        boolean completo = datos != null && nuevo.getPlaybackState() != null
                && !TextUtils.isEmpty(datos.getText(MediaMetadata.METADATA_KEY_TITLE));
        // entre cancion y cancion los datos faltan un instante: no soltar la Now Bar
        if (completo) ultimoDato = SystemClock.uptimeMillis();
        else if (hayMusica && SystemClock.uptimeMillis() - ultimoDato < 1500) {
            sucio = true;
            return;
        }
        control = nuevo;
        if (control == null) {
            hayMusica = false;
            descartada = null;
            estado = null;
            return;
        }
        MediaMetadata md = control.getMetadata();
        estado = control.getPlaybackState();
        if (md == null || estado == null) {
            hayMusica = false;
            return;
        }

        CharSequence nombre = md.getText(MediaMetadata.METADATA_KEY_TITLE);
        boolean cambio = !cancionActual.equals(String.valueOf(nombre));
        boolean primera = cancionActual.isEmpty();
        cancionActual = String.valueOf(nombre);
        hayMusica = !cancionActual.equals(descartada);
        if (!hayMusica) return;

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
        progreso();
    }

    private void progreso() {
        if (estado == null || barra.tocando) return;
        long pos = estado.getPosition();
        if (estado.getState() == PlaybackState.STATE_PLAYING) {
            pos += (long) ((SystemClock.elapsedRealtime() - estado.getLastPositionUpdateTime())
                    * estado.getPlaybackSpeed());
        }
        pos = Math.max(0, duracion > 0 ? Math.min(pos, duracion) : pos);
        barra.setFraccion(duracion > 0 ? (float) pos / duracion : 0);
        tiempos(pos);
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

    private void buscarNowBar(View v) {
        if (v.getClass().getName().contains("NowBarMedia")) {
            if (!ocultas.contains(v)) {
                ocultas.add(v);
                NowBar.revisarNueva(v);
            }
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) buscarNowBar(g.getChildAt(i));
        }
    }
}
