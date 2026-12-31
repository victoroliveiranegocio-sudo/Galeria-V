package com.victor.galeriav.data;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Typeface;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.util.Log;

import com.victor.galeriav.core.AppExecutors;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Fontes do usuário: instalação em lote a partir de uma pasta escolhida
 * no seletor do sistema (SAF) e resolução do Typeface pelo nome.
 *
 * Sem AndroidX não existe DocumentFile; aqui tudo é DocumentsContract puro.
 * As fontes instaladas vivem em files/fontes e o "registro" é o próprio
 * diretório: o nome instalado é o nome do arquivo (com extensão, ex.:
 * "MinhaFonte.ttf"), que é o que Prefs.fontName guarda e typeface() recebe.
 */
public final class FontStore {

    private static final String TAG = "GaleriaV/Fontes";
    private static final String DIR = "fontes";
    private static final int MAX_DEPTH = 10;

    /** Cache por caminho absoluto + tamanho + modificação (troca de arquivo invalida). */
    private static final Map<String, Typeface> CACHE = new ConcurrentHashMap<>();
    /** Cache por nome instalado, para a UI consultar sem tocar o disco. */
    private static final Map<String, Typeface> CACHE_BY_NAME = new ConcurrentHashMap<>();
    /** Nomes que já falharam ao carregar, para a UI não reagendar sem parar. */
    private static final Set<String> PRELOADING =
            Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private static final Set<String> MISSING =
            Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());

    private FontStore() {
    }

    /** Resultado da instalação em lote. */
    public static final class InstallResult {
        public final int installed;
        public final int skipped;

        public InstallResult(int installed, int skipped) {
            this.installed = installed;
            this.skipped = skipped;
        }
    }

    private static File fontsDir(Context context) {
        File dir = new File(context.getFilesDir(), DIR);
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    /**
     * Instala em lote todas as fontes .ttf/.otf/.ttc da árvore escolhida
     * (incluindo subpastas). A dedupe é pelo hash SHA-256 do conteúdo:
     * fonte já instalada com o mesmo conteúdo é barrada e conta como
     * ignorada, mesmo com outro nome. Mesmo nome com conteúdo diferente
     * NÃO sobrescreve a instalada: entra com sufixo ("Nome (2).ttf").
     * Arquivo que não parece fonte de verdade (assinatura inválida,
     * incluindo a coleção "ttcf" do .ttc) também é ignorado.
     * Roda fora da thread principal; o callback volta na main.
     */
    public static void installBatch(final Context context, final Uri treeUri,
                                    final MediaRepository.Callback<InstallResult> callback) {
        if (context == null || treeUri == null) {
            deliver(callback, new InstallResult(0, 0));
            return;
        }
        final Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        AppExecutors.io().execute(new Runnable() {
            @Override
            public void run() {
                InstallResult result;
                try {
                    result = installBatchSync(app, treeUri);
                } catch (Exception e) {
                    Log.w(TAG, "Falha ao instalar fontes em lote", e);
                    result = new InstallResult(0, 0);
                }
                deliver(callback, result);
            }
        });
    }

    private static void deliver(final MediaRepository.Callback<InstallResult> callback,
                                final InstallResult result) {
        if (callback == null) {
            return;
        }
        AppExecutors.post(new Runnable() {
            @Override
            public void run() {
                callback.onResult(result);
            }
        });
    }

    private static InstallResult installBatchSync(Context context, Uri treeUri) {
        ContentResolver resolver = context.getContentResolver();
        try {
            // Guarda a permissão para poder reler a pasta depois, se o sistema deixar.
            resolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (RuntimeException ignored) {
            // A permissão temporária da escolha já basta para esta instalação.
        }

        File dir = fontsDir(context);
        int installed = 0;
        int skipped = 0;
        // Hash do conteúdo de cada fonte já instalada, para dedupe de
        // verdade (nome+tamanho iguais não provam conteúdo igual).
        Map<String, String> installedHashes = new HashMap<>();
        File[] existing = dir.listFiles();
        if (existing != null) {
            for (File file : existing) {
                if (file.isFile() && isFontName(file.getName())) {
                    String hash = sha256File(file);
                    if (hash != null) {
                        installedHashes.put(hash, file.getName());
                    }
                }
            }
        }

        String rootId;
        try {
            rootId = DocumentsContract.getTreeDocumentId(treeUri);
        } catch (IllegalArgumentException e) {
            Log.w(TAG, "URI de árvore inválida: " + treeUri, e);
            return new InstallResult(0, 0);
        }

        // Percorre a árvore com pilha própria (sem recursão), sem revisitar pastas.
        ArrayDeque<String[]> stack = new ArrayDeque<>(); // {documentId, profundidade}
        Set<String> visited = new HashSet<>();
        stack.push(new String[]{rootId, "0"});

        while (!stack.isEmpty()) {
            String[] node = stack.pop();
            String parentId = node[0];
            int depth = Integer.parseInt(node[1]);
            if (!visited.add(parentId)) {
                continue;
            }
            Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId);
            Cursor cursor = null;
            try {
                cursor = resolver.query(childrenUri, new String[]{
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                        DocumentsContract.Document.COLUMN_SIZE
                }, null, null, null);
                if (cursor == null) {
                    continue;
                }
                int iId = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID);
                int iName = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME);
                int iMime = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE);
                while (cursor.moveToNext()) {
                    if (iId < 0 || cursor.isNull(iId)) {
                        continue;
                    }
                    String docId = cursor.getString(iId);
                    String name = iName >= 0 && !cursor.isNull(iName) ? cursor.getString(iName) : "";
                    String mime = iMime >= 0 && !cursor.isNull(iMime) ? cursor.getString(iMime) : "";

                    if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                        if (depth < MAX_DEPTH) {
                            stack.push(new String[]{docId, String.valueOf(depth + 1)});
                        }
                        continue;
                    }
                    if (!isFontName(name)) {
                        continue;
                    }
                    Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
                    int outcome = installOne(resolver, dir, docUri, name,
                            installedHashes);
                    if (outcome > 0) {
                        installed++;
                    } else {
                        skipped++;
                    }
                }
            } catch (SecurityException e) {
                Log.w(TAG, "Sem permissão para ler a pasta de fontes", e);
            } finally {
                if (cursor != null) {
                    cursor.close();
                }
            }
        }
        return new InstallResult(installed, skipped);
    }

    /**
     * @return 1 se instalou, 0 se barrou/ignorou. Dedupe por hash do
     * conteúdo; mesmo nome com conteúdo diferente entra com sufixo,
     * nunca sobrescrevendo a fonte já instalada.
     */
    private static int installOne(ContentResolver resolver, File dir, Uri docUri,
                                  String displayName,
                                  Map<String, String> installedHashes) {
        String safeName = sanitizeFileName(displayName);
        if (!isFontName(safeName)) {
            return 0;
        }
        File tmp = null;
        try {
            tmp = File.createTempFile("fonte-", ".tmp", dir);
            InputStream in = resolver.openInputStream(docUri);
            if (in == null) {
                return 0;
            }
            String hash;
            long copied;
            try {
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                copied = copyDigesting(in, tmp, digest);
                hash = hex(digest.digest());
            } catch (NoSuchAlgorithmException e) {
                return 0; // SHA-256 sempre existe no Android; só por segurança
            } finally {
                in.close();
            }
            if (copied <= 0 || !looksLikeFont(tmp)) {
                return 0;
            }
            if (installedHashes.containsKey(hash)) {
                // Mesmo conteúdo já instalado (talvez com outro nome).
                return 0;
            }
            File dest = uniqueFontFile(dir, safeName);
            if (!tmp.renameTo(dest)) {
                // Renomear pode falhar entre sistemas de arquivo; copia como plano B.
                InputStream tmpIn = new FileInputStream(tmp);
                try {
                    copy(tmpIn, dest);
                } finally {
                    tmpIn.close();
                }
            }
            installedHashes.put(hash, dest.getName());
            CACHE_BY_NAME.remove(dest.getName());
            MISSING.remove(dest.getName());
            return 1;
        } catch (IOException | SecurityException e) {
            Log.w(TAG, "Não foi possível instalar a fonte " + safeName, e);
            return 0;
        } finally {
            if (tmp != null && tmp.exists()) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        }
    }

    /** Nome livre na pasta: "Nome.ttf", "Nome (2).ttf", "Nome (3).ttf"... */
    private static File uniqueFontFile(File dir, String safeName) {
        File candidate = new File(dir, safeName);
        if (!candidate.exists()) {
            return candidate;
        }
        int dot = safeName.lastIndexOf('.');
        String base = dot > 0 ? safeName.substring(0, dot) : safeName;
        String ext = dot > 0 ? safeName.substring(dot) : "";
        for (int i = 2; i < 1000; i++) {
            candidate = new File(dir, base + " (" + i + ")" + ext);
            if (!candidate.exists()) {
                return candidate;
            }
        }
        return new File(dir, base + "_" + System.currentTimeMillis() + ext);
    }

    private static String sha256File(File file) {
        InputStream in = null;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            in = new FileInputStream(file);
            byte[] buffer = new byte[32 * 1024];
            int n;
            while ((n = in.read(buffer)) != -1) {
                digest.update(buffer, 0, n);
            }
            return hex(digest.digest());
        } catch (IOException | NoSuchAlgorithmException e) {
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
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    private static long copyDigesting(InputStream in, File dest,
                                      MessageDigest digest) throws IOException {
        OutputStream out = new FileOutputStream(dest);
        try {
            byte[] buffer = new byte[32 * 1024];
            long total = 0;
            int n;
            while ((n = in.read(buffer)) != -1) {
                out.write(buffer, 0, n);
                digest.update(buffer, 0, n);
                total += n;
            }
            out.flush();
            return total;
        } finally {
            out.close();
        }
    }

    /**
     * Nomes das fontes instaladas (nome do arquivo, com extensão),
     * em ordem alfabética. Lê o diretório: prefira chamar fora da main.
     */
    public static List<String> installedFonts(Context context) {
        List<String> names = new ArrayList<>();
        if (context == null) {
            return names;
        }
        File[] files = fontsDir(context).listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isFile() && isFontName(f.getName())) {
                    names.add(f.getName());
                }
            }
        }
        Collections.sort(names, new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                return a.compareToIgnoreCase(b);
            }
        });
        return names;
    }

    /**
     * Typeface da fonte instalada com esse nome, com cache.
     * Devolve null para nome vazio (fonte padrão) ou qualquer erro.
     * A primeira carga lê e interpreta o arquivo: chame fora da thread
     * principal ou use preload()/cachedTypeface() a partir da UI.
     */
    public static Typeface typeface(Context context, String name) {
        if (context == null || name == null || name.trim().isEmpty()) {
            return null;
        }
        String base = sanitizeFileName(name.trim());
        File dir = fontsDir(context);
        File file = resolveFontFile(dir, base);
        if (file == null || !file.isFile()) {
            MISSING.add(base);
            return null;
        }
        String key = file.getAbsolutePath() + "|" + file.length() + "|" + file.lastModified();
        Typeface cached = CACHE.get(key);
        if (cached != null) {
            CACHE_BY_NAME.put(base, cached);
            CACHE_BY_NAME.put(file.getName(), cached);
            return cached;
        }
        if (file.length() > 32L * 1024L * 1024L || !looksLikeFont(file)) {
            MISSING.add(base);
            return null;
        }
        try {
            Typeface tf = Typeface.createFromFile(file);
            if (tf == null) {
                MISSING.add(base);
                return null;
            }
            MISSING.remove(base);
            CACHE.put(key, tf);
            CACHE_BY_NAME.put(base, tf);
            CACHE_BY_NAME.put(file.getName(), tf);
            return tf;
        } catch (Throwable e) {
            MISSING.add(base);
            Log.w(TAG, "Fonte ilegível: " + file.getName(), e);
            return null;
        }
    }

    /**
     * Typeface já em cache para esse nome, sem tocar o disco (seguro na UI).
     * Null se ainda não foi carregada; nesse caso preload() aquece o cache.
     */
    public static Typeface cachedTypeface(String name) {
        if (name == null || name.trim().isEmpty()) {
            return null;
        }
        return CACHE_BY_NAME.get(sanitizeFileName(name.trim()));
    }

    /** Carrega a fonte em segundo plano para os próximos textos já a usarem. */
    public static void preload(final Context context, final String name) {
        if (context == null || name == null || name.trim().isEmpty()
                || cachedTypeface(name) != null
                || MISSING.contains(sanitizeFileName(name.trim()))) {
            return;
        }
        final Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        if (!PRELOADING.add(sanitizeFileName(name.trim()))) return;
        AppExecutors.io().execute(new Runnable() {
            @Override
            public void run() {
                try { typeface(app, name); }
                catch (Throwable ignored) { }
                finally { PRELOADING.remove(sanitizeFileName(name.trim())); }
            }
        });
    }

    private static File resolveFontFile(File dir, String base) {
        File exact = new File(dir, base);
        if (exact.isFile()) {
            return exact;
        }
        // Aceita também o nome sem extensão ("MinhaFonte" -> .ttf/.otf/.ttc).
        if (!isFontName(base)) {
            String[] extensions = {".ttf", ".otf", ".ttc"};
            for (String extension : extensions) {
                File candidate = new File(dir, base + extension);
                if (candidate.isFile()) {
                    return candidate;
                }
            }
        }
        return null;
    }

    static boolean isFontName(String name) {
        if (name == null) {
            return false;
        }
        String lower = name.toLowerCase(Locale.US);
        // .ttc é coleção TrueType (assinatura "ttcf", já aceita em
        // looksLikeFont); o Typeface carrega a primeira fonte dela.
        return lower.endsWith(".ttf") || lower.endsWith(".otf")
                || lower.endsWith(".ttc");
    }

    /** Nome seguro para arquivo: sem pastas, sem caracteres de controle. */
    static String sanitizeFileName(String name) {
        if (name == null) {
            return "";
        }
        String cleaned = name.replaceAll("[/\\\\\\u0000-\\u001F\\u007F]", "_").trim();
        while (cleaned.startsWith(".")) {
            cleaned = cleaned.substring(1);
        }
        if (cleaned.length() > 120) {
            int dot = cleaned.lastIndexOf('.');
            String ext = dot >= 0 ? cleaned.substring(dot) : "";
            cleaned = cleaned.substring(0, Math.max(1, 120 - ext.length())) + ext;
        }
        return cleaned;
    }

    /** Confere a assinatura do arquivo (TrueType, OpenType ou coleção TTC). */
    private static boolean looksLikeFont(File file) {
        InputStream in = null;
        try {
            in = new FileInputStream(file);
            byte[] magic = new byte[4];
            int read = 0;
            while (read < 4) {
                int n = in.read(magic, read, 4 - read);
                if (n < 0) {
                    break;
                }
                read += n;
            }
            if (read < 4) {
                return false;
            }
            String tag = new String(magic, "US-ASCII");
            boolean trueType = magic[0] == 0 && magic[1] == 1 && magic[2] == 0 && magic[3] == 0;
            return trueType
                    || "OTTO".equals(tag)
                    || "true".equals(tag)
                    || "typ1".equals(tag)
                    || "ttcf".equals(tag);
        } catch (IOException e) {
            return false;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {
                    // nada a fazer
                }
            }
        }
    }

    private static long copy(InputStream in, File dest) throws IOException {
        OutputStream out = new FileOutputStream(dest);
        try {
            byte[] buffer = new byte[32 * 1024];
            long total = 0;
            int n;
            while ((n = in.read(buffer)) != -1) {
                out.write(buffer, 0, n);
                total += n;
            }
            out.flush();
            return total;
        } finally {
            out.close();
        }
    }
}
