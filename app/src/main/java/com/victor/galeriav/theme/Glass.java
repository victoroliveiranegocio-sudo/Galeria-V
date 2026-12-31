package com.victor.galeriav.theme;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;
import android.view.animation.Interpolator;
import android.view.animation.OvershootInterpolator;

import com.victor.galeriav.core.Ui;
import com.victor.galeriav.media.Blur;

/**
 * Linguagem de vidro (Liquid Glass) do lote 1.05: superfícies
 * translúcidas tingidas pelo tema, brilho especular suave vindo do
 * topo, borda luminosa fina e cantos bem arredondados, flutuando
 * sobre o fundo desfocado/paralaxe.
 *
 * <p>Performance (prioridade do Victor): o desfoque de verdade
 * (frosted) só acontece uma vez, ao abrir uma janela flutuante, a
 * partir de um retrato reduzido da tela borrado e guardado como
 * fundo do cartão ({@link #frostedBackdrop}). Superfícies que rolam
 * (cartões de pasta, configurações, grades) usam o vidro translúcido
 * sem blur por quadro — gradiente + especular + borda — para nunca
 * travar a rolagem no POCO. No AMOLED o vidro é escuro sobre preto
 * puro, sem tingimento.</p>
 */
public final class Glass {

    private Glass() {
    }

    /** Raio padrão dos cartões de vidro (cantos bem arredondados). */
    public static final float CARD_RADIUS_DP = 28f;
    /** Raio das janelas flutuantes. */
    public static final float WINDOW_RADIUS_DP = 32f;

    /**
     * Vidro translúcido arredondado: gradiente diagonal do tom do
     * tema, véu especular branco descendo do topo e borda luminosa.
     * {@code strength} 0..1 controla a opacidade (janela > cartão).
     */
    public static Drawable drawable(Context ctx, ThemeEngine.Colors colors,
                                    float radiusDp, float strength) {
        float s = strength < 0f ? 0f : (strength > 1f ? 1f : strength);
        int radius = Ui.dp(ctx, radiusDp);

        GradientDrawable base = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{topColor(colors, s), bottomColor(colors, s)});
        base.setShape(GradientDrawable.RECTANGLE);
        base.setCornerRadius(radius);

        // Brilho especular: luz branca suave no topo, sumindo no meio.
        GradientDrawable specular = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{ThemeEngine.withAlpha(Color.WHITE,
                        colors.amoled ? 0.10f : 0.22f),
                        ThemeEngine.withAlpha(Color.WHITE, 0f)});
        specular.setShape(GradientDrawable.RECTANGLE);
        specular.setCornerRadius(radius);

        // Borda luminosa fina (o fio de luz do vidro), com um toque
        // do acento da harmonia fora do AMOLED.
        GradientDrawable rim = new GradientDrawable();
        rim.setShape(GradientDrawable.RECTANGLE);
        rim.setColor(Color.TRANSPARENT);
        rim.setCornerRadius(radius);
        rim.setStroke(Math.max(1, Ui.dp(ctx, 1f)),
                colors.amoled
                        ? ThemeEngine.withAlpha(Color.WHITE, 0.20f)
                        : ThemeEngine.withAlpha(
                                ThemeEngine.mix(Color.WHITE, colors.accent, 0.35f), 0.55f));

        return new LayerDrawable(new Drawable[]{base, specular, rim});
    }

    /** Vidro circular (botão de três traços, ícone de girar, selos). */
    public static Drawable circle(Context ctx, ThemeEngine.Colors colors, float strength) {
        float s = strength < 0f ? 0f : (strength > 1f ? 1f : strength);
        GradientDrawable base = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{topColor(colors, s), bottomColor(colors, s)});
        base.setShape(GradientDrawable.OVAL);

        GradientDrawable specular = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{ThemeEngine.withAlpha(Color.WHITE,
                        colors.amoled ? 0.12f : 0.30f),
                        ThemeEngine.withAlpha(Color.WHITE, 0f)});
        specular.setShape(GradientDrawable.OVAL);

        GradientDrawable rim = new GradientDrawable();
        rim.setShape(GradientDrawable.OVAL);
        rim.setColor(Color.TRANSPARENT);
        rim.setStroke(Math.max(1, Ui.dp(ctx, 1f)),
                colors.amoled
                        ? ThemeEngine.withAlpha(Color.WHITE, 0.22f)
                        : ThemeEngine.withAlpha(
                                ThemeEngine.mix(Color.WHITE, colors.accent, 0.3f), 0.6f));

        return new LayerDrawable(new Drawable[]{base, specular, rim});
    }

    /**
     * Só o aro do vidro (especular + borda luminosa, centro
     * transparente) para pôr como foreground sobre foto: cartão de
     * pasta panorama e miniaturas ganham o fio de luz sem véu por
     * cima da imagem. Custo zero por quadro além do desenho.
     */
    public static Drawable rim(Context ctx, ThemeEngine.Colors colors, float radiusDp) {
        int radius = Ui.dp(ctx, radiusDp);
        GradientDrawable specular = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{ThemeEngine.withAlpha(Color.WHITE,
                        colors.amoled ? 0.08f : 0.16f),
                        ThemeEngine.withAlpha(Color.WHITE, 0f),
                        ThemeEngine.withAlpha(Color.WHITE, 0f)});
        specular.setShape(GradientDrawable.RECTANGLE);
        specular.setCornerRadius(radius);
        GradientDrawable rim = new GradientDrawable();
        rim.setShape(GradientDrawable.RECTANGLE);
        rim.setColor(Color.TRANSPARENT);
        rim.setCornerRadius(radius);
        rim.setStroke(Math.max(1, Ui.dp(ctx, 1f)),
                colors.amoled
                        ? ThemeEngine.withAlpha(Color.WHITE, 0.18f)
                        : ThemeEngine.withAlpha(Color.WHITE, 0.45f));
        return new LayerDrawable(new Drawable[]{specular, rim});
    }

    /** Sombra difusa de camada flutuante (elevação suave). */
    public static void elevate(View view, Context ctx, float dp) {
        view.setElevation(Ui.dp(ctx, dp));
    }

    /**
     * Frosted de verdade para janela flutuante: retrato da tela
     * reduzido a 1/8, borrado uma única vez e usado como fundo do
     * cartão, sob o véu de vidro tingido. Custo pago só na abertura;
     * nada é borrado por quadro. Devolve null se não der para
     * capturar (o chamador usa só o vidro translúcido).
     */
    public static Drawable frostedBackdrop(Context ctx, View root,
                                           ThemeEngine.Colors colors,
                                           float radiusDp) {
        if (root == null || root.getWidth() <= 0 || root.getHeight() <= 0) {
            return null;
        }
        try {
            int scale = 8;
            int w = Math.max(1, root.getWidth() / scale);
            int h = Math.max(1, root.getHeight() / scale);
            Bitmap shot = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(shot);
            canvas.scale(1f / scale, 1f / scale);
            root.draw(canvas);
            Bitmap blurred = Blur.gaussian(shot, 6);
            if (blurred == null) {
                shot.recycle();
                return null;
            }
            if (blurred != shot) {
                shot.recycle();
            }
            BitmapDrawable backdrop = new BitmapDrawable(
                    ctx.getResources(), blurred);
            backdrop.setGravity(android.view.Gravity.FILL);
            // Cantos recortados pelo outline do cartão no chamador
            // (clipToOutline); por cima vai o véu de vidro tingido.
            Drawable glass = drawable(ctx, colors, radiusDp, 0.62f);
            return new LayerDrawable(new Drawable[]{backdrop, glass});
        } catch (Exception e) {
            return null;
        }
    }

    /** Curva elástica (spring) das entradas de janela/mídia. */
    public static Interpolator spring() {
        return new OvershootInterpolator(1.1f);
    }

    /** Entrada elástica: escala + fade com leve overshoot, como no iOS. */
    public static void springIn(View view, float fromScale, long durationMs) {
        view.setAlpha(0f);
        view.setScaleX(fromScale);
        view.setScaleY(fromScale);
        view.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(durationMs)
                .setInterpolator(spring())
                .start();
    }

    // ------------------------------------------------------------------

    private static int topColor(ThemeEngine.Colors colors, float strength) {
        if (colors.amoled) {
            // Vidro escuro sobre preto puro, sem tingimento.
            return ThemeEngine.withAlpha(0xFF232328, 0.55f + 0.35f * strength);
        }
        int tinted = ThemeEngine.mix(colors.card, Color.WHITE, 0.16f);
        tinted = ThemeEngine.mix(tinted, colors.accent, 0.10f);
        return ThemeEngine.withAlpha(tinted, 0.42f + 0.38f * strength);
    }

    private static int bottomColor(ThemeEngine.Colors colors, float strength) {
        if (colors.amoled) {
            return ThemeEngine.withAlpha(0xFF0B0B0D, 0.68f + 0.28f * strength);
        }
        int tinted = ThemeEngine.mix(colors.card, colors.accent, 0.12f);
        return ThemeEngine.withAlpha(tinted, 0.58f + 0.34f * strength);
    }
}
