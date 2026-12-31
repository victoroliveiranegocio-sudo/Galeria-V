package com.victor.galeriav.data;

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.BaseColumns;
import android.provider.MediaStore;
import android.util.Log;

import com.victor.galeriav.core.AppExecutors;
import com.victor.galeriav.domain.FolderItem;
import com.victor.galeriav.domain.MediaItem;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Leitura de imagens e vídeos do MediaStore, unindo memória interna e
 * cartão SD (todos os volumes externos). Agrupa por BUCKET_ID.
 *
 * Toda consulta roda no pool de IO e o callback é entregue na thread
 * principal. Erro de permissão ou de um volume específico devolve o que
 * deu para ler (ou lista vazia), nunca exceção para a UI.
 */
public final class MediaRepository {

    private static final String TAG = "GaleriaV/Media";

    /** Prefixo do id sintético de itens sem BUCKET_ID no MediaStore. */
    private static final String SYNTHETIC_PREFIX = "__galeriav_sem_bucket__:";

    private static final String[] PROJECTION = {
            BaseColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.BUCKET_ID,
            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
            MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT
    };

    private static final String SORT_NEWEST =
            MediaStore.MediaColumns.DATE_ADDED + " DESC, " + BaseColumns._ID + " DESC";

    /** Mídias da mais recente para a mais antiga. */
    private static final Comparator<MediaItem> NEWEST_FIRST = new Comparator<MediaItem>() {
        @Override
        public int compare(MediaItem a, MediaItem b) {
            if (a.dateAddedSec != b.dateAddedSec) {
                return a.dateAddedSec > b.dateAddedSec ? -1 : 1;
            }
            if (a.id != b.id) {
                return a.id > b.id ? -1 : 1;
            }
            return a.uri.compareTo(b.uri);
        }
    };

    /** Mídias da mais antiga para a mais nova (capa da pasta). */
    private static final Comparator<MediaItem> OLDEST_FIRST = new Comparator<MediaItem>() {
        @Override
        public int compare(MediaItem a, MediaItem b) {
            if (a.dateAddedSec != b.dateAddedSec) {
                return a.dateAddedSec < b.dateAddedSec ? -1 : 1;
            }
            if (a.id != b.id) {
                return a.id < b.id ? -1 : 1;
            }
            return a.uri.compareTo(b.uri);
        }
    };

    private MediaRepository() {
    }

    /** Callback simples; sempre chamado na thread principal. */
    public interface Callback<T> {
        void onResult(T t);
    }

    // --- Permissões -----------------------------------------------------------

    /** Permissões de leitura de mídia conforme a versão do Android. */
    public static String[] permissions() {
        if (Build.VERSION.SDK_INT >= 33) {
            return new String[]{
                    Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO
            };
        }
        return new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
    }

    /**
     * Verdadeiro se dá para ler pelo menos parte da galeria: imagens ou
     * vídeos liberados, ou o acesso parcial ("fotos selecionadas") do
     * Android 14+. A leitura em si tolera um dos tipos estar negado.
     */
    public static boolean hasPermission(Context context) {
        if (context == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= 33) {
            if (granted(context, Manifest.permission.READ_MEDIA_IMAGES)
                    || granted(context, Manifest.permission.READ_MEDIA_VIDEO)) {
                return true;
            }
            return Build.VERSION.SDK_INT >= 34
                    && granted(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED);
        }
        return granted(context, Manifest.permission.READ_EXTERNAL_STORAGE);
    }

    private static boolean granted(Context context, String permission) {
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    // --- Consultas públicas ---------------------------------------------------

    /**
     * Pastas com totais e capa (4 mídias mais antigas), ordenadas pela
     * mídia mais recente de cada pasta.
     */
    public static void loadFolders(Context context, final Callback<List<FolderItem>> callback) {
        run(context, callback, new Work<List<FolderItem>>() {
            @Override
            public List<FolderItem> run(Context app) {
                final Map<String, FolderAcc> byId = new HashMap<>();
                query(app, null, null, new ItemSink() {
                    @Override
                    public void accept(MediaItem item) {
                        FolderAcc acc = byId.get(item.folderId);
                        if (acc == null) {
                            acc = new FolderAcc(item.folderId, item.folderName);
                            byId.put(item.folderId, acc);
                        }
                        acc.add(item);
                    }
                });
                List<FolderItem> folders = new ArrayList<>();
                for (FolderAcc acc : byId.values()) {
                    folders.add(acc.toFolderItem());
                }
                Collections.sort(folders, new Comparator<FolderItem>() {
                    @Override
                    public int compare(FolderItem a, FolderItem b) {
                        if (a.newestDateSec != b.newestDateSec) {
                            return a.newestDateSec > b.newestDateSec ? -1 : 1;
                        }
                        int byName = a.name.compareToIgnoreCase(b.name);
                        return byName != 0 ? byName : a.id.compareTo(b.id);
                    }
                });
                return folders;
            }
        });
    }

    /** Mídias de uma pasta, da mais recente para a mais antiga. */
    public static void loadMedia(Context context, final String folderId,
                                 Callback<List<MediaItem>> callback) {
        run(context, callback, new Work<List<MediaItem>>() {
            @Override
            public List<MediaItem> run(Context app) {
                List<MediaItem> result = new ArrayList<>();
                if (folderId == null || folderId.isEmpty()) {
                    return result;
                }
                if (folderId.startsWith(SYNTHETIC_PREFIX)) {
                    // Sem bucket não há como filtrar no banco: varre e filtra aqui.
                    final List<MediaItem> all = new ArrayList<>();
                    query(app, null, null, collector(all));
                    for (MediaItem item : all) {
                        if (folderId.equals(item.folderId)) {
                            result.add(item);
                        }
                    }
                } else {
                    query(app, MediaStore.MediaColumns.BUCKET_ID + " = ?",
                            new String[]{folderId}, collector(result));
                }
                Collections.sort(result, NEWEST_FIRST);
                return result;
            }
        });
    }

    /** Todas as mídias de todos os volumes, da mais recente para a mais antiga. */
    public static void loadAllMedia(Context context, Callback<List<MediaItem>> callback) {
        run(context, callback, new Work<List<MediaItem>>() {
            @Override
            public List<MediaItem> run(Context app) {
                List<MediaItem> result = new ArrayList<>();
                query(app, null, null, collector(result));
                Collections.sort(result, NEWEST_FIRST);
                return result;
            }
        });
    }

    // --- Infraestrutura de execução ------------------------------------------

    private interface Work<T> {
        T run(Context app);
    }

    private interface ItemSink {
        void accept(MediaItem item);
    }

    private static ItemSink collector(final List<MediaItem> out) {
        return new ItemSink() {
            @Override
            public void accept(MediaItem item) {
                out.add(item);
            }
        };
    }

    private static <T> void run(Context context, final Callback<T> callback, final Work<T> work) {
        if (callback == null) {
            return;
        }
        if (context == null) {
            deliver(callback, null);
            return;
        }
        final Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        AppExecutors.io().execute(new Runnable() {
            @Override
            public void run() {
                T result = null;
                try {
                    result = work.run(app);
                } catch (Exception e) {
                    Log.w(TAG, "Falha ao consultar o MediaStore", e);
                }
                deliver(callback, result);
            }
        });
    }

    @SuppressWarnings("unchecked")
    private static <T> void deliver(final Callback<T> callback, T result) {
        // As três consultas devolvem listas; erro vira lista vazia para a UI.
        final T safe = result != null ? result : (T) new ArrayList<Object>();
        AppExecutors.post(new Runnable() {
            @Override
            public void run() {
                callback.onResult(safe);
            }
        });
    }

    // --- Consulta ao MediaStore ----------------------------------------------

    /** Uma coleção consultável: imagens ou vídeos de um volume. */
    private static final class Collection {
        final Uri uri;
        final boolean video;

        Collection(Uri uri, boolean video) {
            this.uri = uri;
            this.video = video;
        }
    }

    /**
     * Coleções de todos os volumes externos (memória interna + SD).
     * A partir do Android 10 cada volume tem sua URI; antes, a URI
     * externa clássica já enxerga o armazenamento compartilhado.
     */
    private static List<Collection> collections(Context context) {
        List<Collection> list = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 29) {
            Set<String> volumes = null;
            try {
                volumes = MediaStore.getExternalVolumeNames(context);
            } catch (Exception e) {
                Log.w(TAG, "Não foi possível listar os volumes", e);
            }
            if (volumes == null || volumes.isEmpty()) {
                volumes = Collections.singleton(MediaStore.VOLUME_EXTERNAL);
            }
            for (String volume : volumes) {
                list.add(new Collection(MediaStore.Images.Media.getContentUri(volume), false));
                list.add(new Collection(MediaStore.Video.Media.getContentUri(volume), true));
            }
        } else {
            list.add(new Collection(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false));
            list.add(new Collection(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true));
        }
        return list;
    }

    private static void query(Context context, String selection, String[] args, ItemSink sink) {
        ContentResolver resolver = context.getContentResolver();
        Set<String> seen = new HashSet<>();
        for (Collection collection : collections(context)) {
            Cursor cursor = null;
            try {
                cursor = resolver.query(collection.uri, PROJECTION, selection, args, SORT_NEWEST);
                if (cursor == null) {
                    continue;
                }
                Columns cols = new Columns(cursor);
                if (cols.id < 0) {
                    continue;
                }
                while (cursor.moveToNext()) {
                    MediaItem item = readItem(cursor, cols, collection);
                    if (item != null && seen.add(item.uri)) {
                        sink.accept(item);
                    }
                }
            } catch (SecurityException e) {
                // Tipo negado (só imagens, por exemplo) ou volume sem acesso:
                // segue com os demais volumes/tipos.
                Log.w(TAG, "Sem acesso a " + collection.uri, e);
            } catch (Exception e) {
                Log.w(TAG, "Falha ao ler " + collection.uri, e);
            } finally {
                if (cursor != null) {
                    cursor.close();
                }
            }
        }
    }

    /** Índices das colunas, tolerando coluna ausente (-1) em aparelhos estranhos. */
    private static final class Columns {
        final int id;
        final int name;
        final int mime;
        final int bucketId;
        final int bucketName;
        final int data;
        final int size;
        final int dateAdded;
        final int width;
        final int height;

        Columns(Cursor cursor) {
            id = cursor.getColumnIndex(BaseColumns._ID);
            name = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME);
            mime = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE);
            bucketId = cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_ID);
            bucketName = cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME);
            data = cursor.getColumnIndex(MediaStore.MediaColumns.DATA);
            size = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE);
            dateAdded = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED);
            width = cursor.getColumnIndex(MediaStore.MediaColumns.WIDTH);
            height = cursor.getColumnIndex(MediaStore.MediaColumns.HEIGHT);
        }
    }

    private static MediaItem readItem(Cursor cursor, Columns cols, Collection collection) {
        if (cursor.isNull(cols.id)) {
            return null;
        }
        long id = cursor.getLong(cols.id);
        String uri = ContentUris.withAppendedId(collection.uri, id).toString();
        String path = text(cursor, cols.data);
        String name = text(cursor, cols.name);
        if (name.isEmpty()) {
            name = baseName(path);
        }
        if (name.isEmpty()) {
            name = collection.video ? "Vídeo sem nome" : "Imagem sem nome";
        }
        String mime = text(cursor, cols.mime);
        if (mime.isEmpty()) {
            mime = collection.video ? "video/*" : "image/*";
        }
        String bucketId = text(cursor, cols.bucketId);
        String bucketName = text(cursor, cols.bucketName);
        String folderId;
        String folderName;
        if (!bucketId.isEmpty()) {
            folderId = bucketId;
            folderName = bucketName.isEmpty() ? parentName(path) : bucketName;
        } else {
            String parent = parentPath(path);
            folderId = SYNTHETIC_PREFIX + parent;
            folderName = bucketName.isEmpty() ? parentName(path) : bucketName;
        }
        if (folderName.isEmpty()) {
            folderName = "Sem pasta";
        }
        return new MediaItem(
                id,
                uri,
                name,
                mime,
                folderId,
                folderName,
                path,
                number(cursor, cols.size),
                number(cursor, cols.dateAdded),
                (int) number(cursor, cols.width),
                (int) number(cursor, cols.height),
                collection.video);
    }

    private static String text(Cursor cursor, int index) {
        if (index < 0 || cursor.isNull(index)) {
            return "";
        }
        String value = cursor.getString(index);
        return value == null ? "" : value;
    }

    private static long number(Cursor cursor, int index) {
        if (index < 0 || cursor.isNull(index)) {
            return 0L;
        }
        return cursor.getLong(index);
    }

    private static String baseName(String path) {
        if (path == null || path.isEmpty()) {
            return "";
        }
        int slash = path.lastIndexOf('/');
        return slash >= 0 ? path.substring(slash + 1) : path;
    }

    private static String parentPath(String path) {
        if (path == null) {
            return "";
        }
        int slash = path.lastIndexOf('/');
        return slash > 0 ? path.substring(0, slash) : "";
    }

    private static String parentName(String path) {
        return baseName(parentPath(path));
    }

    // --- Agrupamento de pastas ------------------------------------------------

    /** Acumulador de uma pasta sem guardar todas as mídias dela na memória. */
    private static final class FolderAcc {
        final String id;
        String name;
        int count;
        long totalSize;
        long newestDateSec;
        final List<MediaItem> oldest = new ArrayList<>(4);

        FolderAcc(String id, String name) {
            this.id = id;
            this.name = name;
        }

        void add(MediaItem item) {
            count++;
            if (item.size > 0) {
                totalSize += item.size;
            }
            if (item.dateAddedSec > newestDateSec) {
                newestDateSec = item.dateAddedSec;
            }
            if (name == null || name.isEmpty() || "Sem pasta".equals(name)) {
                if (!item.folderName.isEmpty()) {
                    name = item.folderName;
                }
            }
            // Mantém só as 4 mais antigas (capa/panorama da pasta).
            if (oldest.size() < 4) {
                oldest.add(item);
                Collections.sort(oldest, OLDEST_FIRST);
            } else if (OLDEST_FIRST.compare(item, oldest.get(oldest.size() - 1)) < 0) {
                oldest.set(oldest.size() - 1, item);
                Collections.sort(oldest, OLDEST_FIRST);
            }
        }

        FolderItem toFolderItem() {
            return new FolderItem(id, name, count, totalSize, newestDateSec, oldest);
        }
    }
}
