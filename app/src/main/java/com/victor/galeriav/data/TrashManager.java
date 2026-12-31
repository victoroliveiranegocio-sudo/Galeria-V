package com.victor.galeriav.data;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.IntentSender;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.BaseColumns;
import android.provider.MediaStore;
import android.util.Log;
import android.view.View;
import android.view.ViewTreeObserver;

import com.victor.galeriav.core.AppExecutors;
import com.victor.galeriav.domain.MediaItem;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.UUID;

/**
 * Lixeira do GaleriaV: ao excluir, a mídia é copiada para files/lixeira
 * (uma pasta por item, com o arquivo e um meta.properties) e só então o
 * original é apagado do MediaStore. Itens ficam 30 dias; restaurar tenta
 * voltar à pasta/volume originais registrados nos metadados e, se não der
 * (volume ausente, pasta não aceita), cai para Pictures/GaleriaV ou
 * Movies/GaleriaV.
 *
 * Consentimento: apagar mídia de outro app no Android 10+ exige o diálogo
 * do sistema. {@link #trashWithConsent} e
 * {@link #deletePermanentlyWithConsent} cuidam disso: tentam apagar
 * direto (mídia do próprio app não pede nada) e, se o sistema exigir,
 * lançam o IntentSender de {@code MediaStore.createDeleteRequest}
 * (API 30+) ou da RecoverableSecurityException (API 29) via
 * {@code startIntentSenderForResult} na Activity da tela. O resultado é
 * resolvido na própria tela (retorno do foco da janela + conferência se
 * o item sumiu do MediaStore), sem depender do MainActivity; se o
 * MainActivity quiser, pode repassar o resultado chamando
 * {@link #handleActivityResult} — quem resolver primeiro vence e o outro
 * caminho vira no-op. Se o usuário negar, a cópia da lixeira é descartada
 * (nada de duplicar: original fica, lixeira não guarda).
 *
 * A antiga {@link #trash} (sem Activity) continua existindo por
 * compatibilidade, mas sem consentimento ela pode falhar em mídia de
 * outro app; telas novas devem usar a versão com consentimento.
 */
public final class TrashManager {

    private static final String TAG = "GaleriaV/Lixeira";
    private static final String DIR = "lixeira";
    private static final String META = "meta.properties";

    /** Tempo que um item fica na lixeira: 30 dias. */
    public static final long RETENTION_MS = 30L * 24L * 60L * 60L * 1000L;

    /** Serializa as mutações da lixeira (copiar, restaurar, esvaziar, expurgar). */
    private static final Object LOCK = new Object();

    /**
     * Request code do diálogo de consentimento de exclusão. O MainActivity
     * usa 10/11/12 e as telas 7001; este é só daqui. Hook opcional para o
     * MainActivity (antes do retorno antecipado por data == null, porque
     * o resultado do consentimento não traz Uri):
     * {@code if (TrashManager.handleActivityResult(requestCode, resultCode)) return;}
     */
    public static final int REQUEST_DELETE_CONSENT = 7101;

    /** Exclusão aguardando o diálogo de consentimento do sistema. */
    private static Pending pending;

    private TrashManager() {
    }

    /** Um item guardado na lixeira. */
    public static final class Entry {
        public final MediaItem item;
        public final long deletedAtMs;
        /** Caminho absoluto do arquivo copiado dentro de files/lixeira. */
        public final String storedPath;
        /** Pasta original no MediaStore (ex.: "DCIM/Camera"); "" se desconhecida. */
        public final String relativePath;
        /** Volume original (ex.: "external_primary" ou o SD); "" se desconhecido. */
        public final String volumeName;

        public Entry(MediaItem item, long deletedAtMs, String storedPath) {
            this(item, deletedAtMs, storedPath, "", "");
        }

        public Entry(MediaItem item, long deletedAtMs, String storedPath,
                     String relativePath, String volumeName) {
            this.item = item;
            this.deletedAtMs = deletedAtMs;
            this.storedPath = storedPath == null ? "" : storedPath;
            this.relativePath = relativePath == null ? "" : relativePath;
            this.volumeName = volumeName == null ? "" : volumeName;
        }
    }

    /** Origem registrada antes de apagar, para restaurar no mesmo lugar. */
    private static final class Origin {
        String relativePath = "";
        String volumeName = "";
    }

    private static final class Pending {
        MediaItem item;
        File entryDir; // cópia na lixeira; null na exclusão definitiva
        MediaRepository.Callback<Boolean> callback;
        View anchor;
        ViewTreeObserver.OnWindowFocusChangeListener focusListener;
        boolean sawFocusLoss;
        boolean resolved;
    }

    private static File trashDir(Context context) {
        File dir = new File(context.getFilesDir(), DIR);
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    // --- Excluir (mover para a lixeira) ---------------------------------------

    /**
     * Copia a mídia para a lixeira e tenta apagar o original.
     * Callback true = copiou e apagou o original. False = ou não deu para
     * copiar (nada foi apagado), ou a cópia ficou guardada mas o original
     * não pôde ser apagado sem consentimento do usuário (parcial).
     * Roda fora da thread principal; callback na main.
     */
    public static void trash(final Context context, final MediaItem item,
                             final MediaRepository.Callback<Boolean> callback) {
        if (context == null || item == null) {
            deliver(callback, false);
            return;
        }
        final Context app = appContext(context);
        AppExecutors.io().execute(new Runnable() {
            @Override
            public void run() {
                boolean ok;
                synchronized (LOCK) {
                    ok = trashSync(app, item);
                }
                deliver(callback, ok);
            }
        });
    }

    private static boolean trashSync(Context context, MediaItem item) {
        Uri uri = contentUri(item);
        if (uri == null) {
            return false;
        }
        Origin origin = queryOrigin(context, item, uri);
        File entryDir = copyToTrash(context, item, uri, origin);
        if (entryDir == null) {
            return false;
        }
        // Cópia segura no disco: agora tenta apagar o original. Sem
        // Activity não há como pedir consentimento; nesse caso a cópia
        // fica guardada e o callback recebe false (comportamento antigo).
        try {
            int deleted = context.getContentResolver().delete(uri, null, null);
            if (deleted > 0 || !exists(context, uri)) {
                return true;
            }
            Log.w(TAG, "Original não foi apagado (cópia guardada): " + item.name);
            return false;
        } catch (SecurityException e) {
            Log.w(TAG, "Original não apagado (consentimento/permissão); "
                    + "cópia guardada na lixeira: " + item.name, e);
            return false;
        }
    }

    private static Uri contentUri(MediaItem item) {
        if (item == null || item.uri == null) {
            return null;
        }
        try {
            Uri uri = Uri.parse(item.uri);
            if (!"content".equals(uri.getScheme())) {
                Log.w(TAG, "URI não é de conteúdo, não dá para excluir: " + item.uri);
                return null;
            }
            return uri;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Copia a mídia para files/lixeira com metadados (incluindo pasta e
     * volume originais). Devolve a pasta do item ou null se não copiou
     * (nesse caso nada foi apagado). Chame sob LOCK, fora da main.
     */
    private static File copyToTrash(Context context, MediaItem item, Uri uri,
                                    Origin origin) {
        File root = trashDir(context);
        long now = System.currentTimeMillis();
        File entryDir = null;
        for (int attempt = 0; attempt < 5 && entryDir == null; attempt++) {
            File candidate = new File(root, now + "_" + item.id + "_"
                    + UUID.randomUUID().toString().substring(0, 8));
            if (candidate.mkdirs()) {
                entryDir = candidate;
            }
        }
        if (entryDir == null) {
            return null;
        }
        String storedName = storedNameFor(item);
        File stored = new File(entryDir, storedName);
        try {
            InputStream in = context.getContentResolver().openInputStream(uri);
            if (in == null) {
                deleteRecursively(entryDir);
                return null;
            }
            try {
                copyToFile(in, stored);
            } finally {
                in.close();
            }
            if (!stored.isFile() || stored.length() == 0) {
                deleteRecursively(entryDir);
                return null;
            }
            writeMeta(entryDir, item, now, storedName, origin);
            return entryDir;
        } catch (IOException | SecurityException e) {
            Log.w(TAG, "Falha ao copiar para a lixeira: " + item.name, e);
            deleteRecursively(entryDir);
            return null;
        }
    }

    // --- Excluir com consentimento (Android 10+) -----------------------------

    /**
     * Move para a lixeira pedindo consentimento ao sistema quando a mídia
     * é de outro app. {@code anchor} é uma View da tela (para perceber a
     * volta do diálogo); pode ser a raiz da tela. Callback na main:
     * true = original apagado e cópia na lixeira; false = nada mudou
     * (cópia descartada se o usuário negou ou algo falhou).
     */
    public static void trashWithConsent(Activity activity, View anchor, MediaItem item,
                                        MediaRepository.Callback<Boolean> callback) {
        startDelete(activity, anchor, item, true, callback);
    }

    /** Exclusão definitiva (lixeira desligada), também com consentimento. */
    public static void deletePermanentlyWithConsent(Activity activity, View anchor,
                                                    MediaItem item,
                                                    MediaRepository.Callback<Boolean> callback) {
        startDelete(activity, anchor, item, false, callback);
    }

    /**
     * Hook opcional para o MainActivity repassar o resultado do diálogo.
     * Devolve true se o requestCode era o do consentimento. Sem este hook
     * a tela resolve sozinha pelo foco da janela; com ele, quem chegar
     * primeiro resolve e o outro caminho não faz nada.
     */
    public static boolean handleActivityResult(int requestCode, int resultCode) {
        if (requestCode != REQUEST_DELETE_CONSENT) {
            return false;
        }
        Pending p;
        synchronized (TrashManager.class) {
            p = pending;
        }
        if (p != null) {
            resolvePending(p, resultCode == Activity.RESULT_OK);
        }
        return true;
    }

    private static void startDelete(final Activity activity, final View anchor,
                                    final MediaItem item, final boolean toTrash,
                                    final MediaRepository.Callback<Boolean> callback) {
        if (activity == null || item == null || contentUri(item) == null) {
            deliver(callback, false);
            return;
        }
        final Context app = appContext(activity);
        AppExecutors.io().execute(new Runnable() {
            @Override
            public void run() {
                final Uri uri = contentUri(item);
                File entryDir = null;
                int outcome; // 1 apagou, 0 falhou, -1 precisa consentimento
                IntentSender sender = null;
                synchronized (LOCK) {
                    if (toTrash) {
                        Origin origin = queryOrigin(app, item, uri);
                        entryDir = copyToTrash(app, item, uri, origin);
                        if (entryDir == null) {
                            deliver(callback, false);
                            return;
                        }
                    }
                    try {
                        int deleted = app.getContentResolver().delete(uri, null, null);
                        if (deleted > 0 || !exists(app, uri)) {
                            outcome = 1;
                        } else if (Build.VERSION.SDK_INT >= 30) {
                            outcome = -1;
                        } else {
                            outcome = 0;
                        }
                    } catch (SecurityException e) {
                        if (Build.VERSION.SDK_INT >= 30) {
                            outcome = -1; // createDeleteRequest na main
                        } else if (Build.VERSION.SDK_INT == 29) {
                            sender = recoverableSender(e);
                            outcome = sender != null ? -1 : 0;
                        } else {
                            outcome = 0;
                        }
                    }
                    if (outcome == 0 && entryDir != null) {
                        // Falha definitiva: descarta a cópia para não
                        // duplicar (original continua na galeria).
                        deleteRecursively(entryDir);
                        entryDir = null;
                    }
                }
                if (outcome == 1) {
                    deliver(callback, true);
                } else if (outcome == 0) {
                    deliver(callback, false);
                } else {
                    final File keptDir = entryDir;
                    final IntentSender keptSender = sender;
                    AppExecutors.post(new Runnable() {
                        @Override
                        public void run() {
                            launchConsent(activity, anchor, item, uri,
                                    keptDir, keptSender, callback);
                        }
                    });
                }
            }
        });
    }

    /** Lança o diálogo do sistema; roda na main. */
    private static void launchConsent(Activity activity, View anchor, MediaItem item,
                                      Uri uri, File entryDir, IntentSender sender,
                                      MediaRepository.Callback<Boolean> callback) {
        Pending p = new Pending();
        p.item = item;
        p.entryDir = entryDir;
        p.callback = callback;
        p.anchor = anchor;
        synchronized (TrashManager.class) {
            if (pending != null && !pending.resolved) {
                // Já há um diálogo aberto: não empilha outro.
                discardCopy(entryDir);
                deliver(callback, false);
                return;
            }
            pending = p;
        }
        try {
            IntentSender toLaunch = sender;
            if (toLaunch == null && Build.VERSION.SDK_INT >= 30) {
                PendingIntent request = MediaStore.createDeleteRequest(
                        activity.getContentResolver(),
                        Collections.singletonList(uri));
                toLaunch = request.getIntentSender();
            }
            if (toLaunch == null) {
                resolvePending(p, false);
                return;
            }
            watchFocus(p);
            activity.startIntentSenderForResult(toLaunch, REQUEST_DELETE_CONSENT,
                    null, 0, 0, 0);
        } catch (Exception e) {
            Log.w(TAG, "Não foi possível pedir consentimento: " + item.name, e);
            resolvePending(p, false);
        }
    }

    /**
     * Sem hook no MainActivity, o fim do diálogo é percebido pela volta
     * do foco da janela; aí conferimos se o item sumiu do MediaStore
     * (sumiu = usuário aceitou; continua = negou). Duas conferências com
     * folga para o sistema concluir a exclusão antes de desistir.
     */
    private static void watchFocus(final Pending p) {
        if (p.anchor == null) {
            return;
        }
        p.focusListener = new ViewTreeObserver.OnWindowFocusChangeListener() {
            @Override
            public void onWindowFocusChanged(boolean hasFocus) {
                if (!hasFocus) {
                    p.sawFocusLoss = true;
                    return;
                }
                if (!p.sawFocusLoss || p.resolved) {
                    return;
                }
                checkAfterConsent(p, 350L, true);
            }
        };
        try {
            p.anchor.getViewTreeObserver().addOnWindowFocusChangeListener(p.focusListener);
        } catch (Exception ignored) {
            p.focusListener = null;
        }
        pollConsent(p, 80);
    }

    /**
     * Reserva do caminho do foco: se algum aparelho não entregar a troca
     * de foco da janela, percebe o aceite conferindo se o item sumiu
     * (a cada 1,5s, por até ~2min). Negativa só o foco/hook percebem.
     */
    private static void pollConsent(final Pending p, final int attemptsLeft) {
        if (p.anchor == null || attemptsLeft <= 0) {
            return;
        }
        p.anchor.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (p.resolved) {
                    return;
                }
                final Context app = appContext(p.anchor.getContext());
                final Uri uri = contentUri(p.item);
                AppExecutors.io().execute(new Runnable() {
                    @Override
                    public void run() {
                        if (uri == null || !exists(app, uri)) {
                            resolvePending(p, true);
                        } else {
                            AppExecutors.post(new Runnable() {
                                @Override
                                public void run() {
                                    pollConsent(p, attemptsLeft - 1);
                                }
                            });
                        }
                    }
                });
            }
        }, 1500L);
    }

    private static void checkAfterConsent(final Pending p, long delayMs,
                                          final boolean retry) {
        if (p.anchor == null) {
            return;
        }
        p.anchor.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (p.resolved) {
                    return;
                }
                final Context app = appContext(p.anchor.getContext());
                final Uri uri = contentUri(p.item);
                AppExecutors.io().execute(new Runnable() {
                    @Override
                    public void run() {
                        boolean gone = uri == null || !exists(app, uri);
                        if (gone) {
                            resolvePending(p, true);
                        } else if (retry) {
                            AppExecutors.post(new Runnable() {
                                @Override
                                public void run() {
                                    checkAfterConsent(p, 900L, false);
                                }
                            });
                        } else {
                            resolvePending(p, false);
                        }
                    }
                });
            }
        }, delayMs);
    }

    /** Resolve o consentimento uma única vez; descarta a cópia se negado. */
    private static void resolvePending(final Pending p, final boolean ok) {
        synchronized (TrashManager.class) {
            if (p.resolved) {
                return;
            }
            p.resolved = true;
            if (pending == p) {
                pending = null;
            }
        }
        if (p.focusListener != null && p.anchor != null) {
            try {
                ViewTreeObserver observer = p.anchor.getViewTreeObserver();
                if (observer.isAlive()) {
                    observer.removeOnWindowFocusChangeListener(p.focusListener);
                }
            } catch (Exception ignored) {
                // janela já desmontada; nada a remover
            }
        }
        if (!ok) {
            discardCopy(p.entryDir);
        }
        deliver(p.callback, ok);
    }

    private static void discardCopy(final File entryDir) {
        if (entryDir == null) {
            return;
        }
        AppExecutors.io().execute(new Runnable() {
            @Override
            public void run() {
                synchronized (LOCK) {
                    deleteRecursively(entryDir);
                }
            }
        });
    }

    /** O item ainda existe no MediaStore? Erro de leitura conta como existe. */
    private static boolean exists(Context context, Uri uri) {
        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(uri,
                    new String[]{BaseColumns._ID}, null, null, null);
            // Cursor nulo é "não sei", não "sumiu": conta como existe.
            return cursor == null || cursor.moveToFirst();
        } catch (Exception e) {
            return true;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    /**
     * IntentSender da RecoverableSecurityException (API 29) por reflexão:
     * a classe não existe no Android 8/9 (minSdk 26) e referenciá-la
     * direto arriscaria erro de carga nessas versões.
     */
    private static IntentSender recoverableSender(SecurityException e) {
        try {
            if (!"android.app.RecoverableSecurityException"
                    .equals(e.getClass().getName())) {
                return null;
            }
            Object action = e.getClass().getMethod("getUserAction").invoke(e);
            if (action == null) {
                return null;
            }
            Object intent = action.getClass().getMethod("getActionIntent")
                    .invoke(action);
            if (intent == null) {
                return null;
            }
            Object sender = intent.getClass().getMethod("getIntentSender")
                    .invoke(intent);
            return sender instanceof IntentSender ? (IntentSender) sender : null;
        } catch (Exception reflectionFailure) {
            Log.w(TAG, "Sem IntentSender recuperável", reflectionFailure);
            return null;
        }
    }

    /**
     * Pasta e volume originais: consulta RELATIVE_PATH/VOLUME_NAME
     * (API 29+) e, se não der, deriva do caminho do arquivo.
     */
    private static Origin queryOrigin(Context context, MediaItem item, Uri uri) {
        Origin origin = new Origin();
        if (Build.VERSION.SDK_INT >= 29) {
            Cursor cursor = null;
            try {
                cursor = context.getContentResolver().query(uri, new String[]{
                        MediaStore.MediaColumns.RELATIVE_PATH,
                        MediaStore.MediaColumns.VOLUME_NAME
                }, null, null, null);
                if (cursor != null && cursor.moveToFirst()) {
                    origin.relativePath = sanitizeRelativePath(textAt(cursor, 0));
                    String volume = textAt(cursor, 1);
                    origin.volumeName = volume == null ? "" : volume.trim();
                }
            } catch (Exception e) {
                Log.w(TAG, "Sem origem do MediaStore para " + item.name, e);
            } finally {
                if (cursor != null) {
                    cursor.close();
                }
            }
        }
        if (origin.relativePath.isEmpty()) {
            deriveOriginFromPath(item.path, origin);
        }
        return origin;
    }

    private static String textAt(Cursor cursor, int index) {
        if (index < 0 || cursor.isNull(index)) {
            return "";
        }
        String value = cursor.getString(index);
        return value == null ? "" : value;
    }

    /** "/storage/emulated/0/DCIM/Camera/x.jpg" -> DCIM/Camera + external_primary. */
    private static void deriveOriginFromPath(String path, Origin origin) {
        if (path == null || path.isEmpty()) {
            return;
        }
        String normalized = path.replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        if (slash <= 0) {
            return;
        }
        String parent = normalized.substring(0, slash);
        String[] prefixes = {"/storage/emulated/0/", "/sdcard/", "/storage/self/primary/"};
        for (String prefix : prefixes) {
            if (parent.startsWith(prefix)) {
                origin.relativePath = sanitizeRelativePath(parent.substring(prefix.length()));
                if (origin.volumeName.isEmpty()) {
                    origin.volumeName = MediaStore.VOLUME_EXTERNAL_PRIMARY;
                }
                return;
            }
        }
        if (parent.startsWith("/storage/")) {
            String rest = parent.substring("/storage/".length());
            int next = rest.indexOf('/');
            if (next > 0) {
                if (origin.volumeName.isEmpty()) {
                    origin.volumeName = rest.substring(0, next);
                }
                origin.relativePath = sanitizeRelativePath(rest.substring(next + 1));
            }
        }
    }

    /** Relative path seguro para reinserir: sem "..", sem barra nas pontas. */
    private static String sanitizeRelativePath(String value) {
        if (value == null) {
            return "";
        }
        String cleaned = value.trim().replace('\\', '/');
        while (cleaned.startsWith("/")) {
            cleaned = cleaned.substring(1);
        }
        while (cleaned.endsWith("/")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1);
        }
        if (cleaned.isEmpty() || cleaned.length() > 200) {
            return "";
        }
        String[] segments = cleaned.split("/");
        for (String segment : segments) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                return "";
            }
        }
        return cleaned;
    }

    // --- Listar -----------------------------------------------------------------

    /**
     * Itens atuais da lixeira, do excluído mais recente para o mais antigo.
     * Itens vencidos (mais de 30 dias) não aparecem. Lê o disco:
     * chame fora da thread principal.
     */
    public static List<Entry> list(Context context) {
        List<Entry> entries = new ArrayList<>();
        if (context == null) {
            return entries;
        }
        File root = trashDir(appContext(context));
        File[] dirs = root.listFiles();
        if (dirs == null) {
            return entries;
        }
        long now = System.currentTimeMillis();
        for (File dir : dirs) {
            if (!dir.isDirectory()) {
                continue;
            }
            Entry entry = readEntry(dir);
            if (entry == null) {
                continue;
            }
            if (entry.deletedAtMs <= 0 || now - entry.deletedAtMs > RETENTION_MS) {
                continue;
            }
            entries.add(entry);
        }
        Collections.sort(entries, new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                if (a.deletedAtMs != b.deletedAtMs) {
                    return a.deletedAtMs > b.deletedAtMs ? -1 : 1;
                }
                return a.storedPath.compareTo(b.storedPath);
            }
        });
        return entries;
    }

    // --- Restaurar --------------------------------------------------------------

    /**
     * Devolve o item para a galeria tentando primeiro a pasta/volume
     * originais registrados (inclusive SD, se ainda presente); se a
     * origem não estiver registrada ou a inserção nela falhar, cai para
     * Pictures/GaleriaV (imagens) ou Movies/GaleriaV (vídeos) no volume
     * principal. Remove a cópia da lixeira só após restaurar; em caso de
     * falha a cópia permanece. Roda fora da main; callback na main.
     */
    public static void restore(final Context context, final Entry entry,
                               final MediaRepository.Callback<Boolean> callback) {
        if (context == null || entry == null || entry.item == null) {
            deliver(callback, false);
            return;
        }
        final Context app = appContext(context);
        AppExecutors.io().execute(new Runnable() {
            @Override
            public void run() {
                boolean ok;
                synchronized (LOCK) {
                    ok = restoreSync(app, entry);
                }
                deliver(callback, ok);
            }
        });
    }

    private static boolean restoreSync(Context context, Entry entry) {
        File root = trashDir(context);
        File stored = new File(entry.storedPath);
        File entryDir = stored.getParentFile();
        if (!stored.isFile() || entryDir == null || !isInside(root, entryDir)) {
            Log.w(TAG, "Arquivo da lixeira não encontrado: " + entry.storedPath);
            return false;
        }
        MediaItem item = entry.item;
        String displayName = storedNameFor(item);
        boolean ok = Build.VERSION.SDK_INT >= 29
                ? restoreModern(context, stored, item, displayName, entry)
                : restoreLegacy(context, stored, item, displayName);
        if (ok) {
            // Restaurado é o que importa; se a limpeza falhar, o expurgo resolve.
            deleteRecursively(entryDir);
        }
        return ok;
    }

    /** Android 10+: tenta a origem registrada e depois a pasta do app. */
    private static boolean restoreModern(Context context, File stored,
                                         MediaItem item, String displayName,
                                         Entry entry) {
        String fallbackPath = (item.video
                ? Environment.DIRECTORY_MOVIES : Environment.DIRECTORY_PICTURES)
                + "/GaleriaV";
        String relativePath = sanitizeRelativePath(entry.relativePath);
        if (!relativePath.isEmpty()) {
            String volume = entry.volumeName == null ? "" : entry.volumeName.trim();
            boolean volumeKnown = volume.isEmpty()
                    || MediaStore.VOLUME_EXTERNAL_PRIMARY.equals(volume);
            if (!volumeKnown) {
                try {
                    volumeKnown = MediaStore.getExternalVolumeNames(context)
                            .contains(volume);
                } catch (Exception e) {
                    volumeKnown = false;
                }
            }
            if (volumeKnown) {
                String targetVolume = volume.isEmpty()
                        ? MediaStore.VOLUME_EXTERNAL_PRIMARY : volume;
                if (insertModern(context, stored, item, displayName,
                        targetVolume, relativePath)) {
                    return true;
                }
                if (MediaStore.VOLUME_EXTERNAL_PRIMARY.equals(targetVolume)
                        && fallbackPath.equals(relativePath)) {
                    return false; // origem já era a reserva; não repete
                }
                Log.w(TAG, "Restaurar na origem falhou, usando " + fallbackPath);
            } else {
                Log.w(TAG, "Volume original ausente (" + volume
                        + "), restaurando em " + fallbackPath);
            }
        }
        return insertModern(context, stored, item, displayName,
                MediaStore.VOLUME_EXTERNAL_PRIMARY, fallbackPath);
    }

    /** Insere pendente no volume/pasta dados, copia o conteúdo e publica. */
    private static boolean insertModern(Context context, File stored,
                                        MediaItem item, String displayName,
                                        String volume, String relativePath) {
        ContentResolver resolver = context.getContentResolver();
        Uri collection = item.video
                ? MediaStore.Video.Media.getContentUri(volume)
                : MediaStore.Images.Media.getContentUri(volume);
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, displayName);
        if (item.mime != null && item.mime.contains("/") && !item.mime.contains("*")) {
            values.put(MediaStore.MediaColumns.MIME_TYPE, item.mime);
        }
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        if (item.dateAddedSec > 0) {
            values.put(MediaStore.MediaColumns.DATE_TAKEN, item.dateAddedSec * 1000L);
        }
        Uri inserted = null;
        try {
            inserted = resolver.insert(collection, values);
            if (inserted == null) {
                return false;
            }
            OutputStream out = resolver.openOutputStream(inserted, "w");
            if (out == null) {
                resolver.delete(inserted, null, null);
                return false;
            }
            try {
                InputStream in = new FileInputStream(stored);
                try {
                    copy(in, out);
                } finally {
                    in.close();
                }
                out.flush();
            } finally {
                out.close();
            }
            ContentValues publish = new ContentValues();
            publish.put(MediaStore.MediaColumns.IS_PENDING, 0);
            if (resolver.update(inserted, publish, null, null) <= 0) {
                resolver.delete(inserted, null, null);
                return false;
            }
            return true;
        } catch (IOException | SecurityException e) {
            Log.w(TAG, "Falha ao restaurar " + item.name, e);
            if (inserted != null) {
                try {
                    resolver.delete(inserted, null, null);
                } catch (SecurityException ignored) {
                    // linha pendente órfã é limpa pelo próprio sistema
                }
            }
            return false;
        }
    }

    /** Android 9 ou menos: pasta original se der, senão a pública do app. */
    private static boolean restoreLegacy(Context context, File stored,
                                         MediaItem item, String displayName) {
        File fallbackDir = new File(Environment.getExternalStoragePublicDirectory(
                item.video ? Environment.DIRECTORY_MOVIES : Environment.DIRECTORY_PICTURES),
                "GaleriaV");
        File originalDir = null;
        if (item.path != null && !item.path.isEmpty()) {
            File parent = new File(item.path).getParentFile();
            if (parent != null && parent.isDirectory()) {
                originalDir = parent;
            }
        }
        if (originalDir != null
                && !originalDir.getAbsolutePath().equals(fallbackDir.getAbsolutePath())) {
            if (restoreLegacyTo(context, stored, item, displayName, originalDir)) {
                return true;
            }
        }
        return restoreLegacyTo(context, stored, item, displayName, fallbackDir);
    }

    private static boolean restoreLegacyTo(Context context, File stored,
                                           MediaItem item, String displayName,
                                           File publicDir) {
        if (!publicDir.exists() && !publicDir.mkdirs()) {
            return false;
        }
        File dest = uniqueFile(publicDir, displayName);
        try {
            InputStream in = new FileInputStream(stored);
            try {
                copyToFile(in, dest);
            } finally {
                in.close();
            }
        } catch (IOException e) {
            Log.w(TAG, "Falha ao copiar o restaurado " + item.name, e);
            //noinspection ResultOfMethodCallIgnored
            dest.delete();
            return false;
        }
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DATA, dest.getAbsolutePath());
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, dest.getName());
        if (item.mime != null && item.mime.contains("/") && !item.mime.contains("*")) {
            values.put(MediaStore.MediaColumns.MIME_TYPE, item.mime);
        }
        values.put(MediaStore.MediaColumns.SIZE, dest.length());
        if (item.dateAddedSec > 0) {
            values.put(MediaStore.MediaColumns.DATE_ADDED, item.dateAddedSec);
        }
        if (item.width > 0) {
            values.put(MediaStore.MediaColumns.WIDTH, item.width);
        }
        if (item.height > 0) {
            values.put(MediaStore.MediaColumns.HEIGHT, item.height);
        }
        Uri collection = item.video
                ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                : MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        try {
            Uri inserted = context.getContentResolver().insert(collection, values);
            if (inserted == null) {
                //noinspection ResultOfMethodCallIgnored
                dest.delete();
                return false;
            }
            return true;
        } catch (SecurityException e) {
            Log.w(TAG, "Sem permissão para registrar o restaurado " + item.name, e);
            //noinspection ResultOfMethodCallIgnored
            dest.delete();
            return false;
        }
    }

    private static File uniqueFile(File dir, String name) {
        File candidate = new File(dir, name);
        if (!candidate.exists()) {
            return candidate;
        }
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 1000; i++) {
            candidate = new File(dir, base + " (" + i + ")" + ext);
            if (!candidate.exists()) {
                return candidate;
            }
        }
        return new File(dir, base + "_" + System.currentTimeMillis() + ext);
    }

    // --- Esvaziar e expurgar ------------------------------------------------------

    /** Apaga tudo da lixeira de uma vez. Callback na main. */
    public static void empty(final Context context,
                             final MediaRepository.Callback<Boolean> callback) {
        if (context == null) {
            deliver(callback, false);
            return;
        }
        final Context app = appContext(context);
        AppExecutors.io().execute(new Runnable() {
            @Override
            public void run() {
                boolean ok;
                synchronized (LOCK) {
                    File root = trashDir(app);
                    File[] children = root.listFiles();
                    ok = true;
                    if (children != null) {
                        for (File child : children) {
                            if (!deleteRecursively(child)) {
                                ok = false;
                            }
                        }
                    }
                }
                deliver(callback, ok);
            }
        });
    }

    /**
     * Apaga os itens com mais de 30 dias (e pastas órfãs antigas).
     * Assíncrono: retorna na hora e trabalha em segundo plano, para poder
     * ser chamado na abertura do app sem travar a thread principal.
     */
    public static void purgeExpired(final Context context) {
        if (context == null) {
            return;
        }
        final Context app = appContext(context);
        AppExecutors.io().execute(new Runnable() {
            @Override
            public void run() {
                synchronized (LOCK) {
                    try { purgeExpiredSync(app); }
                    catch (Throwable ignored) { }
                }
            }
        });
    }

    private static void purgeExpiredSync(Context context) {
        File root = trashDir(context);
        File[] dirs = root.listFiles();
        if (dirs == null) {
            return;
        }
        long now = System.currentTimeMillis();
        for (File dir : dirs) {
          try {
            long reference;
            if (dir.isDirectory()) {
                Entry entry = readEntry(dir);
                reference = entry != null && entry.deletedAtMs > 0
                        ? entry.deletedAtMs : dir.lastModified();
            } else {
                reference = dir.lastModified();
            }
            if (reference > 0 && now - reference > RETENTION_MS) {
                deleteRecursively(dir);
            }
          } catch (Throwable ignored) {
            // Um item corrompido não bloqueia os demais nem o app.
          }
        }
    }

    // --- Metadados ----------------------------------------------------------------

    private static void writeMeta(File entryDir, MediaItem item, long deletedAtMs,
                                  String storedName, Origin origin) throws IOException {
        Properties p = new Properties();
        p.setProperty("id", String.valueOf(item.id));
        p.setProperty("uri", item.uri);
        p.setProperty("name", item.name);
        p.setProperty("mime", item.mime);
        p.setProperty("folderId", item.folderId);
        p.setProperty("folderName", item.folderName);
        p.setProperty("path", item.path);
        p.setProperty("size", String.valueOf(item.size));
        p.setProperty("dateAddedSec", String.valueOf(item.dateAddedSec));
        p.setProperty("width", String.valueOf(item.width));
        p.setProperty("height", String.valueOf(item.height));
        p.setProperty("video", String.valueOf(item.video));
        p.setProperty("deletedAtMs", String.valueOf(deletedAtMs));
        p.setProperty("storedName", storedName);
        p.setProperty("relativePath", origin != null ? origin.relativePath : "");
        p.setProperty("volumeName", origin != null ? origin.volumeName : "");
        FileOutputStream out = new FileOutputStream(new File(entryDir, META));
        try {
            p.store(out, "GaleriaV - item da lixeira");
            out.flush();
            out.getFD().sync();
        } finally {
            out.close();
        }
    }

    /** Lê uma pasta da lixeira; null se estiver incompleta/corrompida. */
    private static Entry readEntry(File entryDir) {
        File metaFile = new File(entryDir, META);
        if (!metaFile.isFile()) {
            return null;
        }
        Properties p = new Properties();
        InputStream in = null;
        try {
            in = new FileInputStream(metaFile);
            p.load(in);
        } catch (IOException | IllegalArgumentException e) {
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {
                    // nada a fazer
                }
            }
        }
        String storedName = FontStore.sanitizeFileName(p.getProperty("storedName", ""));
        if (storedName.isEmpty()) {
            return null;
        }
        File stored = new File(entryDir, storedName);
        if (!stored.isFile()) {
            return null;
        }
        MediaItem item = new MediaItem(
                parseLong(p.getProperty("id"), 0L),
                p.getProperty("uri", ""),
                p.getProperty("name", ""),
                p.getProperty("mime", ""),
                p.getProperty("folderId", ""),
                p.getProperty("folderName", ""),
                p.getProperty("path", ""),
                parseLong(p.getProperty("size"), 0L),
                parseLong(p.getProperty("dateAddedSec"), 0L),
                (int) parseLong(p.getProperty("width"), 0L),
                (int) parseLong(p.getProperty("height"), 0L),
                Boolean.parseBoolean(p.getProperty("video", "false")));
        return new Entry(item, parseLong(p.getProperty("deletedAtMs"), 0L),
                stored.getAbsolutePath(),
                sanitizeRelativePath(p.getProperty("relativePath", "")),
                p.getProperty("volumeName", "").trim());
    }

    private static long parseLong(String value, long fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    // --- Ajudantes de arquivo -------------------------------------------------------

    private static Context appContext(Context context) {
        Context app = context.getApplicationContext();
        return app != null ? app : context;
    }

    private static void deliver(final MediaRepository.Callback<Boolean> callback,
                                final boolean value) {
        if (callback == null) {
            return;
        }
        AppExecutors.post(new Runnable() {
            @Override
            public void run() {
                callback.onResult(value);
            }
        });
    }

    /** Nome seguro para guardar/restaurar, garantindo extensão quando dá. */
    private static String storedNameFor(MediaItem item) {
        String name = FontStore.sanitizeFileName(item.name);
        if (name.isEmpty()) {
            name = item.video ? "video" : "imagem";
        }
        if (name.lastIndexOf('.') <= 0) {
            String format = item.format();
            if (!"IMAGEM".equals(format) && !"VÍDEO".equals(format)) {
                name = name + "." + format.toLowerCase(Locale.US);
            }
        }
        return name;
    }

    private static boolean isInside(File root, File candidate) {
        try {
            String rootPath = root.getCanonicalPath();
            String candidatePath = candidate.getCanonicalPath();
            return candidatePath.startsWith(rootPath + File.separator);
        } catch (IOException e) {
            return false;
        }
    }

    private static boolean deleteRecursively(File file) {
        if (file == null || !file.exists()) {
            return true;
        }
        boolean ok = true;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    if (!deleteRecursively(child)) {
                        ok = false;
                    }
                }
            }
        }
        if (!file.delete()) {
            ok = false;
        }
        return ok;
    }

    /** Copia e força a gravação no disco antes de qualquer exclusão do original. */
    private static void copyToFile(InputStream in, File dest) throws IOException {
        FileOutputStream out = new FileOutputStream(dest);
        try {
            copy(in, out);
            out.flush();
            out.getFD().sync();
        } finally {
            out.close();
        }
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[32 * 1024];
        int n;
        while ((n = in.read(buffer)) != -1) {
            out.write(buffer, 0, n);
        }
    }
}
