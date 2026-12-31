package com.victor.galeriav.ui.home;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import com.victor.galeriav.core.Host;
import com.victor.galeriav.core.Ui;
import com.victor.galeriav.data.FontStore;
import com.victor.galeriav.data.MediaRepository;
import com.victor.galeriav.data.Prefs;
import com.victor.galeriav.domain.DisplayStyle;
import com.victor.galeriav.domain.FolderItem;
import com.victor.galeriav.domain.ThumbShape;
import com.victor.galeriav.media.PanoramaLoader;
import com.victor.galeriav.media.ThumbLoader;
import com.victor.galeriav.theme.Glass;
import com.victor.galeriav.theme.ThemeEngine;
import com.victor.galeriav.ui.windows.FloatingWindow;

import java.util.ArrayList;
import java.util.List;

/**
 * Tela inicial: pastas do aparelho em todos os estilos de exibição.
 * Miniaturas justas (espaçamento de no máximo 2dp), toque abre a pasta,
 * toque longo mostra informações em janela flutuante. Sem botões: o único
 * botão do app fica no MainActivity.
 */
public final class HomeScreen {

    private HomeScreen() {
    }

    /** Estado da tela (lista atual + peças para remoção/paginação). */
    private static final class State {
        Host host;
        Context ctx;
        Prefs prefs;
        ThemeEngine.Colors colors;
        Typeface font;
        FrameLayout root;
        List<FolderItem> folders = new ArrayList<>();
        // Masonry/panorama: renderização incremental em lotes ao rolar.
        LinearLayout[] columns;
        int[] columnHeights;
        int nextIndex;
        int columnWidth;
        DisplayStyle style;
        // Escopo de cancelamento das miniaturas desta tela.
        int scope;
    }

    /** Teto de células vivas por coluna do masonry (ver pruneMasonry). */
    private static final int MAX_CELLS_PER_COLUMN = 48;

    /** Peças reutilizáveis de uma célula reciclada. */
    private static final class Holder {
        ImageView image;
        TextView name;
        TextView detail;
    }

    public static View create(Host host) {
        State s = new State();
        s.host = host;
        s.ctx = host.activity();
        s.prefs = Prefs.get(s.ctx);
        s.colors = ThemeEngine.colors(s.prefs);
        s.font = FontStore.cachedTypeface(s.prefs.fontName());
        if (s.font == null) FontStore.preload(s.ctx, s.prefs.fontName());
        s.scope = ThumbLoader.newScope();
        s.root = new FrameLayout(s.ctx);
        // Ao sair da tela, cancela decodificações pendentes dela (a tela
        // seguinte tem escopo próprio e não é afetada).
        final int scope = s.scope;
        s.root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                ThumbLoader.cancelScope(scope);
            }
        });
        load(s);
        return s.root;
    }

    // ------------------------------------------------------------------
    // Carga e estados (carregando / sem permissão / vazio)
    // ------------------------------------------------------------------

    private static void load(State s) {
        if (!MediaRepository.hasPermission(s.ctx)) {
            showPermissionState(s);
            return;
        }
        showCentered(s, "Carregando pastas…", null);
        MediaRepository.loadFolders(s.ctx, folders -> {
            if (folders == null || folders.isEmpty()) {
                showCentered(s, "Nenhuma pasta com fotos ou vídeos foi encontrada.",
                        "Toque para tentar de novo.");
                s.root.setOnClickListener(v -> load(s));
                return;
            }
            s.folders = new ArrayList<>(folders);
            s.style = s.prefs.folderStyle();
            build(s);
        });
    }

    private static void showPermissionState(State s) {
        showCentered(s, "Permissão necessária",
                "O GaleriaV precisa acessar suas fotos e vídeos "
                        + "(memória interna e cartão SD) para mostrar as pastas.\n\n"
                        + "Toque na tela para permitir.");
        s.root.setOnClickListener(v -> {
            if (MediaRepository.hasPermission(s.ctx)) {
                load(s);
                return;
            }
            Activity activity = s.host.activity();
            FloatingWindow.confirm(activity, "Acesso às mídias",
                    "Permitir que o GaleriaV acesse fotos e vídeos do aparelho?",
                    "Permitir", () -> {
                        activity.requestPermissions(MediaRepository.permissions(), 7001);
                        s.host.toast("Depois de permitir, toque na tela para carregar.");
                    });
        });
    }

    /** Texto centralizado sobre o fundo do tema (carregando/vazio/permissão). */
    private static void showCentered(State s, String title, String body) {
        s.root.removeAllViews();
        s.root.setOnClickListener(null);
        LinearLayout box = new LinearLayout(s.ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        int pad = Ui.dp(s.ctx, 36f);
        box.setPadding(pad, pad, pad, pad);

        TextView titleView = text(s, title, 19f, s.prefs.fontColor(), true);
        titleView.setGravity(Gravity.CENTER);
        Ui.applyTextShadow(titleView, s.prefs.amoled());
        box.addView(titleView);

        if (body != null) {
            TextView bodyView = text(s, body, 15f,
                    ThemeEngine.withAlpha(s.prefs.fontColor(), 0.82f), false);
            bodyView.setGravity(Gravity.CENTER);
            bodyView.setLineSpacing(0f, 1.3f);
            Ui.applyTextShadow(bodyView, s.prefs.amoled());
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bp.topMargin = Ui.dp(s.ctx, 12f);
            box.addView(bodyView, bp);
        }
        s.root.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    // ------------------------------------------------------------------
    // Construção por estilo
    // ------------------------------------------------------------------

    private static void build(State s) {
        s.root.removeAllViews();
        s.root.setOnClickListener(null);
        switch (s.style) {
            case GRID_2:
                s.root.addView(grid(s, 2), full());
                break;
            case GRID_3:
                s.root.addView(grid(s, 3), full());
                break;
            case GRID_4:
                s.root.addView(grid(s, 4), full());
                break;
            case LIST:
                s.root.addView(list(s), full());
                break;
            case FEED:
                s.root.addView(list(s), full());
                break;
            case PANORAMA_H:
                s.root.addView(list(s), full()); // banners largos (ver adapter)
                break;
            case PANORAMA:
            case PINTEREST:
            default:
                s.root.addView(masonry(s), full());
                break;
        }
    }

    private static FrameLayout.LayoutParams full() {
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    /** Respiro inferior para o botão único do MainActivity não cobrir itens. */
    private static int bottomPad(State s) {
        return Ui.dp(s.ctx, 88f);
    }

    private static GridView grid(State s, int cols) {
        GridView grid = new GridView(s.ctx);
        grid.setNumColumns(cols);
        grid.setHorizontalSpacing(Ui.dp(s.ctx, 2f));
        grid.setVerticalSpacing(Ui.dp(s.ctx, 2f));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setPadding(0, 0, 0, bottomPad(s));
        grid.setClipToPadding(false);
        grid.setVerticalScrollBarEnabled(false);
        grid.setAdapter(new FolderAdapter(s));
        grid.setOnItemClickListener((parent, view, pos, id) -> s.host.openFolder(s.folders.get(pos)));
        grid.setOnItemLongClickListener((parent, view, pos, id) -> {
            showFolderInfo(s, s.folders.get(pos));
            return true;
        });
        return grid;
    }

    private static ListView list(State s) {
        ListView list = new ListView(s.ctx);
        list.setDivider(new ColorDrawable(Color.TRANSPARENT));
        list.setDividerHeight(Ui.dp(s.ctx, 2f));
        list.setPadding(0, 0, 0, bottomPad(s));
        list.setClipToPadding(false);
        list.setVerticalScrollBarEnabled(false);
        list.setAdapter(new FolderAdapter(s));
        list.setOnItemClickListener((parent, view, pos, id) -> s.host.openFolder(s.folders.get(pos)));
        list.setOnItemLongClickListener((parent, view, pos, id) -> {
            showFolderInfo(s, s.folders.get(pos));
            return true;
        });
        return list;
    }

    /**
     * Masonry (Pinterest) e panorama: duas colunas com alturas variadas,
     * renderizadas em lotes conforme a rolagem (paginação incremental).
     */
    private static ScrollView masonry(State s) {
        ScrollView scroll = new ScrollView(s.ctx);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);

        LinearLayout row = new LinearLayout(s.ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, 0, 0, bottomPad(s));
        row.setClipToPadding(false);
        s.columns = new LinearLayout[2];
        s.columnHeights = new int[2];
        for (int i = 0; i < 2; i++) {
            s.columns[i] = new LinearLayout(s.ctx);
            s.columns[i].setOrientation(LinearLayout.VERTICAL);
            // Espaçador no topo: absorve a altura das células podadas
            // (pruneMasonry) para a rolagem não pular.
            View spacer = new View(s.ctx);
            s.columns[i].addView(spacer, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0));
            row.addView(s.columns[i], new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        scroll.addView(row, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int screenW = s.ctx.getResources().getDisplayMetrics().widthPixels;
        s.columnWidth = screenW / 2;
        s.nextIndex = 0;
        addMasonryBatch(s, 10);
        // Se o primeiro lote não enche a tela, completa até encher.
        int screenH = s.ctx.getResources().getDisplayMetrics().heightPixels;
        while (s.nextIndex < s.folders.size()
                && Math.min(s.columnHeights[0], s.columnHeights[1]) < screenH) {
            addMasonryBatch(s, 6);
        }
        scroll.setOnScrollChangeListener((v, x, y, oldX, oldY) -> {
            View child = scroll.getChildAt(0);
            if (child != null && y + scroll.getHeight() >= child.getHeight() - scroll.getHeight()) {
                addMasonryBatch(s, 12);
            }
        });
        return scroll;
    }

    private static void addMasonryBatch(State s, int batch) {
        int end = Math.min(s.folders.size(), s.nextIndex + batch);
        for (int i = s.nextIndex; i < end; i++) {
            FolderItem folder = s.folders.get(i);
            int h = masonryHeight(s, folder, i);
            float radius = s.style == DisplayStyle.PANORAMA
                    ? 20f : shapeRadiusDp(s, s.columnWidth, h);
            View cell = folderCell(s, folder, s.columnWidth, h, radius, true);
            cell.setOnClickListener(v -> s.host.openFolder(folder));
            cell.setOnLongClickListener(v -> {
                showFolderInfo(s, folder);
                return true;
            });
            int col = s.columnHeights[0] <= s.columnHeights[1] ? 0 : 1;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, h);
            int gap = Ui.dp(s.ctx, 1f); // 1dp de cada lado = 2dp entre células
            lp.setMargins(gap, 0, gap, Ui.dp(s.ctx, 2f));
            s.columns[col].addView(cell, lp);
            s.columnHeights[col] += h + Ui.dp(s.ctx, 2f);
        }
        s.nextIndex = end;
        pruneMasonry(s);
    }

    /**
     * Teto de células vivas: passado o limite por coluna, as células mais
     * antigas (topo) são removidas e a altura delas vai para o espaçador,
     * então o total e a posição de rolagem não mudam. Voltar rolando até
     * o topo mostra a área do espaçador vazia — troca aceita para a lista
     * não crescer sem fim em pastas com milhares de itens; o teto é alto
     * o bastante para o uso normal nem perceber.
     */
    private static void pruneMasonry(State s) {
        if (s.columns == null) {
            return;
        }
        for (LinearLayout column : s.columns) {
            int excess = (column.getChildCount() - 1) - MAX_CELLS_PER_COLUMN;
            if (excess <= 0) {
                continue;
            }
            int removedHeight = 0;
            for (int i = 0; i < excess; i++) {
                View cell = column.getChildAt(1); // 0 é o espaçador
                if (cell == null) {
                    break;
                }
                ViewGroup.LayoutParams lp = cell.getLayoutParams();
                if (lp != null) {
                    removedHeight += Math.max(0, lp.height);
                    if (lp instanceof ViewGroup.MarginLayoutParams) {
                        ViewGroup.MarginLayoutParams mlp =
                                (ViewGroup.MarginLayoutParams) lp;
                        removedHeight += mlp.topMargin + mlp.bottomMargin;
                    }
                }
                releaseCell(cell);
                column.removeView(cell);
            }
            View spacer = column.getChildAt(0);
            if (spacer != null && removedHeight > 0) {
                ViewGroup.LayoutParams lp = spacer.getLayoutParams();
                lp.height = Math.max(0, lp.height) + removedHeight;
                spacer.setLayoutParams(lp);
            }
        }
    }

    /** Desvincula miniaturas de uma célula removida (cancela o pedido). */
    private static void releaseCell(View view) {
        if (view instanceof ImageView) {
            ThumbLoader.cancel((ImageView) view);
            ((ImageView) view).setImageDrawable(null);
        } else if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                releaseCell(group.getChildAt(i));
            }
        }
    }

    /** Raio (dp) do fundo da célula casando com o recorte do formato. */
    private static float shapeRadiusDp(State s, int w, int h) {
        ThumbShape shape = s.prefs.thumbShape();
        float fraction = shape == ThumbShape.PINTEREST ? 0.09f
                : shape == ThumbShape.FEED ? 0.045f : 0f;
        if (fraction == 0f) {
            return 0f;
        }
        float density = s.ctx.getResources().getDisplayMetrics().density;
        return Math.min(w, h) * fraction / Math.max(0.5f, density);
    }

    /** Altura variada da célula: proporção da capa, com respiro de padrão. */
    private static int masonryHeight(State s, FolderItem folder, int index) {
        if (s.prefs.thumbShape() == ThumbShape.FEED) {
            // Formato Feed: célula 4:5 uniforme, como um post de feed.
            return (int) (s.columnWidth * 1.25f);
        }
        float[] pattern = {1.28f, 0.92f, 1.12f, 0.80f, 1.38f, 1.0f};
        float ratio = pattern[index % pattern.length];
        if (s.style == DisplayStyle.PINTEREST && folder.coverOldest != null
                && !folder.coverOldest.isEmpty()) {
            float aspect = folder.coverOldest.get(0).aspect();
            if (aspect > 0f) {
                ratio = clamp(1f / aspect, 0.62f, 1.55f);
            }
        }
        return (int) (s.columnWidth * ratio);
    }

    // ------------------------------------------------------------------
    // Células
    // ------------------------------------------------------------------

    /**
     * Célula de pasta com imagem de capa (ou panorama mesclado) e nome
     * sobreposto na parte inferior, como nas amostras aprovadas.
     */
    private static View folderCell(State s, FolderItem folder, int w, int h,
                                   float radiusDp, boolean bigName) {
        return folderCell(s, folder, w, h, radiusDp, bigName, null);
    }

    private static View folderCell(State s, FolderItem folder, int w, int h,
                                   float radiusDp, boolean bigName, View convertView) {
        FrameLayout cell;
        Holder holder;
        if (convertView instanceof FrameLayout && convertView.getTag() instanceof Holder) {
            cell = (FrameLayout) convertView;
            holder = (Holder) convertView.getTag();
        } else {
            cell = new FrameLayout(s.ctx);
            holder = new Holder();
            cell.setTag(holder);
            cell.setBackground(Ui.rounded(s.colors.amoled ? s.colors.card
                    : ThemeEngine.mix(s.colors.bg, s.colors.accent, 0.35f), radiusDp, s.ctx));
            cell.setClipToOutline(radiusDp > 0f);
            // Aro de vidro sobre a capa panorama/masonry: fio de luz
            // especular e borda luminosa, sem véu sobre a foto.
            if (radiusDp > 0f) {
                cell.setForeground(Glass.rim(s.ctx, s.colors, radiusDp));
            }

            holder.image = new ImageView(s.ctx);
            holder.image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cell.addView(holder.image, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            // Véu inferior para o nome continuar legível sobre qualquer foto.
            View shade = new View(s.ctx);
            shade.setBackgroundColor(ThemeEngine.withAlpha(Color.BLACK, 0.28f));
            cell.addView(shade, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(s.ctx, bigName ? 64f : 44f),
                    Gravity.BOTTOM));

            LinearLayout labels = new LinearLayout(s.ctx);
            labels.setOrientation(LinearLayout.VERTICAL);
            int pad = Ui.dp(s.ctx, 10f);
            labels.setPadding(pad, Ui.dp(s.ctx, 6f), pad, Ui.dp(s.ctx, 8f));

            holder.name = text(s, "", bigName ? 18f : 14f, s.prefs.fontColor(), true);
            holder.name.setMaxLines(1);
            holder.name.setEllipsize(TextUtils.TruncateAt.END);
            Ui.applyTextShadow(holder.name, s.prefs.amoled());
            labels.addView(holder.name);

            // Contador no accent3 da harmonia (uso visível do 3º acento).
            holder.detail = text(s, "", bigName ? 12.5f : 11f,
                    s.colors.accent3, true);
            Ui.applyTextShadow(holder.detail, s.prefs.amoled());
            labels.addView(holder.detail);

            cell.addView(labels, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM));
        }
        holder.name.setText(folder.name);
        holder.detail.setText(countLabel(folder.count));
        holder.image.setImageDrawable(null);
        loadCover(s, holder.image, folder, w, h);
        return cell;
    }

    /** Capa: panorama mesclado nos estilos panorama; capa simples nos demais. */
    private static void loadCover(State s, ImageView image, FolderItem folder, int w, int h) {
        if (s.style == DisplayStyle.PANORAMA || s.style == DisplayStyle.PANORAMA_H) {
            PanoramaLoader.into(image, folder, w, h, s.style == DisplayStyle.PANORAMA_H);
        } else if (folder.coverOldest != null && !folder.coverOldest.isEmpty()) {
            ThumbLoader.into(image, folder.coverOldest.get(0), w, h,
                    s.prefs.thumbShape(), s.scope);
        } else {
            image.setImageDrawable(null);
        }
    }

    private static String countLabel(int count) {
        return count == 1 ? "1 item" : count + " itens";
    }

    // ------------------------------------------------------------------
    // Adapter reciclado (grade, lista, feed e panorama horizontal)
    // ------------------------------------------------------------------

    private static final class FolderAdapter extends BaseAdapter {
        private final State s;

        FolderAdapter(State s) {
            this.s = s;
        }

        @Override
        public int getCount() {
            return s.folders.size();
        }

        @Override
        public Object getItem(int pos) {
            return s.folders.get(pos);
        }

        @Override
        public long getItemId(int pos) {
            return pos;
        }

        @Override
        public View getView(int pos, View convertView, ViewGroup parent) {
            FolderItem folder = s.folders.get(pos);
            int screenW = s.ctx.getResources().getDisplayMetrics().widthPixels;
            switch (s.style) {
                case GRID_2:
                case GRID_3:
                case GRID_4: {
                    int cols = s.style == DisplayStyle.GRID_2 ? 2
                            : s.style == DisplayStyle.GRID_3 ? 3 : 4;
                    int cellW = screenW / cols;
                    View cell = folderCell(s, folder, cellW, cellW,
                            shapeRadiusDp(s, cellW, cellW), cols == 2, convertView);
                    cell.setLayoutParams(new AbsListView.LayoutParams(cellW, cellW));
                    return cell;
                }
                case LIST:
                    return listRow(s, folder, convertView);
                case FEED:
                    return feedRow(s, folder, screenW, convertView);
                case PANORAMA_H: {
                    int h = (int) (screenW * 0.44f);
                    View cell = folderCell(s, folder, screenW, h,
                            shapeRadiusDp(s, screenW, h), true, convertView);
                    cell.setLayoutParams(new AbsListView.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, h));
                    return cell;
                }
                default: {
                    View cell = folderCell(s, folder, screenW / 2, screenW / 2, 0f, false, convertView);
                    cell.setLayoutParams(new AbsListView.LayoutParams(screenW / 2, screenW / 2));
                    return cell;
                }
            }
        }
    }

    /** Linha detalhada: miniatura à esquerda, nome e detalhes à direita. */
    private static View listRow(State s, FolderItem folder, View convertView) {
        LinearLayout row;
        Holder holder;
        int thumb = Ui.dp(s.ctx, 68f);
        if (convertView instanceof LinearLayout && convertView.getTag() instanceof Holder) {
            row = (LinearLayout) convertView;
            holder = (Holder) convertView.getTag();
        } else {
            row = new LinearLayout(s.ctx);
            holder = new Holder();
            row.setTag(holder);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(Glass.drawable(s.ctx, s.colors, 20f, 0.45f));
            int pad = Ui.dp(s.ctx, 8f);
            row.setPadding(pad, pad, Ui.dp(s.ctx, 14f), pad);

            // Barra lateral no accent4 (4ª cor da harmonia em uso).
            View bar = new View(s.ctx);
            bar.setBackground(Ui.rounded(s.colors.accent4, 2f, s.ctx));
            LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(
                    Ui.dp(s.ctx, 4f), ViewGroup.LayoutParams.MATCH_PARENT);
            barParams.rightMargin = Ui.dp(s.ctx, 8f);
            row.addView(bar, barParams);

            holder.image = new ImageView(s.ctx);
            holder.image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            holder.image.setBackground(Ui.rounded(s.colors.amoled ? s.colors.card
                    : ThemeEngine.mix(s.colors.bg, s.colors.accent, 0.35f), 10f, s.ctx));
            row.addView(holder.image, new LinearLayout.LayoutParams(thumb, thumb));

            LinearLayout texts = new LinearLayout(s.ctx);
            texts.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tp.leftMargin = Ui.dp(s.ctx, 12f);
            row.addView(texts, tp);

            holder.name = text(s, "", 16f, s.prefs.fontColor(), true);
            holder.name.setMaxLines(1);
            holder.name.setEllipsize(TextUtils.TruncateAt.END);
            Ui.applyTextShadow(holder.name, s.prefs.amoled());
            texts.addView(holder.name);

            holder.detail = text(s, "", 13f, s.colors.accent3, false);
            holder.detail.setMaxLines(1);
            holder.detail.setEllipsize(TextUtils.TruncateAt.END);
            Ui.applyTextShadow(holder.detail, s.prefs.amoled());
            texts.addView(holder.detail);
        }
        holder.name.setText(folder.name);
        String details = countLabel(folder.count) + "  \u2022  " + Ui.humanSize(folder.totalSize);
        if (folder.newestDateSec > 0) {
            details += "  \u2022  " + Ui.humanDate(folder.newestDateSec);
        }
        holder.detail.setText(details);
        holder.image.setImageDrawable(null);
        loadCover(s, holder.image, folder, thumb, thumb);
        row.setLayoutParams(new AbsListView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(s.ctx, 84f)));
        return row;
    }

    /** Feed estilo Instagram: imagem larga e informações abaixo dela. */
    private static View feedRow(State s, FolderItem folder, int screenW, View convertView) {
        LinearLayout box;
        Holder holder;
        // Formato Feed: imagem quadrada, como um post de feed.
        int imgH = s.prefs.thumbShape() == ThumbShape.FEED
                ? screenW : (int) (screenW * 0.62f);
        if (convertView instanceof LinearLayout && convertView.getTag() instanceof Holder) {
            box = (LinearLayout) convertView;
            holder = (Holder) convertView.getTag();
        } else {
            box = new LinearLayout(s.ctx);
            holder = new Holder();
            box.setTag(holder);
            box.setOrientation(LinearLayout.VERTICAL);

            FrameLayout imageBox = new FrameLayout(s.ctx);
            imageBox.setBackgroundColor(s.colors.amoled ? s.colors.card
                    : ThemeEngine.mix(s.colors.bg, s.colors.accent, 0.35f));
            holder.image = new ImageView(s.ctx);
            holder.image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            imageBox.addView(holder.image, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            box.addView(imageBox, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, imgH));

            // Faixa no accent4 entre a imagem e as informações.
            View bar = new View(s.ctx);
            bar.setBackgroundColor(s.colors.accent4);
            box.addView(bar, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(s.ctx, 3f)));

            LinearLayout info = new LinearLayout(s.ctx);
            info.setOrientation(LinearLayout.VERTICAL);
            info.setBackground(Glass.drawable(s.ctx, s.colors, 0f, 0.45f));
            int pad = Ui.dp(s.ctx, 14f);
            info.setPadding(pad, Ui.dp(s.ctx, 10f), pad, Ui.dp(s.ctx, 12f));

            holder.name = text(s, "", 16f, s.prefs.fontColor(), true);
            holder.name.setMaxLines(1);
            holder.name.setEllipsize(TextUtils.TruncateAt.END);
            Ui.applyTextShadow(holder.name, s.prefs.amoled());
            info.addView(holder.name);

            holder.detail = text(s, "", 13f, s.colors.accent3, false);
            Ui.applyTextShadow(holder.detail, s.prefs.amoled());
            info.addView(holder.detail);
            box.addView(info, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        holder.name.setText(folder.name);
        String details = countLabel(folder.count) + "  \u2022  " + Ui.humanSize(folder.totalSize);
        if (folder.newestDateSec > 0) {
            details += "  \u2022  mais recente em " + Ui.humanDate(folder.newestDateSec);
        }
        holder.detail.setText(details);
        holder.image.setImageDrawable(null);
        loadCover(s, holder.image, folder, screenW, imgH);
        box.setLayoutParams(new AbsListView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return box;
    }

    // ------------------------------------------------------------------
    // Informações da pasta (toque longo)
    // ------------------------------------------------------------------

    private static void showFolderInfo(State s, FolderItem folder) {
        LinearLayout content = new LinearLayout(s.ctx);
        content.setOrientation(LinearLayout.VERTICAL);

        addInfoLine(s, content, "Itens", countLabel(folder.count));
        addInfoLine(s, content, "Tamanho total", Ui.humanSize(folder.totalSize));
        if (folder.newestDateSec > 0) {
            addInfoLine(s, content, "Mídia mais recente", Ui.humanDate(folder.newestDateSec));
        }

        TextView open = text(s, "Abrir pasta", 15f, s.colors.accent, true);
        int padV = Ui.dp(s.ctx, 12f);
        open.setPadding(0, padV, 0, Ui.dp(s.ctx, 4f));
        open.setClickable(true);
        open.setOnClickListener(v -> {
            FloatingWindow.dismissTop(s.host.activity());
            s.host.openFolder(folder);
        });
        content.addView(open);

        FloatingWindow.show(s.host.activity(), folder.name, content);
    }

    private static void addInfoLine(State s, LinearLayout parent, String label, String value) {
        TextView line = text(s, label + ":  " + value, 14.5f,
                ThemeEngine.withAlpha(s.prefs.fontColor(), 0.9f), false);
        Ui.applyTextShadow(line, s.prefs.amoled());
        line.setPadding(0, Ui.dp(s.ctx, 3f), 0, Ui.dp(s.ctx, 3f));
        parent.addView(line);
    }

    // ------------------------------------------------------------------
    // Utilidades
    // ------------------------------------------------------------------

    private static TextView text(State s, String value, float sp, int color, boolean bold) {
        TextView tv = Ui.text(s.ctx, value == null ? "" : value, sp, color);
        tv.setTypeface(s.font, bold ? Typeface.BOLD : Typeface.NORMAL);
        return tv;
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
