package com.victor.galeriav.media;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.media.ExifInterface;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.util.LruCache;
import android.util.Size;
import android.widget.ImageView;

import com.victor.galeriav.core.AppExecutors;
import com.victor.galeriav.data.MediaRepository;
import com.victor.galeriav.domain.MediaItem;
import com.victor.galeriav.domain.ThumbShape;

import java.io.File;
import java.io.FileInputStream;
import java.lang.ref.WeakReference;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Carregador de miniaturas com cache em memória (LRU de 1/8 do heap) e em
 * disco ({@code cacheDir/thumbs}, chave uri+largura+altura+forma).
 *
 * <p>Toda decodificação acontece fora da thread principal, amostrada para o
 * tamanho da célula, respeitando a orientação EXIF. A {@link ImageView}
 * recebe uma tag com a chave do pedido; quando o resultado chega, ele só é
 * aplicado se a tag ainda for a mesma, então células recicladas nunca
 * mostram a miniatura errada. Pedidos repetidos para a mesma chave são
 * agrupados em uma única decodificação.</p>
 *
 * <p>Vídeos usam {@code ContentResolver.loadThumbnail} (API 29+) com
 * reserva para {@link MediaMetadataRetriever}.</p>
 *
 * <p>Formatos: PINTEREST mantém a proporção da célula com cantos
 * arredondados suaves; FEED recorta o centro para uma proporção de feed
 * (entre 4:5 e 1:1) com cantos discretos, centrada na célula.</p>
 *
 * <p>Cancelamento: cada tela pode abrir um escopo com {@link #newScope()}
 * e cancelá-lo ao sair ({@link #cancelScope(int)}); pedidos ainda na fila
 * nem decodificam, e decodificações em curso são abandonadas no próximo
 * ponto de checagem. Célula reciclada para outra mídia também cancela o
 * pedido antigo (a tag da ImageView deixa de bater com a chave).</p>
 */
public final class ThumbLoader {

    private ThumbLoader() {
    }

    private static final int MAX_DIM = 2048;
    private static final int PLACEHOLDER_COLOR = 0xFF20242A;
    private static final long DISK_LIMIT_BYTES = 64L * 1024L * 1024L;
    private static final long DISK_TARGET_BYTES = 48L * 1024L * 1024L;

    private static final LruCache<String, Bitmap> MEMORY = createMemoryCache();
    private static final Map<String, List<Waiter>> PENDING =
            new HashMap<String, List<Waiter>>();
    private static final AtomicInteger DISK_WRITES = new AtomicInteger();
    private static final AtomicInteger NEXT_SCOPE = new AtomicInteger(1);

    /** Quem espera uma miniatura; sabe dizer se ainda quer o resultado. */
    private static final class Waiter {
        final MediaRepository.Callback<Bitmap> callback;
        final int scope;
        final WeakReference<ImageView> viewRef;
        final String key;

        Waiter(MediaRepository.Callback<Bitmap> callback, int scope,
               ImageView view, String key) {
            this.callback = callback;
            this.scope = scope;
            this.viewRef = view != null ? new WeakReference<ImageView>(view) : null;
            this.key = key;
        }

        boolean isLive() {
            if (viewRef == null) {
                return true;
            }
            ImageView view = viewRef.get();
            // Célula reciclada para outra mídia (tag trocou) ou já
            // recolhida: ninguém quer mais esta decodificação.
            return view != null && key.equals(view.getTag());
        }
    }

    /** Novo escopo de cancelamento (um por tela). 0 = sem escopo. */
    public static int newScope() {
        return NEXT_SCOPE.getAndIncrement();
    }

    /**
     * Cancela os pedidos do escopo: quem ainda está na fila não
     * decodifica; quem já decodifica é abandonado na próxima checagem
     * (a decodificação em si não é interrompível). Pedido compartilhado
     * com outra tela viva continua normalmente.
     */
    public static void cancelScope(int scope) {
        if (scope == 0) {
            return;
        }
        synchronized (PENDING) {
            for (List<Waiter> waiting : PENDING.values()) {
                for (int i = waiting.size() - 1; i >= 0; i--) {
                    if (waiting.get(i).scope == scope) {
                        waiting.remove(i);
                    }
                }
            }
        }
    }

    /** Desvincula a célula do pedido atual (ex.: célula podada do masonry). */
    public static void cancel(ImageView view) {
        if (view != null) {
            view.setTag(null);
            view.setImageDrawable(new ColorDrawable(PLACEHOLDER_COLOR));
        }
    }

    private static LruCache<String, Bitmap> createMemoryCache() {
        int maxKb = (int) (Runtime.getRuntime().maxMemory() / 1024L / 8L);
        if (maxKb < 4096) {
            maxKb = 4096;
        }
        if (maxKb > 48 * 1024) {
            maxKb = 48 * 1024;
        }
        return new LruCache<String, Bitmap>(maxKb) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return Math.max(1, value.getByteCount() / 1024);
            }
        };
    }

    // ------------------------------------------------------------------
    // API pública
    // ------------------------------------------------------------------

    /** Miniatura recortada exatamente em {@code w x h} e no formato pedido. */
    public static void into(final ImageView view, MediaItem item,
                            int w, int h, ThumbShape shape) {
        into(view, item, w, h, shape, 0);
    }

    /** Como {@link #into(ImageView, MediaItem, int, int, ThumbShape)}, com escopo cancelável. */
    public static void into(final ImageView view, MediaItem item,
                            int w, int h, ThumbShape shape, int scope) {
        if (view == null) {
            return;
        }
        if (item == null) {
            view.setTag(null);
            view.setImageDrawable(new ColorDrawable(PLACEHOLDER_COLOR));
            return;
        }
        String uri = item.uri != null && item.uri.length() > 0 ? item.uri : item.path;
        boolean video = item.video
                || (item.mime != null && item.mime.startsWith("video/"));
        intoInternal(view, uri, w, h, shape, video, scope);
    }

    /**
     * Como {@link #into(ImageView, MediaItem, int, int, ThumbShape)}, mas a
     * partir de uma uri/caminho solto. Se a decodificação de imagem falhar,
     * tenta como vídeo (útil para capas sem metadados).
     */
    public static void intoUri(ImageView view, String uri,
                               int w, int h, ThumbShape shape) {
        intoUri(view, uri, w, h, shape, 0);
    }

    /** Como {@link #intoUri(ImageView, String, int, int, ThumbShape)}, com escopo cancelável. */
    public static void intoUri(ImageView view, String uri,
                               int w, int h, ThumbShape shape, int scope) {
        if (view == null) {
            return;
        }
        intoInternal(view, uri, w, h, shape, looksLikeVideo(uri), scope);
    }

    /**
     * Carrega a imagem inteira cabendo em {@code w x h} (proporção
     * preservada, sem recorte e sem ampliar além do original). O callback é
     * chamado na thread principal com {@code null} em caso de falha.
     */
    public static void loadBitmap(Context context, String uri, int w, int h,
                                  MediaRepository.Callback<Bitmap> callback) {
        loadBitmap(context, uri, w, h, callback, 0);
    }

    /** Como {@link #loadBitmap(Context, String, int, int, MediaRepository.Callback)}, com escopo. */
    public static void loadBitmap(Context context, String uri, int w, int h,
                                  MediaRepository.Callback<Bitmap> callback, int scope) {
        if (callback == null) {
            return;
        }
        if (context == null || uri == null || uri.length() == 0) {
            deliver(callback, null);
            return;
        }
        int width = clampDim(w, 1024);
        int height = clampDim(h, 1024);
        String key = key(uri, width, height, "FIT");
        Bitmap cached = MEMORY.get(key);
        if (cached != null && !cached.isRecycled()) {
            deliver(callback, cached);
            return;
        }
        request(context.getApplicationContext(), key, uri, width, height,
                null, looksLikeVideo(uri), true, callback, scope, null);
    }

    /** Esvazia o cache de memória (o de disco permanece). */
    public static void clearMemory() {
        MEMORY.evictAll();
    }

    // ------------------------------------------------------------------
    // Pedido e entrega
    // ------------------------------------------------------------------

    private static void intoInternal(final ImageView view, String uri,
                                     int w, int h, ThumbShape shape, boolean video,
                                     int scope) {
        final int width = clampDim(w, 256);
        final int height = clampDim(h, 256);
        final ThumbShape safeShape = shape != null ? shape : ThumbShape.SQUARE;
        if (uri == null || uri.length() == 0) {
            view.setTag(null);
            view.setImageDrawable(new ColorDrawable(PLACEHOLDER_COLOR));
            return;
        }
        final String key = key(uri, width, height, safeShape.name());
        view.setTag(key);
        Bitmap cached = MEMORY.get(key);
        if (cached != null && !cached.isRecycled()) {
            view.setImageBitmap(cached);
            return;
        }
        // Limpa a imagem anterior para a célula reciclada não piscar errada.
        view.setImageDrawable(new ColorDrawable(PLACEHOLDER_COLOR));
        Context app = view.getContext().getApplicationContext();
        request(app, key, uri, width, height, safeShape, video, false,
                new MediaRepository.Callback<Bitmap>() {
                    @Override
                    public void onResult(Bitmap bitmap) {
                        if (bitmap != null && key.equals(view.getTag())) {
                            view.setImageBitmap(bitmap);
                        }
                    }
                }, scope, view);
    }

    /** Ainda há alguém esperando esta chave (escopo vivo e célula não reciclada)? */
    private static boolean anyLive(String key) {
        synchronized (PENDING) {
            List<Waiter> waiting = PENDING.get(key);
            if (waiting == null) {
                return false;
            }
            for (int i = 0; i < waiting.size(); i++) {
                if (waiting.get(i).isLive()) {
                    return true;
                }
            }
            return false;
        }
    }

    private static void request(final Context app, final String key, final String uri,
                                final int w, final int h, final ThumbShape shape,
                                final boolean video, final boolean fitOnly,
                                MediaRepository.Callback<Bitmap> callback,
                                int scope, ImageView view) {
        synchronized (PENDING) {
            List<Waiter> waiting = PENDING.get(key);
            if (waiting != null) {
                // Agrupa no pedido existente — inclusive se ele era um
                // túmulo de cancelamento (lista vazia): o trabalhador
                // ainda vai passar e vê o novo interessado vivo.
                waiting.add(new Waiter(callback, scope, view, key));
                return;
            }
            waiting = new ArrayList<Waiter>();
            waiting.add(new Waiter(callback, scope, view, key));
            PENDING.put(key, waiting);
        }
        try {
            AppExecutors.io().execute(new Runnable() {
                @Override
                public void run() {
                    Bitmap result = null;
                    // Cancelado enquanto esperava na fila: nem decodifica.
                    if (anyLive(key)) {
                        try {
                            result = loadFromDiskOrDecode(app, key, uri, w, h,
                                    shape, video, fitOnly);
                        } catch (OutOfMemoryError e) {
                            MEMORY.evictAll();
                            result = null;
                        } catch (Throwable t) {
                            result = null;
                        }
                    }
                    if (result != null && !result.isRecycled()) {
                        MEMORY.put(key, result);
                    }
                    final List<Waiter> waiting;
                    synchronized (PENDING) {
                        waiting = PENDING.remove(key);
                    }
                    final Bitmap delivered = result;
                    AppExecutors.post(new Runnable() {
                        @Override
                        public void run() {
                            if (waiting == null) {
                                return;
                            }
                            for (int i = 0; i < waiting.size(); i++) {
                                Waiter waiter = waiting.get(i);
                                if (!waiter.isLive()) {
                                    continue;
                                }
                                try {
                                    waiter.callback.onResult(delivered);
                                } catch (Exception ignored) {
                                    // Um consumidor com erro não derruba os outros.
                                }
                            }
                        }
                    });
                }
            });
        } catch (Exception e) {
            final List<Waiter> waiting;
            synchronized (PENDING) {
                waiting = PENDING.remove(key);
            }
            if (waiting != null) {
                for (int i = 0; i < waiting.size(); i++) {
                    if (waiting.get(i).isLive()) {
                        deliver(waiting.get(i).callback, null);
                    }
                }
            }
        }
    }

    private static void deliver(final MediaRepository.Callback<Bitmap> callback,
                                final Bitmap bitmap) {
        AppExecutors.post(new Runnable() {
            @Override
            public void run() {
                try {
                    callback.onResult(bitmap);
                } catch (Exception ignored) {
                    // Consumidor com erro não deve derrubar quem entrega.
                }
            }
        });
    }

    // ------------------------------------------------------------------
    // Disco e decodificação
    // ------------------------------------------------------------------

    private static Bitmap loadFromDiskOrDecode(Context app, String key, String uri,
                                               int w, int h, ThumbShape shape,
                                               boolean video, boolean fitOnly) {
        File diskFile = diskFile(app, key);
        if (diskFile != null && diskFile.isFile() && diskFile.length() > 0) {
            Bitmap fromDisk = BitmapFactory.decodeFile(diskFile.getAbsolutePath());
            if (fromDisk != null && fromDisk.getWidth() > 0) {
                return fromDisk;
            }
            // Arquivo corrompido: apaga e decodifica de novo.
            try {
                diskFile.delete();
            } catch (Exception ignored) {
            }
        }

        if (!anyLive(key)) {
            return null;
        }
        Bitmap source = decodeSource(app, uri, w, h, video);
        if (source == null) {
            return null;
        }
        if (!anyLive(key)) {
            // Todo mundo desistiu durante a decodificação: abandona sem
            // recortar nem gravar cache de disco.
            source.recycle();
            return null;
        }
        Bitmap result;
        if (fitOnly) {
            result = fitInside(source, w, h);
        } else if (shape == ThumbShape.FEED) {
            result = feedCrop(source, w, h);
        } else {
            Bitmap cropped = centerCropScale(source, w, h);
            result = applyShape(cropped, shape, w, h);
            if (result != cropped) {
                cropped.recycle();
            }
        }
        if (diskFile != null && result != null && anyLive(key)) {
            boolean keepAlpha = fitOnly
                    ? result.hasAlpha()
                    : (shape == ThumbShape.CIRCLE || shape == ThumbShape.SQUIRCLE
                            || shape == ThumbShape.ROUNDED
                            || shape == ThumbShape.PINTEREST
                            || shape == ThumbShape.FEED);
            writeDisk(diskFile, result, keepAlpha);
        }
        return result;
    }

    private static Bitmap decodeSource(Context app, String uri, int w, int h,
                                       boolean video) {
        if (video) {
            Bitmap thumb = videoThumbnail(app, uri, w, h);
            if (thumb != null) {
                return thumb;
            }
            return imageDecode(app, uri, w, h);
        }
        Bitmap image = imageDecode(app, uri, w, h);
        if (image != null) {
            return image;
        }
        // Uri solta pode ser de vídeo sem a gente saber.
        return videoThumbnail(app, uri, w, h);
    }

    /** Decodifica amostrado para perto de {@code w x h}, com EXIF aplicado. */
    private static Bitmap imageDecode(Context app, String uri, int w, int h) {
        int orientation = readOrientation(app, uri);
        boolean swapped = orientation == ExifInterface.ORIENTATION_ROTATE_90
                || orientation == ExifInterface.ORIENTATION_ROTATE_270
                || orientation == ExifInterface.ORIENTATION_TRANSPOSE
                || orientation == ExifInterface.ORIENTATION_TRANSVERSE;

        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        InputStream in = openStream(app, uri);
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

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sampleSize(srcW, srcH, w, h);
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        in = openStream(app, uri);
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
        return applyOrientation(decoded, orientation);
    }

    private static int sampleSize(int srcW, int srcH, int reqW, int reqH) {
        int sample = 1;
        while (srcW / (sample * 2) >= reqW && srcH / (sample * 2) >= reqH) {
            sample *= 2;
        }
        // Teto de pixels decodificados (screenshot/panorama gigante).
        while ((long) (srcW / sample) * (srcH / sample) > 3000000L
                || srcW / sample > 2048 || srcH / sample > 2048) {
            sample *= 2;
        }
        return sample;
    }

    private static int readOrientation(Context app, String uri) {
        InputStream in = openStream(app, uri);
        if (in == null) {
            return ExifInterface.ORIENTATION_NORMAL;
        }
        try {
            ExifInterface exif = new ExifInterface(in);
            return exif.getAttributeInt(ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL);
        } catch (Exception e) {
            return ExifInterface.ORIENTATION_NORMAL;
        } finally {
            closeQuietly(in);
        }
    }

    private static Bitmap applyOrientation(Bitmap bitmap, int orientation) {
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
                return bitmap;
        }
        try {
            Bitmap rotated = Bitmap.createBitmap(bitmap, 0, 0,
                    bitmap.getWidth(), bitmap.getHeight(), matrix, true);
            if (rotated != bitmap) {
                bitmap.recycle();
            }
            return rotated;
        } catch (Exception e) {
            return bitmap;
        }
    }

    private static Bitmap videoThumbnail(Context app, String uri, int w, int h) {
        Uri parsed = parseUri(uri);
        if (parsed == null) {
            return null;
        }
        if (Build.VERSION.SDK_INT >= 29 && uri.startsWith("content://")) {
            try {
                Bitmap thumb = app.getContentResolver()
                        .loadThumbnail(parsed, new Size(w, h), null);
                if (thumb != null) {
                    return thumb;
                }
            } catch (Exception ignored) {
                // Cai para o MediaMetadataRetriever abaixo.
            }
        }
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            if (uri.startsWith("content://") || uri.startsWith("file://")) {
                retriever.setDataSource(app, parsed);
            } else {
                retriever.setDataSource(uri);
            }
            Bitmap frame = null;
            try {
                if (android.os.Build.VERSION.SDK_INT >= 27) {
                    frame = retriever.getScaledFrameAtTime(0L,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            Math.max(1, w * 2), Math.max(1, h * 2));
                }
            } catch (Throwable ignored) {
            }
            if (frame == null) {
                try {
                    frame = retriever.getFrameAtTime();
                } catch (Throwable ignored) {
                }
            }
            if (frame == null) {
                frame = retriever.getFrameAtTime(0L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            }
            if (frame == null) {
                return null;
            }
            // Quadro em resolução cheia pode ser enorme; reduz para perto
            // do alvo mantendo folga para o recorte central.
            float scale = Math.max((float) w / frame.getWidth(),
                    (float) h / frame.getHeight());
            if (scale < 0.67f) {
                int sw = Math.max(1, Math.round(frame.getWidth() * scale * 1.5f));
                int sh = Math.max(1, Math.round(frame.getHeight() * scale * 1.5f));
                Bitmap scaled = Bitmap.createScaledBitmap(frame, sw, sh, true);
                if (scaled != frame) {
                    frame.recycle();
                }
                return scaled;
            }
            return frame;
        } catch (Throwable e) {
            return null;
        } finally {
            try {
                retriever.release();
            } catch (Exception ignored) {
            }
        }
    }

    // ------------------------------------------------------------------
    // Recorte, ajuste e formato
    // ------------------------------------------------------------------

    /** Recorta o centro e escala para exatamente {@code w x h}. */
    private static Bitmap centerCropScale(Bitmap src, int w, int h) {
        if (src.getWidth() == w && src.getHeight() == h) {
            return src;
        }
        float scale = Math.max((float) w / src.getWidth(),
                (float) h / src.getHeight());
        int scaledW = Math.max(w, Math.round(src.getWidth() * scale));
        int scaledH = Math.max(h, Math.round(src.getHeight() * scale));
        Bitmap scaled = (scaledW == src.getWidth() && scaledH == src.getHeight())
                ? src
                : Bitmap.createScaledBitmap(src, scaledW, scaledH, true);
        int x = (scaledW - w) / 2;
        int y = (scaledH - h) / 2;
        Bitmap out = Bitmap.createBitmap(scaled, x, y, w, h);
        if (scaled != src && scaled != out) {
            scaled.recycle();
        }
        if (src != out) {
            src.recycle();
        }
        return out;
    }

    /** Cabe em {@code w x h} sem recortar e sem ampliar. */
    private static Bitmap fitInside(Bitmap src, int w, int h) {
        float scale = Math.min((float) w / src.getWidth(),
                (float) h / src.getHeight());
        if (scale >= 1f) {
            return src;
        }
        int sw = Math.max(1, Math.round(src.getWidth() * scale));
        int sh = Math.max(1, Math.round(src.getHeight() * scale));
        Bitmap scaled = Bitmap.createScaledBitmap(src, sw, sh, true);
        if (scaled != src) {
            src.recycle();
        }
        return scaled;
    }

    /**
     * Feed: recorta o centro da fonte para uma proporção de feed —
     * entre 4:5 (retrato) e 1:1 (quadrado), conforme a fonte — e centra
     * o resultado na célula w x h com cantos discretos. O resto da
     * célula fica transparente, então selecionar Feed muda o visual em
     * qualquer mostragem (grade, masonry, lista ou feed).
     */
    private static Bitmap feedCrop(Bitmap src, int w, int h) {
        float srcAspect = (float) src.getWidth() / Math.max(1, src.getHeight());
        float desired = Math.max(0.8f, Math.min(1f, srcAspect)); // 4:5 .. 1:1
        // Maior retângulo dessa proporção que cabe na célula.
        int rectW;
        int rectH;
        if ((float) w / h > desired) {
            rectH = h;
            rectW = Math.max(1, Math.round(h * desired));
        } else {
            rectW = w;
            rectH = Math.max(1, Math.round(w / desired));
        }
        // Recorte central da fonte já na proporção desejada.
        int cropW;
        int cropH;
        if (srcAspect > desired) {
            cropH = src.getHeight();
            cropW = Math.max(1, Math.min(src.getWidth(),
                    Math.round(src.getHeight() * desired)));
        } else {
            cropW = src.getWidth();
            cropH = Math.max(1, Math.min(src.getHeight(),
                    Math.round(src.getWidth() / desired)));
        }
        Bitmap cropped = Bitmap.createBitmap(src, (src.getWidth() - cropW) / 2,
                (src.getHeight() - cropH) / 2, cropW, cropH);
        Bitmap scaled = (cropped.getWidth() == rectW && cropped.getHeight() == rectH)
                ? cropped
                : Bitmap.createScaledBitmap(cropped, rectW, rectH, true);
        if (scaled != cropped) {
            cropped.recycle();
        }
        if (src != scaled) {
            src.recycle();
        }
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        float left = (w - rectW) / 2f;
        float top = (h - rectH) / 2f;
        float radius = Math.min(rectW, rectH) * 0.045f;
        Path path = new Path();
        path.addRoundRect(new RectF(left + 0.5f, top + 0.5f,
                        left + rectW - 0.5f, top + rectH - 0.5f),
                radius, radius, Path.Direction.CW);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        paint.setColor(Color.BLACK);
        canvas.drawPath(path, paint);
        paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
        canvas.drawBitmap(scaled, left, top, paint);
        if (scaled != out) {
            scaled.recycle();
        }
        return out;
    }

    /**
     * Recorta no formato pedido com borda suavizada (máscara SRC_IN).
     * PINTEREST mantém a proporção da célula (que já segue a mídia no
     * masonry) com cantos arredondados suaves, como os pins; FEED é
     * tratado em {@link #feedCrop} e só cai aqui como reserva.
     */
    private static Bitmap applyShape(Bitmap src, ThumbShape shape, int w, int h) {
        if (shape == null || shape == ThumbShape.SQUARE) {
            return src;
        }
        Path path = new Path();
        if (shape == ThumbShape.CIRCLE) {
            float radius = Math.min(w, h) / 2f;
            path.addCircle(w / 2f, h / 2f, Math.max(1f, radius - 0.5f),
                    Path.Direction.CW);
        } else if (shape == ThumbShape.PINTEREST) {
            float radius = Math.min(w, h) * 0.075f;
            path.addRoundRect(new RectF(0.5f, 0.5f, w - 0.5f, h - 0.5f),
                    radius, radius, Path.Direction.CW);
        } else if (shape == ThumbShape.FEED) {
            float radius = Math.min(w, h) * 0.045f;
            path.addRoundRect(new RectF(0.5f, 0.5f, w - 0.5f, h - 0.5f),
                    radius, radius, Path.Direction.CW);
        } else if (shape == ThumbShape.ROUNDED) {
            float radius = Math.min(w, h) * 0.14f;
            path.addRoundRect(new RectF(0.5f, 0.5f, w - 0.5f, h - 0.5f),
                    radius, radius, Path.Direction.CW);
        } else if (shape == ThumbShape.SQUIRCLE) {
            path = squirclePath(w, h);
        } else {
            return src;
        }
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        paint.setColor(Color.BLACK);
        canvas.drawPath(path, paint);
        paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
        canvas.drawBitmap(src, 0f, 0f, paint);
        return out;
    }

    /** Superelipse de expoente 4: o "quadrado arredondado" do squircle. */
    private static Path squirclePath(int w, int h) {
        Path path = new Path();
        float cx = w / 2f;
        float cy = h / 2f;
        float a = Math.max(1f, cx - 0.5f);
        float b = Math.max(1f, cy - 0.5f);
        int steps = 96;
        for (int i = 0; i <= steps; i++) {
            double angle = 2.0 * Math.PI * i / steps;
            double cos = Math.cos(angle);
            double sin = Math.sin(angle);
            float x = cx + (float) (a * Math.signum(cos) * Math.sqrt(Math.abs(cos)));
            float y = cy + (float) (b * Math.signum(sin) * Math.sqrt(Math.abs(sin)));
            if (i == 0) {
                path.moveTo(x, y);
            } else {
                path.lineTo(x, y);
            }
        }
        path.close();
        return path;
    }

    // ------------------------------------------------------------------
    // Utilidades
    // ------------------------------------------------------------------

    private static String key(String uri, int w, int h, String mode) {
        // v2: Pinterest/Feed deixaram de ser no-op; o cache de disco
        // antigo (retangular) não pode ser reaproveitado para eles.
        return uri + "|" + w + "x" + h + "|" + mode + "|v2";
    }

    private static int clampDim(int value, int fallback) {
        if (value <= 0) {
            return fallback;
        }
        return Math.min(value, MAX_DIM);
    }

    private static boolean looksLikeVideo(String uri) {
        if (uri == null) {
            return false;
        }
        String lower = uri.toLowerCase();
        int query = lower.indexOf('?');
        if (query >= 0) {
            lower = lower.substring(0, query);
        }
        return lower.endsWith(".mp4") || lower.endsWith(".mov")
                || lower.endsWith(".mkv") || lower.endsWith(".webm")
                || lower.endsWith(".3gp") || lower.endsWith(".avi")
                || lower.endsWith(".m4v");
    }

    private static Uri parseUri(String uri) {
        if (uri == null || uri.length() == 0) {
            return null;
        }
        if (uri.startsWith("content://") || uri.startsWith("file://")) {
            return Uri.parse(uri);
        }
        return Uri.fromFile(new File(uri));
    }

    private static InputStream openStream(Context app, String uri) {
        try {
            if (uri.startsWith("content://")) {
                return app.getContentResolver().openInputStream(Uri.parse(uri));
            }
            if (uri.startsWith("file://")) {
                String path = Uri.parse(uri).getPath();
                return path != null ? new FileInputStream(new File(path)) : null;
            }
            return new FileInputStream(new File(uri));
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

    private static File diskFile(Context app, String key) {
        try {
            File dir = new File(app.getCacheDir(), "thumbs");
            if (!dir.exists()) {
                dir.mkdirs();
            }
            // Extensão neutra: o conteúdo pode ser PNG (com alfa) ou JPEG.
            return new File(dir, sha256(key) + ".img");
        } catch (Exception e) {
            return null;
        }
    }

    private static String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(text.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (int i = 0; i < hash.length; i++) {
                sb.append(Character.forDigit((hash[i] >> 4) & 0xF, 16));
                sb.append(Character.forDigit(hash[i] & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(text.hashCode());
        }
    }

    private static void writeDisk(File file, Bitmap bitmap, boolean keepAlpha) {
        File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(tmp);
            // PNG só quando há alfa a preservar (formatos recortados);
            // JPEG é bem menor e mais rápido para fotos opacas.
            if (keepAlpha) {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
            } else {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out);
            }
            out.flush();
        } catch (Exception e) {
            try {
                tmp.delete();
            } catch (Exception ignored) {
            }
            return;
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {
                }
            }
        }
        try {
            if (file.exists()) {
                file.delete();
            }
            tmp.renameTo(file);
        } catch (Exception ignored) {
        }
        if (DISK_WRITES.incrementAndGet() % 50 == 0) {
            pruneDisk(file.getParentFile());
        }
    }

    /** Mantém o cache de disco sob o limite, apagando os mais antigos. */
    private static void pruneDisk(File dir) {
        try {
            File[] files = dir != null ? dir.listFiles() : null;
            if (files == null) {
                return;
            }
            long total = 0;
            List<File> list = new ArrayList<File>();
            for (int i = 0; i < files.length; i++) {
                if (files[i].isFile()) {
                    total += files[i].length();
                    list.add(files[i]);
                }
            }
            if (total <= DISK_LIMIT_BYTES) {
                return;
            }
            Collections.sort(list, new Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    long diff = a.lastModified() - b.lastModified();
                    return diff < 0 ? -1 : (diff > 0 ? 1 : 0);
                }
            });
            for (int i = 0; i < list.size() && total > DISK_TARGET_BYTES; i++) {
                long len = list.get(i).length();
                if (list.get(i).delete()) {
                    total -= len;
                }
            }
        } catch (Exception ignored) {
        }
    }
}
