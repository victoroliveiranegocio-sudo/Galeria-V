package com.victor.galeriav.ui.sites;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.victor.galeriav.core.Ui;
import com.victor.galeriav.data.FontStore;
import com.victor.galeriav.data.Prefs;
import com.victor.galeriav.theme.ThemeEngine;
import com.victor.galeriav.ui.windows.FloatingWindow;

import java.util.List;

/**
 * Peças visuais compartilhadas das telas de Sites, no mesmo espírito
 * das configurações: cartão translúcido, texto na cor/fonte do usuário
 * com sombra de legibilidade (50% fora do AMOLED, via Ui), ações em
 * texto tocável — sem botões espalhados.
 */
final class SitesUi {

    private SitesUi() {
    }

    /** Cores + fonte resolvidas para desenhar uma tela de Sites. */
    static final class Skin {
        final Prefs prefs;
        final ThemeEngine.Colors colors;
        final Typeface typeface;
        final int fontColor;
        final int muted;

        Skin(Context ctx) {
            prefs = Prefs.get(ctx);
            colors = ThemeEngine.colors(prefs);
            typeface = FontStore.typeface(ctx, prefs.fontName());
            fontColor = prefs.fontColor();
            muted = ThemeEngine.withAlpha(fontColor, 0.65f);
        }
    }

    static Skin skin(Context ctx) {
        return new Skin(ctx);
    }

    /** Texto com fonte, cor e sombra do usuário aplicadas. */
    static TextView text(Context ctx, Skin skin, String value, float sp,
                         int color, boolean bold) {
        TextView view = Ui.text(ctx, value, sp, color);
        if (skin.typeface != null) {
            view.setTypeface(bold
                    ? Typeface.create(skin.typeface, Typeface.BOLD)
                    : skin.typeface);
        } else if (bold) {
            view.setTypeface(Typeface.DEFAULT_BOLD);
        }
        Ui.applyTextShadow(view, skin.prefs.amoled());
        return view;
    }

    /** Cartão translúcido arredondado, como nas configurações. */
    static LinearLayout card(Context ctx, Skin skin) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = Ui.rounded(skin.colors.cardVeil, 24, ctx);
        bg.setStroke(Ui.dp(ctx, 1),
                ThemeEngine.withAlpha(skin.colors.accent, 0.22f));
        card.setBackground(bg);
        card.setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 6),
                Ui.dp(ctx, 6), Ui.dp(ctx, 6));
        return card;
    }

    static View divider(Context ctx, Skin skin) {
        View v = new View(ctx);
        v.setBackgroundColor(ThemeEngine.withAlpha(skin.fontColor, 0.12f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(ctx, 1)));
        lp.leftMargin = Ui.dp(ctx, 14);
        lp.rightMargin = Ui.dp(ctx, 14);
        v.setLayoutParams(lp);
        return v;
    }

    static RippleDrawable ripple(Skin skin) {
        return new RippleDrawable(
                ColorStateList.valueOf(
                        ThemeEngine.withAlpha(skin.colors.accent, 0.18f)),
                null, null);
    }

    /**
     * Linha tocável de lista/janela: glifo opcional, título e subtítulo
     * opcional, chevron opcional. Usada na lista de sites, nas opções
     * do navegador e na escolha da pasta de destino.
     */
    static View row(Context ctx, Skin skin, String glyph, String title,
                    String subtitle, boolean chevron, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Ui.dp(ctx, 54));
        row.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 8),
                Ui.dp(ctx, 14), Ui.dp(ctx, 8));
        row.setBackground(ripple(skin));
        row.setClickable(click != null);
        row.setFocusable(click != null);
        if (click != null) {
            row.setOnClickListener(click);
        }
        row.setContentDescription(subtitle == null || subtitle.isEmpty()
                ? title : title + ", " + subtitle);

        if (glyph != null && !glyph.isEmpty()) {
            TextView badge = text(ctx, skin, glyph, 17, skin.colors.accent, true);
            badge.setGravity(Gravity.CENTER);
            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setShape(GradientDrawable.OVAL);
            badgeBg.setColor(ThemeEngine.withAlpha(skin.colors.accent, 0.16f));
            badgeBg.setStroke(Ui.dp(ctx, 1),
                    ThemeEngine.withAlpha(skin.colors.accent, 0.40f));
            badge.setBackground(badgeBg);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    Ui.dp(ctx, 40), Ui.dp(ctx, 40));
            blp.rightMargin = Ui.dp(ctx, 12);
            row.addView(badge, blp);
        }

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView titleView = text(ctx, skin, title, 16, skin.fontColor, false);
        titleView.setMaxLines(1);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(titleView);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = text(ctx, skin, subtitle, 13, skin.muted, false);
            sub.setMaxLines(1);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(sub);
        }
        row.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (chevron) {
            TextView ch = text(ctx, skin, "›", 20, skin.muted, false);
            ch.setPadding(Ui.dp(ctx, 8), 0, 0, 0);
            row.addView(ch);
        }
        return row;
    }

    /** Uma opção de janela flutuante (título, subtítulo e ação). */
    static final class Option {
        final String glyph;
        final String title;
        final String subtitle;
        final Runnable action;

        Option(String glyph, String title, String subtitle, Runnable action) {
            this.glyph = glyph;
            this.title = title;
            this.subtitle = subtitle;
            this.action = action;
        }
    }

    /**
     * Janela flutuante de opções estilo DrawingV: tocar numa opção
     * fecha a janela e executa a ação.
     */
    static void options(Activity activity, String title, List<Option> options) {
        if (activity == null || options == null || options.isEmpty()) {
            return;
        }
        Skin skin = skin(activity);
        LinearLayout col = new LinearLayout(activity);
        col.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < options.size(); i++) {
            final Option opt = options.get(i);
            if (i > 0) {
                col.addView(divider(activity, skin));
            }
            col.addView(row(activity, skin, opt.glyph, opt.title, opt.subtitle,
                    false, v -> {
                        FloatingWindow.dismissTop(activity);
                        if (opt.action != null) {
                            opt.action.run();
                        }
                    }));
        }
        FloatingWindow.show(activity, title, col);
    }

    /** Campo de texto no tema, para as janelas de salvar/editar site. */
    static EditText field(Context ctx, Skin skin, String hint, String value,
                          int inputType) {
        EditText e = new EditText(ctx);
        e.setHint(hint);
        e.setText(value == null ? "" : value);
        e.setSingleLine(true);
        e.setInputType(inputType);
        e.setTextColor(skin.fontColor);
        e.setHintTextColor(skin.muted);
        e.setTextSize(16);
        if (skin.typeface != null) {
            e.setTypeface(skin.typeface);
        }
        GradientDrawable bg = Ui.rounded(
                ThemeEngine.withAlpha(skin.colors.card, 0.85f), 14, ctx);
        bg.setStroke(Ui.dp(ctx, 1),
                ThemeEngine.withAlpha(skin.colors.accent, 0.35f));
        e.setBackground(bg);
        int padH = Ui.dp(ctx, 14);
        int padV = Ui.dp(ctx, 12);
        e.setPadding(padH, padV, padH, padV);
        e.setSelection(e.getText().length());
        return e;
    }

    /** Ação em texto tocável (o app não usa botões), alinhada à direita. */
    static TextView action(Context ctx, Skin skin, String label, int color,
                           boolean bold, View.OnClickListener click) {
        TextView tv = text(ctx, skin, label, 15, color, bold);
        int padH = Ui.dp(ctx, 14);
        int padV = Ui.dp(ctx, 10);
        tv.setPadding(padH, padV, padH, padV);
        tv.setClickable(true);
        tv.setFocusable(true);
        tv.setBackground(ripple(skin));
        tv.setOnClickListener(click);
        return tv;
    }
}
