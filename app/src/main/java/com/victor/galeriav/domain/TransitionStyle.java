package com.victor.galeriav.domain;

/** Transição ao trocar de mídia no visualizador. Java puro, sem android.*. */
public enum TransitionStyle {
    FADE("Desvanecer"),
    SLIDE("Deslizar"),
    ZOOM("Zoom"),
    FLIP("Virar"),
    NONE("Nenhuma");

    private final String label;

    TransitionStyle(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** Lê pelo nome persistido; valor ausente ou inválido volta para o padrão dado. */
    public static TransitionStyle fromName(String name, TransitionStyle padrao) {
        if (name != null) {
            try {
                return valueOf(name.trim());
            } catch (IllegalArgumentException ignored) {
                // cai para o padrão abaixo
            }
        }
        return padrao != null ? padrao : FADE;
    }
}
