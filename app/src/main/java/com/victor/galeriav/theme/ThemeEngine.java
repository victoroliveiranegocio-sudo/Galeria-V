package com.victor.galeriav.theme;

import android.graphics.Color;

import com.victor.galeriav.data.Prefs;
import com.victor.galeriav.domain.Harmony;

/**
 * Motor de tema: a partir de uma cor base e de uma harmonia (deslocamentos
 * de matiz em HSV), deriva toda a paleta da interface.
 *
 * <p>O fundo é um tom bem escuro tingido pelo matiz da cor base; no modo
 * AMOLED o fundo é preto puro (pixels desligados), os cartões são cinza
 * neutro bem escuro (sem tingimento) e nenhuma imagem de fundo é desenhada
 * (ver BackgroundView). Acentos vêm dos deslocamentos da harmonia —
 * accent, accent2, accent3 e accent4 são todos usados na interface; na
 * harmonia monocromática (deslocamentos zerados) os acentos viram
 * variações de luminosidade da própria cor, e na complementar o accent3
 * é um tom claro da cor complementar (sem repetir o mesmo matiz).</p>
 */
public final class ThemeEngine {

    private ThemeEngine() {
    }

    /** Paleta resolvida para desenhar uma tela. */
    public static class Colors {
        public int bg;
        public int card;
        public int cardVeil;
        public int accent;
        public int accent2;
        public int accent3;
        /** Quarto acento (quádrupla: 270°; demais: variação distinta). */
        public int accent4;
        public int text;
        public int muted;
        public int veil;
        /** Verdadeiro no modo AMOLED (preto puro vence o fundo). */
        public boolean amoled;
    }

    /** Cor base padrão quando não há preferências (mesmo teal de Prefs). */
    private static final int DEFAULT_BASE = 0xFF0E7C86;

    public static Colors colors(Prefs prefs) {
        int base = prefs != null ? prefs.baseColor() : DEFAULT_BASE;
        Harmony harmony = prefs != null ? prefs.harmony() : null;
        boolean amoled = prefs != null && prefs.amoled();
        int fontColor = prefs != null ? prefs.fontColor() : Color.WHITE;

        float[] hsv = new float[3];
        Color.colorToHSV(base, hsv);
        float hue = hsv[0];
        float sat = hsv[1];
        float val = hsv[2];

        Colors c = new Colors();

        // Acento principal: a cor base, só levantada se for escura demais
        // para aparecer sobre fundo escuro/preto.
        float accentVal = Math.max(val, 0.55f);
        float accentSat = sat < 0.08f ? sat : Math.max(sat, 0.35f);
        c.accent = Color.HSVToColor(255, new float[]{hue, accentSat, accentVal});

        // Acentos secundários a partir dos deslocamentos da harmonia,
        // sem repetir deslocamento (a complementar antiga repetia 180°).
        float[] offsets = harmony != null ? harmony.offsets() : null;
        float[] distinct = new float[3];
        int found = 0;
        if (offsets != null) {
            for (int i = 0; i < offsets.length && found < distinct.length; i++) {
                float off = ((offsets[i] % 360f) + 360f) % 360f;
                if (off < 0.5f || off > 359.5f) {
                    continue;
                }
                boolean dup = false;
                for (int j = 0; j < found; j++) {
                    float prev = ((distinct[j] % 360f) + 360f) % 360f;
                    if (Math.abs(prev - off) < 0.5f) {
                        dup = true;
                        break;
                    }
                }
                if (!dup) {
                    distinct[found++] = offsets[i];
                }
            }
        }
        if (found == 0) {
            // Monocromática: variações de luminosidade da mesma cor.
            c.accent2 = Color.HSVToColor(255, new float[]{
                    hue, Math.max(0f, accentSat * 0.55f),
                    Math.min(1f, accentVal * 1.25f + 0.12f)});
            c.accent3 = Color.HSVToColor(255, new float[]{
                    hue, Math.min(1f, accentSat * 1.1f),
                    Math.max(0.32f, accentVal * 0.6f)});
            c.accent4 = Color.HSVToColor(255, new float[]{
                    hue, Math.max(0f, accentSat * 0.3f),
                    Math.min(1f, accentVal * 1.45f + 0.2f)});
        } else {
            c.accent2 = shiftHue(c.accent, distinct[0]);
            // Complementar (só um deslocamento): accent3 é o tom claro da
            // complementar, distinto do accent2 sem inventar outro matiz.
            c.accent3 = found >= 2
                    ? shiftHue(c.accent, distinct[1])
                    : tint(c.accent2);
            // Quádrupla: accent4 é o 270° de verdade. Nas demais, uma
            // variação distinta (tom escuro do accent3) para o quarto
            // elemento da interface não repetir cor nenhuma.
            c.accent4 = found >= 3
                    ? shiftHue(c.accent, distinct[2])
                    : shade(c.accent3);
        }

        c.amoled = amoled;
        if (amoled) {
            c.bg = Color.BLACK;
            // Cartão neutro bem escuro, sem tingimento do matiz: no
            // AMOLED o preto puro manda e o cartão só se insinua.
            c.card = 0xFF0B0B0D;
        } else {
            c.bg = Color.HSVToColor(255, new float[]{
                    hue, Math.min(sat * 0.55f, 0.38f), 0.09f});
            c.card = Color.HSVToColor(255, new float[]{
                    hue, Math.min(sat * 0.5f, 0.34f), 0.16f});
        }
        // Véu do cartão: translúcido para deixar o fundo aparecer por trás
        // (janelas flutuantes, barras sobre a imagem de fundo).
        c.cardVeil = withAlpha(c.card, 0.78f);
        // Véu de escurecimento atrás de janelas flutuantes.
        c.veil = withAlpha(mix(Color.BLACK, c.bg, 0.35f), 0.52f);

        c.text = fontColor;
        // Texto secundário: cor da fonte puxada para o fundo e translúcida.
        c.muted = withAlpha(mix(fontColor, c.bg, 0.38f), 0.85f);
        return c;
    }

    /**
     * Cores da harmonia para amostras (ex.: tela de esquema de cores), na
     * ordem dos deslocamentos definidos em {@link Harmony#offsets()}.
     * Na monocromática devolve três tons da mesma cor (escuro, base, claro);
     * na complementar, base + complementar + tom claro dela (três cores
     * distintas, espelhando accent/accent2/accent3); na quádrupla, as
     * quatro cores (0°/90°/180°/270°), espelhando accent..accent4.
     */
    public static int[] harmonyColors(int base, Harmony harmony) {
        float[] offsets = harmony != null ? harmony.offsets() : null;
        if (offsets == null || offsets.length == 0) {
            return new int[]{base};
        }
        boolean allZero = true;
        for (int i = 0; i < offsets.length; i++) {
            if (Math.abs(offsets[i]) >= 0.5f) {
                allZero = false;
                break;
            }
        }
        if (allZero) {
            float[] hsv = new float[3];
            Color.colorToHSV(base, hsv);
            int dark = Color.HSVToColor(Color.alpha(base), new float[]{
                    hsv[0], Math.min(1f, hsv[1] * 1.1f),
                    Math.max(0.2f, hsv[2] * 0.6f)});
            int light = Color.HSVToColor(Color.alpha(base), new float[]{
                    hsv[0], Math.max(0f, hsv[1] * 0.5f),
                    Math.min(1f, hsv[2] * 1.2f + 0.15f)});
            return new int[]{dark, base, light};
        }
        // Deslocamentos distintos, na ordem (sem repetir matiz).
        float[] distinct = new float[offsets.length];
        int found = 0;
        for (int i = 0; i < offsets.length; i++) {
            float off = ((offsets[i] % 360f) + 360f) % 360f;
            boolean dup = false;
            for (int j = 0; j < found; j++) {
                float prev = ((distinct[j] % 360f) + 360f) % 360f;
                if (Math.abs(prev - off) < 0.5f) {
                    dup = true;
                    break;
                }
            }
            if (!dup) {
                distinct[found++] = offsets[i];
            }
        }
        if (found == 2) {
            // Complementar: terceira amostra é o tom claro da oposta.
            int complement = shiftHue(base, distinct[1]);
            return new int[]{shiftHue(base, distinct[0]), complement, tint(complement)};
        }
        int[] out = new int[found];
        for (int i = 0; i < found; i++) {
            out[i] = shiftHue(base, distinct[i]);
        }
        return out;
    }

    /** Tom claro da cor (menos saturação, mais valor), mesmo matiz. */
    public static int tint(int color) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        hsv[1] = Math.max(0f, hsv[1] * 0.5f);
        hsv[2] = Math.min(1f, hsv[2] * 1.25f + 0.18f);
        return Color.HSVToColor(Color.alpha(color), hsv);
    }

    /** Tom escuro da cor (mais saturação, menos valor), mesmo matiz. */
    public static int shade(int color) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        hsv[1] = Math.min(1f, hsv[1] * 1.15f + 0.05f);
        hsv[2] = Math.max(0.34f, hsv[2] * 0.62f);
        return Color.HSVToColor(Color.alpha(color), hsv);
    }

    /** Gira o matiz da cor em {@code deg} graus, preservando alfa/S/V. */
    public static int shiftHue(int color, float deg) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        float h = (hsv[0] + deg) % 360f;
        if (h < 0f) {
            h += 360f;
        }
        hsv[0] = h;
        return Color.HSVToColor(Color.alpha(color), hsv);
    }

    /** Mesma cor com alfa {@code alpha} em 0..1. */
    public static int withAlpha(int color, float alpha) {
        float a = alpha < 0f ? 0f : (alpha > 1f ? 1f : alpha);
        return Color.argb(Math.round(a * 255f),
                Color.red(color), Color.green(color), Color.blue(color));
    }

    /** Mistura linear entre duas cores; {@code t=0} é {@code a}, {@code t=1} é {@code b}. */
    public static int mix(int a, int b, float t) {
        float f = t < 0f ? 0f : (t > 1f ? 1f : t);
        int alpha = Math.round(Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * f);
        int red = Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * f);
        int green = Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * f);
        int blue = Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f);
        return Color.argb(alpha, red, green, blue);
    }
}
