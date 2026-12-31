package com.victor.galeriav.core;

import android.app.Activity;

import com.victor.galeriav.domain.FolderItem;
import com.victor.galeriav.domain.MediaItem;

import java.util.List;

/**
 * Ponte entre as telas (ui/*) e a Activity que as hospeda.
 * As telas só conhecem esta interface; navegação, seletores do sistema
 * e tema ficam com a Activity.
 */
public interface Host {

    /** Abre a tela de mídias da pasta. */
    void openFolder(FolderItem f);

    /** Abre o visualizador na lista dada, começando no índice dado. */
    void openMedia(List<MediaItem> list, int index);

    /** Abre a tela de configurações. */
    void openSettings();

    /** Volta uma tela (ou fecha o app, se já estiver na raiz). */
    void back();

    /** Reaplica tema/fundo depois de uma mudança nas configurações. */
    void refreshTheme();

    /** Pede ao sistema a escolha da imagem de fundo. */
    void pickBackground();

    /** Pede ao sistema a escolha da pasta de fontes (SAF, árvore de documentos). */
    void pickFontFolder();

    /**
     * Gira a tela do visualizador: retrato <-> paisagem. Só vale no
     * visualizador; ao sair dele, a orientação volta ao normal.
     */
    void toggleViewerOrientation();

    /** Mostra um aviso curto. */
    void toast(String msg);

    /** A Activity hospedeira, para janelas flutuantes e intents. */
    Activity activity();
}
