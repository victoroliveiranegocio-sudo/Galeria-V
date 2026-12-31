package com.victor.galeriav.data;

import android.content.Context;
import android.content.SharedPreferences;

import com.victor.galeriav.domain.DisplayStyle;
import com.victor.galeriav.domain.Harmony;
import com.victor.galeriav.domain.ThumbShape;
import com.victor.galeriav.domain.TransitionStyle;

/**
 * Preferências persistentes do GaleriaV (SharedPreferences).
 * Escritas usam apply() (assíncrono), então podem ser chamadas da UI.
 */
public final class Prefs {

    private static final String FILE = "galeriav_prefs";

    private static final String K_FOLDER_STYLE = "folder_style";
    private static final String K_MEDIA_STYLE = "media_style";
    private static final String K_THUMB_SHAPE = "thumb_shape";
    private static final String K_BASE_COLOR = "base_color";
    private static final String K_HARMONY = "harmony";
    private static final String K_AMOLED = "amoled";
    private static final String K_FONT_COLOR = "font_color";
    private static final String K_FONT_NAME = "font_name";
    private static final String K_BG_PATH = "background_path";
    private static final String K_BG_BLUR = "background_blur";
    private static final String K_PARALLAX = "parallax";
    private static final String K_TRASH = "trash_enabled";
    private static final String K_TRANSITION = "transition";
    private static final String K_FONT_HINT = "font_folder_hint_shown";
    private static final String K_EDITOR_PACKAGE = "editor_package";
    private static final String K_EDITOR_CLASS = "editor_class";
    private static final String K_EDITOR_LABEL = "editor_label";

    /** Cor base padrão do tema: um verde-azulado (teal). */
    public static final int DEFAULT_BASE_COLOR = 0xFF0E7C86;
    public static final int DEFAULT_FONT_COLOR = 0xFFFFFFFF;
    public static final int DEFAULT_BG_BLUR = 18;

    private static volatile Prefs instance;

    private final SharedPreferences sp;

    public Prefs(Context context) {
        Context app = context.getApplicationContext();
        this.sp = (app != null ? app : context).getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    // Getters seguros: tipo trocado em backup/versão antiga vira
    // padrão (e a chave é removida), nunca crash na abertura.
    private String safeString(String key, String def) {
        try { return sp.getString(key, def); }
        catch (ClassCastException e) { sp.edit().remove(key).apply(); return def; }
    }
    private int safeInt(String key, int def) {
        try { return sp.getInt(key, def); }
        catch (ClassCastException e) { sp.edit().remove(key).apply(); return def; }
    }
    private boolean safeBoolean(String key, boolean def) {
        try { return sp.getBoolean(key, def); }
        catch (ClassCastException e) { sp.edit().remove(key).apply(); return def; }
    }

    /** Instância única do processo. */
    public static Prefs get(Context context) {
        Prefs local = instance;
        if (local == null) {
            synchronized (Prefs.class) {
                local = instance;
                if (local == null) {
                    local = new Prefs(context);
                    instance = local;
                }
            }
        }
        return local;
    }

    // --- Estilos de mostragem -------------------------------------------------

    public DisplayStyle folderStyle() {
        return DisplayStyle.fromName(safeString(K_FOLDER_STYLE, null), DisplayStyle.PANORAMA);
    }

    public void setFolderStyle(DisplayStyle style) {
        if (style != null) {
            sp.edit().putString(K_FOLDER_STYLE, style.name()).apply();
        }
    }

    public DisplayStyle mediaStyle() {
        return DisplayStyle.fromName(safeString(K_MEDIA_STYLE, null), DisplayStyle.PINTEREST);
    }

    public void setMediaStyle(DisplayStyle style) {
        if (style != null) {
            sp.edit().putString(K_MEDIA_STYLE, style.name()).apply();
        }
    }

    public ThumbShape thumbShape() {
        return ThumbShape.fromName(safeString(K_THUMB_SHAPE, null), ThumbShape.SQUIRCLE);
    }

    public void setThumbShape(ThumbShape shape) {
        if (shape != null) {
            sp.edit().putString(K_THUMB_SHAPE, shape.name()).apply();
        }
    }

    // --- Tema -----------------------------------------------------------------

    public int baseColor() {
        return safeInt(K_BASE_COLOR, DEFAULT_BASE_COLOR);
    }

    public void setBaseColor(int color) {
        sp.edit().putInt(K_BASE_COLOR, color).apply();
    }

    public Harmony harmony() {
        return Harmony.fromName(safeString(K_HARMONY, null), Harmony.ANALOGA);
    }

    public void setHarmony(Harmony harmony) {
        if (harmony != null) {
            sp.edit().putString(K_HARMONY, harmony.name()).apply();
        }
    }

    public boolean amoled() {
        return safeBoolean(K_AMOLED, false);
    }

    public void setAmoled(boolean amoled) {
        sp.edit().putBoolean(K_AMOLED, amoled).apply();
    }

    // --- Fonte ----------------------------------------------------------------

    public int fontColor() {
        return safeInt(K_FONT_COLOR, DEFAULT_FONT_COLOR);
    }

    public void setFontColor(int color) {
        sp.edit().putInt(K_FONT_COLOR, color).apply();
    }

    /** Nome da fonte instalada (arquivo em files/fontes); "" = fonte padrão do sistema. */
    public String fontName() {
        String name = safeString(K_FONT_NAME, "");
        return name == null ? "" : name;
    }

    public void setFontName(String name) {
        sp.edit().putString(K_FONT_NAME, name == null ? "" : name).apply();
    }

    public boolean fontFolderHintShown() {
        return safeBoolean(K_FONT_HINT, false);
    }

    public void setFontFolderHintShown(boolean shown) {
        sp.edit().putBoolean(K_FONT_HINT, shown).apply();
    }

    // --- Fundo ----------------------------------------------------------------

    /** Caminho da imagem de fundo copiada para o app; "" = sem imagem (gradiente). */
    public String backgroundPath() {
        String path = safeString(K_BG_PATH, "");
        return path == null ? "" : path;
    }

    public void setBackgroundPath(String path) {
        sp.edit().putString(K_BG_PATH, path == null ? "" : path).apply();
    }

    /** Intensidade do desfoque do fundo, sempre entre 0 e 50. */
    public int backgroundBlur() {
        return clampBlur(safeInt(K_BG_BLUR, DEFAULT_BG_BLUR));
    }

    public void setBackgroundBlur(int blur) {
        sp.edit().putInt(K_BG_BLUR, clampBlur(blur)).apply();
    }

    private static int clampBlur(int blur) {
        return Math.max(0, Math.min(50, blur));
    }

    public boolean parallax() {
        return safeBoolean(K_PARALLAX, true);
    }

    public void setParallax(boolean parallax) {
        sp.edit().putBoolean(K_PARALLAX, parallax).apply();
    }

    // --- Comportamento --------------------------------------------------------

    public boolean trashEnabled() {
        return safeBoolean(K_TRASH, true);
    }

    public void setTrashEnabled(boolean enabled) {
        sp.edit().putBoolean(K_TRASH, enabled).apply();
    }

    // --- App de edição ("Editar em outro app") ------------------------------

    /** Pacote do app de edição escolhido uma única vez; "" = perguntar. */
    public String editorPackage() {
        String pkg = safeString(K_EDITOR_PACKAGE, "");
        return pkg == null ? "" : pkg;
    }

    /** Componente (activity) do app de edição escolhido; "" = perguntar. */
    public String editorClass() {
        String cls = safeString(K_EDITOR_CLASS, "");
        return cls == null ? "" : cls;
    }

    /** Nome exibível do app de edição escolhido, guardado junto. */
    public String editorLabel() {
        String label = safeString(K_EDITOR_LABEL, "");
        return label == null ? "" : label;
    }

    /** Salva a escolha do app de edição (seletor ou configurações). */
    public void setEditorApp(String pkg, String cls, String label) {
        sp.edit()
                .putString(K_EDITOR_PACKAGE, pkg == null ? "" : pkg)
                .putString(K_EDITOR_CLASS, cls == null ? "" : cls)
                .putString(K_EDITOR_LABEL, label == null ? "" : label)
                .apply();
    }

    /** Limpa a escolha: volta a perguntar ao editar. */
    public void clearEditorApp() {
        setEditorApp("", "", "");
    }

    public TransitionStyle transition() {
        return TransitionStyle.fromName(safeString(K_TRANSITION, null), TransitionStyle.FADE);
    }

    public void setTransition(TransitionStyle transition) {
        if (transition != null) {
            sp.edit().putString(K_TRANSITION, transition.name()).apply();
        }
    }
}
