package com.victor.galeriav.ui.folder;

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
import com.victor.galeriav.data.TrashManager;
import com.victor.galeriav.domain.DisplayStyle;
import com.victor.galeriav.domain.FolderItem;
import com.victor.galeriav.domain.MediaItem;
import com.victor.galeriav.domain.ThumbShape;
import com.victor.galeriav.media.ThumbLoader;
import com.victor.galeriav.theme.Glass;
import com.victor.galeriav.theme.ThemeEngine;
import com.victor.galeriav.ui.windows.FloatingWindow;
import com.victor.galeriav.ui.windows.MediaActions;

import java.util.ArrayList;
import java.util.List;

/**
 * Tela da pasta: mídias em todos os estilos de exibição, miniaturas justas
 * (no máximo 2dp). Toque abre o visualizador; toque longo abre janela
 * flutuante com compartilhar, editar em outro app, informações e
 * exclusão (lixeira conforme as preferências).
 * Sem botões: o único botão do app fica no MainActivity.
 */
public final class FolderScreen {

    private FolderScreen() {
    }

    private static final class State {
        Host host;
        Context ctx;
        Prefs prefs;
        ThemeEngine.Colors colors;
        Typeface font;
        FolderItem folder;
        FrameLayout root;
        LinearLayout contentBox;
        TextView headerCount;
        List<MediaItem> items = new ArrayList<>();
        DisplayStyle style;
        MediaAdapter adapter;
        // Masonry/panorama: paginação incremental.
        LinearLayout[] columns;
        int[] columnHeights;
        int nextIndex;
        int columnWidth;
        // Escopo de cancelamento das miniaturas desta tela.
        int scope;
    }

    /** Teto de células vivas por coluna do masonry (ver pruneMasonry). */
    private static final int MAX_CELLS_PER_COLUMN = 120;

    private static final class Holder {
        ImageView image;
        TextView name;
        TextView detail;
        TextView badge;
    }

    public static View create(Host host, FolderItem folder) {
        State s = new State();
        s.host = host;
        s.ctx = host.activity();
        s.prefs = Prefs.get(s.ctx);
        s.colors = ThemeEngine.colors(s.prefs);
        s.font = FontStore.typeface(s.ctx, s.prefs.fontName());
        s.folder = folder;
        s.style = s.prefs.mediaStyle();
        s.scope = ThumbLoader.newScope();

        s.root = new FrameLayout(s.ctx);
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
        LinearLayout column = new LinearLayout(s.ctx);
        column.setOrientation(LinearLayout.VERTICAL);
        s.root.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        column.addView(header(s), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        s.contentBox = new LinearLayout(s.ctx);
        s.contentBox.setOrientation(LinearLayout.VERTICAL);
        column.addView(s.contentBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        load(s);
        return s.root;
    }

    /** Cabeçalho translúcido com nome da pasta e quantidade (sem botões). */
    private static View header(State s) {
        LinearLayout header = new LinearLayout(s.ctx);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackground(Glass.drawable(s.ctx, s.colors, 0f, 0.6f));
        Glass.elevate(header, s.ctx, 6f);
        int pad = Ui.dp(s.ctx, 16f);
        header.setPadding(pad, Ui.dp(s.ctx, 12f), pad, Ui.dp(s.ctx, 10f));

        TextView name = text(s, s.folder != null ? s.folder.name : "Pasta",
                19f, s.prefs.fontColor(), true);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        Ui.applyTextShadow(name, s.prefs.amoled());
        header.addView(name);

        // Contador no accent3 da harmonia.
        s.headerCount = text(s, "", 12.5f, s.colors.accent3, true);
        Ui.applyTextShadow(s.headerCount, s.prefs.amoled());
        header.addView(s.headerCount);
        return header;
    }

    private static void updateHeader(State s) {
        int n = s.items.size();
        s.headerCount.setText(n == 1 ? "1 item" : n + " itens");
    }

    // ------------------------------------------------------------------
    // Carga e estados
    // ------------------------------------------------------------------

    private static void load(State s) {
        if (s.folder == null) {
            showCentered(s, "Pasta não encontrada.");
            return;
        }
        if (!MediaRepository.hasPermission(s.ctx)) {
            showCentered(s, "Permissão necessária.\n\nToque na tela para permitir o acesso "
                    + "às fotos e vídeos.");
            s.contentBox.setOnClickListener(v -> {
                if (MediaRepository.hasPermission(s.ctx)) {
                    s.contentBox.setOnClickListener(null);
                    load(s);
                    return;
                }
                FloatingWindow.confirm(s.host.activity(), "Acesso às mídias",
                        "Permitir que o GaleriaV acesse fotos e vídeos do aparelho?",
                        "Permitir", () -> {
                            s.host.activity().requestPermissions(
                                    MediaRepository.permissions(), 7001);
                            s.host.toast("Depois de permitir, toque na tela para carregar.");
                        });
            });
            return;
        }
        showCentered(s, "Carregando mídias…");
        MediaRepository.loadMedia(s.ctx, s.folder.id, items -> {
            s.items = items == null ? new ArrayList<>() : new ArrayList<>(items);
            updateHeader(s);
            if (s.items.isEmpty()) {
                showCentered(s, "Nenhuma mídia nesta pasta.");
                return;
            }
            build(s);
        });
    }

    private static void showCentered(State s, String message) {
        s.contentBox.removeAllViews();
        TextView tv = text(s, message, 16f,
                ThemeEngine.withAlpha(s.prefs.fontColor(), 0.88f), false);
        tv.setGravity(Gravity.CENTER);
        tv.setLineSpacing(0f, 1.3f);
        Ui.applyTextShadow(tv, s.prefs.amoled());
        int pad = Ui.dp(s.ctx, 36f);
        tv.setPadding(pad, pad, pad, pad);
        s.contentBox.addView(tv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    // ------------------------------------------------------------------
    // Construção por estilo
    // ------------------------------------------------------------------

    private static void build(State s) {
        s.contentBox.removeAllViews();
        s.contentBox.setOnClickListener(null);
        s.adapter = null;
        switch (s.style) {
            case GRID_2:
                s.contentBox.addView(grid(s, 2), fill());
                break;
            case GRID_3:
                s.contentBox.addView(grid(s, 3), fill());
                break;
            case GRID_4:
                s.contentBox.addView(grid(s, 4), fill());
                break;
            case LIST:
            case FEED:
            case PANORAMA_H:
                s.contentBox.addView(list(s), fill());
                break;
            case PANORAMA:
            case PINTEREST:
            default:
                s.contentBox.addView(masonry(s), fill());
                break;
        }
    }

    private static LinearLayout.LayoutParams fill() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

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
        s.adapter = new MediaAdapter(s);
        grid.setAdapter(s.adapter);
        grid.setOnItemClickListener((parent, view, pos, id) ->
                s.host.openMedia(new ArrayList<>(s.items), pos));
        grid.setOnItemLongClickListener((parent, view, pos, id) -> {
            showOptions(s, s.items.get(pos));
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
        s.adapter = new MediaAdapter(s);
        list.setAdapter(s.adapter);
        list.setOnItemClickListener((parent, view, pos, id) ->
                s.host.openMedia(new ArrayList<>(s.items), pos));
        list.setOnItemLongClickListener((parent, view, pos, id) -> {
            showOptions(s, s.items.get(pos));
            return true;
        });
        return list;
    }

    /**
     * Masonry (Pinterest, alturas pela proporção real) e panorama (duas
     * colunas altas), renderizados em lotes conforme a rolagem.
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
            // Espaçador no topo: absorve a altura das células podadas.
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
        addMasonryBatch(s, 30);
        int screenH = s.ctx.getResources().getDisplayMetrics().heightPixels;
        while (s.nextIndex < s.items.size()
                && Math.min(s.columnHeights[0], s.columnHeights[1]) < screenH) {
            addMasonryBatch(s, 15);
        }
        scroll.setOnScrollChangeListener((v, x, y, oldX, oldY) -> {
            View child = scroll.getChildAt(0);
            if (child != null && y + scroll.getHeight() >= child.getHeight() - scroll.getHeight()) {
                addMasonryBatch(s, 30);
            }
        });
        return scroll;
    }

    private static void addMasonryBatch(State s, int batch) {
        int end = Math.min(s.items.size(), s.nextIndex + batch);
        for (int i = s.nextIndex; i < end; i++) {
            MediaItem item = s.items.get(i);
            int h = masonryHeight(s, item, i);
            float radius = s.style == DisplayStyle.PANORAMA
                    ? 20f : shapeRadiusDp(s, s.columnWidth, h);
            View cell = mediaCell(s, item, s.columnWidth, h, radius,
                    s.style == DisplayStyle.PANORAMA, null);
            cell.setTag(item);
            cell.setOnClickListener(v -> {
                int pos = s.items.indexOf(item);
                if (pos >= 0) {
                    s.host.openMedia(new ArrayList<>(s.items), pos);
                }
            });
            cell.setOnLongClickListener(v -> {
                showOptions(s, item);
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
     * Teto de células vivas: passado o limite por coluna, as mais antigas
     * são removidas e a altura vai para o espaçador do topo, sem mudar o
     * total nem a posição de rolagem. Voltar ao topo mostra a área do
     * espaçador vazia — troca aceita contra crescimento sem fim; o teto
     * é alto para o uso normal nem perceber.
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
        float fraction = shape == ThumbShape.PINTEREST ? 0.075f
                : shape == ThumbShape.FEED ? 0.045f : 0f;
        if (fraction == 0f) {
            return 0f;
        }
        float density = s.ctx.getResources().getDisplayMetrics().density;
        return Math.min(w, h) * fraction / Math.max(0.5f, density);
    }

    private static int masonryHeight(State s, MediaItem item, int index) {
        if (s.prefs.thumbShape() == ThumbShape.FEED) {
            // Formato Feed: célula 4:5 uniforme, como um post de feed.
            return (int) (s.columnWidth * 1.25f);
        }
        float ratio;
        if (s.style == DisplayStyle.PANORAMA) {
            float[] pattern = {1.32f, 1.05f, 1.45f, 0.95f, 1.2f, 1.38f};
            ratio = pattern[index % pattern.length];
        } else {
            float aspect = item.aspect();
            ratio = aspect > 0f ? clamp(1f / aspect, 0.5f, 1.9f) : 1f;
        }
        return (int) (s.columnWidth * ratio);
    }

    // ------------------------------------------------------------------
    // Células
    // ------------------------------------------------------------------

    /**
     * Célula de mídia: miniatura justa, selo de vídeo e (no panorama) nome
     * sobreposto na parte inferior.
     */
    private static View mediaCell(State s, MediaItem item, int w, int h, float radiusDp,
                                  boolean showName, View convertView) {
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
            if (radiusDp > 0f) {
                cell.setForeground(Glass.rim(s.ctx, s.colors, radiusDp));
            }

            holder.image = new ImageView(s.ctx);
            holder.image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cell.addView(holder.image, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            // Selo de vídeo no accent4, canto superior direito.
            holder.badge = text(s, "▶", 13f, Color.WHITE, true);
            holder.badge.setBackground(Glass.drawable(s.ctx, s.colors, 999f, 0.7f));
            int bp = Ui.dp(s.ctx, 6f);
            holder.badge.setPadding(bp, Ui.dp(s.ctx, 2f), bp, Ui.dp(s.ctx, 2f));
            FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP | Gravity.END);
            badgeParams.setMargins(0, Ui.dp(s.ctx, 6f), Ui.dp(s.ctx, 6f), 0);
            cell.addView(holder.badge, badgeParams);

            if (showName) {
                View shade = new View(s.ctx);
                shade.setBackgroundColor(ThemeEngine.withAlpha(Color.BLACK, 0.28f));
                cell.addView(shade, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(s.ctx, 52f), Gravity.BOTTOM));

                holder.name = text(s, "", 14f, s.prefs.fontColor(), true);
                holder.name.setMaxLines(1);
                holder.name.setEllipsize(TextUtils.TruncateAt.END);
                Ui.applyTextShadow(holder.name, s.prefs.amoled());
                int pad = Ui.dp(s.ctx, 10f);
                holder.name.setPadding(pad, Ui.dp(s.ctx, 6f), pad, Ui.dp(s.ctx, 8f));
                cell.addView(holder.name, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM));
            }
        }
        holder.badge.setVisibility(item.isVideo() ? View.VISIBLE : View.GONE);
        if (holder.name != null) {
            holder.name.setText(item.name);
        }
        holder.image.setImageDrawable(null);
        ThumbLoader.into(holder.image, item, w, h, s.prefs.thumbShape(), s.scope);
        return cell;
    }

    /** Linha detalhada: nome, tamanho, tipo, data, dimensões e proporções. */
    private static View listRow(State s, MediaItem item, View convertView) {
        LinearLayout row;
        Holder holder;
        int thumb = Ui.dp(s.ctx, 72f);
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

            // Barra lateral no accent4.
            View bar = new View(s.ctx);
            bar.setBackground(Ui.rounded(s.colors.accent4, 2f, s.ctx));
            LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(
                    Ui.dp(s.ctx, 4f), ViewGroup.LayoutParams.MATCH_PARENT);
            barParams.rightMargin = Ui.dp(s.ctx, 8f);
            row.addView(bar, barParams);

            FrameLayout thumbBox = new FrameLayout(s.ctx);
            holder.image = new ImageView(s.ctx);
            holder.image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            holder.image.setBackground(Ui.rounded(s.colors.amoled ? s.colors.card
                    : ThemeEngine.mix(s.colors.bg, s.colors.accent, 0.35f), 10f, s.ctx));
            thumbBox.addView(holder.image, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            holder.badge = text(s, "▶", 12f, Color.WHITE, true);
            holder.badge.setBackground(Glass.drawable(s.ctx, s.colors, 999f, 0.7f));
            int bp = Ui.dp(s.ctx, 5f);
            holder.badge.setPadding(bp, Ui.dp(s.ctx, 1f), bp, Ui.dp(s.ctx, 1f));
            FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.END);
            badgeParams.setMargins(0, 0, Ui.dp(s.ctx, 4f), Ui.dp(s.ctx, 4f));
            thumbBox.addView(holder.badge, badgeParams);
            row.addView(thumbBox, new LinearLayout.LayoutParams(thumb, thumb));

            LinearLayout texts = new LinearLayout(s.ctx);
            texts.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tp.leftMargin = Ui.dp(s.ctx, 12f);
            row.addView(texts, tp);

            holder.name = text(s, "", 15.5f, s.prefs.fontColor(), true);
            holder.name.setMaxLines(1);
            holder.name.setEllipsize(TextUtils.TruncateAt.END);
            Ui.applyTextShadow(holder.name, s.prefs.amoled());
            texts.addView(holder.name);

            holder.detail = text(s, "", 12.5f, s.colors.accent3, false);
            holder.detail.setMaxLines(2);
            holder.detail.setLineSpacing(0f, 1.2f);
            Ui.applyTextShadow(holder.detail, s.prefs.amoled());
            texts.addView(holder.detail);
        }
        holder.name.setText(item.name);
        holder.detail.setText(detailLines(item));
        holder.badge.setVisibility(item.isVideo() ? View.VISIBLE : View.GONE);
        holder.image.setImageDrawable(null);
        ThumbLoader.into(holder.image, item, thumb, thumb, s.prefs.thumbShape(), s.scope);
        row.setLayoutParams(new AbsListView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(s.ctx, 88f)));
        return row;
    }

    /** Feed estilo Instagram: imagem larga e informações abaixo dela. */
    private static View feedRow(State s, MediaItem item, int screenW, View convertView) {
        LinearLayout box;
        Holder holder;
        float aspect = item.aspect();
        // Formato Feed: imagem quadrada; nos demais, proporção da mídia.
        int imgH = s.prefs.thumbShape() == ThumbShape.FEED
                ? screenW
                : aspect > 0f
                        ? (int) (screenW * clamp(1f / aspect, 0.45f, 1.25f))
                        : (int) (screenW * 0.75f);
        if (convertView instanceof LinearLayout && convertView.getTag() instanceof Holder) {
            box = (LinearLayout) convertView;
            holder = (Holder) convertView.getTag();
            // Altura da imagem acompanha a proporção de cada mídia.
            View imageBox = box.getChildAt(0);
            LinearLayout.LayoutParams ip = (LinearLayout.LayoutParams) imageBox.getLayoutParams();
            ip.height = imgH;
            imageBox.setLayoutParams(ip);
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
            holder.badge = text(s, "▶  Vídeo", 13f, Color.WHITE, true);
            holder.badge.setBackground(Glass.drawable(s.ctx, s.colors, 999f, 0.7f));
            int bp = Ui.dp(s.ctx, 10f);
            holder.badge.setPadding(bp, Ui.dp(s.ctx, 4f), bp, Ui.dp(s.ctx, 4f));
            FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.END);
            badgeParams.setMargins(0, 0, Ui.dp(s.ctx, 10f), Ui.dp(s.ctx, 10f));
            imageBox.addView(holder.badge, badgeParams);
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

            holder.name = text(s, "", 15.5f, s.prefs.fontColor(), true);
            holder.name.setMaxLines(1);
            holder.name.setEllipsize(TextUtils.TruncateAt.END);
            Ui.applyTextShadow(holder.name, s.prefs.amoled());
            info.addView(holder.name);

            holder.detail = text(s, "", 13f, s.colors.accent3, false);
            holder.detail.setLineSpacing(0f, 1.25f);
            Ui.applyTextShadow(holder.detail, s.prefs.amoled());
            info.addView(holder.detail);
            box.addView(info, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        holder.name.setText(item.name);
        holder.detail.setText(feedDetails(item));
        holder.badge.setVisibility(item.isVideo() ? View.VISIBLE : View.GONE);
        holder.image.setImageDrawable(null);
        ThumbLoader.into(holder.image, item, screenW, imgH, s.prefs.thumbShape(), s.scope);
        box.setLayoutParams(new AbsListView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return box;
    }

    /** Detalhes em duas linhas para a lista (tamanho/tipo/data + dimensões/proporção). */
    private static String detailLines(MediaItem item) {
        String first = item.sizeLabel() + "  •  " + item.format() + "  •  " + item.dateLabel();
        String second = item.dimsLabel();
        String ratio = item.ratioLabel();
        if (ratio != null && !ratio.isEmpty()) {
            second = second.isEmpty() ? ratio : second + "  •  " + ratio;
        }
        return second.isEmpty() ? first : first + "\n" + second;
    }

    /** Detalhes do feed, no formato da amostra aprovada. */
    private static String feedDetails(MediaItem item) {
        StringBuilder sb = new StringBuilder();
        sb.append(item.sizeLabel()).append("  •  ").append(item.dateLabel());
        String dims = item.dimsLabel();
        if (!dims.isEmpty()) {
            sb.append("  •  ").append(dims);
        }
        sb.append("  •  ").append(item.format());
        return sb.toString();
    }

    // ------------------------------------------------------------------
    // Adapter reciclado (grade, lista, feed e panorama horizontal)
    // ------------------------------------------------------------------

    private static final class MediaAdapter extends BaseAdapter {
        private final State s;

        MediaAdapter(State s) {
            this.s = s;
        }

        @Override
        public int getCount() {
            return s.items.size();
        }

        @Override
        public Object getItem(int pos) {
            return s.items.get(pos);
        }

        @Override
        public long getItemId(int pos) {
            return s.items.get(pos).id;
        }

        @Override
        public View getView(int pos, View convertView, ViewGroup parent) {
            MediaItem item = s.items.get(pos);
            int screenW = s.ctx.getResources().getDisplayMetrics().widthPixels;
            switch (s.style) {
                case GRID_2:
                case GRID_3:
                case GRID_4: {
                    int cols = s.style == DisplayStyle.GRID_2 ? 2
                            : s.style == DisplayStyle.GRID_3 ? 3 : 4;
                    int cellW = screenW / cols;
                    View cell = mediaCell(s, item, cellW, cellW,
                            shapeRadiusDp(s, cellW, cellW), false, convertView);
                    cell.setLayoutParams(new AbsListView.LayoutParams(cellW, cellW));
                    return cell;
                }
                case LIST:
                    return listRow(s, item, convertView);
                case FEED:
                    return feedRow(s, item, screenW, convertView);
                case PANORAMA_H: {
                    int h = (int) (screenW * 0.44f);
                    View cell = mediaCell(s, item, screenW, h,
                            shapeRadiusDp(s, screenW, h), true, convertView);
                    cell.setLayoutParams(new AbsListView.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, h));
                    return cell;
                }
                default: {
                    int cellW = screenW / 2;
                    View cell = mediaCell(s, item, cellW, cellW, 0f, false, convertView);
                    cell.setLayoutParams(new AbsListView.LayoutParams(cellW, cellW));
                    return cell;
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Opções (toque longo): compartilhar, editar, informações e excluir
    // ------------------------------------------------------------------

    private static void showOptions(State s, MediaItem item) {
        LinearLayout content = new LinearLayout(s.ctx);
        content.setOrientation(LinearLayout.VERTICAL);

        TextView info = optionRow(s, "Informações", s.prefs.fontColor());
        info.setOnClickListener(v -> {
            FloatingWindow.dismissTop(s.host.activity());
            showInfo(s, item);
        });
        content.addView(info);

        TextView share = optionRow(s, "Compartilhar", s.prefs.fontColor());
        share.setOnClickListener(v -> {
            FloatingWindow.dismissTop(s.host.activity());
            MediaActions.share(s.host, item);
        });
        content.addView(share);

        if (!item.isVideo()) {
            TextView edit = optionRow(s, "Editar em outro app", s.prefs.fontColor());
            edit.setOnClickListener(v -> {
                FloatingWindow.dismissTop(s.host.activity());
                MediaActions.edit(s.host, item);
            });
            content.addView(edit);
        }

        TextView open = optionRow(s, item.isVideo() ? "Assistir ao vídeo" : "Abrir",
                s.prefs.fontColor());
        open.setOnClickListener(v -> {
            FloatingWindow.dismissTop(s.host.activity());
            int pos = s.items.indexOf(item);
            if (pos >= 0) {
                s.host.openMedia(new ArrayList<>(s.items), pos);
            }
        });
        content.addView(open);

        String deleteLabel = s.prefs.trashEnabled() ? "Mover para a lixeira" : "Excluir";
        TextView delete = optionRow(s, deleteLabel, 0xFFFF6B6B);
        delete.setOnClickListener(v -> {
            FloatingWindow.dismissTop(s.host.activity());
            confirmDelete(s, item);
        });
        content.addView(delete);

        FloatingWindow.show(s.host.activity(), item.name, content);
    }

    private static TextView optionRow(State s, String label, int color) {
        TextView tv = text(s, label, 15.5f, color, false);
        int padV = Ui.dp(s.ctx, 12f);
        tv.setPadding(Ui.dp(s.ctx, 4f), padV, Ui.dp(s.ctx, 4f), padV);
        tv.setClickable(true);
        tv.setFocusable(true);
        return tv;
    }

    private static void showInfo(State s, MediaItem item) {
        LinearLayout content = new LinearLayout(s.ctx);
        content.setOrientation(LinearLayout.VERTICAL);
        addInfoLine(s, content, "Nome", item.name);
        addInfoLine(s, content, "Tipo", item.format()
                + (item.mime != null && !item.mime.isEmpty() ? " (" + item.mime + ")" : ""));
        addInfoLine(s, content, "Tamanho", item.sizeLabel());
        addInfoLine(s, content, "Data", item.dateLabel());
        if (!item.dimsLabel().isEmpty()) {
            addInfoLine(s, content, "Dimensões", item.dimsLabel());
        }
        if (item.ratioLabel() != null && !item.ratioLabel().isEmpty()) {
            addInfoLine(s, content, "Proporção", item.ratioLabel());
        }
        if (item.folderName != null && !item.folderName.isEmpty()) {
            addInfoLine(s, content, "Pasta", item.folderName);
        }
        if (item.path != null && !item.path.isEmpty()) {
            addInfoLine(s, content, "Caminho", item.path);
        }
        FloatingWindow.show(s.host.activity(), "Informações", content);
    }

    private static void addInfoLine(State s, LinearLayout parent, String label, String value) {
        TextView line = text(s, label + ":  " + (value == null ? "" : value), 14.5f,
                ThemeEngine.withAlpha(s.prefs.fontColor(), 0.9f), false);
        Ui.applyTextShadow(line, s.prefs.amoled());
        line.setPadding(0, Ui.dp(s.ctx, 3f), 0, Ui.dp(s.ctx, 3f));
        parent.addView(line);
    }

    private static void confirmDelete(State s, MediaItem item) {
        boolean trash = s.prefs.trashEnabled();
        String msg = trash
                ? "\"" + item.name + "\" vai para a lixeira e pode ser restaurado "
                        + "em até 30 dias."
                : "\"" + item.name + "\" será excluído definitivamente. "
                        + "A lixeira está desativada nas configurações.";
        FloatingWindow.confirm(s.host.activity(),
                trash ? "Mover para a lixeira" : "Excluir definitivamente",
                msg, trash ? "Mover" : "Excluir",
                () -> delete(s, item, trash));
    }

    private static void delete(State s, MediaItem item, boolean trash) {
        // Com consentimento do sistema quando a mídia é de outro app
        // (Android 10+); a raiz da tela é a âncora do diálogo.
        if (trash) {
            TrashManager.trashWithConsent(s.host.activity(), s.root, item, ok -> {
                if (Boolean.TRUE.equals(ok)) {
                    removeItem(s, item);
                    s.host.toast("Movido para a lixeira.");
                } else {
                    s.host.toast("Não foi possível mover para a lixeira.");
                }
            });
        } else {
            TrashManager.deletePermanentlyWithConsent(
                    s.host.activity(), s.root, item, ok -> {
                        if (Boolean.TRUE.equals(ok)) {
                            removeItem(s, item);
                            s.host.toast("Excluído.");
                        } else {
                            s.host.toast("Não foi possível excluir.");
                        }
                    });
        }
    }

    /** Remove da lista e da tela (adapter reciclado ou célula do masonry). */
    private static void removeItem(State s, MediaItem item) {
        s.items.remove(item);
        updateHeader(s);
        if (s.adapter != null) {
            s.adapter.notifyDataSetChanged();
        } else if (s.columns != null) {
            for (LinearLayout column : s.columns) {
                for (int i = 0; i < column.getChildCount(); i++) {
                    View cell = column.getChildAt(i);
                    if (cell.getTag() == item) {
                        column.removeView(cell);
                        return;
                    }
                }
            }
        }
        if (s.items.isEmpty()) {
            showCentered(s, "Nenhuma mídia nesta pasta.");
        }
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
