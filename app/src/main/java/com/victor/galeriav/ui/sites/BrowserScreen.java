package com.victor.galeriav.ui.sites;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.victor.galeriav.core.Host;
import com.victor.galeriav.core.Ui;
import com.victor.galeriav.data.SiteStore;
import com.victor.galeriav.domain.CollectedImage;
import com.victor.galeriav.domain.SiteItem;
import com.victor.galeriav.theme.Glass;
import com.victor.galeriav.theme.ThemeEngine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Navegador interno de um site salvo, adaptado do DrawingV
 * (sites/SitesScreen.browser): WebView retida por site (sair e voltar
 * reabre a mesma página, histórico, rolagem e login), leitura de
 * imagens da tela durante a rolagem, clique-e-segure numa imagem para
 * baixar, bloqueador de anúncios por site e barra discreta embaixo
 * (voltar / fechar / ler-pausar / baixar / mais) — sem botões
 * espalhados pela página.
 *
 * <p>Simplificações honestas em relação ao DrawingV: sem a capa
 * congelada (PixelCopy) no retorno e sem miniatura de conteúdo dos
 * cartões; a rolagem é restaurada pelo ponto salvo, com conferências
 * espaçadas para listas virtualizadas.</p>
 */
public final class BrowserScreen {

    /** Quem hospeda (SitesScreen) decide navegação e destino do download. */
    public interface Callback {
        /** Fecha o navegador e volta à lista de sites (WebView fica retida). */
        void onExitToList();

        /** Abre a seleção manual das imagens lidas. */
        void onPickImages(List<CollectedImage> images, Runnable afterDownload);

        /** Escolhe a pasta e enfileira o download destes endereços. */
        void onDownload(List<String> urls, Runnable afterDownload);
    }

    /** Teto de navegadores retidos; o menos usado recentemente é destruído. */
    private static final int MAX_BROWSERS = 4;

    private static final Map<String, BrowserScreen> RETAINED =
            new LinkedHashMap<String, BrowserScreen>(16, 0.75f, true);

    private Host host;
    private Callback callback;
    private SiteItem site;
    private final FrameLayout root;
    private final WebView web;
    private final TextView chip;
    private final TextView readAction;
    private final TextView downloadAction;
    private final LinearLayout bar;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final AtomicBoolean adBlock;
    /** Domínio da página, snapshot escrito na UI e lido fora dela. */
    private final AtomicReference<String> pageHost;
    private String pageTitle = "";
    private String curUrl;
    private int lastY;
    private long lastSaveMs;
    private boolean destroyed;
    private int renderFails;
    private long renderFailAtMs;

    // Leitura de imagens da tela.
    private final LinkedHashSet<String> read = new LinkedHashSet<>();
    private boolean reading;
    private boolean pollBusy;
    private final Runnable poll;

    // Restauração de rolagem ao voltar no histórico.
    private final Map<String, Integer> positions = new HashMap<>();
    private boolean expectRestore;
    private int restoreGen;

    private void pollStep() {
        if (!reading || pollBusy || destroyed) {
            return;
        }
        // Fora da tela (voltou p/ lista, trocou de página, app
        // atrás): a leitura para sozinha em vez de avaliar JS
        // escondida.
        if (!web.isShown()) {
            pauseReading(false);
            return;
        }
        if (read.size() >= ImageCollector.MAX_READ_TOTAL) {
            pauseReading(false);
            host.toast("Limite de " + read.size() + " imagens lidas");
            return;
        }
        pollBusy = true;
        try {
            web.evaluateJavascript(ImageCollector.JS, val -> {
                pollBusy = false;
                if (destroyed || host.activity().isFinishing()
                        || host.activity().isDestroyed()) {
                    return;
                }
                for (String u : ImageCollector.parse(val)) {
                    if (read.size() >= ImageCollector.MAX_READ_TOTAL) {
                        break;
                    }
                    read.add(u);
                }
                refreshReadUi();
            });
        } catch (Exception e) {
            pollBusy = false;
        }
        handler.postDelayed(poll, 1800);
    }

    private BrowserScreen(Host host, SiteItem site, Callback callback) {
        this.host = host;
        this.site = site;
        this.callback = callback;
        Context ctx = host.activity();
        SiteStore store = SiteStore.get(ctx);
        SitesUi.Skin skin = SitesUi.skin(ctx);

        adBlock = new AtomicBoolean(site.adBlock);
        String last = SiteStore.cleanUrl(store.lastUrl(site.url));
        curUrl = last.isEmpty() ? site.url : last;
        pageHost = new AtomicReference<>(SiteItem.hostOf(curUrl));
        pageTitle = site.name;
        lastY = store.scrollY(curUrl);

        root = new FrameLayout(ctx);
        root.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        web = new WebView(ctx);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setBackgroundColor(skin.colors.bg);
        try {
            CookieManager.getInstance().setAcceptCookie(true);
            CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        } catch (Throwable ignored) {
        }
        root.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        // Barra discreta embaixo. O padding à direita deixa livre o
        // canto do botão único de três traços do app.
        bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 2),
                Ui.dp(ctx, 78), Ui.dp(ctx, 2));
        bar.setBackground(Glass.drawable(ctx, skin.colors, 0f, 0.65f));
        Glass.elevate(bar, ctx, 8f);
        root.addView(bar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        TextView back = barAction(ctx, skin, "‹", 24, v -> goBackOrExit());
        back.setContentDescription("Voltar");
        bar.addView(back);
        TextView close = barAction(ctx, skin, "✕", 17, v -> exitToList());
        close.setContentDescription("Fechar site e voltar à lista");
        bar.addView(close);

        View spacer = new View(ctx);
        bar.addView(spacer, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        readAction = barAction(ctx, skin, "⬇ Ler imagens", 15,
                v -> {
                    if (reading) {
                        pauseReading(true);
                    } else {
                        startReading();
                    }
                });
        bar.addView(readAction);
        downloadAction = barAction(ctx, skin, "Baixar", 15,
                v -> showReadOptions());
        bar.addView(downloadAction);
        TextView more = barAction(ctx, skin, "⋯", 20, v -> showMoreOptions());
        more.setContentDescription("Funções do site");
        bar.addView(more);

        // Chip flutuante da leitura (parar/retomar com a contagem viva),
        // como no DrawingV.
        chip = SitesUi.text(ctx, skin, "", 14, skin.fontColor, true);
        chip.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 9),
                Ui.dp(ctx, 14), Ui.dp(ctx, 9));
        chip.setBackground(Glass.drawable(ctx, skin.colors, 999f, 0.7f));
        Glass.elevate(chip, ctx, 8f);
        chip.setClickable(true);
        chip.setFocusable(true);
        chip.setVisibility(View.GONE);
        chip.setOnClickListener(v -> {
            if (reading) {
                pauseReading(true);
            } else {
                startReading();
            }
        });
        FrameLayout.LayoutParams chipLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.START);
        chipLp.leftMargin = Ui.dp(ctx, 14);
        chipLp.bottomMargin = Ui.dp(ctx, 64);
        root.addView(chip, chipLp);

        // Method reference em vez de lambda atribuída ao campo final:
        // dentro da própria lambda, "poll" ainda é blank final não
        // atribuído e o javac recusa ("might not have been
        // initialized"). No método, a leitura do campo é normal.
        poll = this::pollStep;

        installClients(ctx);
        installTouchAndScroll(ctx);
        refreshTheme();
        refreshReadUi();

        // Saiu da tela: para a leitura e grava o ponto exato.
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                try {
                    web.resumeTimers();
                    web.onResume();
                } catch (Throwable ignored) {
                }
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                if (reading) {
                    pauseReading(false);
                }
                saveState();
                try {
                    web.onPause();
                    web.pauseTimers();
                } catch (Throwable ignored) {
                }
            }
        });

        expectRestore = lastY > 0;
        try {
            web.loadUrl(curUrl);
        } catch (Throwable t) {
            destroyed = true;
            throw new IllegalStateException("WebView indisponível", t);
        }
    }

    // ------------------------------------------------------------------
    // Abertura / retenção
    // ------------------------------------------------------------------

    /**
     * Abre (ou reabre retido) o navegador do site. Devolve a vista
     * pronta para entrar na tela, ou {@code null} se a WebView do
     * aparelho estiver indisponível.
     */
    public static View open(Host host, SiteItem site, Callback callback) {
        if (host == null || site == null
                || SiteStore.cleanUrl(site.url).isEmpty()) {
            return null;
        }
        BrowserScreen kept;
        synchronized (RETAINED) {
            kept = RETAINED.get(site.url);
        }
        if (kept != null && !kept.destroyed
                && kept.root.getContext() == host.activity()) {
            kept.host = host;
            kept.callback = callback;
            kept.site = site;
            kept.adBlock.set(site.adBlock);
            kept.refreshTheme();
            kept.refreshReadUi();
            detach(kept.root);
            return kept.root;
        }
        if (kept != null) {
            destroy(site.url);
        }
        BrowserScreen created;
        try {
            created = new BrowserScreen(host, site, callback);
        } catch (Throwable t) {
            return null;
        }
        synchronized (RETAINED) {
            RETAINED.put(site.url, created);
        }
        evict(site.url);
        return created.root;
    }

    /** Destrói o navegador retido de um site (excluir/editar o endereço). */
    public static void destroy(String siteUrl) {
        BrowserScreen bs;
        synchronized (RETAINED) {
            bs = RETAINED.remove(siteUrl);
        }
        if (bs != null) {
            bs.destroyInternal();
        }
    }

    /** Destrói todos os navegadores retidos. */
    public static void destroyAll() {
        List<String> urls;
        synchronized (RETAINED) {
            urls = new ArrayList<>(RETAINED.keySet());
        }
        for (String u : urls) {
            destroy(u);
        }
    }

    private static void evict(String keepUrl) {
        while (true) {
            String eldest = null;
            synchronized (RETAINED) {
                if (RETAINED.size() <= MAX_BROWSERS) {
                    return;
                }
                for (String k : RETAINED.keySet()) {
                    if (!k.equals(keepUrl)) {
                        eldest = k;
                        break;
                    }
                }
            }
            if (eldest == null) {
                return;
            }
            destroy(eldest);
        }
    }

    private void destroyInternal() {
        destroyed = true;
        reading = false;
        handler.removeCallbacks(poll);
        detach(root);
        try {
            web.stopLoading();
            web.setWebViewClient(new WebViewClient());
            web.setWebChromeClient(null);
            web.setDownloadListener(null);
            detach(web);
            web.removeAllViews();
            web.destroy();
        } catch (Throwable ignored) {
        }
    }

    private static void detach(View v) {
        if (v != null && v.getParent() instanceof ViewGroup) {
            ((ViewGroup) v.getParent()).removeView(v);
        }
    }

    /**
     * Voltar do sistema dentro do navegador: anda no histórico do
     * site; sem histórico, sai para a lista. Devolve {@code true} se
     * consumiu o voltar.
     */
    public static boolean handleBack(String siteUrl) {
        BrowserScreen bs;
        synchronized (RETAINED) {
            bs = RETAINED.get(siteUrl);
        }
        if (bs == null || bs.destroyed || !bs.root.isAttachedToWindow()) {
            return false;
        }
        bs.goBackOrExit();
        return true;
    }

    // ------------------------------------------------------------------
    // Navegação
    // ------------------------------------------------------------------

    private void goBackOrExit() {
        if (destroyed) {
            return;
        }
        if (web.canGoBack()) {
            positions.put(curUrl, web.getScrollY());
            saveState();
            expectRestore = true;
            web.goBack();
            // Modal de SPA que fecha sem trocar o endereço: restaura
            // o ponto mesmo assim.
            handler.postDelayed(() -> {
                if (expectRestore && !destroyed) {
                    expectRestore = false;
                    scheduleRestore(curUrl);
                }
            }, 700);
        } else {
            exitToList();
        }
    }

    /** Sai direto para a lista, sem andar no histórico do site. */
    private void exitToList() {
        if (reading) {
            pauseReading(false);
        }
        syncFromWeb();
        saveState();
        if (callback != null) {
            callback.onExitToList();
        }
    }

    /** Sincroniza endereço/rolagem reais (SPA troca sem callback). */
    private void syncFromWeb() {
        try {
            String cur = SiteStore.cleanUrl(web.getUrl());
            if (!cur.isEmpty() && !cur.equals(curUrl)) {
                positions.put(curUrl, lastY);
                curUrl = cur;
                pageHost.set(SiteItem.hostOf(cur));
            }
            int y = web.getScrollY();
            // Rolagem real manda, menos o reset seco p/ o topo que o
            // site faz ao abrir modal/imagem (não apaga o ponto).
            if (!(y == 0 && lastY > 600)) {
                lastY = y;
            }
            positions.put(curUrl, lastY);
        } catch (Throwable ignored) {
        }
    }

    private void saveState() {
        try {
            SiteStore.get(host.activity())
                    .saveNavState(site.url, curUrl, lastY);
        } catch (Throwable ignored) {
        }
    }

    private void onUrlChanged(String u) {
        if (u == null || SiteStore.cleanUrl(u).isEmpty()) {
            return;
        }
        pageHost.set(SiteItem.hostOf(u));
        if (u.equals(curUrl)) {
            return;
        }
        positions.put(curUrl, lastY);
        curUrl = u;
        lastY = positions.containsKey(u)
                ? positions.get(u)
                : SiteStore.get(host.activity()).scrollY(u);
        saveState();
        if (expectRestore) {
            expectRestore = false;
            scheduleRestore(u);
        }
    }

    /**
     * Restaura a rolagem salva: confere espaçado, tolera desvio
     * pequeno e para após duas conferências estáveis — corrigir a
     * cada quadro brigava com galeria pesada e travava o retorno.
     */
    private void scheduleRestore(final String url) {
        final int target = positions.containsKey(url)
                ? positions.get(url)
                : SiteStore.get(host.activity()).scrollY(url);
        if (target <= 0) {
            return;
        }
        final int gen = ++restoreGen;
        final long deadline = System.currentTimeMillis() + 2200;
        final int[] stable = {0};
        final Runnable[] loop = new Runnable[1];
        loop[0] = () -> {
            if (destroyed || gen != restoreGen || !url.equals(curUrl)) {
                return;
            }
            int max = Math.max(0,
                    (int) (web.getContentHeight() * web.getScale())
                            - web.getHeight());
            int y = web.getScrollY();
            if (target <= max + 24) {
                if (Math.abs(y - target) > 24) {
                    web.scrollTo(0, target);
                    stable[0] = 0;
                } else {
                    stable[0]++;
                }
                lastY = target;
                if (stable[0] >= 2) {
                    return;
                }
                handler.postDelayed(loop[0], 90);
                return;
            }
            if (System.currentTimeMillis() < deadline) {
                handler.postDelayed(loop[0], 90);
                return;
            }
            if (max > 0 && Math.abs(y - max) > 24) {
                web.scrollTo(0, max);
            }
        };
        handler.post(loop[0]);
    }

    // ------------------------------------------------------------------
    // Leitura de imagens (três caminhos de download)
    // ------------------------------------------------------------------

    private void startReading() {
        if (destroyed) {
            return;
        }
        reading = true;
        chip.setVisibility(View.VISIBLE);
        chip.bringToFront();
        bar.bringToFront();
        refreshReadUi();
        handler.removeCallbacks(poll);
        poll.run();
        host.toast("Lendo imagens da tela… role a página");
    }

    /**
     * Pausa a leitura. Com {@code offerDownload}, abre a janela do
     * segundo caminho: baixar em lote, selecionar manualmente,
     * retomar ou só pausar — sem perder as já lidas.
     */
    private void pauseReading(boolean offerDownload) {
        boolean wasReading = reading;
        reading = false;
        handler.removeCallbacks(poll);
        refreshReadUi();
        if (!offerDownload || !wasReading) {
            return;
        }
        if (read.isEmpty()) {
            host.toast("Leitura pausada: nenhuma imagem lida ainda");
            return;
        }
        showReadOptions();
    }

    /** Janela com o que foi lido: lote, seleção manual, retomar, limpar. */
    private void showReadOptions() {
        if (read.isEmpty()) {
            host.toast("Nenhuma imagem lida ainda — toque em Ler imagens e role a página");
            return;
        }
        final List<String> urls = new ArrayList<>(read);
        List<SitesUi.Option> options = new ArrayList<>();
        options.add(new SitesUi.Option("⬇",
                "Baixar em lote (" + urls.size() + ")",
                "Todas as imagens que a rolagem registrou, na melhor qualidade",
                () -> {
                    if (callback != null) {
                        callback.onDownload(urls, this::clearRead);
                    }
                }));
        options.add(new SitesUi.Option("☑",
                "Selecionar manualmente (" + urls.size() + ")",
                "Escolher uma a uma quais baixar",
                () -> {
                    if (callback != null) {
                        callback.onPickImages(collected(urls), this::clearRead);
                    }
                }));
        options.add(new SitesUi.Option("▶",
                reading ? "Continuar lendo" : "Retomar leitura",
                "Seguir registrando imagens ao rolar, sem perder as lidas",
                () -> {
                    if (!reading) {
                        startReading();
                    }
                }));
        options.add(new SitesUi.Option("✕", "Limpar leitura",
                "Descartar as " + urls.size() + " imagens registradas",
                this::clearRead));
        SitesUi.options(host.activity(),
                "Imagens lidas · " + urls.size(), options);
    }

    private List<CollectedImage> collected(List<String> urls) {
        List<CollectedImage> out = new ArrayList<>();
        String page = web.getUrl() == null ? curUrl : web.getUrl();
        for (String u : urls) {
            out.add(new CollectedImage(u, page));
        }
        return out;
    }

    private void clearRead() {
        read.clear();
        refreshReadUi();
    }

    private void refreshReadUi() {
        Context ctx = host.activity();
        SitesUi.Skin skin = SitesUi.skin(ctx);
        readAction.setText(reading
                ? "✕ Pausar · " + read.size()
                : (read.isEmpty()
                        ? "⬇ Ler imagens"
                        : "▶ Retomar · " + read.size()));
        readAction.setTextColor(reading ? skin.colors.accent : skin.fontColor);
        downloadAction.setText(read.isEmpty()
                ? "Baixar" : "Baixar (" + read.size() + ")");
        downloadAction.setTextColor(read.isEmpty()
                ? ThemeEngine.withAlpha(skin.fontColor, 0.55f)
                : skin.colors.accent);
        chip.setText(reading
                ? "✕ Parar · " + read.size()
                : "▶ Retomar · " + read.size());
        if (!read.isEmpty() || reading) {
            chip.setVisibility(View.VISIBLE);
        }
    }

    /** Menu discreto do site (⋯): o resto das funções do DrawingV. */
    private void showMoreOptions() {
        final String pageUrl = web.getUrl() == null ? curUrl : web.getUrl();
        List<SitesUi.Option> options = new ArrayList<>();
        options.add(new SitesUi.Option("⟳", "Recarregar página", null,
                () -> {
                    positions.put(curUrl, web.getScrollY());
                    expectRestore = true;
                    web.reload();
                }));
        if (web.canGoForward()) {
            options.add(new SitesUi.Option("→", "Avançar", null,
                    () -> {
                        if (web.canGoForward()) {
                            expectRestore = true;
                            web.goForward();
                        }
                    }));
        }
        options.add(new SitesUi.Option("⧉", "Copiar link da página", pageUrl,
                () -> copyText(pageUrl, "Link copiado")));
        options.add(new SitesUi.Option("↗", "Abrir no navegador do aparelho", null,
                () -> {
                    try {
                        host.activity().startActivity(new Intent(
                                Intent.ACTION_VIEW, Uri.parse(pageUrl)));
                    } catch (Exception e) {
                        host.toast("Sem navegador no aparelho");
                    }
                }));
        options.add(new SitesUi.Option("🛡",
                adBlock.get()
                        ? "Anúncios bloqueados: sim"
                        : "Anúncios bloqueados: não",
                "Toque para " + (adBlock.get() ? "desligar" : "ligar")
                        + " neste site",
                () -> {
                    boolean now = !adBlock.get();
                    adBlock.set(now);
                    site = site.withAdBlock(now);
                    SiteStore.get(host.activity()).updateSite(site);
                    host.toast(now
                            ? "Bloqueio de anúncios ligado neste site"
                            : "Bloqueio de anúncios desligado neste site");
                    positions.put(curUrl, web.getScrollY());
                    expectRestore = true;
                    web.reload();
                }));
        options.add(new SitesUi.Option("↩", "Voltar à lista de sites",
                "Sem perder o caminho: reabrir volta a esta página",
                this::exitToList));
        SitesUi.options(host.activity(), "Funções do site", options);
    }

    private void copyText(String text, String toast) {
        try {
            ClipboardManager cm = (ClipboardManager) host.activity()
                    .getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("link", text));
            }
            host.toast(toast);
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------------
    // Clientes da WebView
    // ------------------------------------------------------------------

    private void installClients(final Context ctx) {
        web.setDownloadListener((u, ua, cd, mime, len) -> {
            if (u == null || !(u.startsWith("http://")
                    || u.startsWith("https://"))) {
                host.toast("Esse download o site gera dentro da página "
                        + "e não dá para baixar direto");
                return;
            }
            if (callback != null) {
                callback.onDownload(
                        Arrays.asList(ImageCollector.upgrade(u)), null);
            }
        });

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v,
                                                    WebResourceRequest r) {
                String u = r.getUrl() == null ? "" : r.getUrl().toString();
                String scheme = r.getUrl() == null ? "" : r.getUrl().getScheme();
                if ("http".equals(scheme) || "https".equals(scheme)
                        || "about".equals(scheme)) {
                    return false; // dentro do app
                }
                // Esquemas de fora (telefone, e-mail, mapa, outro app):
                // abre no app certo em vez de página de erro.
                if (scheme != null && Arrays.asList("tel", "mailto", "sms",
                        "smsto", "geo", "market", "whatsapp", "tg", "intent")
                        .contains(scheme)) {
                    try {
                        Intent out = "intent".equals(scheme)
                                ? Intent.parseUri(u, Intent.URI_INTENT_SCHEME)
                                : new Intent(Intent.ACTION_VIEW, Uri.parse(u));
                        out.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        ctx.startActivity(out);
                    } catch (Exception e) {
                        host.toast("Nenhum app no aparelho abre esse link");
                    }
                    return true;
                }
                return true; // javascript:, data:, file:, blob: não navegam
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(
                    WebView v, WebResourceRequest r) {
                // FORA da thread da tela: tocar na WebView aqui derruba
                // o processo (crash em qualquer site no DrawingV). Só o
                // pedido + snapshot do domínio da página.
                try {
                    if (adBlock.get() && r != null && !r.isForMainFrame()
                            && r.getUrl() != null) {
                        String hostName = r.getUrl().getHost();
                        String ph = pageHost.get();
                        if (hostName != null && !hostName.equalsIgnoreCase(ph)
                                && AdBlock.isBlocked(hostName)) {
                            return AdBlock.emptyResponse();
                        }
                    }
                } catch (Throwable ignored) {
                    // Bloqueador nunca derruba o site.
                }
                return null;
            }

            @Override
            public void onPageStarted(WebView v, String u, Bitmap fav) {
                onUrlChanged(u);
            }

            @Override
            public void doUpdateVisitedHistory(WebView v, String u,
                                               boolean reload) {
                onUrlChanged(u);
            }

            @Override
            public void onPageFinished(WebView v, String u) {
                renderFails = 0; // carregou: zera o teto de recarga
                // Restauração de rolagem só nossa: a do navegador
                // brigando com a nossa era parte dos saltos.
                try {
                    v.evaluateJavascript(
                            "try{history.scrollRestoration='manual'}catch(e){}",
                            null);
                } catch (Throwable ignored) {
                }
                if (u != null && u.equals(curUrl) && expectRestore) {
                    expectRestore = false;
                    scheduleRestore(u);
                }
            }

            @Override
            public boolean onRenderProcessGone(WebView v,
                                               RenderProcessGoneDetail d) {
                // Teto + respiro: recarregar página pesada sem limite
                // vira loop de crash. Estourou: destrói e sai; reabrir
                // o site cria navegador novo e limpo.
                long now = System.currentTimeMillis();
                if (now - renderFailAtMs > 60000) {
                    renderFails = 0;
                }
                renderFailAtMs = now;
                renderFails++;
                if (renderFails > 2) {
                    host.toast("Esse site derrubou o navegador — "
                            + "reabra para tentar de novo");
                    v.post(() -> {
                        boolean shown = root.isAttachedToWindow();
                        String url = site.url;
                        destroy(url);
                        if (shown && callback != null) {
                            callback.onExitToList();
                        }
                    });
                    return true;
                }
                expectRestore = true;
                v.postDelayed(() -> {
                    if (!destroyed && root.isAttachedToWindow()) {
                        try {
                            v.loadUrl(curUrl);
                        } catch (Throwable ignored) {
                        }
                    }
                }, 600);
                return true;
            }
        });

        // alert/confirm/prompt do site viram diálogo do app (antes
        // sumiam ou travavam a página), link em branco abre na MESMA
        // tela sem perder o caminho, título fica guardado. Diálogo do
        // sistema aqui de propósito: cancelar (toque fora/voltar)
        // precisa responder ao JavaScript, senão a página trava.
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onReceivedTitle(WebView v, String title) {
                if (title != null && !title.trim().isEmpty()) {
                    pageTitle = title.trim();
                }
            }

            private String dialogTitle() {
                return pageTitle.isEmpty()
                        ? SiteItem.hostOf(site.url) : pageTitle;
            }

            @Override
            public boolean onJsAlert(WebView v, String u, String message,
                                     final JsResult result) {
                new AlertDialog.Builder(ctx)
                        .setTitle(dialogTitle())
                        .setMessage(message == null ? "" : message)
                        .setPositiveButton("OK", (d, w) -> result.confirm())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }

            @Override
            public boolean onJsConfirm(WebView v, String u, String message,
                                       final JsResult result) {
                new AlertDialog.Builder(ctx)
                        .setTitle(dialogTitle())
                        .setMessage(message == null ? "" : message)
                        .setPositiveButton("OK", (d, w) -> result.confirm())
                        .setNegativeButton("Cancelar", (d, w) -> result.cancel())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }

            @Override
            public boolean onJsPrompt(WebView v, String u, String message,
                                      String def, final JsPromptResult result) {
                EditText e = new EditText(ctx);
                e.setText(def == null ? "" : def);
                e.setInputType(InputType.TYPE_CLASS_TEXT);
                new AlertDialog.Builder(ctx)
                        .setTitle(dialogTitle())
                        .setMessage(message == null ? "" : message)
                        .setView(e)
                        .setPositiveButton("OK",
                                (d, w) -> result.confirm(e.getText().toString()))
                        .setNegativeButton("Cancelar", (d, w) -> result.cancel())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }

            @Override
            public boolean onCreateWindow(WebView v, boolean isDialog,
                                          boolean isUserGesture,
                                          android.os.Message resultMsg) {
                WebView popup;
                try {
                    popup = new WebView(ctx);
                } catch (Throwable t) {
                    return false;
                }
                popup.setWebViewClient(new WebViewClient() {
                    @Override
                    public boolean shouldOverrideUrlLoading(
                            WebView pv, WebResourceRequest r) {
                        String target = r.getUrl() == null
                                ? "" : r.getUrl().toString();
                        if (target.startsWith("http://")
                                || target.startsWith("https://")) {
                            positions.put(curUrl, web.getScrollY());
                            saveState();
                            web.loadUrl(target);
                        }
                        pv.post(() -> {
                            try {
                                pv.destroy();
                            } catch (Throwable ignored) {
                            }
                        });
                        return true;
                    }
                });
                WebView.WebViewTransport transport =
                        (WebView.WebViewTransport) resultMsg.obj;
                transport.setWebView(popup);
                resultMsg.sendToTarget();
                return true;
            }
        });

        // Primeiro caminho: clicar e segurar numa imagem específica.
        web.setOnLongClickListener(v -> {
            WebView.HitTestResult r = web.getHitTestResult();
            if (r != null && r.getExtra() != null
                    && (r.getType() == WebView.HitTestResult.IMAGE_TYPE
                    || r.getType() == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE)) {
                final String imgUrl = ImageCollector.upgrade(r.getExtra());
                List<SitesUi.Option> options = new ArrayList<>();
                options.add(new SitesUi.Option("⬇", "Baixar esta imagem",
                        "Na melhor qualidade que o site oferece",
                        () -> {
                            if (callback != null) {
                                callback.onDownload(
                                        Arrays.asList(imgUrl), null);
                            }
                        }));
                options.add(new SitesUi.Option("⧉", "Copiar link da imagem",
                        imgUrl, () -> copyText(imgUrl, "Link da imagem copiado")));
                SitesUi.options(host.activity(), "Imagem do site", options);
                return true;
            }
            return false;
        });
    }

    private void installTouchAndScroll(final Context ctx) {
        final float[] downY = {0};
        final boolean[] moving = {false};
        final long[] flingUntil = {0};
        web.setOnTouchListener((v, e) -> {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                downY[0] = e.getY();
                moving[0] = false;
                restoreGen++; // dedo manda: restauração para
            } else if (action == MotionEvent.ACTION_MOVE) {
                if (Math.abs(e.getY() - downY[0]) > Ui.dp(ctx, 8)) {
                    moving[0] = true;
                }
            } else if (action == MotionEvent.ACTION_UP
                    || action == MotionEvent.ACTION_CANCEL) {
                if (moving[0]) {
                    flingUntil[0] = System.currentTimeMillis() + 1400;
                    lastY = web.getScrollY();
                    positions.put(curUrl, lastY);
                    saveState();
                }
                moving[0] = false;
            }
            return false;
        });
        web.setOnScrollChangeListener((v, x, y, ox, oy) -> {
            boolean gesture = moving[0]
                    || System.currentTimeMillis() < flingUntil[0];
            if (!gesture) {
                return;
            }
            // Salto seco p/ o topo vindo de fundo = reset do site,
            // não gesto dele: não apaga o ponto fundo.
            if (y == 0 && lastY > 600
                    && Math.abs(y - lastY) > Math.max(900, web.getHeight())) {
                return;
            }
            lastY = y;
            positions.put(curUrl, y);
            long now = System.currentTimeMillis();
            if (now - lastSaveMs > 800) {
                lastSaveMs = now;
                SiteStore.get(ctx).saveScroll(curUrl, y);
            }
        });
    }

    // ------------------------------------------------------------------
    // Visual
    // ------------------------------------------------------------------

    private TextView barAction(Context ctx, SitesUi.Skin skin, String label,
                               float sp, View.OnClickListener click) {
        TextView tv = SitesUi.text(ctx, skin, label, sp, skin.fontColor, false);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 12),
                Ui.dp(ctx, 12), Ui.dp(ctx, 12));
        tv.setClickable(true);
        tv.setFocusable(true);
        tv.setBackground(SitesUi.ripple(skin));
        tv.setOnClickListener(click);
        return tv;
    }

    /** Reaplica tema/fonte à barra e ao chip (site retido, tema novo). */
    private void refreshTheme() {
        Context ctx = host.activity();
        SitesUi.Skin skin = SitesUi.skin(ctx);
        bar.setBackground(Glass.drawable(ctx, skin.colors, 0f, 0.65f));
        chip.setBackground(Glass.drawable(ctx, skin.colors, 999f, 0.7f));
        Glass.elevate(chip, ctx, 8f);
        chip.setTextColor(skin.fontColor);
        for (int i = 0; i < bar.getChildCount(); i++) {
            View child = bar.getChildAt(i);
            if (child instanceof TextView) {
                TextView tv = (TextView) child;
                if (tv != readAction && tv != downloadAction) {
                    tv.setTextColor(skin.fontColor);
                }
                if (skin.typeface != null) {
                    tv.setTypeface(skin.typeface);
                }
                Ui.applyTextShadow(tv, skin.prefs.amoled());
            }
        }
        if (skin.typeface != null) {
            chip.setTypeface(skin.typeface, android.graphics.Typeface.BOLD);
        }
        Ui.applyTextShadow(chip, skin.prefs.amoled());
    }
}
