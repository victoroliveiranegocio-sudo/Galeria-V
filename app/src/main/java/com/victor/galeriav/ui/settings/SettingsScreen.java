package com.victor.galeriav.ui.settings;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import com.victor.galeriav.core.AppExecutors;
import com.victor.galeriav.core.CrashLog;
import com.victor.galeriav.core.Host;
import com.victor.galeriav.core.Ui;
import com.victor.galeriav.data.FontStore;
import com.victor.galeriav.data.MediaRepository;
import com.victor.galeriav.data.Prefs;
import com.victor.galeriav.data.TrashManager;
import com.victor.galeriav.domain.DisplayStyle;
import com.victor.galeriav.domain.Harmony;
import com.victor.galeriav.domain.ThumbShape;
import com.victor.galeriav.domain.TransitionStyle;
import com.victor.galeriav.theme.Glass;
import com.victor.galeriav.theme.ThemeEngine;
import com.victor.galeriav.ui.sites.SitesScreen;
import com.victor.galeriav.ui.windows.FloatingWindow;
import com.victor.galeriav.ui.windows.MediaActions;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Tela de configurações do GaleriaV (lote 1).
 *
 * <p>Segue a amostra aprovada: uma lista translúcida por tópicos, sem nenhum
 * botão extra no topo (nada de voltar/menu desenhados). Tocar num tópico troca
 * o conteúdo da própria tela por uma subpágina de opções; o voltar do sistema
 * é tratado pela pilha própria exposta em {@link #handleBack()} — o Host deve
 * chamá-la antes de sair das configurações.
 *
 * <p>Toda mudança visual persiste em {@link Prefs} e chama
 * {@link Host#refreshTheme()}. Se o Host recriar esta tela ao atualizar o
 * tema, a pilha de subpáginas é restaurada (ver {@link #create(Host)}), para
 * o usuário não cair de volta na lista a cada toque.
 */
public final class SettingsScreen {

    /** Subpáginas possíveis; ROOT é a lista de tópicos. */
    private enum Page {
        ROOT, TEMAS, COR_TEMA, ESQUEMA, PASTAS, MIDIAS, MINIATURAS, FONTES,
        COR_FONTE, FUNDO, DESFOQUE, MOVIMENTO, TRANSICOES, LIXEIRA, EDITOR,
        SITES, SOBRE
    }

    private interface ColorPick {
        void pick(int color);
    }

    // Paleta da cor do tema (a primeira é o teal padrão do contrato).
    private static final int[] THEME_COLORS = {
            0xFF0E7C86, 0xFF123E7C, 0xFF12B5A5, 0xFF1E9E6A,
            0xFF2E9BD6, 0xFF6C4BD8, 0xFF7A8794, 0xFFFF8A66,
            0xFFE0527A, 0xFFE8A33D, 0xFFC63D3D, 0xFF7FB539
    };
    private static final String[] THEME_COLOR_NAMES = {
            "Teal escuro", "Azul profundo", "Turquesa", "Verde",
            "Azul céu", "Violeta", "Cinza", "Coral",
            "Rosa", "Âmbar", "Vermelho", "Lima"
    };

    // Paleta da cor da fonte (a primeira é o branco padrão do contrato).
    private static final int[] FONT_COLORS = {
            0xFFFFFFFF, 0xFF111418, 0xFFD7DEE6, 0xFF9ADBE8,
            0xFFA8C8F0, 0xFFA9E5C0, 0xFFF6C6DA, 0xFFFFD9A0,
            0xFFFFB59E, 0xFFCDBCF5, 0xFFF2F0C9, 0xFF8A97A5
    };
    private static final String[] FONT_COLOR_NAMES = {
            "Branco", "Preto", "Cinza claro", "Teal claro",
            "Azul claro", "Verde claro", "Rosa claro", "Âmbar claro",
            "Coral claro", "Violeta claro", "Creme", "Cinza"
    };

    // Pilha compartilhada entre recriações da tela (refreshTheme/pickers).
    private static final Deque<Page> SAVED_STACK = new ArrayDeque<Page>();
    private static SettingsScreen current;
    private static long lastRefreshMs;
    private static long lastPickerMs;

    private final Host host;
    private final Context ctx;
    private final FrameLayout root;
    private final Deque<Page> stack = SAVED_STACK;

    private Prefs prefs;
    private ThemeEngine.Colors colors;
    private Typeface userTypeface;
    private int generation; // invalida callbacks assíncronos de páginas antigas

    private SettingsScreen(Host host) {
        this.host = host;
        this.ctx = host.activity();
        this.root = new FrameLayout(ctx);
        this.root.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        this.root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                // Voltando de um picker (fonte/fundo) com a mesma view:
                // reconstrói a subpágina para refletir a escolha feita.
                Page top = stack.peek();
                if (current == SettingsScreen.this
                        && (top == Page.FONTES || top == Page.FUNDO)
                        && System.currentTimeMillis() - lastPickerMs < 10L * 60L * 1000L
                        && lastPickerMs > 0) {
                    lastPickerMs = 0;
                    showPage(top, 0);
                }
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                // Nada: a pilha salva decide a restauração na próxima criação.
            }
        });
    }

    /**
     * Cria a tela. Se a criação for consequência imediata de um
     * {@code refreshTheme()} pedido daqui (ou do retorno de um picker de
     * fonte/fundo), a subpágina aberta é restaurada; abertura nova começa
     * na lista de tópicos.
     */
    public static View create(Host host) {
        long now = System.currentTimeMillis();
        Page top = SAVED_STACK.peek();
        boolean restore = SAVED_STACK.size() > 1
                && (now - lastRefreshMs < 3000L
                || ((top == Page.FONTES || top == Page.FUNDO)
                && lastPickerMs > 0 && now - lastPickerMs < 10L * 60L * 1000L));
        if (!restore) {
            SAVED_STACK.clear();
            SAVED_STACK.push(Page.ROOT);
        } else {
            lastPickerMs = 0; // restauração consumida; não vaza para a próxima abertura
        }
        SettingsScreen screen = new SettingsScreen(host);
        current = screen;
        screen.showPage(screen.stack.peek(), 0);
        return screen.root;
    }

    /**
     * Voltar do sistema: fecha a subpágina aberta, se houver.
     *
     * @return {@code true} se consumiu o voltar; {@code false} na lista de
     *         tópicos (o Host decide sair das configurações).
     */
    public static boolean handleBack() {
        SettingsScreen screen = current;
        if (screen == null || !screen.root.isAttachedToWindow()) {
            return false;
        }
        // Dentro de Sites, o voltar é da navegação interna dele
        // (seleção → navegador → lista); só desempilha o tópico
        // quando ele devolve false (já na lista de sites).
        if (screen.stack.peek() == Page.SITES && SitesScreen.handleBack()) {
            return true;
        }
        if (screen.stack.size() <= 1) {
            // Saindo das configurações: próxima abertura começa na lista.
            SAVED_STACK.clear();
            SAVED_STACK.push(Page.ROOT);
            return false;
        }
        screen.stack.pop();
        screen.showPage(screen.stack.peek(), -1);
        return true;
    }

    // ------------------------------------------------------------------
    // Navegação e reconstrução
    // ------------------------------------------------------------------

    private void open(Page page) {
        stack.push(page);
        showPage(page, 1);
    }

    /** Reconstrói a página atual com prefs/tema/fonte frescos. */
    private void rebuild() {
        if (current == this) {
            showPage(stack.peek(), 0);
        }
    }

    /** Mudança visual: persiste (já feito pelo chamador) e avisa o Host. */
    private void changedVisual() {
        lastRefreshMs = System.currentTimeMillis();
        host.refreshTheme();
        // Se o Host recriou a tela, current aponta para a nova instância e
        // esta reconstrução é pulada; se não recriou, atualiza no lugar.
        rebuild();
    }

    private void showPage(Page page, int direction) {
        generation++;
        prefs = Prefs.get(ctx);
        colors = ThemeEngine.colors(prefs);
        userTypeface = FontStore.typeface(ctx, prefs.fontName());

        View content;
        switch (page) {
            case TEMAS: content = pageTemas(); break;
            case COR_TEMA: content = pageCorTema(); break;
            case ESQUEMA: content = pageEsquema(); break;
            case PASTAS: content = pageEstilo(true); break;
            case MIDIAS: content = pageEstilo(false); break;
            case MINIATURAS: content = pageMiniaturas(); break;
            case FONTES: content = pageFontes(); break;
            case COR_FONTE: content = pageCorFonte(); break;
            case FUNDO: content = pageFundo(); break;
            case DESFOQUE: content = pageDesfoque(); break;
            case MOVIMENTO: content = pageMovimento(); break;
            case TRANSICOES: content = pageTransicoes(); break;
            case LIXEIRA: content = pageLixeira(); break;
            case EDITOR: content = pageEditor(); break;
            case SITES: content = SitesScreen.create(host); break;
            case SOBRE: content = pageSobre(); break;
            case ROOT:
            default: content = pageRoot(); break;
        }
        root.removeAllViews();
        root.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (direction != 0) {
            content.setAlpha(0f);
            content.setTranslationX(Ui.dp(ctx, direction > 0 ? 28 : -28));
            content.animate().alpha(1f).translationX(0f).setDuration(280)
                    .setInterpolator(Glass.spring()).start();
        }
    }

    // ------------------------------------------------------------------
    // Página raiz: lista por tópicos (sem botões no topo)
    // ------------------------------------------------------------------

    private View pageRoot() {
        LinearLayout col = column();
        TextView title = txt("Configurações", 30, fontColor(), true);
        col.addView(title);
        TextView subtitle = txt("Personalize sua galeria", 15, colors.accent2, false);
        subtitle.setPadding(0, Ui.dp(ctx, 2), 0, 0);
        col.addView(subtitle);

        col.addView(sectionLabel("APARÊNCIA"));
        LinearLayout aparencia = card();
        aparencia.addView(topicRow("◐", "Temas",
                prefs.amoled() ? "AMOLED" : "Padrão", Page.TEMAS, true));
        aparencia.addView(topicRow("●", "Cor do tema",
                colorName(THEME_COLORS, THEME_COLOR_NAMES, prefs.baseColor()),
                Page.COR_TEMA, false));
        aparencia.addView(topicRow("◎", "Esquema de cores",
                prefs.harmony().label(), Page.ESQUEMA, false));
        aparencia.addView(topicRow("▦", "Estilo das pastas",
                prefs.folderStyle().label(), Page.PASTAS, false));
        aparencia.addView(topicRow("▩", "Mostragem das mídias",
                prefs.mediaStyle().label(), Page.MIDIAS, false));
        aparencia.addView(topicRow("▢", "Formato das miniaturas",
                prefs.thumbShape().label(), Page.MINIATURAS, false));
        aparencia.addView(topicRow("A", "Fontes",
                prefs.fontName() == null || prefs.fontName().isEmpty()
                        ? "Padrão" : fontLabel(prefs.fontName()), Page.FONTES, false));
        aparencia.addView(topicRow("Aa", "Cor da fonte",
                colorName(FONT_COLORS, FONT_COLOR_NAMES, prefs.fontColor()),
                Page.COR_FONTE, false));
        col.addView(aparencia);

        col.addView(sectionLabel("FUNDO"));
        LinearLayout fundo = card();
        fundo.addView(topicRow("▣", "Imagem de fundo",
                hasBackground() ? "Personalizada" : "Tema", Page.FUNDO, true));
        fundo.addView(topicRow("◑", "Desfoque do fundo",
                String.valueOf(prefs.backgroundBlur()), Page.DESFOQUE, false));
        fundo.addView(topicRow("»", "Fundo em movimento",
                prefs.parallax() ? "Ligado" : "Desligado", Page.MOVIMENTO, false));
        col.addView(fundo);

        col.addView(sectionLabel("GERAL"));
        LinearLayout geral = card();
        geral.addView(topicRow("↔", "Transições",
                prefs.transition().label(), Page.TRANSICOES, true));
        geral.addView(topicRow("♺", "Lixeira",
                prefs.trashEnabled() ? "30 dias" : "Desativada", Page.LIXEIRA, false));
        String editorLabel = MediaActions.savedEditorLabel(ctx);
        geral.addView(topicRow("✎", "App de edição",
                editorLabel.isEmpty() ? "Perguntar ao editar" : editorLabel,
                Page.EDITOR, false));
        geral.addView(topicRow("◍", "Sites", "Seus sites", Page.SITES, false));
        geral.addView(topicRow("i", "Sobre", "1.06", Page.SOBRE, false));
        col.addView(geral);

        return scroll(col);
    }

    /** Linha de tópico: ícone, nome, valor atual e chevron. */
    private View topicRow(String glyph, String name, final String value,
                          final Page page, boolean first) {
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);
        if (!first) {
            wrap.addView(divider());
        }
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Ui.dp(ctx, 56));
        row.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 6), Ui.dp(ctx, 14), Ui.dp(ctx, 6));
        row.setBackground(ripple());
        row.setClickable(true);
        row.setFocusable(true);
        row.setContentDescription(name + ", " + value);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open(page);
            }
        });

        row.addView(iconBadge(glyph));

        TextView nameView = txt(name, 16, fontColor(), false);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nameLp.leftMargin = Ui.dp(ctx, 12);
        row.addView(nameView, nameLp);

        TextView valueView = txt(value, 13.5f, muted(), false);
        valueView.setGravity(Gravity.END);
        row.addView(valueView);

        TextView chevron = txt("›", 20, muted(), false);
        chevron.setPadding(Ui.dp(ctx, 8), 0, 0, 0);
        row.addView(chevron);

        wrap.addView(row);
        return wrap;
    }

    // ------------------------------------------------------------------
    // Subpáginas de aparência
    // ------------------------------------------------------------------

    private View pageTemas() {
        LinearLayout col = subColumn("Temas",
                "O tema AMOLED usa preto puro no fundo, ideal para telas OLED.");
        LinearLayout card = card();
        card.addView(toggleRow("Tema AMOLED",
                prefs.amoled()
                        ? "Ligado: fundo preto puro, sem sombras pesadas."
                        : "Desligado: fundo profundo do tema, com o desfoque do fundo.",
                prefs.amoled(), new Runnable() {
                    @Override
                    public void run() {
                        prefs.setAmoled(!prefs.amoled());
                        changedVisual();
                    }
                }));
        col.addView(card);
        col.addView(note("As cores do tema e do esquema continuam valendo nos "
                + "cartões, ícones e destaques, mesmo com o AMOLED ligado."));
        return scroll(col);
    }

    private View pageCorTema() {
        LinearLayout col = subColumn("Cor do tema",
                "A cor base da galeria; o esquema de cores deriva dela.");
        LinearLayout card = card();
        card.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 16), Ui.dp(ctx, 14), Ui.dp(ctx, 8));
        card.addView(paletteGrid(THEME_COLORS, THEME_COLOR_NAMES, prefs.baseColor(),
                new ColorPick() {
                    @Override
                    public void pick(int color) {
                        prefs.setBaseColor(color);
                        changedVisual();
                    }
                }));
        col.addView(card);

        col.addView(sectionLabel("PRÉVIA DO ESQUEMA"));
        LinearLayout preview = card();
        preview.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 16), Ui.dp(ctx, 16), Ui.dp(ctx, 16));
        preview.addView(harmonyDots(prefs.baseColor(), prefs.harmony(), 26));
        TextView label = txt(prefs.harmony().label() + " a partir de "
                + colorName(THEME_COLORS, THEME_COLOR_NAMES, prefs.baseColor()),
                13.5f, muted(), false);
        label.setPadding(0, Ui.dp(ctx, 10), 0, 0);
        preview.addView(label);
        col.addView(preview);
        return scroll(col);
    }

    private View pageEsquema() {
        LinearLayout col = subColumn("Esquema de cores",
                "Como as cores companheiras nascem da cor do tema.");
        LinearLayout card = card();
        Harmony[] values = Harmony.values();
        for (int i = 0; i < values.length; i++) {
            final Harmony harmony = values[i];
            if (i > 0) {
                card.addView(divider());
            }
            card.addView(optionRow(harmony.label(), harmonyDesc(harmony),
                    harmonyDots(prefs.baseColor(), harmony, 16),
                    prefs.harmony() == harmony, new Runnable() {
                        @Override
                        public void run() {
                            prefs.setHarmony(harmony);
                            changedVisual();
                        }
                    }));
        }
        col.addView(card);
        return scroll(col);
    }

    /** Estilo das pastas (pastas=true) ou mostragem das mídias (false). */
    private View pageEstilo(final boolean pastas) {
        LinearLayout col = subColumn(
                pastas ? "Estilo das pastas" : "Mostragem das mídias",
                pastas ? "Como as pastas aparecem na tela inicial."
                        : "Como as fotos e vídeos aparecem dentro de uma pasta.");
        LinearLayout card = card();
        DisplayStyle[] values = DisplayStyle.values();
        for (int i = 0; i < values.length; i++) {
            final DisplayStyle style = values[i];
            if (i > 0) {
                card.addView(divider());
            }
            boolean selected = (pastas ? prefs.folderStyle() : prefs.mediaStyle()) == style;
            card.addView(optionRow(style.label(), styleDesc(style), null, selected,
                    new Runnable() {
                        @Override
                        public void run() {
                            if (pastas) {
                                prefs.setFolderStyle(style);
                            } else {
                                prefs.setMediaStyle(style);
                            }
                            changedVisual();
                        }
                    }));
        }
        col.addView(card);
        return scroll(col);
    }

    private View pageMiniaturas() {
        LinearLayout col = subColumn("Formato das miniaturas",
                "O recorte das fotos e vídeos nas grades e listas.");
        LinearLayout card = card();
        ThumbShape[] values = ThumbShape.values();
        for (int i = 0; i < values.length; i++) {
            final ThumbShape shape = values[i];
            if (i > 0) {
                card.addView(divider());
            }
            card.addView(optionRow(shape.label(), shapeDesc(shape),
                    new ShapePreview(ctx, shape, colors.accent, colors.accent2),
                    prefs.thumbShape() == shape, new Runnable() {
                        @Override
                        public void run() {
                            prefs.setThumbShape(shape);
                            changedVisual();
                        }
                    }));
        }
        col.addView(card);
        return scroll(col);
    }

    // ------------------------------------------------------------------
    // Fontes e cor da fonte
    // ------------------------------------------------------------------

    private View pageFontes() {
        LinearLayout col = subColumn("Fontes",
                "Instale fontes de uma pasta e escolha qual usar na galeria.");

        LinearLayout installCard = card();
        installCard.addView(actionRow("Instalar fontes em lote",
                "Escolha a pasta com os arquivos .ttf ou .otf; as já "
                        + "instaladas são puladas.",
                fontColor(), new Runnable() {
                    @Override
                    public void run() {
                        installFonts();
                    }
                }));
        col.addView(installCard);

        col.addView(sectionLabel("FONTE ATUAL"));
        final LinearLayout listCard = card();
        listCard.addView(fontRow("Padrão do sistema", "", null,
                prefs.fontName() == null || prefs.fontName().isEmpty()));
        final TextView loading = note("Carregando fontes instaladas…");
        loading.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 14),
                Ui.dp(ctx, 16), Ui.dp(ctx, 14));
        listCard.addView(loading);
        col.addView(listCard);
        col.addView(note("A fonte escolhida vale para os textos da galeria. "
                + "Se ela for removida do aparelho, a galeria volta ao padrão."));

        // installedFonts e a primeira carga de cada typeface leem o disco:
        // tudo fora da thread principal, prévia incluída.
        final int gen = generation;
        AppExecutors.io().execute(new Runnable() {
            @Override
            public void run() {
                List<String> fonts;
                List<Typeface> faces = new java.util.ArrayList<Typeface>();
                try {
                    fonts = FontStore.installedFonts(ctx);
                    if (fonts != null) {
                        for (String name : fonts) {
                            faces.add(name == null || name.isEmpty()
                                    ? null : FontStore.typeface(ctx, name));
                        }
                    }
                } catch (RuntimeException e) {
                    fonts = null;
                }
                final List<String> result = fonts;
                final List<Typeface> resultFaces = faces;
                AppExecutors.post(new Runnable() {
                    @Override
                    public void run() {
                        if (gen != generation || current != SettingsScreen.this
                                || stack.peek() != Page.FONTES) {
                            return;
                        }
                        listCard.removeView(loading);
                        if (result == null || result.isEmpty()) {
                            TextView empty = note("Nenhuma fonte instalada ainda. "
                                    + "Use “Instalar fontes em lote” acima.");
                            empty.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 6),
                                    Ui.dp(ctx, 16), Ui.dp(ctx, 14));
                            listCard.addView(empty);
                            return;
                        }
                        for (int i = 0; i < result.size(); i++) {
                            String name = result.get(i);
                            if (name == null || name.isEmpty()) {
                                continue;
                            }
                            listCard.addView(divider());
                            listCard.addView(fontRow(fontLabel(name), name,
                                    resultFaces.get(i),
                                    name.equals(prefs.fontName())));
                        }
                    }
                });
            }
        });
        return scroll(col);
    }

    /**
     * Instalar em lote: na primeira vez, uma janela explica o "escolher
     * pasta" (uma única vez, controlado por {@code fontFolderHintShown});
     * depois o seletor abre direto.
     */
    private void installFonts() {
        if (prefs.fontFolderHintShown()) {
            lastPickerMs = System.currentTimeMillis();
            host.pickFontFolder();
            return;
        }
        prefs.setFontFolderHintShown(true);
        Activity activity = host.activity();
        FloatingWindow.confirm(activity, "Escolher pasta",
                "Na próxima tela, navegue até a pasta onde estão suas fontes "
                        + "(.ttf ou .otf) e confirme com “Usar esta pasta”. "
                        + "A GaleriaV instala todas de uma vez, pulando as que "
                        + "já estiverem instaladas.",
                "Escolher pasta", new Runnable() {
                    @Override
                    public void run() {
                        lastPickerMs = System.currentTimeMillis();
                        host.pickFontFolder();
                    }
                });
    }

    /** Linha de fonte com prévia "Ag" e o nome na própria fonte. */
    private View fontRow(String label, final String fontName, Typeface face,
                         boolean selected) {
        LinearLayout row = baseRow(selected);
        row.setContentDescription("Fonte " + label + (selected ? ", selecionada" : ""));
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prefs.setFontName(fontName);
                changedVisual();
            }
        });
        TextView sample = txt("Ag", 20, colors.accent, false);
        if (face != null) {
            sample.setTypeface(face);
        }
        sample.setGravity(Gravity.CENTER);
        row.addView(sample, new LinearLayout.LayoutParams(
                Ui.dp(ctx, 44), ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView name = txt(label, 16, fontColor(), false);
        if (face != null) {
            name.setTypeface(face);
        }
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nameLp.leftMargin = Ui.dp(ctx, 8);
        row.addView(name, nameLp);

        if (selected) {
            row.addView(checkMark());
        }
        return row;
    }

    private View pageCorFonte() {
        LinearLayout col = subColumn("Cor da fonte",
                "A cor dos textos sobre o fundo da galeria.");
        LinearLayout preview = card();
        preview.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 18), Ui.dp(ctx, 16), Ui.dp(ctx, 18));
        // Prévia na cor efetiva: no AMOLED com fonte escura salva, o
        // texto aparece branco (a preferência continua guardada).
        TextView sample = txt("Texto de exemplo", 20, fontColor(), true);
        preview.addView(sample);
        TextView sample2 = txt("Pastas, datas e detalhes aparecem assim.",
                14, ThemeEngine.withAlpha(fontColor(), 0.65f), false);
        sample2.setPadding(0, Ui.dp(ctx, 4), 0, 0);
        preview.addView(sample2);
        col.addView(preview);

        col.addView(sectionLabel("CORES"));
        LinearLayout card = card();
        card.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 16), Ui.dp(ctx, 14), Ui.dp(ctx, 8));
        card.addView(paletteGrid(FONT_COLORS, FONT_COLOR_NAMES, prefs.fontColor(),
                new ColorPick() {
                    @Override
                    public void pick(int color) {
                        prefs.setFontColor(color);
                        changedVisual();
                    }
                }));
        col.addView(card);
        if (prefs.amoled() && isDark(prefs.fontColor())) {
            col.addView(note("Com o tema AMOLED ligado, uma cor de fonte "
                    + "escura sumiria no fundo preto: os textos aparecem em "
                    + "branco enquanto ele estiver ligado. Sua cor escolhida "
                    + "continua salva e volta ao desligar o AMOLED."));
        }
        return scroll(col);
    }

    // ------------------------------------------------------------------
    // Fundo: imagem, desfoque e movimento
    // ------------------------------------------------------------------

    private View pageFundo() {
        LinearLayout col = subColumn("Imagem de fundo",
                hasBackground()
                        ? "Imagem personalizada ativa, atrás de todas as telas."
                        : "Sem imagem personalizada: o fundo é o gradiente do tema.");
        LinearLayout card = card();
        card.addView(actionRow("Escolher imagem de fundo",
                "A imagem aparece desfocada atrás das telas da galeria.",
                fontColor(), new Runnable() {
                    @Override
                    public void run() {
                        lastPickerMs = System.currentTimeMillis();
                        host.pickBackground();
                    }
                }));
        if (hasBackground()) {
            card.addView(divider());
            card.addView(actionRow("Remover imagem de fundo",
                    "Volta ao gradiente do tema.", 0xFFFF9A86, new Runnable() {
                        @Override
                        public void run() {
                            FloatingWindow.confirm(host.activity(),
                                    "Remover imagem de fundo",
                                    "A imagem personalizada sai do fundo e a "
                                            + "galeria volta ao gradiente do tema.",
                                    "Remover", new Runnable() {
                                        @Override
                                        public void run() {
                                            prefs.setBackgroundPath("");
                                            changedVisual();
                                        }
                                    });
                        }
                    }));
        }
        col.addView(card);
        col.addView(note("O quanto a imagem desfoca e se ela se move com o "
                + "aparelho ficam nos tópicos “Desfoque do fundo” e "
                + "“Fundo em movimento”."));
        return scroll(col);
    }

    private View pageDesfoque() {
        LinearLayout col = subColumn("Desfoque do fundo",
                "Quanto a imagem de fundo desfoca atrás dos cartões.");
        LinearLayout card = card();
        card.setPadding(Ui.dp(ctx, 18), Ui.dp(ctx, 18), Ui.dp(ctx, 18), Ui.dp(ctx, 14));

        final TextView value = txt(String.valueOf(prefs.backgroundBlur()),
                34, fontColor(), true);
        value.setGravity(Gravity.CENTER);
        card.addView(value);
        TextView unit = txt(prefs.backgroundBlur() == 0
                ? "sem desfoque" : "de desfoque", 13, muted(), false);
        unit.setGravity(Gravity.CENTER);
        card.addView(unit);

        SeekBar seek = new SeekBar(ctx);
        seek.setMax(50);
        seek.setProgress(clampBlur(prefs.backgroundBlur()));
        seek.setProgressTintList(ColorStateList.valueOf(colors.accent));
        seek.setThumbTintList(ColorStateList.valueOf(colors.accent));
        seek.setContentDescription("Desfoque do fundo, de 0 a 50");
        LinearLayout.LayoutParams seekLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        seekLp.topMargin = Ui.dp(ctx, 14);
        card.addView(seek, seekLp);

        LinearLayout scale = new LinearLayout(ctx);
        scale.setOrientation(LinearLayout.HORIZONTAL);
        TextView min = txt("0 · nítido", 12, muted(), false);
        TextView max = txt("50 · bem desfocado", 12, muted(), false);
        max.setGravity(Gravity.END);
        scale.addView(min, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        scale.addView(max, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(scale);

        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                // Durante o arrasto só persiste e atualiza o número; o
                // refreshTheme (que pode recriar a tela) espera soltar.
                prefs.setBackgroundBlur(progress);
                value.setText(String.valueOf(progress));
                unit.setText(progress == 0 ? "sem desfoque" : "de desfoque");
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                prefs.setBackgroundBlur(bar.getProgress());
                changedVisual();
            }
        });
        col.addView(card);
        col.addView(note(hasBackground()
                ? "O efeito aparece no fundo desta própria tela ao soltar o controle."
                : "Escolha uma imagem em “Imagem de fundo” para ver o efeito."));
        return scroll(col);
    }

    private View pageMovimento() {
        LinearLayout col = subColumn("Fundo em movimento",
                "O fundo acompanha levemente a inclinação do aparelho.");
        LinearLayout card = card();
        card.addView(toggleRow("Fundo em movimento",
                prefs.parallax()
                        ? "Ligado: paralaxe suave ao inclinar o aparelho."
                        : "Desligado: o fundo fica parado.",
                prefs.parallax(), new Runnable() {
                    @Override
                    public void run() {
                        prefs.setParallax(!prefs.parallax());
                        changedVisual();
                    }
                }));
        col.addView(card);
        col.addView(note("O movimento é discreto e limitado, só para dar "
                + "profundidade; ele não gasta bateria de forma perceptível."));
        return scroll(col);
    }

    private View pageTransicoes() {
        LinearLayout col = subColumn("Transições",
                "Como a mídia troca ao deslizar no visualizador.");
        LinearLayout card = card();
        TransitionStyle[] values = TransitionStyle.values();
        for (int i = 0; i < values.length; i++) {
            final TransitionStyle style = values[i];
            if (i > 0) {
                card.addView(divider());
            }
            card.addView(optionRow(style.label(), transitionDesc(style), null,
                    prefs.transition() == style, new Runnable() {
                        @Override
                        public void run() {
                            prefs.setTransition(style);
                            changedVisual();
                        }
                    }));
        }
        col.addView(card);
        return scroll(col);
    }

    // ------------------------------------------------------------------
    // Lixeira e Sobre
    // ------------------------------------------------------------------

    private View pageLixeira() {
        LinearLayout col = subColumn("Lixeira",
                "Mídias excluídas ficam guardadas por 30 dias antes de "
                        + "sumirem de vez.");
        LinearLayout card = card();
        card.addView(toggleRow("Usar lixeira",
                prefs.trashEnabled()
                        ? "Ligada: excluir manda para cá, com 30 dias para restaurar."
                        : "Desligada: excluir apaga a mídia na hora.",
                prefs.trashEnabled(), new Runnable() {
                    @Override
                    public void run() {
                        prefs.setTrashEnabled(!prefs.trashEnabled());
                        rebuild(); // não é mudança visual: sem refreshTheme
                    }
                }));
        col.addView(card);

        col.addView(sectionLabel("NA LIXEIRA"));
        final LinearLayout listCard = card();
        final TextView loading = note("Carregando a lixeira…");
        loading.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 14),
                Ui.dp(ctx, 16), Ui.dp(ctx, 14));
        listCard.addView(loading);
        col.addView(listCard);

        // list() lê metadados do disco: fora da thread principal.
        final int gen = generation;
        AppExecutors.io().execute(new Runnable() {
            @Override
            public void run() {
                List<TrashManager.Entry> entries;
                try {
                    TrashManager.purgeExpired(ctx);
                    entries = TrashManager.list(ctx);
                } catch (RuntimeException e) {
                    entries = null;
                }
                final List<TrashManager.Entry> result = entries;
                AppExecutors.post(new Runnable() {
                    @Override
                    public void run() {
                        if (gen != generation || current != SettingsScreen.this
                                || stack.peek() != Page.LIXEIRA) {
                            return;
                        }
                        fillTrash(listCard, result);
                    }
                });
            }
        });
        return scroll(col);
    }

    private void fillTrash(LinearLayout listCard, List<TrashManager.Entry> entries) {
        listCard.removeAllViews();
        if (entries == null) {
            TextView error = note("Não foi possível ler a lixeira agora.");
            error.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 14),
                    Ui.dp(ctx, 16), Ui.dp(ctx, 14));
            listCard.addView(error);
            return;
        }
        if (entries.isEmpty()) {
            TextView empty = note("A lixeira está vazia.");
            empty.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 14),
                    Ui.dp(ctx, 16), Ui.dp(ctx, 14));
            listCard.addView(empty);
            return;
        }
        long now = System.currentTimeMillis();
        for (int i = 0; i < entries.size(); i++) {
            if (i > 0) {
                listCard.addView(divider());
            }
            listCard.addView(trashRow(entries.get(i), now));
        }
        listCard.addView(divider());
        listCard.addView(actionRow("Esvaziar lixeira",
                "Apaga de vez tudo o que está aqui, sem volta.",
                0xFFFF9A86, new Runnable() {
                    @Override
                    public void run() {
                        FloatingWindow.confirm(host.activity(), "Esvaziar lixeira",
                                "Todas as mídias da lixeira serão apagadas de "
                                        + "vez. Isso não tem volta.",
                                "Esvaziar", new Runnable() {
                                    @Override
                                    public void run() {
                                        TrashManager.empty(ctx,
                                                new MediaRepository.Callback<Boolean>() {
                                                    @Override
                                                    public void onResult(Boolean ok) {
                                                        AppExecutors.post(new Runnable() {
                                                            @Override
                                                            public void run() {
                                                                host.toast(Boolean.TRUE.equals(ok)
                                                                        ? "Lixeira esvaziada."
                                                                        : "Não foi possível esvaziar a lixeira.");
                                                                rebuild();
                                                            }
                                                        });
                                                    }
                                                });
                                    }
                                });
                    }
                }));
    }

    private View trashRow(final TrashManager.Entry entry, long now) {
        LinearLayout row = baseRow(false);
        String name = entry.item != null && entry.item.name != null
                && !entry.item.name.isEmpty() ? entry.item.name : "Mídia sem nome";

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView nameView = txt(name, 15.5f, fontColor(), false);
        nameView.setSingleLine(true);
        nameView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(nameView);

        long remainMs = TrashManager.RETENTION_MS - (now - entry.deletedAtMs);
        String remain;
        if (remainMs <= 0) {
            remain = "expira hoje";
        } else {
            long days = (remainMs + 24L * 60L * 60L * 1000L - 1)
                    / (24L * 60L * 60L * 1000L);
            remain = days == 1 ? "resta 1 dia" : "restam " + days + " dias";
        }
        String detail = "Excluída em " + Ui.humanDate(entry.deletedAtMs / 1000L)
                + " · " + remain;
        if (entry.item != null && entry.item.size > 0) {
            detail += " · " + Ui.humanSize(entry.item.size);
        }
        TextView detailView = txt(detail, 12.5f, muted(), false);
        detailView.setPadding(0, Ui.dp(ctx, 2), 0, 0);
        texts.addView(detailView);
        row.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView restore = txt("Restaurar", 14, colors.accent, true);
        restore.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 10),
                Ui.dp(ctx, 4), Ui.dp(ctx, 10));
        restore.setClickable(true);
        restore.setFocusable(true);
        restore.setContentDescription("Restaurar " + name);
        restore.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String label = entry.item != null && entry.item.name != null
                        ? entry.item.name : "esta mídia";
                FloatingWindow.confirm(host.activity(), "Restaurar mídia",
                        "“" + label + "” volta para a galeria.",
                        "Restaurar", new Runnable() {
                            @Override
                            public void run() {
                                TrashManager.restore(ctx, entry,
                                        new MediaRepository.Callback<Boolean>() {
                                            @Override
                                            public void onResult(Boolean ok) {
                                                AppExecutors.post(new Runnable() {
                                                    @Override
                                                    public void run() {
                                                        host.toast(Boolean.TRUE.equals(ok)
                                                                ? "Mídia restaurada."
                                                                : "Não foi possível restaurar.");
                                                        rebuild();
                                                    }
                                                });
                                            }
                                        });
                            }
                        });
            }
        });
        row.addView(restore);
        return row;
    }

    /**
     * App de edição: troca o app salvo de "Editar em outro app".
     * A escolha feita aqui vale para as próximas edições; "Perguntar
     * ao editar" limpa a escolha e o seletor volta a aparecer.
     */
    private View pageEditor() {
        LinearLayout col = subColumn("App de edição",
                "O app que abre ao tocar em \u201cEditar em outro app\u201d "
                        + "segurando numa imagem.");
        List<MediaActions.EditorApp> editors =
                MediaActions.editorApps(ctx, "image/*");
        String savedPkg = prefs.editorPackage();
        String savedCls = prefs.editorClass();

        LinearLayout card = card();
        card.addView(optionRow("Perguntar ao editar",
                "Mostra o seletor de apps na próxima edição.",
                iconBadge("?"),
                savedPkg.isEmpty() || savedCls.isEmpty(),
                new Runnable() {
                    @Override
                    public void run() {
                        prefs.clearEditorApp();
                        rebuild();
                    }
                }));
        for (final MediaActions.EditorApp editor : editors) {
            card.addView(divider());
            ImageView icon = new ImageView(ctx);
            if (editor.icon != null) {
                icon.setImageDrawable(editor.icon);
            }
            icon.setLayoutParams(new LinearLayout.LayoutParams(
                    Ui.dp(ctx, 36), Ui.dp(ctx, 36)));
            card.addView(optionRow(editor.label, editor.packageName, icon,
                    editor.matches(savedPkg, savedCls),
                    new Runnable() {
                        @Override
                        public void run() {
                            prefs.setEditorApp(editor.packageName,
                                    editor.className, editor.label);
                            rebuild();
                        }
                    }));
        }
        col.addView(card);
        if (editors.isEmpty()) {
            col.addView(note("Nenhum app de edição de imagem foi "
                    + "encontrado no aparelho."));
        } else {
            col.addView(note("A troca vale já na próxima edição; "
                    + "se o app escolhido for desinstalado, o seletor "
                    + "volta a aparecer sozinho."));
        }
        return scroll(col);
    }

    private View pageSobre() {
        LinearLayout col = subColumn("Sobre", "Sua galeria, do seu jeito.");
        LinearLayout card = card();
        card.setPadding(Ui.dp(ctx, 18), Ui.dp(ctx, 22), Ui.dp(ctx, 18), Ui.dp(ctx, 18));
        card.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView badge = txt("G", 30, colors.accent, true);
        badge.setGravity(Gravity.CENTER);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setShape(GradientDrawable.OVAL);
        badgeBg.setColor(ThemeEngine.withAlpha(colors.accent, 0.18f));
        badgeBg.setStroke(Ui.dp(ctx, 1), ThemeEngine.withAlpha(colors.accent, 0.45f));
        badge.setBackground(badgeBg);
        card.addView(badge, new LinearLayout.LayoutParams(Ui.dp(ctx, 72), Ui.dp(ctx, 72)));

        TextView name = txt("GaleriaV", 26, fontColor(), true);
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, Ui.dp(ctx, 14), 0, 0);
        card.addView(name);

        TextView version = txt("Versão 1.06", 14, colors.accent2, false);
        version.setGravity(Gravity.CENTER);
        version.setPadding(0, Ui.dp(ctx, 2), 0, 0);
        card.addView(version);

        TextView about = txt("Fotos e vídeos do aparelho — memória interna e "
                + "cartão SD — com temas, harmonias de cor, fontes próprias, "
                + "fundo desfocado e lixeira de 30 dias.", 14, muted(), false);
        about.setGravity(Gravity.CENTER);
        about.setPadding(0, Ui.dp(ctx, 12), 0, 0);
        card.addView(about);
        col.addView(card);
        String lastError = CrashLog.last(ctx);
        if (lastError != null) {
            LinearLayout errCard = card();
            errCard.setPadding(Ui.dp(ctx, 18), Ui.dp(ctx, 16),
                    Ui.dp(ctx, 18), Ui.dp(ctx, 16));
            TextView errTitle = txt("Último erro registrado", 15, fontColor(), true);
            errCard.addView(errTitle);
            TextView errBody = txt(lastError, 11, muted(), false);
            errBody.setPadding(0, Ui.dp(ctx, 8), 0, 0);
            errBody.setTextIsSelectable(true);
            errCard.addView(errBody);
            LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            ep.topMargin = Ui.dp(ctx, 14);
            col.addView(errCard, ep);
        }
        return scroll(col);
    }

    // ------------------------------------------------------------------
    // Componentes reutilizáveis
    // ------------------------------------------------------------------

    /** Coluna rolável padrão das subpáginas, com título e descrição. */
    private LinearLayout subColumn(String title, String subtitle) {
        LinearLayout col = column();
        TextView overline = txt("CONFIGURAÇÕES", 11.5f, colors.accent, true);
        overline.setLetterSpacing(0.14f);
        col.addView(overline);
        TextView titleView = txt(title, 28, fontColor(), true);
        titleView.setPadding(0, Ui.dp(ctx, 4), 0, 0);
        col.addView(titleView);
        TextView subtitleView = txt(subtitle, 14.5f, muted(), false);
        subtitleView.setPadding(0, Ui.dp(ctx, 4), 0, Ui.dp(ctx, 20));
        col.addView(subtitleView);
        return col;
    }

    private LinearLayout column() {
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(ctx, 18), Ui.dp(ctx, 28),
                Ui.dp(ctx, 18), Ui.dp(ctx, 36));
        return col;
    }

    private ScrollView scroll(LinearLayout col) {
        ScrollView scroll = new ScrollView(ctx);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.addView(col, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    /** Cartão de vidro Liquid Glass (translúcido, sem blur na rolagem). */
    private LinearLayout card() {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Glass.drawable(ctx, colors, Glass.CARD_RADIUS_DP, 0.55f));
        Glass.elevate(card, ctx, 6f);
        card.setPadding(0, Ui.dp(ctx, 6), 0, Ui.dp(ctx, 6));
        return card;
    }

    private TextView sectionLabel(String text) {
        TextView label = txt(text, 11.5f, colors.accent, true);
        label.setLetterSpacing(0.14f);
        label.setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 18), 0, Ui.dp(ctx, 8));
        return label;
    }

    private TextView note(String text) {
        TextView note = txt(text, 13, muted(), false);
        note.setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 12), Ui.dp(ctx, 6), 0);
        return note;
    }

    private View divider() {
        View line = new View(ctx);
        line.setBackgroundColor(ThemeEngine.withAlpha(fontColor(), 0.10f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(ctx, 0.6f)));
        lp.leftMargin = Ui.dp(ctx, 16);
        lp.rightMargin = Ui.dp(ctx, 16);
        line.setLayoutParams(lp);
        return line;
    }

    /** Linha base de opção/ação, com destaque quando selecionada. */
    private LinearLayout baseRow(boolean selected) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Ui.dp(ctx, 56));
        row.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 10), Ui.dp(ctx, 16), Ui.dp(ctx, 10));
        if (selected) {
            GradientDrawable bg = Ui.rounded(
                    ThemeEngine.withAlpha(colors.accent, 0.16f), 20, ctx);
            row.setBackground(new RippleDrawable(
                    ColorStateList.valueOf(ThemeEngine.withAlpha(colors.accent, 0.28f)),
                    bg, null));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = Ui.dp(ctx, 6);
            lp.rightMargin = Ui.dp(ctx, 6);
            lp.topMargin = Ui.dp(ctx, 3);
            lp.bottomMargin = Ui.dp(ctx, 3);
            row.setLayoutParams(lp);
        } else {
            row.setBackground(ripple());
        }
        row.setClickable(true);
        row.setFocusable(true);
        return row;
    }

    /** Opção selecionável: título, descrição, prévia opcional e ✓. */
    private View optionRow(String title, String desc, View leading,
                           boolean selected, final Runnable action) {
        LinearLayout row = baseRow(selected);
        row.setContentDescription(title + (selected ? ", selecionado" : ""));
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                action.run();
            }
        });
        if (leading != null) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Ui.dp(ctx, 14);
            row.addView(leading, lp);
        }
        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(txt(title, 16, fontColor(), selected));
        if (desc != null && !desc.isEmpty()) {
            TextView descView = txt(desc, 12.5f, muted(), false);
            descView.setPadding(0, Ui.dp(ctx, 2), 0, 0);
            texts.addView(descView);
        }
        row.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (selected) {
            row.addView(checkMark());
        }
        return row;
    }

    /** Linha de ação (instalar, escolher, remover, esvaziar). */
    private View actionRow(String title, String desc, int titleColor,
                           final Runnable action) {
        LinearLayout row = baseRow(false);
        row.setContentDescription(title);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                action.run();
            }
        });
        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(txt(title, 16, titleColor, false));
        if (desc != null && !desc.isEmpty()) {
            TextView descView = txt(desc, 12.5f, muted(), false);
            descView.setPadding(0, Ui.dp(ctx, 2), 0, 0);
            texts.addView(descView);
        }
        row.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView chevron = txt("›", 20, muted(), false);
        chevron.setPadding(Ui.dp(ctx, 8), 0, 0, 0);
        row.addView(chevron);
        return row;
    }

    /** Linha liga/desliga com pílula própria (sem Switch do framework). */
    private View toggleRow(String title, String desc, boolean on,
                           final Runnable action) {
        LinearLayout row = baseRow(false);
        row.setContentDescription(title + (on ? ", ligado" : ", desligado"));
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                action.run();
            }
        });
        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(txt(title, 16, fontColor(), false));
        TextView descView = txt(desc, 12.5f, muted(), false);
        descView.setPadding(0, Ui.dp(ctx, 2), 0, 0);
        texts.addView(descView);
        row.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TogglePill pill = new TogglePill(ctx, on, colors.accent,
                ThemeEngine.withAlpha(fontColor(), 0.28f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Ui.dp(ctx, 50), Ui.dp(ctx, 30));
        lp.leftMargin = Ui.dp(ctx, 14);
        row.addView(pill, lp);
        return row;
    }

    private TextView checkMark() {
        TextView check = txt("✓", 18, colors.accent, true);
        check.setPadding(Ui.dp(ctx, 10), 0, 0, 0);
        return check;
    }

    private TextView iconBadge(String glyph) {
        TextView badge = txt(glyph, glyph.length() > 1 ? 13 : 16, colors.accent, true);
        badge.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(ThemeEngine.withAlpha(colors.accent, 0.16f));
        badge.setBackground(bg);
        badge.setLayoutParams(new LinearLayout.LayoutParams(
                Ui.dp(ctx, 36), Ui.dp(ctx, 36)));
        return badge;
    }

    /** Grade de cores 4 por linha, com anel e ✓ na selecionada. */
    private View paletteGrid(final int[] palette, String[] names, int selected,
                             final ColorPick pick) {
        LinearLayout grid = new LinearLayout(ctx);
        grid.setOrientation(LinearLayout.VERTICAL);
        for (int start = 0; start < palette.length; start += 4) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = start; i < Math.min(start + 4, palette.length); i++) {
                final int color = palette[i];
                boolean isSelected = color == selected;
                LinearLayout cell = new LinearLayout(ctx);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                cell.setPadding(0, Ui.dp(ctx, 6), 0, Ui.dp(ctx, 8));
                cell.setClickable(true);
                cell.setFocusable(true);
                cell.setContentDescription(names[i] + (isSelected ? ", selecionada" : ""));
                cell.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        pick.pick(color);
                    }
                });

                TextView circle = txt(isSelected ? "✓" : "", 20, 0xFFFFFFFF, true);
                circle.setGravity(Gravity.CENTER);
                GradientDrawable bg = new GradientDrawable();
                bg.setShape(GradientDrawable.OVAL);
                bg.setColor(color);
                if (isSelected) {
                    bg.setStroke(Ui.dp(ctx, 3), fontColor());
                } else {
                    bg.setStroke(Ui.dp(ctx, 1),
                            ThemeEngine.withAlpha(fontColor(), 0.25f));
                }
                circle.setBackground(bg);
                cell.addView(circle, new LinearLayout.LayoutParams(
                        Ui.dp(ctx, 52), Ui.dp(ctx, 52)));

                TextView label = txt(names[i], 11, muted(), isSelected);
                label.setGravity(Gravity.CENTER);
                label.setPadding(0, Ui.dp(ctx, 5), 0, 0);
                cell.addView(label);
                row.addView(cell, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            grid.addView(row);
        }
        return grid;
    }

    /** Amostra de harmonia: fileira de bolinhas das cores derivadas. */
    private View harmonyDots(int base, Harmony harmony, int sizeDp) {
        LinearLayout dots = new LinearLayout(ctx);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        dots.setGravity(Gravity.CENTER_VERTICAL);
        int[] derived = ThemeEngine.harmonyColors(base, harmony);
        if (derived == null || derived.length == 0) {
            derived = new int[]{base};
        }
        int count = Math.min(derived.length, 6);
        for (int i = 0; i < count; i++) {
            View dot = new View(ctx);
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(derived[i]);
            bg.setStroke(Ui.dp(ctx, 1), ThemeEngine.withAlpha(fontColor(), 0.25f));
            dot.setBackground(bg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    Ui.dp(ctx, sizeDp), Ui.dp(ctx, sizeDp));
            if (i > 0) {
                lp.leftMargin = Ui.dp(ctx, 5);
            }
            dots.addView(dot, lp);
        }
        return dots;
    }

    private RippleDrawable ripple() {
        GradientDrawable mask = Ui.rounded(0xFFFFFFFF, 16, ctx);
        return new RippleDrawable(
                ColorStateList.valueOf(ThemeEngine.withAlpha(colors.accent, 0.25f)),
                null, mask);
    }

    // ------------------------------------------------------------------
    // Texto, cores e descrições
    // ------------------------------------------------------------------

    /** Texto com fonte e cor do usuário aplicadas. */
    private TextView txt(String text, float sp, int color, boolean bold) {
        TextView view = Ui.text(ctx, text, sp, color);
        if (userTypeface != null) {
            view.setTypeface(bold
                    ? Typeface.create(userTypeface, Typeface.BOLD)
                    : userTypeface);
        } else if (bold) {
            view.setTypeface(Typeface.DEFAULT_BOLD);
        }
        Ui.applyTextShadow(view, prefs.amoled());
        return view;
    }

    /**
     * Cor da fonte efetiva na exibição. No AMOLED (fundo preto puro),
     * uma cor de fonte escura viraria preto sobre preto: a exibição
     * força branco, sem apagar a preferência salva — ao desligar o
     * AMOLED, a cor escolhida volta a valer.
     */
    private int fontColor() {
        int color = prefs.fontColor();
        if (prefs.amoled() && isDark(color)) {
            return 0xFFFFFFFF;
        }
        return color;
    }

    /** Luminância percebida baixa demais para fundo preto. */
    private static boolean isDark(int color) {
        double luminance = (0.299 * ((color >> 16) & 0xFF)
                + 0.587 * ((color >> 8) & 0xFF)
                + 0.114 * (color & 0xFF)) / 255.0;
        return luminance < 0.40;
    }

    private int muted() {
        return ThemeEngine.withAlpha(fontColor(), 0.62f);
    }

    private boolean hasBackground() {
        String path = prefs.backgroundPath();
        return path != null && !path.isEmpty();
    }

    /** Nome da fonte sem a extensão do arquivo, para exibição. */
    private static String fontLabel(String name) {
        String lower = name.toLowerCase(java.util.Locale.US);
        if (lower.endsWith(".ttf") || lower.endsWith(".otf")) {
            return name.substring(0, name.length() - 4);
        }
        return name;
    }

    private static int clampBlur(int blur) {
        return Math.max(0, Math.min(50, blur));
    }

    private static String colorName(int[] palette, String[] names, int color) {
        for (int i = 0; i < palette.length; i++) {
            if (palette[i] == color) {
                return names[i];
            }
        }
        return String.format("#%06X", color & 0xFFFFFF);
    }

    private static String harmonyDesc(Harmony harmony) {
        switch (harmony) {
            case ANALOGA: return "Cores vizinhas, sensação serena.";
            case COMPLEMENTAR: return "Opostas no círculo, contraste vivo.";
            case MONOCROMATICA: return "Variações da mesma cor.";
            case TRIADE: return "Três cores em equilíbrio.";
            case QUADRUPLA: return "Quatro cores vibrantes.";
            case DIVIDIDA: return "Complementar dividida, contraste macio.";
            default: return "";
        }
    }

    private static String styleDesc(DisplayStyle style) {
        switch (style) {
            case PINTEREST: return "Colunas com alturas variadas, estilo mural.";
            case GRID_2: return "Grade de 2 colunas, miniaturas grandes.";
            case GRID_3: return "Grade de 3 colunas, o clássico.";
            case GRID_4: return "Grade de 4 colunas, mais itens por tela.";
            case LIST: return "Linhas com nome e detalhes.";
            case FEED: return "Uma mídia por vez, ocupando a largura.";
            case PANORAMA: return "Capas mescladas em faixa vertical.";
            case PANORAMA_H: return "Capas mescladas em faixa horizontal.";
            default: return "";
        }
    }

    private static String shapeDesc(ThumbShape shape) {
        switch (shape) {
            case SQUARE: return "Cantos retos, grade justa.";
            case CIRCLE: return "Miniaturas redondas.";
            case SQUIRCLE: return "Quadrado de cantos bem suaves.";
            case ROUNDED: return "Cantos arredondados.";
            case PINTEREST: return "Altas, estilo mural.";
            case FEED: return "Largas, estilo feed.";
            default: return "";
        }
    }

    private static String transitionDesc(TransitionStyle style) {
        switch (style) {
            case FADE: return "Uma mídia surge suavemente sobre a outra.";
            case SLIDE: return "Desliza para o lado ao trocar.";
            case ZOOM: return "Aproxima ao trocar de mídia.";
            case FLIP: return "Vira como uma página.";
            case NONE: return "Troca instantânea, sem animação.";
            default: return "";
        }
    }

    // ------------------------------------------------------------------
    // Views desenhadas à mão
    // ------------------------------------------------------------------

    /** Pílula liga/desliga nas cores do tema. */
    private static final class TogglePill extends View {
        private final boolean on;
        private final int onColor;
        private final int offColor;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        TogglePill(Context context, boolean on, int onColor, int offColor) {
            super(context);
            this.on = on;
            this.onColor = onColor;
            this.offColor = offColor;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(on ? onColor : offColor);
            canvas.drawRoundRect(new RectF(0, 0, w, h), h / 2f, h / 2f, paint);
            float knobR = h / 2f - Ui.dp(getContext(), 3);
            float knobX = on ? w - h / 2f : h / 2f;
            paint.setColor(0xFFFFFFFF);
            canvas.drawCircle(knobX, h / 2f, knobR, paint);
        }
    }

    /** Prévia do formato da miniatura, desenhada na cor de destaque. */
    private static final class ShapePreview extends View {
        private final ThumbShape shape;
        private final int color;
        private final int color2;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        ShapePreview(Context context, ThumbShape shape, int color, int color2) {
            super(context);
            this.shape = shape;
            this.color = color;
            this.color2 = color2;
            int size = Ui.dp(context, 44);
            setLayoutParams(new LinearLayout.LayoutParams(size, size));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            float pad = Ui.dp(getContext(), 3);
            RectF rect = new RectF(pad, pad, w - pad, h - pad);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            switch (shape) {
                case CIRCLE:
                    canvas.drawOval(rect, paint);
                    break;
                case SQUIRCLE:
                    float r = Math.min(w, h) * 0.38f;
                    canvas.drawRoundRect(rect, r, r, paint);
                    break;
                case ROUNDED:
                    float rr = Math.min(w, h) * 0.22f;
                    canvas.drawRoundRect(rect, rr, rr, paint);
                    break;
                case PINTEREST: {
                    RectF tall = new RectF(w * 0.22f, pad, w * 0.78f, h - pad);
                    float tr = Math.min(w, h) * 0.16f;
                    canvas.drawRoundRect(tall, tr, tr, paint);
                    break;
                }
                case FEED: {
                    RectF wide = new RectF(pad, h * 0.20f, w - pad, h * 0.80f);
                    float wr = Math.min(w, h) * 0.16f;
                    canvas.drawRoundRect(wide, wr, wr, paint);
                    break;
                }
                case SQUARE:
                default:
                    canvas.drawRect(rect, paint);
                    break;
            }
            // Um toque da segunda cor, como uma foto dentro do recorte.
            paint.setColor(ThemeEngine.withAlpha(color2, 0.55f));
            canvas.drawCircle(w * 0.66f, h * 0.34f, Math.min(w, h) * 0.13f, paint);
        }
    }
}
