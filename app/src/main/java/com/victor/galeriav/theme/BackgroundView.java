package com.victor.galeriav.theme;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.ExifInterface;
import android.net.Uri;
import android.util.DisplayMetrics;
import android.view.View;

import com.victor.galeriav.core.AppExecutors;
import com.victor.galeriav.core.Ui;
import com.victor.galeriav.data.Prefs;
import com.victor.galeriav.media.Blur;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Fundo da tela: imagem escolhida pelo usuário, pré-renderizada borrada em
 * cache (um Bitmap só, um pouco maior que a tela), ou gradiente do tema
 * quando não há imagem.
 *
 * <p>No modo AMOLED o preto puro vence o fundo: a imagem escolhida não é
 * desenhada (nem decodificada) e a paralaxe fica desligada, mesmo que
 * haja imagem configurada — ela volta ao sair do AMOLED.</p>
 *
 * <p>A paralaxe usa o acelerômetro com suavização (filtro passa-baixa),
 * linha de base que se adapta devagar (para a posição normal de segurar o
 * celular ser o centro) e deslocamento limitado à margem extra do Bitmap
 * pré-renderizado. Só esta View é invalidada ao mover; nada de redesenhar a
 * tela inteira. Pode ser ligada/desligada por
 * {@link #setParallaxEnabled(boolean)} e pelo ajuste em {@link Prefs}.</p>
 */
public class BackgroundView extends View {

    /** Cache estático de um item: sobrevive à recriação da tela. */
    private static Bitmap cachedBitmap;
    private static String cachedKey;

    private final int marginPx;
    private final Paint bitmapPaint = new Paint(
            Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint gradientPaint = new Paint(Paint.DITHER_FLAG);
    private final Paint overlayPaint = new Paint();

    private Prefs prefs;
    private ThemeEngine.Colors colors;
    private boolean amoled;
    private Bitmap bgBitmap;
    private String currentKey;
    private int loadToken;
    private int renderedForW;
    private int renderedForH;

    private LinearGradient gradient;
    private int gradientW;
    private int gradientH;

    private boolean parallaxEnabled;
    private float offsetX;
    private float offsetY;

    private SensorManager sensorManager;
    private boolean sensorRegistered;
    private boolean baselineReady;
    private float smoothX;
    private float smoothY;
    private float baseX;
    private float baseY;

    private final SensorEventListener sensorListener = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent event) {
            if (!parallaxEnabled || event.values == null || event.values.length < 2) {
                return;
            }
            float x = event.values[0];
            float y = event.values[1];
            if (!baselineReady) {
                smoothX = x;
                smoothY = y;
                baseX = x;
                baseY = y;
                baselineReady = true;
                return;
            }
            // Suavização forte contra tremida da mão...
            smoothX += (x - smoothX) * 0.08f;
            smoothY += (y - smoothY) * 0.08f;
            // ...e linha de base que deriva bem devagar para o centro.
            baseX += (smoothX - baseX) * 0.004f;
            baseY += (smoothY - baseY) * 0.004f;

            float maxShift = marginPx * 0.75f;
            // ~4,5 m/s² de inclinação já satura o deslocamento.
            float newX = clamp(-(smoothX - baseX) / 4.5f * maxShift,
                    -maxShift, maxShift);
            float newY = clamp((smoothY - baseY) / 4.5f * maxShift,
                    -maxShift, maxShift);
            if (Math.abs(newX - offsetX) > 0.5f
                    || Math.abs(newY - offsetY) > 0.5f) {
                offsetX = newX;
                offsetY = newY;
                invalidate();
            }
        }

        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) {
            // Sem uso: a paralaxe não precisa de precisão absoluta.
        }
    };

    public BackgroundView(Context context) {
        super(context);
        marginPx = Math.max(8, Ui.dp(context, 24f));
        overlayPaint.setColor(Color.argb(46, 0, 0, 0));
        colors = ThemeEngine.colors(null);
    }

    /**
     * Relê as preferências: cor do tema, imagem de fundo, desfoque e
     * paralaxe. A imagem é decodificada/borrada fora da thread principal e
     * reaproveitada do cache quando nada mudou.
     */
    public void reload(Prefs newPrefs) {
        prefs = newPrefs;
        colors = ThemeEngine.colors(prefs);
        gradient = null;
        amoled = prefs != null && prefs.amoled();
        if (amoled) {
            // AMOLED vence o fundo: preto puro, sem imagem e sem sensor.
            // O cache estático fica guardado para voltar ao sair do modo.
            loadToken++;
            bgBitmap = null;
            currentKey = null;
            if (parallaxEnabled) {
                setParallaxEnabled(false);
            } else {
                stopSensor();
            }
            offsetX = 0f;
            offsetY = 0f;
            invalidate();
            return;
        }

        boolean wantParallax = prefs != null && prefs.parallax();
        if (wantParallax != parallaxEnabled) {
            setParallaxEnabled(wantParallax);
        } else if (parallaxEnabled && isAttachedToWindow()) {
            startSensor();
        }

        String path = prefs != null ? prefs.backgroundPath() : null;
        if (path == null || path.length() == 0) {
            loadToken++;
            bgBitmap = null;
            currentKey = null;
            invalidate();
            return;
        }
        int blur = prefs != null ? prefs.backgroundBlur() : 18;
        if (blur < 0) {
            blur = 0;
        }
        if (blur > 50) {
            blur = 50;
        }

        int viewW = getWidth();
        int viewH = getHeight();
        if (viewW <= 0 || viewH <= 0) {
            DisplayMetrics metrics = getResources().getDisplayMetrics();
            viewW = metrics.widthPixels;
            viewH = metrics.heightPixels;
        }
        renderedForW = viewW;
        renderedForH = viewH;
        // Carimbo do arquivo na chave: se a imagem for trocada gravando por
        // cima do mesmo caminho, o cache não devolve a antiga.
        String stamp = "";
        try {
            File file = null;
            if (path.startsWith("file://")) {
                String filePath = Uri.parse(path).getPath();
                if (filePath != null) {
                    file = new File(filePath);
                }
            } else if (!path.startsWith("content://")) {
                file = new File(path);
            }
            if (file != null && file.isFile()) {
                stamp = "|" + file.lastModified() + ":" + file.length();
            }
        } catch (Exception ignored) {
        }
        final String key = path + stamp + "|" + blur + "|" + viewW + "x" + viewH;
        if (key.equals(currentKey) && bgBitmap != null && !bgBitmap.isRecycled()) {
            invalidate();
            return;
        }
        synchronized (BackgroundView.class) {
            if (key.equals(cachedKey) && cachedBitmap != null
                    && !cachedBitmap.isRecycled()) {
                bgBitmap = cachedBitmap;
                currentKey = key;
                invalidate();
                return;
            }
        }

        currentKey = key;
        final int token = ++loadToken;
        final Context app = getContext().getApplicationContext();
        final String loadPath = path;
        final int loadBlur = blur;
        final int targetW = viewW + marginPx * 2;
        final int targetH = viewH + marginPx * 2;
        try {
            AppExecutors.io().execute(new Runnable() {
                @Override
                public void run() {
                    Bitmap rendered = renderBackground(app, loadPath,
                            loadBlur, targetW, targetH);
                    if (rendered == null) {
                        // Segunda tentativa em metade do tamanho (memória).
                        rendered = renderBackground(app, loadPath, loadBlur,
                                Math.max(1, targetW / 2),
                                Math.max(1, targetH / 2));
                    }
                    final Bitmap delivered = rendered;
                    AppExecutors.post(new Runnable() {
                        @Override
                        public void run() {
                            if (token != loadToken) {
                                return;
                            }
                            if (delivered != null) {
                                bgBitmap = delivered;
                                synchronized (BackgroundView.class) {
                                    cachedBitmap = delivered;
                                    cachedKey = key;
                                }
                            } else {
                                bgBitmap = null;
                                currentKey = null;
                            }
                            invalidate();
                        }
                    });
                }
            });
        } catch (Exception e) {
            // Sem executor: fica no gradiente do tema.
            bgBitmap = null;
            currentKey = null;
            invalidate();
        }
    }

    public void setParallaxEnabled(boolean enabled) {
        // No AMOLED não há imagem para deslocar: paralaxe sempre desligada.
        parallaxEnabled = enabled && !amoled;
        if (parallaxEnabled) {
            if (isAttachedToWindow()) {
                startSensor();
            }
        } else {
            stopSensor();
            if (offsetX != 0f || offsetY != 0f) {
                offsetX = 0f;
                offsetY = 0f;
                invalidate();
            }
        }
    }

    /** Começa a ouvir o acelerômetro (se a paralaxe estiver ligada). */
    public void startSensor() {
        if (amoled || !parallaxEnabled || sensorRegistered) {
            return;
        }
        if (sensorManager == null) {
            Object service = getContext().getSystemService(Context.SENSOR_SERVICE);
            if (service instanceof SensorManager) {
                sensorManager = (SensorManager) service;
            }
        }
        if (sensorManager == null) {
            return;
        }
        Sensor accelerometer = sensorManager.getDefaultSensor(
                Sensor.TYPE_ACCELEROMETER);
        if (accelerometer == null) {
            return;
        }
        baselineReady = false;
        sensorRegistered = sensorManager.registerListener(sensorListener,
                accelerometer, SensorManager.SENSOR_DELAY_UI,
                AppExecutors.main());
    }

    public void stopSensor() {
        if (sensorRegistered && sensorManager != null) {
            sensorManager.unregisterListener(sensorListener);
        }
        sensorRegistered = false;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (parallaxEnabled) {
            startSensor();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        stopSensor();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        gradient = null;
        if (!amoled && prefs != null && w > 0 && h > 0 && (w != oldw || h != oldh)) {
            String path = prefs.backgroundPath();
            // Só pré-renderiza de novo em mudança grande (rotação, janela
            // dividida); diferença pequena a margem do Bitmap absorve.
            boolean bigChange = renderedForW <= 0 || renderedForH <= 0
                    || Math.abs(w - renderedForW) > Math.max(marginPx * 2, w / 4)
                    || Math.abs(h - renderedForH) > Math.max(marginPx * 2, h / 4);
            if (path != null && path.length() > 0 && bigChange) {
                reload(prefs);
            }
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        if (amoled) {
            // Preto puro, mesmo se um bitmap antigo ainda estiver por aí.
            canvas.drawColor(Color.BLACK);
            return;
        }
        Bitmap bitmap = bgBitmap;
        if (bitmap != null && !bitmap.isRecycled()) {
            // Bitmap pré-renderizado maior que a tela: a margem absorve a
            // paralaxe sem revelar borda. Se veio menor (tentativa de
            // memória), centraliza escalando para cobrir.
            if (bitmap.getWidth() >= w && bitmap.getHeight() >= h) {
                float left = (w - bitmap.getWidth()) / 2f + offsetX;
                float top = (h - bitmap.getHeight()) / 2f + offsetY;
                canvas.drawBitmap(bitmap, left, top, bitmapPaint);
            } else {
                float scale = Math.max((float) (w + marginPx * 2) / bitmap.getWidth(),
                        (float) (h + marginPx * 2) / bitmap.getHeight());
                float drawW = bitmap.getWidth() * scale;
                float drawH = bitmap.getHeight() * scale;
                float left = (w - drawW) / 2f + offsetX;
                float top = (h - drawH) / 2f + offsetY;
                canvas.save();
                canvas.translate(left, top);
                canvas.scale(scale, scale);
                canvas.drawBitmap(bitmap, 0f, 0f, bitmapPaint);
                canvas.restore();
            }
            // Véu leve para o texto continuar legível sobre qualquer foto.
            canvas.drawRect(0f, 0f, w, h, overlayPaint);
            return;
        }

        // Sem imagem: gradiente diagonal do tema.
        if (gradient == null || gradientW != w || gradientH != h) {
            ThemeEngine.Colors c = colors != null ? colors : ThemeEngine.colors(prefs);
            int[] stops = new int[]{
                    c.bg,
                    ThemeEngine.mix(c.bg, c.accent2, 0.45f),
                    ThemeEngine.mix(c.bg, c.accent, 0.65f)
            };
            float[] positions = new float[]{0f, 0.55f, 1f};
            gradient = new LinearGradient(0f, 0f, w, h,
                    stops, positions, Shader.TileMode.CLAMP);
            gradientW = w;
            gradientH = h;
        }
        gradientPaint.setShader(gradient);
        canvas.drawRect(0f, 0f, w, h, gradientPaint);
        gradientPaint.setShader(null);
    }

    // ------------------------------------------------------------------
    // Pré-renderização do fundo (fora da thread principal)
    // ------------------------------------------------------------------

    private static Bitmap renderBackground(Context app, String path, int blur,
                                           int targetW, int targetH) {
        try {
            Bitmap source = decodeCover(app, path, targetW, targetH);
            if (source == null) {
                return null;
            }
            Bitmap blurred = blur > 0 ? Blur.gaussian(source, blur) : source;
            if (blurred == null) {
                if (source != null) {
                    source.recycle();
                }
                return null;
            }
            if (blurred != source) {
                source.recycle();
            }
            Bitmap out = Bitmap.createBitmap(targetW, targetH,
                    Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(out);
            Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
            Rect srcRect = Blur.centerCropRect(
                    blurred.getWidth(), blurred.getHeight(), targetW, targetH);
            canvas.drawBitmap(blurred, srcRect,
                    new RectF(0f, 0f, targetW, targetH), paint);
            blurred.recycle();
            return out;
        } catch (OutOfMemoryError e) {
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Decodifica amostrado para cobrir o alvo, com EXIF aplicado. */
    private static Bitmap decodeCover(Context app, String path,
                                      int targetW, int targetH) {
        int orientation = ExifInterface.ORIENTATION_NORMAL;
        InputStream in = openStream(app, path);
        if (in != null) {
            try {
                orientation = new ExifInterface(in).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL);
            } catch (Exception ignored) {
            } finally {
                closeQuietly(in);
            }
        }
        boolean swapped = orientation == ExifInterface.ORIENTATION_ROTATE_90
                || orientation == ExifInterface.ORIENTATION_ROTATE_270
                || orientation == ExifInterface.ORIENTATION_TRANSPOSE
                || orientation == ExifInterface.ORIENTATION_TRANSVERSE;

        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        in = openStream(app, path);
        if (in == null) {
            return null;
        }
        try {
            BitmapFactory.decodeStream(in, null, bounds);
        } catch (Exception e) {
            return null;
        } finally {
            closeQuietly(in);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null;
        }
        int srcW = swapped ? bounds.outHeight : bounds.outWidth;
        int srcH = swapped ? bounds.outWidth : bounds.outHeight;
        int sample = 1;
        while (srcW / (sample * 2) >= targetW
                && srcH / (sample * 2) >= targetH) {
            sample *= 2;
        }
        // Teto de pixels: foto altíssima/larguíssima nunca decodifica
        // inteira só porque uma dimensão não passa no teste acima.
        while ((long) (srcW / sample) * (srcH / sample) > 4000000L
                || srcW / sample > 2560 || srcH / sample > 2560) {
            sample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        in = openStream(app, path);
        if (in == null) {
            return null;
        }
        Bitmap decoded;
        try {
            decoded = BitmapFactory.decodeStream(in, null, opts);
        } catch (Exception e) {
            decoded = null;
        } finally {
            closeQuietly(in);
        }
        if (decoded == null) {
            return null;
        }
        Matrix matrix = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_ROTATE_90:
                matrix.postRotate(90f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                matrix.postRotate(180f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                matrix.postRotate(270f);
                break;
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                matrix.postScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                matrix.postScale(1f, -1f);
                break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                matrix.postRotate(90f);
                matrix.postScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                matrix.postRotate(270f);
                matrix.postScale(-1f, 1f);
                break;
            default:
                return decoded;
        }
        try {
            Bitmap rotated = Bitmap.createBitmap(decoded, 0, 0,
                    decoded.getWidth(), decoded.getHeight(), matrix, true);
            if (rotated != decoded) {
                decoded.recycle();
            }
            return rotated;
        } catch (Exception e) {
            return decoded;
        }
    }

    private static InputStream openStream(Context app, String path) {
        try {
            if (path.startsWith("content://")) {
                return app.getContentResolver().openInputStream(Uri.parse(path));
            }
            if (path.startsWith("file://")) {
                String filePath = Uri.parse(path).getPath();
                return filePath != null
                        ? new FileInputStream(new File(filePath)) : null;
            }
            return new FileInputStream(new File(path));
        } catch (Exception e) {
            return null;
        }
    }

    private static void closeQuietly(InputStream in) {
        if (in != null) {
            try {
                in.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static float clamp(float v, float min, float max) {
        return v < min ? min : (v > max ? max : v);
    }
}
