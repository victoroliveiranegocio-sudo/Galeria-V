package com.victor.galeriav.ui.windows;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.victor.galeriav.core.Host;
import com.victor.galeriav.core.Ui;
import com.victor.galeriav.data.Prefs;
import com.victor.galeriav.domain.MediaItem;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Ações de mídia para outros apps: compartilhar e editar em outro app.
 *
 * Compartilhar usa o seletor do Android (ACTION_SEND) com a URI de
 * conteúdo e o tipo da mídia — imagem ou vídeo. Editar (só imagem) usa
 * ACTION_EDIT: na primeira vez o usuário escolhe o app uma única vez
 * na janela flutuante, a escolha fica salva nas preferências e pode ser
 * trocada nas configurações; nas próximas, abre direto no app salvo.
 * Se o app salvo foi desinstalado, desativado ou não aceita mais o
 * tipo da imagem, a escolha é limpa e o seletor volta a aparecer.
 *
 * A URI é sempre content:// do MediaStore, nunca caminho cru, com
 * permissão temporária de leitura (compartilhar) ou leitura e escrita
 * (editar, para o editor poder salvar por cima), propagada também via
 * ClipData para o seletor do sistema repassar a concessão.
 */
public final class MediaActions {

    private MediaActions() {
    }

    /** Um app capaz de editar imagem, para o seletor e as configurações. */
    public static final class EditorApp {
        public final String label;
        public final String packageName;
        public final String className;
        public final Drawable icon;

        EditorApp(String label, String packageName, String className, Drawable icon) {
            this.label = label;
            this.packageName = packageName;
            this.className = className;
            this.icon = icon;
        }

        public boolean matches(String pkg, String cls) {
            return packageName.equals(pkg) && className.equals(cls);
        }
    }

    // ------------------------------------------------------------------
    // Compartilhar
    // ------------------------------------------------------------------

    /** Abre o seletor do Android para compartilhar a mídia. */
    public static void share(Host host, MediaItem item) {
        if (host == null || item == null) {
            return;
        }
        Uri uri = Uri.parse(item.uri);
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType(mimeOf(item));
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.putExtra(Intent.EXTRA_TITLE, item.name);
        intent.setClipData(ClipData.newUri(
                host.activity().getContentResolver(), item.name, uri));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            host.activity().startActivity(
                    Intent.createChooser(intent, "Compartilhar"));
        } catch (ActivityNotFoundException e) {
            host.toast("Nenhum app de compartilhamento encontrado no aparelho.");
        } catch (SecurityException e) {
            host.toast("Não foi possível compartilhar esta mídia.");
        }
    }

    // ------------------------------------------------------------------
    // Editar em outro app
    // ------------------------------------------------------------------

    /**
     * Edita a imagem no app salvo; sem app salvo (ou app salvo inválido),
     * mostra o seletor em janela flutuante para escolher uma única vez.
     */
    public static void edit(Host host, MediaItem item) {
        if (host == null || item == null) {
            return;
        }
        if (item.isVideo()) {
            host.toast("Editar em outro app é só para imagens.");
            return;
        }
        Prefs prefs = Prefs.get(host.activity());
        String pkg = prefs.editorPackage();
        String cls = prefs.editorClass();
        if (!pkg.isEmpty() && !cls.isEmpty()) {
            EditorApp saved = findEditor(host.activity(), mimeOf(item), pkg, cls);
            if (saved != null) {
                launchEditor(host, item, saved);
                return;
            }
            // App desinstalado/desativado ou não aceita este tipo:
            // limpa a escolha e volta ao seletor, sem travar o usuário.
            prefs.clearEditorApp();
            host.toast("O app de edição escolhido não está mais disponível.");
        }
        showEditorPicker(host, item);
    }

    /** Seletor de app de edição em janela flutuante; salva e já abre. */
    private static void showEditorPicker(final Host host, final MediaItem item) {
        Activity activity = host.activity();
        List<EditorApp> editors = editorApps(activity, mimeOf(item));
        if (editors.isEmpty()) {
            host.toast("Nenhum app de edição de imagem encontrado no aparelho.");
            return;
        }
        Prefs prefs = Prefs.get(activity);
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);

        TextView hint = Ui.text(activity,
                "Escolha uma vez; nas próximas, abre direto neste app. "
                        + "Dá para trocar depois nas configurações.",
                13.5f, com.victor.galeriav.theme.ThemeEngine.withAlpha(
                        prefs.fontColor(), 0.8f));
        hint.setLineSpacing(0f, 1.25f);
        hint.setPadding(Ui.dp(activity, 4f), 0, Ui.dp(activity, 4f),
                Ui.dp(activity, 8f));
        content.addView(hint);

        for (final EditorApp editor : editors) {
            content.addView(editorRow(activity, prefs, editor, () -> {
                FloatingWindow.dismissTop(activity);
                Prefs.get(activity).setEditorApp(
                        editor.packageName, editor.className, editor.label);
                launchEditor(host, item, editor);
            }));
        }
        FloatingWindow.show(activity, "Editar em outro app", content);
    }

    /** Linha do seletor: ícone do app e nome, área de toque confortável. */
    private static View editorRow(Context ctx, Prefs prefs, EditorApp editor,
                                  final Runnable action) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Ui.dp(ctx, 56f));
        int padV = Ui.dp(ctx, 8f);
        row.setPadding(Ui.dp(ctx, 4f), padV, Ui.dp(ctx, 4f), padV);
        row.setClickable(true);
        row.setFocusable(true);
        row.setContentDescription(editor.label);
        row.setOnClickListener(v -> action.run());

        ImageView icon = new ImageView(ctx);
        if (editor.icon != null) {
            icon.setImageDrawable(editor.icon);
        }
        int iconSize = Ui.dp(ctx, 40f);
        LinearLayout.LayoutParams iconLp =
                new LinearLayout.LayoutParams(iconSize, iconSize);
        iconLp.rightMargin = Ui.dp(ctx, 14f);
        row.addView(icon, iconLp);

        TextView label = Ui.text(ctx, editor.label, 15.5f, prefs.fontColor());
        label.setTypeface(Typeface.DEFAULT);
        row.addView(label, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    /** Abre o editor escolhido com leitura e escrita temporárias na URI. */
    private static void launchEditor(Host host, MediaItem item, EditorApp editor) {
        Activity activity = host.activity();
        Uri uri = Uri.parse(item.uri);
        Intent intent = new Intent(Intent.ACTION_EDIT);
        intent.setDataAndType(uri, mimeOf(item));
        intent.setComponent(new ComponentName(editor.packageName, editor.className));
        intent.setClipData(ClipData.newUri(
                activity.getContentResolver(), item.name, uri));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        // Concessão explícita ao pacote, além das flags do intent.
        try {
            activity.grantUriPermission(editor.packageName, uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (SecurityException ignored) {
            // As flags do intent ainda valem; o editor decide.
        }
        try {
            activity.startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException e) {
            // Sumiu ou perdeu permissão entre a escolha e a abertura:
            // limpa e volta ao seletor.
            Prefs.get(activity).clearEditorApp();
            host.toast("O app de edição escolhido não está mais disponível.");
            showEditorPicker(host, item);
        }
    }

    // ------------------------------------------------------------------
    // Descoberta de editores (seletor e configurações)
    // ------------------------------------------------------------------

    /**
     * Apps instalados que aceitam editar o tipo dado, ordenados pelo
     * nome, sem duplicar o mesmo componente. A visibilidade de pacotes
     * vem das {@code <queries>} do manifesto (ACTION_EDIT image/*).
     */
    public static List<EditorApp> editorApps(Context ctx, String mime) {
        List<EditorApp> out = new ArrayList<>();
        if (ctx == null) {
            return out;
        }
        Intent probe = new Intent(Intent.ACTION_EDIT);
        probe.setType(mime == null || mime.isEmpty() ? "image/*" : mime);
        PackageManager pm = ctx.getPackageManager();
        List<ResolveInfo> resolved;
        try {
            resolved = pm.queryIntentActivities(probe, PackageManager.MATCH_DEFAULT_ONLY);
        } catch (Exception e) {
            return out;
        }
        if (resolved == null) {
            return out;
        }
        for (ResolveInfo info : resolved) {
            if (info == null || info.activityInfo == null) {
                continue;
            }
            String pkg = info.activityInfo.packageName;
            String cls = info.activityInfo.name;
            if (pkg == null || cls == null
                    || pkg.equals(ctx.getPackageName())) {
                continue; // nunca listar o próprio GaleriaV como editor
            }
            boolean duplicate = false;
            for (EditorApp existing : out) {
                if (existing.matches(pkg, cls)) {
                    duplicate = true;
                    break;
                }
            }
            if (duplicate) {
                continue;
            }
            CharSequence label = info.loadLabel(pm);
            Drawable icon = null;
            try {
                icon = info.loadIcon(pm);
            } catch (Exception ignored) {
                // Sem ícone, a linha mostra só o nome.
            }
            out.add(new EditorApp(
                    label == null ? pkg : label.toString(), pkg, cls, icon));
        }
        Collections.sort(out, new Comparator<EditorApp>() {
            @Override
            public int compare(EditorApp a, EditorApp b) {
                return a.label.toLowerCase(Locale.ROOT)
                        .compareTo(b.label.toLowerCase(Locale.ROOT));
            }
        });
        return out;
    }

    /** O app salvo, se ainda existir e aceitar o tipo; senão null. */
    private static EditorApp findEditor(Context ctx, String mime,
                                        String pkg, String cls) {
        for (EditorApp editor : editorApps(ctx, mime)) {
            if (editor.matches(pkg, cls)) {
                return editor;
            }
        }
        return null;
    }

    /** Rótulo do app de edição salvo para as configurações; "" se nenhum. */
    public static String savedEditorLabel(Context ctx) {
        Prefs prefs = Prefs.get(ctx);
        String pkg = prefs.editorPackage();
        String cls = prefs.editorClass();
        if (pkg.isEmpty() || cls.isEmpty()) {
            return "";
        }
        EditorApp saved = findEditor(ctx, "image/*", pkg, cls);
        if (saved != null) {
            return saved.label;
        }
        // Salvo mas sumido: mostra o nome guardado; ao editar, o
        // seletor volta e a escolha é refeita.
        return prefs.editorLabel();
    }

    /** Tipo MIME da mídia, com curinga por natureza quando desconhecido. */
    private static String mimeOf(MediaItem item) {
        if (item.mime != null && item.mime.contains("/")) {
            return item.mime;
        }
        return item.isVideo() ? "video/*" : "image/*";
    }
}
