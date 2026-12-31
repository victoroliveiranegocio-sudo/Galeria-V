package com.victor.galeriav.core;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.widget.TextView;

import com.victor.galeriav.data.FontStore;
import com.victor.galeriav.data.Prefs;
import com.victor.galeriav.domain.MediaItem;

/**
 * Ajudantes de interface programática: medidas, textos já com a fonte
 * escolhida pelo usuário, sombra de legibilidade e fundos arredondados.
 */
public final class Ui {

    private Ui() {
    }

    /** Converte dp para pixels na densidade da tela. */
    public static int dp(Context context, float value) {
        float density = context.getResources().getDisplayMetrics().density;
        return Math.round(value * density);
    }

    /**
     * TextView pronta: tamanho em sp, cor dada e a fonte instalada que o
     * usuário escolheu (quando já está em cache; se não estiver, o
     * carregamento é agendado em segundo plano e os próximos textos a usam,
     * para nunca interpretar arquivo de fonte na thread principal).
     */
    public static TextView text(Context context, String value, float sp, int color) {
        TextView tv = new TextView(context);
        tv.setText(value == null ? "" : value);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        String fontName = Prefs.get(context).fontName();
        if (!fontName.isEmpty()) {
            Typeface tf = FontStore.cachedTypeface(fontName);
            if (tf != null) {
                tv.setTypeface(tf);
            } else {
                FontStore.preload(context, fontName);
            }
        }
        return tv;
    }

    /**
     * Sombra projetada para baixo, com desfoque e 50% de transparência
     * (alfa 0x80), para o texto continuar legível sobre fotos e sobre a
     * imagem de fundo. No AMOLED não há sombra: o fundo é preto puro e
     * qualquer halo só sujaria os pixels desligados.
     * Não mexe na cor do texto: quem chama decide (Prefs.fontColor).
     */
    public static void applyTextShadow(TextView tv, boolean amoled) {
        if (tv == null) {
            return;
        }
        if (amoled) {
            tv.setShadowLayer(0f, 0f, 0f, 0x00000000);
        } else {
            Context context = tv.getContext();
            tv.setShadowLayer(dp(context, 6f), 0f, dp(context, 2f), 0x80000000);
        }
    }

    /** Fundo sólido arredondado (cartões, véus, botões de lista). */
    public static GradientDrawable rounded(int color, float radiusDp, Context context) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setColor(color);
        drawable.setCornerRadius(dp(context, radiusDp));
        return drawable;
    }

    /** "1,4 MB", "850 B"... (mesma regra do domínio). */
    public static String humanSize(long bytes) {
        return MediaItem.humanSize(bytes);
    }

    /** "31/12/2026 16:36" a partir de segundos desde a época. */
    public static String humanDate(long sec) {
        return MediaItem.humanDate(sec);
    }
}
