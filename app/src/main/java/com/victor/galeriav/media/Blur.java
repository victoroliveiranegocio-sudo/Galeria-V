package com.victor.galeriav.media;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;

import java.util.ArrayList;
import java.util.List;

/**
 * Desfoque gaussiano próprio (sem RenderScript, removido do Android) e
 * composição de panorama com junções mescladas.
 *
 * <p>O gaussiano é aproximado por três passadas de box blur (janela
 * deslizante, custo linear no número de pixels), que é a aproximação
 * clássica e visualmente equivalente. Para raios grandes a imagem é
 * reduzida antes, borrada e ampliada com filtragem bilinear, o que é
 * muito mais rápido e ainda mais suave.</p>
 */
public final class Blur {

    private Blur() {
    }

    /**
     * Retorna uma NOVA imagem borrada; a original nunca é alterada nem
     * reciclada. Raio {@code <= 0} devolve uma cópia fiel.
     *
     * @param src    imagem de origem
     * @param radius raio do desfoque em pixels (limitado a 100)
     */
    public static Bitmap gaussian(Bitmap src, int radius) {
        if (src == null || src.isRecycled()) {
            return null;
        }
        Bitmap base = src;
        boolean ownBase = false;
        if (src.getConfig() != Bitmap.Config.ARGB_8888) {
            // Bitmaps HARDWARE/ALPHA_8/RGB_565 não permitem ler pixels direito.
            Bitmap converted = src.copy(Bitmap.Config.ARGB_8888, false);
            if (converted == null) {
                return null;
            }
            base = converted;
            ownBase = true;
        }
        try {
            if (radius <= 0) {
                return base.copy(Bitmap.Config.ARGB_8888, true);
            }
            int r = Math.min(radius, 100);

            // Reduz antes de borrar quando o raio é grande: o resultado
            // ampliado fica suave e o custo cai quadraticamente.
            int factor = 1;
            if (r > 8) {
                factor = Math.min(6, r / 6);
                // Não reduzir imagens já pequenas a ponto de perder a forma.
                while (factor > 1
                        && (base.getWidth() / factor < 8 || base.getHeight() / factor < 8)) {
                    factor--;
                }
            }
            Bitmap work = base;
            boolean ownWork = false;
            if (factor > 1) {
                int sw = Math.max(1, base.getWidth() / factor);
                int sh = Math.max(1, base.getHeight() / factor);
                work = Bitmap.createScaledBitmap(base, sw, sh, true);
                ownWork = work != base;
            }
            int workRadius = Math.max(1, Math.round((float) r / factor));
            Bitmap blurred = boxBlurApprox(work, workRadius);
            if (ownWork && work != blurred) {
                work.recycle();
            }
            if (blurred == null) {
                return null;
            }
            if (factor > 1) {
                int upW = base.getWidth();
                int upH = base.getHeight();
                int maxDim = Math.max(upW, upH);
                if (maxDim > 1440) {
                    float k = 1440f / maxDim;
                    upW = Math.max(1, Math.round(upW * k));
                    upH = Math.max(1, Math.round(upH * k));
                }
                Bitmap up = Bitmap.createScaledBitmap(
                        blurred, upW, upH, true);
                if (up != blurred) {
                    blurred.recycle();
                }
                return up;
            }
            return blurred;
        } finally {
            if (ownBase) {
                base.recycle();
            }
        }
    }

    /**
     * Compõe até 4 imagens em um panorama de {@code w x h}.
     *
     * <p>{@code horizontal=true}: faixas lado a lado ao longo da largura.
     * {@code false}: faixas empilhadas ao longo da altura. Cada imagem é
     * recortada para preencher sua faixa estendida e entra com um gradiente
     * de alfa real (transparência de verdade, via DST_IN) sobre a anterior;
     * depois a faixa da junção recebe ainda um desfoque gaussiano aplicado
     * com máscara em sino, para a costura sumir.</p>
     *
     * <p>Sem imagens válidas, devolve um fundo sólido escuro do tamanho
     * pedido (nunca {@code null} com dimensões válidas).</p>
     */
    public static Bitmap panorama(List<Bitmap> imgs, int w, int h, boolean horizontal) {
        if (w <= 0 || h <= 0) {
            return null;
        }
        List<Bitmap> valid = new ArrayList<Bitmap>();
        if (imgs != null) {
            for (int i = 0; i < imgs.size() && valid.size() < 4; i++) {
                Bitmap b = imgs.get(i);
                if (b != null && !b.isRecycled() && b.getWidth() > 0 && b.getHeight() > 0) {
                    valid.add(b);
                }
            }
        }
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        if (valid.isEmpty()) {
            canvas.drawColor(0xFF20242A);
            return out;
        }

        int n = valid.size();
        float axis = horizontal ? w : h;
        float cross = horizontal ? h : w;
        float segment = axis / n;
        // Zona de mesclagem centrada em cada fronteira entre faixas.
        float feather = Math.min(segment * 0.55f, cross * 0.9f);
        if (n == 1) {
            feather = 0f;
        }

        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        for (int i = 0; i < n; i++) {
            float start = i * segment;
            float drawStart = (i == 0) ? 0f : start - feather / 2f;
            float drawEnd = (i == n - 1) ? axis : (i + 1) * segment + feather / 2f;
            RectF dst = horizontal
                    ? new RectF(drawStart, 0f, drawEnd, h)
                    : new RectF(0f, drawStart, w, drawEnd);
            Bitmap src = valid.get(i);
            Rect srcRect = centerCropRect(src.getWidth(), src.getHeight(),
                    dst.width(), dst.height());

            if (i == 0 || feather < 2f) {
                canvas.drawBitmap(src, srcRect, dst, paint);
            } else {
                // Camada própria: desenha a imagem e apaga a borda inicial
                // com gradiente de alfa, revelando a faixa anterior por baixo.
                int save = canvas.saveLayer(dst, null);
                canvas.drawBitmap(src, srcRect, dst, paint);
                float rampEnd = start + feather / 2f;
                LinearGradient gradient = horizontal
                        ? new LinearGradient(drawStart, 0f, rampEnd, 0f,
                                0x00000000, 0xFF000000, Shader.TileMode.CLAMP)
                        : new LinearGradient(0f, drawStart, 0f, rampEnd,
                                0x00000000, 0xFF000000, Shader.TileMode.CLAMP);
                Paint mask = new Paint();
                mask.setShader(gradient);
                mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
                canvas.drawRect(dst, mask);
                canvas.restoreToCount(save);
            }
        }

        // Desfoque gaussiano só nas junções, com máscara em sino (forte no
        // centro da costura, zero nas bordas da faixa) para não criar nova
        // costura onde o borrão termina.
        if (n > 1 && feather >= 6f) {
            int blurRadius = Math.max(2, Math.min(14, Math.round(feather / 8f)));
            for (int i = 1; i < n; i++) {
                float boundary = i * segment;
                int bandStart = Math.max(0, Math.round(boundary - feather / 2f));
                int bandEnd = Math.min((int) axis, Math.round(boundary + feather / 2f));
                int bandLen = bandEnd - bandStart;
                if (bandLen < 4) {
                    continue;
                }
                Bitmap band = horizontal
                        ? Bitmap.createBitmap(out, bandStart, 0, bandLen, h)
                        : Bitmap.createBitmap(out, 0, bandStart, w, bandLen);
                Bitmap blurredBand = gaussian(band, blurRadius);
                band.recycle();
                if (blurredBand == null) {
                    continue;
                }
                RectF bandRect = horizontal
                        ? new RectF(bandStart, 0f, bandEnd, h)
                        : new RectF(0f, bandStart, w, bandEnd);
                int save = canvas.saveLayer(bandRect, null);
                canvas.drawBitmap(blurredBand, bandRect.left, bandRect.top, paint);
                int[] colors = new int[]{0x00000000, 0xD9000000, 0x00000000};
                float[] positions = new float[]{0f, 0.5f, 1f};
                LinearGradient tent = horizontal
                        ? new LinearGradient(bandStart, 0f, bandEnd, 0f,
                                colors, positions, Shader.TileMode.CLAMP)
                        : new LinearGradient(0f, bandStart, 0f, bandEnd,
                                colors, positions, Shader.TileMode.CLAMP);
                Paint mask = new Paint();
                mask.setShader(tent);
                mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
                canvas.drawRect(bandRect, mask);
                canvas.restoreToCount(save);
                blurredBand.recycle();
            }
        }
        return out;
    }

    /** Retângulo central da origem com a proporção do destino (preencher). */
    public static Rect centerCropRect(int srcW, int srcH, float dstW, float dstH) {
        if (srcW <= 0 || srcH <= 0 || dstW <= 0f || dstH <= 0f) {
            return new Rect(0, 0, Math.max(1, srcW), Math.max(1, srcH));
        }
        float srcRatio = (float) srcW / srcH;
        float dstRatio = dstW / dstH;
        int cropW = srcW;
        int cropH = srcH;
        if (srcRatio > dstRatio) {
            cropW = Math.max(1, Math.round(srcH * dstRatio));
        } else {
            cropH = Math.max(1, Math.round(srcW / dstRatio));
        }
        int x = (srcW - cropW) / 2;
        int y = (srcH - cropH) / 2;
        return new Rect(x, y, x + cropW, y + cropH);
    }

    // ------------------------------------------------------------------
    // Box blur aproximando gaussiana
    // ------------------------------------------------------------------

    /**
     * Três passadas de box blur cujos raios seguem a receita de Kovesi para
     * aproximar uma gaussiana de sigma = radius/2.
     */
    private static Bitmap boxBlurApprox(Bitmap src, int radius) {
        int w = src.getWidth();
        int h = src.getHeight();
        int[] pixels = new int[w * h];
        src.getPixels(pixels, 0, w, 0, 0, w, h);
        premultiply(pixels);

        int[] radii = boxRadiiForGaussian(radius / 2f, 3);
        int[] tmp = new int[w * h];
        for (int i = 0; i < radii.length; i++) {
            int r = radii[i];
            if (r < 1) {
                continue;
            }
            boxBlurHorizontal(pixels, tmp, w, h, r);
            boxBlurVertical(tmp, pixels, w, h, r);
        }
        unpremultiply(pixels);

        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        out.setPixels(pixels, 0, w, 0, 0, w, h);
        return out;
    }

    private static int[] boxRadiiForGaussian(float sigma, int passes) {
        int[] radii = new int[passes];
        if (sigma < 0.5f) {
            radii[0] = 1;
            return radii;
        }
        float wIdeal = (float) Math.sqrt(12f * sigma * sigma / passes + 1f);
        int wl = (int) Math.floor(wIdeal);
        if (wl % 2 == 0) {
            wl--;
        }
        if (wl < 1) {
            wl = 1;
        }
        int wu = wl + 2;
        float mIdeal = (12f * sigma * sigma - passes * wl * wl
                - 4f * passes * wl - 3f * passes) / (-4f * wl - 4f);
        int m = Math.round(mIdeal);
        for (int i = 0; i < passes; i++) {
            int width = i < m ? wl : wu;
            radii[i] = Math.max(0, (width - 1) / 2);
        }
        return radii;
    }

    /** Passada horizontal com janela deslizante e bordas replicadas. */
    private static void boxBlurHorizontal(int[] src, int[] dst, int w, int h, int r) {
        int window = 2 * r + 1;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            long sumA = 0, sumR = 0, sumG = 0, sumB = 0;
            for (int i = -r; i <= r; i++) {
                int p = src[row + clamp(i, 0, w - 1)];
                sumA += p >>> 24;
                sumR += (p >> 16) & 0xFF;
                sumG += (p >> 8) & 0xFF;
                sumB += p & 0xFF;
            }
            for (int x = 0; x < w; x++) {
                dst[row + x] = pack(sumA / window, sumR / window,
                        sumG / window, sumB / window);
                int leaving = src[row + clamp(x - r, 0, w - 1)];
                int entering = src[row + clamp(x + r + 1, 0, w - 1)];
                sumA += (entering >>> 24) - (leaving >>> 24);
                sumR += ((entering >> 16) & 0xFF) - ((leaving >> 16) & 0xFF);
                sumG += ((entering >> 8) & 0xFF) - ((leaving >> 8) & 0xFF);
                sumB += (entering & 0xFF) - (leaving & 0xFF);
            }
        }
    }

    /** Passada vertical com janela deslizante e bordas replicadas. */
    private static void boxBlurVertical(int[] src, int[] dst, int w, int h, int r) {
        int window = 2 * r + 1;
        for (int x = 0; x < w; x++) {
            long sumA = 0, sumR = 0, sumG = 0, sumB = 0;
            for (int i = -r; i <= r; i++) {
                int p = src[clamp(i, 0, h - 1) * w + x];
                sumA += p >>> 24;
                sumR += (p >> 16) & 0xFF;
                sumG += (p >> 8) & 0xFF;
                sumB += p & 0xFF;
            }
            for (int y = 0; y < h; y++) {
                dst[y * w + x] = pack(sumA / window, sumR / window,
                        sumG / window, sumB / window);
                int leaving = src[clamp(y - r, 0, h - 1) * w + x];
                int entering = src[clamp(y + r + 1, 0, h - 1) * w + x];
                sumA += (entering >>> 24) - (leaving >>> 24);
                sumR += ((entering >> 16) & 0xFF) - ((leaving >> 16) & 0xFF);
                sumG += ((entering >> 8) & 0xFF) - ((leaving >> 8) & 0xFF);
                sumB += (entering & 0xFF) - (leaving & 0xFF);
            }
        }
    }

    private static int clamp(int v, int min, int max) {
        return v < min ? min : (v > max ? max : v);
    }

    private static int pack(long a, long r, long g, long b) {
        return ((int) a << 24) | ((int) r << 16) | ((int) g << 8) | (int) b;
    }

    /**
     * Pré-multiplica pelo alfa para não criar franja escura/colorida nas
     * bordas transparentes (ex.: cantos do círculo/squircle).
     */
    private static void premultiply(int[] pixels) {
        for (int i = 0; i < pixels.length; i++) {
            int p = pixels[i];
            int a = p >>> 24;
            if (a == 255) {
                continue;
            }
            if (a == 0) {
                pixels[i] = 0;
                continue;
            }
            int r = ((p >> 16) & 0xFF) * a / 255;
            int g = ((p >> 8) & 0xFF) * a / 255;
            int b = (p & 0xFF) * a / 255;
            pixels[i] = (a << 24) | (r << 16) | (g << 8) | b;
        }
    }

    private static void unpremultiply(int[] pixels) {
        for (int i = 0; i < pixels.length; i++) {
            int p = pixels[i];
            int a = p >>> 24;
            if (a == 255 || a == 0) {
                if (a == 0) {
                    pixels[i] = 0;
                }
                continue;
            }
            int r = Math.min(255, ((p >> 16) & 0xFF) * 255 / a);
            int g = Math.min(255, ((p >> 8) & 0xFF) * 255 / a);
            int b = Math.min(255, (p & 0xFF) * 255 / a);
            pixels[i] = (a << 24) | (r << 16) | (g << 8) | b;
        }
    }
}
