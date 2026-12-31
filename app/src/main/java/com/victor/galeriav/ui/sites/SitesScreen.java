package com.victor.galeriav.ui.sites;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.UriPermission;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.victor.galeriav.core.AppExecutors;
import com.victor.galeriav.core.Host;
import com.victor.galeriav.core.Ui;
import com.victor.galeriav.data.SiteStore;
import com.victor.galeriav.domain.CollectedImage;
import com.victor.galeriav.domain.SiteItem;
import com.victor.galeriav.download.DownloadQueue;
import com.victor.galeriav.theme.ThemeEngine;
import com.victor.galeriav.ui.windows.FloatingWindow;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tela de Sites do GaleriaV (lote 2), importada e adaptada do
 * DrawingV (sites/SitesScreen + ImageCollector + ImagePickerScreen
 * + AdBlock).
 *
 * <p>Salvar sites de qualquer tipo (redes sociais, Pinterest, Google
 * Imagens, +18, outros), abrir no navegador interno, ler as imagens
 * da tela durante a rolagem e baixar na melhor qualidade por três
 * caminhos: clicar e segurar numa imagem, pausar a leitura, ou ao
 * final com tudo o que a rolagem registrou — em lote ou com seleção
 * manual. O destino é escolhido em janela flutuante (galeria do
 * celular ou pasta SAF da memória interna/SD) e o download em si é
 * da fila {@link DownloadQueue}.</p>
 *
 * <p>Esta tela vive dentro do tópico Sites das configurações e tem
 * navegação interna própria (lista → navegador → seleção). Quem
 * hospeda deve consultar {@link #handleBack()} antes de sair das
 * configurações e repassar {@link #handleActivityResult} para o
 * retorno do seletor de pasta do sistema.</p>
 */
public final class SitesScreen {

    /** Código do seletor de pasta de destino (SAF) desta tela. */
    public static final int REQ_DOWNLOAD_FOLDER = 41;

    private enum Page {LIST, BROWSER, PICKER}

    private static SitesScreen current;

    // Download aguardando a escolha da pasta no seletor do sistema.
    private static List<String> pendingUrls;
    private static Runnable pendingAfter;
    private static Host pendingHost;

    private final Host host;
    private final FrameLayout root;
    private Page page = Page.LIST;
    private SiteItem currentSite;

    private SitesScreen(Host host) {
        this.host = host;
        this.root = new FrameLayout(host.activity());
        this.root.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** Cria a tela de Sites (lista de sites salvos). */
    public static View create(Host host) {
        SitesScreen screen = new SitesScreen(host);
        current = screen;
        screen.showList();
        return screen.root;
    }

    /**
     * Voltar do sistema: seleção volta ao navegador, navegador anda
     * no histórico do site (ou volta à lista). Na lista devolve
     * {@code false} e quem hospeda sai do tópico Sites.
     */
    public static boolean handleBack() {
        SitesScreen screen = current;
        if (screen == null || !screen.root.isAttachedToWindow()) {
            return false;
        }
        switch (screen.page) {
            case PICKER:
                if (screen.currentSite != null) {
                    screen.showBrowser(screen.currentSite);
                } else {
                    screen.showList();
                }
                return true;
            case BROWSER:
                if (screen.currentSite != null
                        && BrowserScreen.handleBack(screen.currentSite.url)) {
                    return true;
                }
                screen.showList();
                return true;
            case LIST:
            default:
                return false;
        }
    }

    /**
     * Retorno do seletor de pasta do sistema (SAF). Quem hospeda
     * (MainActivity) deve repassar o resultado para cá; devolve
     * {@code true} se o código era desta tela.
     */
    public static boolean handleActivityResult(int requestCode, int resultCode,
                                               Intent data) {
        if (requestCode != REQ_DOWNLOAD_FOLDER) {
            return false;
        }
        List<String> urls = pendingUrls;
        Runnable after = pendingAfter;
        Host host = pendingHost;
        pendingUrls = null;
        pendingAfter = null;
        pendingHost = null;
        if (host == null || urls == null) {
            return true;
        }
        if (resultCode != Activity.RESULT_OK || data == null
                || data.getData() == null) {
            host.toast("Download cancelado: nenhuma pasta escolhida");
            return true;
        }
        Uri treeUri = data.getData();
        try {
            host.activity().getContentResolver().takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (Exception ignored) {
            // Sem permissão persistente a pasta vale para este download;
            // a fila recebe o Uri do mesmo jeito.
        }
        String label = folderLabel(treeUri);
        SiteStore.get(host.activity()).saveDownloadFolder(treeUri, label);
        enqueueDownload(host, urls, treeUri, label, label, after);
        return true;
    }

    // ------------------------------------------------------------------
    // Navegação interna
    // ------------------------------------------------------------------

    private void swap(View view) {
        root.removeAllViews();
        root.addView(view, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        view.setAlpha(0f);
        view.animate().alpha(1f).setDuration(180).start();
    }

    private void showList() {
        page = Page.LIST;
        swap(buildList());
    }

    private void showBrowser(SiteItem site) {
        currentSite = site;
        View browser = BrowserScreen.open(host, site, browserCallback());
        if (browser == null) {
            // WebView quebrada/indisponível: reserva com saída, nunca crash.
            page = Page.LIST;
            swap(browserFallback(site));
            return;
        }
        page = Page.BROWSER;
        swap(browser);
    }

    private void showPicker(List<CollectedImage> images,
                            final Runnable afterDownload) {
        page = Page.PICKER;
        swap(ImagePickerScreen.create(host, images, urls ->
                chooseFolder(urls, () -> {
                    if (afterDownload != null) {
                        afterDownload.run();
                    }
                    if (currentSite != null) {
                        showBrowser(currentSite);
                    } else {
                        showList();
                    }
                })));
    }

    private BrowserScreen.Callback browserCallback() {
        return new BrowserScreen.Callback() {
            @Override
            public void onExitToList() {
                showList();
            }

            @Override
            public void onPickImages(List<CollectedImage> images,
                                     Runnable afterDownload) {
                showPicker(images, afterDownload);
            }

            @Override
            public void onDownload(List<String> urls, Runnable afterDownload) {
                chooseFolder(urls, afterDownload);
            }
        };
    }

    private View browserFallback(final SiteItem site) {
        Context ctx = host.activity();
        SitesUi.Skin skin = SitesUi.skin(ctx);
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Ui.dp(ctx, 24);
        col.setPadding(pad, Ui.dp(ctx, 40), pad, pad);
        TextView title = SitesUi.text(ctx, skin,
                "Não consegui abrir o navegador aqui", 22, skin.fontColor, true);
        title.setGravity(Gravity.CENTER);
        col.addView(title);
        TextView sub = SitesUi.text(ctx, skin, site.url, 14, skin.muted, false);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, Ui.dp(ctx, 8), 0, Ui.dp(ctx, 16));
        col.addView(sub);
        col.addView(SitesUi.action(ctx, skin, "Abrir no navegador do aparelho",
                skin.colors.accent, true, v -> {
                    try {
                        ctx.startActivity(new Intent(Intent.ACTION_VIEW,
                                Uri.parse(site.url)));
                    } catch (Exception e) {
                        host.toast("Sem navegador no aparelho");
                    }
                }));
        col.addView(SitesUi.action(ctx, skin, "Sites salvos",
                skin.fontColor, false, v -> showList()));
        return col;
    }

    // ------------------------------------------------------------------
    // Lista de sites salvos
    // ------------------------------------------------------------------

    private View buildList() {
        final Context ctx = host.activity();
        final SitesUi.Skin skin = SitesUi.skin(ctx);
        SiteStore store = SiteStore.get(ctx);
        List<SiteItem> sites = store.sites();

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(ctx, 18);
        // Rodapé livre para o botão único de três traços.
        col.setPadding(pad, Ui.dp(ctx, 20), pad, Ui.dp(ctx, 96));

        col.addView(SitesUi.text(ctx, skin, "Sites", 28, skin.fontColor, true));
        TextView subtitle = SitesUi.text(ctx, skin,
                "Seus sites dentro da galeria, com leitura e download de imagens",
                14, skin.muted, false);
        subtitle.setPadding(0, Ui.dp(ctx, 2), 0, Ui.dp(ctx, 14));
        col.addView(subtitle);

        LinearLayout addCard = SitesUi.card(ctx, skin);
        addCard.addView(SitesUi.row(ctx, skin, "＋", "Salvar site",
                "Rede social, Pinterest, Google Imagens, +18, qualquer um",
                true, v -> siteForm(null)));
        col.addView(addCard);

        if (sites.isEmpty()) {
            LinearLayout empty = SitesUi.card(ctx, skin);
            LinearLayout.LayoutParams emptyLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            emptyLp.topMargin = Ui.dp(ctx, 14);
            TextView msg = SitesUi.text(ctx, skin,
                    "Nenhum site salvo ainda. Salve um endereço e ele abre "
                            + "aqui dentro, sem sair do aplicativo — dá para "
                            + "ler as imagens da tela ao rolar e baixar na "
                            + "melhor qualidade.",
                    14.5f, ThemeEngine.withAlpha(skin.fontColor, 0.85f), false);
            msg.setLineSpacing(0f, 1.3f);
            msg.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 12),
                    Ui.dp(ctx, 14), Ui.dp(ctx, 12));
            empty.addView(msg);
            col.addView(empty, emptyLp);
        } else {
            TextView label = SitesUi.text(ctx, skin, "SITES SALVOS", 12,
                    skin.muted, true);
            label.setLetterSpacing(0.14f);
            label.setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 18), 0, Ui.dp(ctx, 8));
            col.addView(label);

            LinearLayout card = SitesUi.card(ctx, skin);
            for (int i = 0; i < sites.size(); i++) {
                final SiteItem site = sites.get(i);
                if (i > 0) {
                    card.addView(SitesUi.divider(ctx, skin));
                }
                card.addView(siteRow(ctx, skin, site));
            }
            col.addView(card);

            TextView hint = SitesUi.text(ctx, skin,
                    "Toque para abrir · segure para renomear, editar, mover ou excluir",
                    12.5f, ThemeEngine.withAlpha(skin.fontColor, 0.5f), false);
            hint.setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 10), 0, 0);
            col.addView(hint);
        }

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(col, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private View siteRow(final Context ctx, SitesUi.Skin skin,
                         final SiteItem site) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Ui.dp(ctx, 62));
        row.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 8),
                Ui.dp(ctx, 14), Ui.dp(ctx, 8));
        row.setBackground(SitesUi.ripple(skin));
        row.setClickable(true);
        row.setFocusable(true);
        row.setContentDescription(site.label() + ", " + site.host());
        row.setOnClickListener(v -> showBrowser(site));
        row.setOnLongClickListener(v -> {
            siteOptions(site);
            return true;
        });

        // Ícone do site (favicon) em círculo de destaque, sem borda dura.
        FrameLayout badge = new FrameLayout(ctx);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setShape(GradientDrawable.OVAL);
        badgeBg.setColor(ThemeEngine.withAlpha(skin.colors.accent, 0.16f));
        badgeBg.setStroke(Ui.dp(ctx, 1),
                ThemeEngine.withAlpha(skin.colors.accent, 0.40f));
        badge.setBackground(badgeBg);
        TextView glyph = SitesUi.text(ctx, skin, "◍", 19, skin.colors.accent, true);
        glyph.setGravity(Gravity.CENTER);
        badge.addView(glyph, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        ImageView favicon = new ImageView(ctx);
        favicon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        FrameLayout.LayoutParams favLp = new FrameLayout.LayoutParams(
                Ui.dp(ctx, 26), Ui.dp(ctx, 26), Gravity.CENTER);
        badge.addView(favicon, favLp);
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                Ui.dp(ctx, 44), Ui.dp(ctx, 44));
        badgeLp.rightMargin = Ui.dp(ctx, 12);
        row.addView(badge, badgeLp);
        if (!site.host().isEmpty()) {
            loadFavicon(ctx, site.host(), favicon, glyph);
        }

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView name = SitesUi.text(ctx, skin, site.label(), 16,
                skin.fontColor, false);
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(name);
        TextView sub = SitesUi.text(ctx, skin,
                site.host() + (site.adBlock ? "" : " · anúncios liberados"),
                13, skin.muted, false);
        sub.setMaxLines(1);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(sub);
        row.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView chevron = SitesUi.text(ctx, skin, "›", 20, skin.muted, false);
        chevron.setPadding(Ui.dp(ctx, 8), 0, 0, 0);
        row.addView(chevron);
        return row;
    }

    /** Opções de um site salvo (segurar na lista). */
    private void siteOptions(final SiteItem site) {
        final Context ctx = host.activity();
        final SiteStore store = SiteStore.get(ctx);
        List<SitesUi.Option> options = new ArrayList<>();
        options.add(new SitesUi.Option("◍", "Abrir site", site.url,
                () -> showBrowser(site)));
        options.add(new SitesUi.Option("✎", "Renomear / editar endereço", null,
                () -> siteForm(site)));
        options.add(new SitesUi.Option("⧉", "Copiar link", null, () -> {
            ClipboardManager cm = (ClipboardManager)
                    ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("link", site.url));
            }
            host.toast("Link copiado");
        }));
        options.add(new SitesUi.Option("↑", "Mover para cima", null, () -> {
            store.moveSite(site.url, -1);
            showList();
        }));
        options.add(new SitesUi.Option("↓", "Mover para baixo", null, () -> {
            store.moveSite(site.url, 1);
            showList();
        }));
        options.add(new SitesUi.Option("🛡",
                site.adBlock
                        ? "Anúncios bloqueados: sim"
                        : "Anúncios bloqueados: não",
                "Toque para " + (site.adBlock ? "desligar" : "ligar")
                        + " neste site",
                () -> {
                    store.updateSite(site.withAdBlock(!site.adBlock));
                    showList();
                }));
        options.add(new SitesUi.Option("✕", "Excluir site", null, () ->
                FloatingWindow.confirm(host.activity(), "Excluir site",
                        "Excluir “" + site.label() + "” dos sites salvos? "
                                + "O login e a página onde você estava neste "
                                + "site também saem do navegador interno.",
                        "Excluir", () -> {
                            BrowserScreen.destroy(site.url);
                            store.removeSite(site.url);
                            host.toast("Site excluído");
                            showList();
                        })));
        SitesUi.options(host.activity(), site.label(), options);
    }

    /** Janela de salvar site novo ou editar um existente. */
    private void siteForm(final SiteItem editing) {
        final Context ctx = host.activity();
        SitesUi.Skin skin = SitesUi.skin(ctx);
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);

        final EditText nameField = SitesUi.field(ctx, skin,
                "Nome (opcional)", editing == null ? "" : editing.name,
                InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        col.addView(nameField, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        final EditText urlField = SitesUi.field(ctx, skin,
                "Endereço do site (ex.: pinterest.com)",
                editing == null ? "" : editing.url,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
                        | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        LinearLayout.LayoutParams urlLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        urlLp.topMargin = Ui.dp(ctx, 10);
        col.addView(urlField, urlLp);

        // Ações próprias: endereço inválido avisa sem fechar a janela,
        // para ele corrigir sem redigitar.
        LinearLayout actions = new LinearLayout(ctx);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END);
        LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        actionsLp.topMargin = Ui.dp(ctx, 10);
        actions.setLayoutParams(actionsLp);
        actions.addView(SitesUi.action(ctx, skin, "Cancelar",
                ThemeEngine.withAlpha(skin.fontColor, 0.75f), false,
                v -> FloatingWindow.dismissTop(host.activity())));
        actions.addView(SitesUi.action(ctx, skin,
                editing == null ? "Salvar" : "Salvar alterações",
                skin.colors.accent, true, v -> {
                    String name = nameField.getText().toString().trim();
                    String raw = urlField.getText().toString();
                    SiteStore store = SiteStore.get(ctx);
                    if (editing == null) {
                        SiteItem saved = store.addSite(raw, name);
                        if (saved == null) {
                            host.toast(SiteStore.cleanUrl(raw).isEmpty()
                                    ? "Endereço inválido"
                                    : "Limite de " + SiteStore.MAX_SITES
                                            + " sites salvos");
                            return;
                        }
                        host.toast("Site salvo");
                    } else {
                        SiteItem changed = store.changeUrl(
                                editing.url, raw, name);
                        if (changed == null) {
                            host.toast("Endereço inválido");
                            return;
                        }
                        if (!changed.url.equals(editing.url)) {
                            // Endereço novo: o navegador do antigo morre.
                            BrowserScreen.destroy(editing.url);
                            BrowserScreen.destroy(changed.url);
                        }
                        host.toast("Site atualizado");
                    }
                    FloatingWindow.dismissTop(host.activity());
                    showList();
                }));
        col.addView(actions);
        FloatingWindow.show(host.activity(),
                editing == null ? "Salvar site" : "Editar site", col);
    }

    // ------------------------------------------------------------------
    // Destino + download
    // ------------------------------------------------------------------

    /**
     * Janela flutuante de destino, estilo DrawingV: última pasta
     * usada, galeria do celular, pastas do aparelho já autorizadas e
     * o seletor do sistema (memória interna/SD) via SAF.
     */
    private void chooseFolder(final List<String> urls,
                              final Runnable afterDownload) {
        if (urls == null || urls.isEmpty()) {
            host.toast("Nenhuma imagem para baixar");
            return;
        }
        final Context ctx = host.activity();
        final SiteStore store = SiteStore.get(ctx);
        List<SitesUi.Option> options = new ArrayList<>();

        Uri lastTree = store.downloadTreeUri();
        String lastLabel = store.downloadFolderLabel();
        if (lastTree != null && !lastLabel.isEmpty()) {
            options.add(new SitesUi.Option("▣", lastLabel,
                    "Última pasta usada",
                    () -> enqueueDownload(host, urls, lastTree, lastLabel,
                            lastLabel, afterDownload)));
        }
        options.add(new SitesUi.Option("▦", "Galeria do celular",
                "Pictures/GaleriaV",
                // Rótulo "GaleriaV" + treeUri nulo = Pictures/GaleriaV
                // na fila (outro rótulo viraria subpasta dela).
                () -> enqueueDownload(host, urls, null, "GaleriaV",
                        "Pictures/GaleriaV", afterDownload)));

        // Pastas SAF já autorizadas (interna/SD), sem repetir a última.
        try {
            Set<String> seen = new HashSet<>();
            if (lastTree != null) {
                seen.add(lastTree.toString());
            }
            for (UriPermission perm
                    : ctx.getContentResolver().getPersistedUriPermissions()) {
                Uri tree = perm.getUri();
                if (tree == null || !perm.isWritePermission()
                        || !seen.add(tree.toString())) {
                    continue;
                }
                final Uri chosen = tree;
                final String label = folderLabel(tree);
                options.add(new SitesUi.Option("▣", label,
                        "Pasta do aparelho já autorizada",
                        () -> {
                            store.saveDownloadFolder(chosen, label);
                            enqueueDownload(host, urls, chosen, label, label,
                                    afterDownload);
                        }));
            }
        } catch (Throwable ignored) {
        }

        options.add(new SitesUi.Option("＋", "Escolher pasta do aparelho…",
                "Memória interna ou cartão SD, no seletor do sistema",
                () -> pickFolderTree(urls, afterDownload)));

        SitesUi.options(host.activity(),
                "Baixar " + urls.size() + " imagem(ns) · melhor qualidade",
                options);
    }

    private void pickFolderTree(List<String> urls, Runnable afterDownload) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        pendingUrls = new ArrayList<>(urls);
        pendingAfter = afterDownload;
        pendingHost = host;
        try {
            host.activity().startActivityForResult(intent, REQ_DOWNLOAD_FOLDER);
        } catch (Exception e) {
            pendingUrls = null;
            pendingAfter = null;
            pendingHost = null;
            host.toast("Nenhum seletor de pasta no aparelho");
        }
    }

    /** Nome amigável de uma árvore SAF ("primary:Pictures/Foo"). */
    static String folderLabel(Uri treeUri) {
        try {
            String docId = DocumentsContract.getTreeDocumentId(treeUri);
            if (docId != null && !docId.isEmpty()) {
                int colon = docId.indexOf(':');
                String volume = colon > 0 ? docId.substring(0, colon) : "";
                String path = colon >= 0 ? docId.substring(colon + 1) : docId;
                if ("primary".equals(volume)) {
                    return path.isEmpty()
                            ? "Memória interna" : "Memória interna/" + path;
                }
                return path.isEmpty()
                        ? "Cartão SD" : "Cartão SD/" + path;
            }
        } catch (Exception ignored) {
        }
        String last = treeUri.getLastPathSegment();
        return last == null || last.isEmpty() ? "Pasta escolhida" : last;
    }

    /**
     * Enfileira na fila de downloads do lote 2 e mostra o progresso
     * em janela flutuante. {@code treeUri} nulo = galeria do celular
     * (Pictures/GaleriaV), conforme o contrato da fila.
     */
    private static void enqueueDownload(final Host host, List<String> urls,
                                        Uri treeUri, String folderLabel,
                                        final String displayLabel,
                                        Runnable afterDownload) {
        LinkedHashSet<String> uniq = new LinkedHashSet<>();
        for (String u : urls) {
            if (u != null && (u.startsWith("http://")
                    || u.startsWith("https://"))) {
                uniq.add(u);
            }
        }
        List<String> list = new ArrayList<>(uniq);
        if (list.size() > ImageCollector.MAX_READ_TOTAL) {
            list = new ArrayList<>(
                    list.subList(0, ImageCollector.MAX_READ_TOTAL));
        }
        if (list.isEmpty()) {
            host.toast("Nenhuma imagem para baixar");
            return;
        }
        final Context ctx = host.activity();
        SitesUi.Skin skin = SitesUi.skin(ctx);
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        final TextView progress = SitesUi.text(ctx, skin,
                "Preparando " + list.size() + " imagem(ns) para "
                        + displayLabel + "…",
                15, ThemeEngine.withAlpha(skin.fontColor, 0.9f), false);
        progress.setLineSpacing(0f, 1.3f);
        col.addView(progress);
        LinearLayout actions = new LinearLayout(ctx);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END);
        actions.addView(SitesUi.action(ctx, skin, "Entendi",
                skin.colors.accent, true,
                v -> FloatingWindow.dismissTop(host.activity())));
        col.addView(actions);
        FloatingWindow.show(host.activity(), "Baixando imagens", col);

        DownloadQueue queue = DownloadQueue.get(ctx);
        if (queue.isBusy()) {
            host.toast("Já há download em andamento — este entrou na fila");
        }
        final int total = list.size();
        queue.enqueue(list, treeUri, folderLabel, new DownloadQueue.Listener() {
            @Override
            public void onProgress(final int done, final int totalCount,
                                   final String current) {
                AppExecutors.post(() -> progress.setText(
                        "Baixando " + done + " de " + totalCount
                                + " para " + displayLabel + "…"));
            }

            @Override
            public void onFinish(final int ok, final int failed,
                                 final int skipped) {
                AppExecutors.post(() -> {
                    StringBuilder msg = new StringBuilder();
                    msg.append(ok).append(" imagem(ns) baixada(s) para ")
                            .append(displayLabel).append('.');
                    if (skipped > 0) {
                        msg.append(' ').append(skipped)
                                .append(" já existia(m) e foi(ram) pulada(s).");
                    }
                    if (failed > 0) {
                        msg.append(' ').append(failed)
                                .append(" falhou(ram) — o site pode ter "
                                        + "bloqueado ou o endereço expirou.");
                    }
                    progress.setText(msg.toString());
                    host.toast(ok + " de " + total + " imagem(ns) baixada(s)");
                });
            }
        });
        if (afterDownload != null) {
            afterDownload.run();
        }
    }

    // ------------------------------------------------------------------
    // Favicon (cache em disco + memória, tetos do DrawingV)
    // ------------------------------------------------------------------

    private static final long MAX_FAVICON_BYTES = 256L * 1024;
    private static final Set<String> FAV_IN_FLIGHT =
            Collections.synchronizedSet(new HashSet<String>());
    private static final Map<String, Bitmap> FAV_MEM = Collections.synchronizedMap(
            new LinkedHashMap<String, Bitmap>(32, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Bitmap> e) {
                    return size() > 80;
                }
            });

    /**
     * Favicon com timeout curto, teto de bytes e marca de falha
     * (7 dias) para não tentar baixar de novo a cada abertura quando
     * o site não tem favicon legível. Fora da thread principal.
     */
    private static void loadFavicon(final Context ctx, final String hostName,
                                    final ImageView iv, final View glyph) {
        iv.setTag(hostName);
        Bitmap mem = FAV_MEM.get(hostName);
        if (mem != null) {
            iv.setImageBitmap(mem);
            glyph.setVisibility(View.GONE);
            return;
        }
        AppExecutors.io().execute(() -> {
            Bitmap bmp = null;
            try {
                File dir = new File(ctx.getFilesDir(), "favicons");
                if (!dir.exists()) {
                    dir.mkdirs();
                }
                String safe = hostName.replaceAll("[^A-Za-z0-9.-]", "_");
                File fav = new File(dir, safe + ".img");
                File miss = new File(dir, safe + ".miss");
                if (fav.exists() && fav.length() > 0
                        && fav.length() <= MAX_FAVICON_BYTES) {
                    bmp = decodeSampled(fav, 96);
                }
                if (bmp == null) {
                    if (fav.exists()) {
                        fav.delete(); // ilegível ou acima do teto
                    }
                    boolean recentMiss = miss.exists()
                            && System.currentTimeMillis() - miss.lastModified()
                            < 7L * 24 * 3600 * 1000;
                    if (!recentMiss && FAV_IN_FLIGHT.add(hostName)) {
                        try {
                            for (String path : new String[]{"/favicon.ico",
                                    "/favicon.png", "/apple-touch-icon.png"}) {
                                bmp = fetchFavicon(hostName, path, fav);
                                if (bmp != null) {
                                    break;
                                }
                            }
                            if (bmp != null) {
                                miss.delete();
                            } else {
                                try {
                                    miss.createNewFile();
                                    miss.setLastModified(
                                            System.currentTimeMillis());
                                } catch (Exception ignored) {
                                }
                            }
                        } finally {
                            FAV_IN_FLIGHT.remove(hostName);
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
            if (bmp != null) {
                FAV_MEM.put(hostName, bmp);
                final Bitmap done = bmp;
                AppExecutors.post(() -> {
                    if (hostName.equals(iv.getTag())) {
                        iv.setImageBitmap(done);
                        glyph.setVisibility(View.GONE);
                    }
                });
            }
        });
    }

    private static Bitmap fetchFavicon(String hostName, String path, File fav) {
        File tmp = new File(fav.getParentFile(),
                fav.getName() + "." + System.nanoTime() + ".tmp");
        HttpURLConnection cn = null;
        try {
            cn = (HttpURLConnection) new URL("https://" + hostName + path)
                    .openConnection();
            cn.setConnectTimeout(5000);
            cn.setReadTimeout(5000);
            cn.setInstanceFollowRedirects(true);
            cn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 "
                            + "Chrome/120 Mobile Safari/537.36");
            int code = cn.getResponseCode();
            if (code < 200 || code >= 300) {
                return null;
            }
            if (cn.getContentLengthLong() > MAX_FAVICON_BYTES) {
                return null;
            }
            long total = 0;
            boolean tooBig = false;
            try (InputStream in = cn.getInputStream();
                 FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > MAX_FAVICON_BYTES) {
                        tooBig = true;
                        break;
                    }
                    out.write(buf, 0, n);
                }
            }
            if (tooBig || tmp.length() == 0) {
                tmp.delete();
                return null;
            }
            Bitmap bmp = decodeSampled(tmp, 96);
            if (bmp == null) {
                tmp.delete();
                return null; // .ico não decodifica: tenta o próximo
            }
            if (!tmp.renameTo(fav)) {
                tmp.delete();
            }
            return bmp;
        } catch (Exception e) {
            tmp.delete();
            return null;
        } finally {
            if (cn != null) {
                cn.disconnect();
            }
        }
    }

    private static Bitmap decodeSampled(File file, int maxPx) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }
            int sample = 1;
            while (bounds.outWidth / sample > maxPx
                    || bounds.outHeight / sample > maxPx) {
                sample *= 2;
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            return BitmapFactory.decodeFile(file.getAbsolutePath(), o);
        } catch (Throwable t) {
            return null;
        }
    }
}
