package com.victor.galeriav.domain;

/** Estilo de mostragem das pastas e das mídias. Java puro, sem android.*. */
public enum DisplayStyle {
    PINTEREST("Pinterest"),
    GRID_2("Grade · 2 colunas"),
    GRID_3("Grade · 3 colunas"),
    GRID_4("Grade · 4 colunas"),
    LIST("Lista"),
    FEED("Feed"),
    PANORAMA("Panorama"),
    PANORAMA_H("Panorama horizontal");

    private final String label;

    DisplayStyle(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** Lê pelo nome persistido; valor ausente ou inválido volta para o padrão dado. */
    public static DisplayStyle fromName(String name, DisplayStyle padrao) {
        if (name != null) {
            try {
                return valueOf(name.trim());
            } catch (IllegalArgumentException ignored) {
                // cai para o padrão abaixo
            }
        }
        return padrao != null ? padrao : PINTEREST;
    }
}
