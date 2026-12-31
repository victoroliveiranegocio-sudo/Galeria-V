package com.victor.galeriav.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Uma pasta de mídias (um bucket do MediaStore) com os totais já somados
 * e as até 4 mídias mais antigas, usadas como capa/panorama da pasta.
 * Java puro, sem android.*.
 */
public final class FolderItem {

    /** BUCKET_ID da pasta (ou id sintético quando o MediaStore não dá bucket). */
    public final String id;
    public final String name;
    public final int count;
    public final long totalSize;
    /** DATE_ADDED (segundos) da mídia mais recente da pasta. */
    public final long newestDateSec;
    /** Até 4 mídias mais antigas, da mais antiga para a mais nova. Nunca nulo. */
    public final List<MediaItem> coverOldest;

    public FolderItem(String id, String name, int count, long totalSize,
                      long newestDateSec, List<MediaItem> coverOldest) {
        this.id = id == null ? "" : id;
        this.name = (name == null || name.trim().isEmpty()) ? "Sem pasta" : name;
        this.count = Math.max(0, count);
        this.totalSize = Math.max(0L, totalSize);
        this.newestDateSec = newestDateSec;
        List<MediaItem> copy = new ArrayList<>();
        if (coverOldest != null) {
            for (MediaItem item : coverOldest) {
                if (item != null && copy.size() < 4) {
                    copy.add(item);
                }
            }
        }
        this.coverOldest = Collections.unmodifiableList(copy);
    }

    /** "1 item" / "128 itens". */
    public String countLabel() {
        return count == 1 ? "1 item" : count + " itens";
    }

    public String sizeLabel() {
        return MediaItem.humanSize(totalSize);
    }

    public String dateLabel() {
        return MediaItem.humanDate(newestDateSec);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof FolderItem)) {
            return false;
        }
        return id.equals(((FolderItem) other).id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return name;
    }
}
