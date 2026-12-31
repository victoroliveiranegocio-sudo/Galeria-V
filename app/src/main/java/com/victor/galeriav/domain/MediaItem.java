package com.victor.galeriav.domain;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Uma mídia (imagem ou vídeo) vinda do MediaStore.
 * Java puro: nenhum import de android.* aqui, para a camada de domínio
 * poder ser testada e reutilizada sem o framework.
 */
public final class MediaItem {

    public final long id;
    /** URI de conteúdo (content://...) como texto, já com o volume correto. */
    public final String uri;
    public final String name;
    public final String mime;
    /** BUCKET_ID da pasta no MediaStore (ou id sintético quando não há bucket). */
    public final String folderId;
    public final String folderName;
    /** Caminho de arquivo quando o MediaStore o expõe; pode ser "" em Android novo. */
    public final String path;
    public final long size;
    /** DATE_ADDED do MediaStore, em segundos desde a época Unix. */
    public final long dateAddedSec;
    public final int width;
    public final int height;
    public final boolean video;

    public MediaItem(long id, String uri, String name, String mime,
                     String folderId, String folderName, String path,
                     long size, long dateAddedSec,
                     int width, int height, boolean video) {
        this.id = id;
        this.uri = uri == null ? "" : uri;
        this.name = name == null ? "" : name;
        this.mime = mime == null ? "" : mime;
        this.folderId = folderId == null ? "" : folderId;
        this.folderName = folderName == null ? "" : folderName;
        this.path = path == null ? "" : path;
        this.size = size;
        this.dateAddedSec = dateAddedSec;
        this.width = width;
        this.height = height;
        this.video = video;
    }

    public boolean isVideo() {
        return video;
    }

    /** Proporção largura/altura; 1 (quadrado) quando as dimensões são desconhecidas. */
    public float aspect() {
        if (width > 0 && height > 0) {
            return (float) width / (float) height;
        }
        return 1f;
    }

    /**
     * Formato em maiúsculas, derivado do mime (com nomes amigáveis para os
     * tipos comuns) ou, na falta dele, da extensão do nome do arquivo.
     */
    public String format() {
        String m = mime.trim().toLowerCase(Locale.US);
        int slash = m.indexOf('/');
        if (slash >= 0 && slash + 1 < m.length()) {
            String subtype = m.substring(slash + 1);
            int semi = subtype.indexOf(';');
            if (semi >= 0) {
                subtype = subtype.substring(0, semi);
            }
            String friendly = friendlyFormat(subtype.trim());
            if (friendly != null) {
                return friendly;
            }
            String cleaned = subtype.replaceAll("[^a-z0-9]", "").toUpperCase(Locale.US);
            if (!cleaned.isEmpty()) {
                return cleaned;
            }
        }
        int dot = name.lastIndexOf('.');
        if (dot >= 0 && dot + 1 < name.length()) {
            String ext = name.substring(dot + 1).replaceAll("[^A-Za-z0-9]", "");
            if (!ext.isEmpty()) {
                return ext.toUpperCase(Locale.US);
            }
        }
        return video ? "VÍDEO" : "IMAGEM";
    }

    private static String friendlyFormat(String subtype) {
        switch (subtype) {
            case "jpeg":
            case "pjpeg":
                return "JPG";
            case "png":
                return "PNG";
            case "gif":
                return "GIF";
            case "webp":
                return "WEBP";
            case "heic":
                return "HEIC";
            case "heif":
                return "HEIF";
            case "avif":
                return "AVIF";
            case "bmp":
            case "x-ms-bmp":
                return "BMP";
            case "svg+xml":
                return "SVG";
            case "mp4":
                return "MP4";
            case "quicktime":
                return "MOV";
            case "x-matroska":
                return "MKV";
            case "webm":
                return "WEBM";
            case "x-msvideo":
            case "avi":
                return "AVI";
            case "3gpp":
                return "3GP";
            case "mpeg":
                return videoOrImageMpeg();
            default:
                return null;
        }
    }

    private String videoOrImageMpeg() {
        return video ? "MPG" : "MPEG";
    }

    public String sizeLabel() {
        return humanSize(size);
    }

    public String dateLabel() {
        return humanDate(dateAddedSec);
    }

    public String dimsLabel() {
        if (width > 0 && height > 0) {
            return width + " × " + height;
        }
        return "Dimensões desconhecidas";
    }

    /** Proporção simplificada, ex.: "16:9", "4:3", "1:1" ou "2,39:1" nas extremas. */
    public String ratioLabel() {
        if (width <= 0 || height <= 0) {
            return "—";
        }
        int g = gcd(width, height);
        int w = width / g;
        int h = height / g;
        if (w <= 32 && h <= 32) {
            return w + ":" + h;
        }
        float ratio = (float) width / (float) height;
        return String.format(Locale.forLanguageTag("pt-BR"), "%.2f:1", ratio);
    }

    private static int gcd(int a, int b) {
        while (b != 0) {
            int t = a % b;
            a = b;
            b = t;
        }
        return a <= 0 ? 1 : a;
    }

    /** Tamanho legível em português: "850 B", "1,4 MB", "2,1 GB"... */
    public static String humanSize(long bytes) {
        if (bytes < 0) {
            return "Tamanho desconhecido";
        }
        if (bytes < 1024L) {
            return bytes + " B";
        }
        String[] units = {"KB", "MB", "GB", "TB", "PB"};
        double value = bytes;
        int unit = -1;
        while (value >= 1024.0 && unit < units.length - 1) {
            value /= 1024.0;
            unit++;
        }
        Locale pt = Locale.forLanguageTag("pt-BR");
        if (value >= 100.0) {
            return String.format(pt, "%.0f %s", value, units[unit]);
        }
        return String.format(pt, "%.1f %s", value, units[unit]);
    }

    /** Data legível a partir de segundos desde a época: "31/12/2026 16:36". */
    public static String humanDate(long sec) {
        if (sec <= 0) {
            return "Data desconhecida";
        }
        SimpleDateFormat fmt = new SimpleDateFormat("dd/MM/yyyy HH:mm",
                Locale.forLanguageTag("pt-BR"));
        return fmt.format(new Date(sec * 1000L));
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof MediaItem)) {
            return false;
        }
        MediaItem that = (MediaItem) other;
        return id == that.id && uri.equals(that.uri);
    }

    @Override
    public int hashCode() {
        return (int) (id ^ (id >>> 32)) * 31 + uri.hashCode();
    }

    @Override
    public String toString() {
        return name.isEmpty() ? uri : name;
    }
}
