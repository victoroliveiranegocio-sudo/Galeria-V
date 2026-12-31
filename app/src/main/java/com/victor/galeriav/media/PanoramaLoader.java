package com.victor.galeriav.media;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.ColorDrawable;
import android.util.LruCache;
import android.widget.ImageView;

import com.victor.galeriav.core.AppExecutors;
import com.victor.galeriav.data.MediaRepository;
import com.victor.galeriav.domain.FolderItem;
import com.victor.galeriav.domain.MediaItem;

import java.util.ArrayList;
import java.util.List;

/**
 * Carrega as capas de uma pasta ({@code coverOldest}, até 4 mídias mais
 * antigas), compõe o panorama mesclado de {@link Blur#panorama} fora da
 * thread principal e aplica na {@link ImageView}.
 *
 * <p>O panorama composto fica em cache de memória (chave: pasta + tamanho +
 * orientação + capas), e a tag da ImageView protege contra reciclagem de
 * células, igual ao {@link ThumbLoader}.</p>
 */
public final class PanoramaLoader {

    private PanoramaLoader() {
    }

    /** Esvazia o cache de panoramas (pressão de memória). */
    public static void clearMemory() {
        CACHE.evictAll();
    }

    private static final int PLACEHOLDER_COLOR = 0xFF20242A;

    private static final LruCache<String, Bitmap> CACHE = createCache();

    private static LruCache<String, Bitmap> createCache() {
        // Panoramas são grandes (tamanho do cartão); teto de 16 MB.
        int maxKb = 12 * 1024;
        return new LruCache<String, Bitmap>(maxKb) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return Math.max(1, value.getByteCount() / 1024);
            }
        };
    }

    /**
     * @param horizontal {@code true} faixas lado a lado; {@code false}
     *                   faixas empilhadas
     */
    public static void into(final ImageView view, FolderItem folder,
                            int w, int h, final boolean horizontal) {
        if (view == null) {
            return;
        }
        final int width = w > 0 ? Math.min(w, 1080) : 800;
        final int height = h > 0 ? Math.min(h, 1080) : 450;

        final List<MediaItem> covers = new ArrayList<MediaItem>();
        if (folder != null && folder.coverOldest != null) {
            for (int i = 0; i < folder.coverOldest.size() && covers.size() < 4; i++) {
                MediaItem item = folder.coverOldest.get(i);
                if (item != null) {
                    covers.add(item);
                }
            }
        }
        if (covers.isEmpty()) {
            view.setTag(null);
            view.setImageDrawable(new ColorDrawable(PLACEHOLDER_COLOR));
            return;
        }

        final String key = buildKey(folder, covers, width, height, horizontal);
        final String tag = "panorama:" + key;
        view.setTag(tag);
        Bitmap cached = CACHE.get(key);
        if (cached != null && !cached.isRecycled()) {
            view.setImageBitmap(cached);
            return;
        }
        view.setImageDrawable(new ColorDrawable(PLACEHOLDER_COLOR));

        // Pede cada capa com folga de resolução para o recorte da faixa
        // (a faixa é estreita; a imagem inteira precisa cobrir a altura/
        // largura do cartão sem ampliar demais).
        int segmentAxis = horizontal ? width / covers.size() : height / covers.size();
        int cross = horizontal ? height : width;
        int box = Math.max(segmentAxis, cross) * 2;
        if (box < 128) {
            box = 128;
        }
        if (box > 768) {
            box = 768;
        }

        final Context app = view.getContext().getApplicationContext();
        final Bitmap[] results = new Bitmap[covers.size()];
        final int[] remaining = new int[]{covers.size()};

        for (int i = 0; i < covers.size(); i++) {
            final int index = i;
            MediaItem item = covers.get(i);
            String uri = item.uri != null && item.uri.length() > 0
                    ? item.uri : item.path;
            ThumbLoader.loadBitmap(app, uri, box, box,
                    new MediaRepository.Callback<Bitmap>() {
                        @Override
                        public void onResult(Bitmap bitmap) {
                            boolean last;
                            synchronized (results) {
                                results[index] = bitmap;
                                remaining[0]--;
                                last = remaining[0] <= 0;
                            }
                            if (!last) {
                                return;
                            }
                            composeAndApply(view, tag, key, results,
                                    width, height, horizontal);
                        }
                    });
        }
    }

    /** Compõe fora da thread principal e aplica se a célula ainda é a mesma. */
    private static void composeAndApply(final ImageView view, final String tag,
                                        final String key, final Bitmap[] results,
                                        final int width, final int height,
                                        final boolean horizontal) {
        try {
            AppExecutors.io().execute(new Runnable() {
                @Override
                public void run() {
                    List<Bitmap> imgs = new ArrayList<Bitmap>();
                    synchronized (results) {
                        for (int i = 0; i < results.length; i++) {
                            if (results[i] != null && !results[i].isRecycled()) {
                                imgs.add(results[i]);
                            }
                        }
                    }
                    Bitmap composed = null;
                    try {
                        composed = Blur.panorama(imgs, width, height, horizontal);
                    } catch (OutOfMemoryError e) {
                        ThumbLoader.clearMemory();
                        composed = null;
                    } catch (Throwable t) {
                        composed = null;
                    }
                    // Só guarda em cache se houve capa de verdade; fundo
                    // sólido de falha não deve ficar preso no cache.
                    if (composed != null && !imgs.isEmpty()) {
                        CACHE.put(key, composed);
                    }
                    final Bitmap delivered = composed;
                    AppExecutors.post(new Runnable() {
                        @Override
                        public void run() {
                            if (delivered != null && tag.equals(view.getTag())) {
                                view.setImageBitmap(delivered);
                            }
                        }
                    });
                }
            });
        } catch (Exception ignored) {
            // Executor indisponível: mantém o placeholder.
        }
    }

    private static String buildKey(FolderItem folder, List<MediaItem> covers,
                                   int w, int h, boolean horizontal) {
        StringBuilder sb = new StringBuilder();
        sb.append(folder != null && folder.id != null ? folder.id : "?");
        sb.append('|').append(w).append('x').append(h);
        sb.append('|').append(horizontal ? 'H' : 'V');
        for (int i = 0; i < covers.size(); i++) {
            MediaItem item = covers.get(i);
            sb.append('|').append(item.id);
            if (item.uri != null) {
                sb.append(':').append(item.uri);
            }
        }
        return sb.toString();
    }
}
