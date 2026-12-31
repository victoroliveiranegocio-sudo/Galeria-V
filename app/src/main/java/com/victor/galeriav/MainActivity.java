package com.victor.galeriav;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.window.OnBackInvokedCallback;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.Toast;

import com.victor.galeriav.core.AppExecutors;
import com.victor.galeriav.core.CrashLog;
import com.victor.galeriav.core.Host;
import com.victor.galeriav.core.Immersive;
import com.victor.galeriav.core.Ui;
import com.victor.galeriav.data.FontStore;
import com.victor.galeriav.data.Prefs;
import com.victor.galeriav.data.TrashManager;
import com.victor.galeriav.domain.FolderItem;
import com.victor.galeriav.domain.MediaItem;
import com.victor.galeriav.download.DownloadQueue;
import com.victor.galeriav.theme.BackgroundView;
import com.victor.galeriav.theme.Glass;
import com.victor.galeriav.theme.ThemeEngine;
import com.victor.galeriav.ui.folder.FolderScreen;
import com.victor.galeriav.ui.home.HomeScreen;
import com.victor.galeriav.ui.settings.SettingsScreen;
import com.victor.galeriav.ui.sites.SitesScreen;
import com.victor.galeriav.ui.viewer.ViewerScreen;
import com.victor.galeriav.ui.windows.FloatingWindow;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.List;

/**
 * Atividade única do GaleriaV.
 *
 * A tela inicial é sempre a de pastas. O único botão do app é o de três
 * traços no canto inferior direito, flutuando numa bolha de vidro
 * Liquid Glass (1.05), que abre as configurações. A navegação entre pastas, mídia e
 * configurações é uma pilha simples sobre o fundo do tema.
 */
public class MainActivity extends Activity implements Host {

    private static final int REQ_PERMISSION = 10;
    private static final int REQ_BACKGROUND = 11;
    private static final int REQ_FONT_FOLDER = 12;

    private enum Screen { HOME, FOLDER, VIEWER, SETTINGS }

    private BackgroundView background;
    private FrameLayout content;
    private ImageView menuButton;
    private Screen screen = Screen.HOME;
    private FolderItem currentFolder;
    private List<MediaItem> currentMedia;
    private int currentIndex;
    /** Visualizador girado para paisagem pelo ícone de girar a tela. */
    private boolean viewerLandscape;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLog.install(this);
        // Tela cheia imersiva no app inteiro (botões e gestos).
        Immersive.apply(this);
        FrameLayout root = new FrameLayout(this);
        background = new BackgroundView(this);
        // Fundo de ponta a ponta, atrás das barras ocultas e do recorte.
        root.addView(background, new FrameLayout.LayoutParams(-1, -1));
        // Conteúdo interativo dentro da área segura dos insets: nunca
        // atrás da barra de botões nem da área de gestos.
        content = new FrameLayout(this);
        Immersive.applySafePadding(content, true, true, true, true);
        root.addView(content, new FrameLayout.LayoutParams(-1, -1));

        menuButton = new ImageView(this);
        menuButton.setImageResource(R.drawable.menu_tres_tracos);
        menuButton.setContentDescription("Configurações");
        int size = Ui.dp(this, 60);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size);
        lp.gravity = Gravity.BOTTOM | Gravity.END;
        lp.rightMargin = Ui.dp(this, 10);
        lp.bottomMargin = Ui.dp(this, 18);
        int pad = Ui.dp(this, 16);
        menuButton.setPadding(pad, pad, pad, pad);
        menuButton.setOnClickListener(v -> openSettings());
        // Dentro da área segura: acima da barra de botões/gestos.
        content.addView(menuButton, lp);
        Immersive.excludeFromSystemGestures(menuButton);
        setContentView(root);
        registerBackCallback();

        try { background.reload(Prefs.get(this)); }
        catch (Throwable t) { CrashLog.record(t); }
        try { updateMenuTint(); }
        catch (Throwable t) { CrashLog.record(t); }
        try { showHome(); }
        catch (Throwable t) {
            CrashLog.record(t);
            showFallback();
        }
        // Trabalho de fundo só depois do primeiro frame e sempre
        // protegido: lixeira/downloads nunca impedem o app de abrir.
        root.post(() -> {
            try { TrashManager.purgeExpired(this); }
            catch (Throwable t) { CrashLog.record(t); }
            try { DownloadQueue.get(this); }
            catch (Throwable t) { CrashLog.record(t); }
        });
        // Permissão de mídia: sem pedido direto na abertura. Quem
        // pede é a própria tela inicial (janela de confirmação +
        // toque), para não duplicar o fluxo nem disparar o diálogo
        // do sistema antes de o usuário entender o porquê.
    }

    @Override
    protected void onResume() {
        super.onResume();
        Immersive.apply(this);
        try {
            if (background != null && Prefs.get(this).parallax()) {
                background.startSensor();
            }
        } catch (Throwable t) { CrashLog.record(t); }
    }

    @Override
    protected void onPause() {
        try { if (background != null) background.stopSensor(); }
        catch (Throwable ignored) { }
        super.onPause();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // Voltou de diálogo do sistema (permissão, seletor): restaura
        // a tela cheia se as barras tiverem reaparecido.
        if (hasFocus) Immersive.apply(this);
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        com.victor.galeriav.media.ThumbLoader.clearMemory();
        com.victor.galeriav.media.PanoramaLoader.clearMemory();
    }

    // ---------- Host ----------
    @Override public Activity activity() { return this; }

    @Override
    public void openFolder(FolderItem folder) {
        resetOrientation();
        currentFolder = folder;
        screen = Screen.FOLDER;
        swap(FolderScreen.create(this, folder), true);
    }

    @Override
    public void openMedia(List<MediaItem> list, int index) {
        currentMedia = list;
        currentIndex = index;
        screen = Screen.VIEWER;
        swap(ViewerScreen.create(this, list, index), false);
    }

    @Override
    public void openSettings() {
        if (screen == Screen.SETTINGS) return;
        resetOrientation();
        screen = Screen.SETTINGS;
        // Sem o botão de três traços dentro das configurações:
        // lá ele não teria função (já estamos nelas).
        swap(SettingsScreen.create(this), false);
    }

    @Override
    public void back() {
        onBackPressed();
    }

    @Override
    public void refreshTheme() {
        background.reload(Prefs.get(this));
        updateMenuTint();
        if (Prefs.get(this).parallax()) background.startSensor();
        else background.stopSensor();
        rebuildCurrent();
    }

    @Override
    public void pickBackground() {
        Intent intent = new Intent(Intent.ACTION_PICK);
        intent.setType("image/*");
        try {
            startActivityForResult(intent, REQ_BACKGROUND);
        } catch (Exception e) {
            Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
            fallback.setType("image/*");
            startActivityForResult(fallback, REQ_BACKGROUND);
        }
    }

    @Override
    public void pickFontFolder() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, REQ_FONT_FOLDER);
    }

    /**
     * Girar a tela no visualizador (ícone no canto inferior esquerdo):
     * alterna retrato e paisagem só enquanto a mídia está aberta.
     * configChanges já cobre orientation|screenSize, então a tela não
     * é recriada — a mídia, o zoom e a posição se mantêm. Paisagem usa
     * sensor (os dois lados); voltar ao retrato fixa o retrato.
     */
    @Override
    public void toggleViewerOrientation() {
        if (screen != Screen.VIEWER) return;
        viewerLandscape = !viewerLandscape;
        setRequestedOrientation(viewerLandscape
                ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        Immersive.apply(this);
    }

    /** Ao sair do visualizador, o app não fica preso na horizontal. */
    private void resetOrientation() {
        if (viewerLandscape) {
            viewerLandscape = false;
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        }
    }

    @Override
    public void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    // ---------- navegação ----------
    /** Tela mínima se a inicial falhar: app aberto, sem loop de crash. */
    private void showFallback() {
        android.widget.TextView tv = new android.widget.TextView(this);
        tv.setText("O GaleriaV encontrou um problema ao abrir.\n\n"
                + "Toque no botão de três traços para ver o último erro "
                + "em Configurações > Sobre.");
        tv.setTextColor(0xFFFFFFFF);
        tv.setTextSize(16f);
        int pad = Ui.dp(this, 28);
        tv.setPadding(pad, pad, pad, pad);
        swap(tv, true);
    }

    private void showHome() {
        resetOrientation();
        screen = Screen.HOME;
        currentFolder = null;
        swap(HomeScreen.create(this), true);
    }

    private void rebuildCurrent() {
        switch (screen) {
            case FOLDER:
                if (currentFolder != null) swap(FolderScreen.create(this, currentFolder), true);
                else showHome();
                break;
            case VIEWER:
                if (currentMedia != null) {
                    swap(ViewerScreen.create(this, currentMedia, currentIndex), false);
                } else showHome();
                break;
            case SETTINGS:
                swap(SettingsScreen.create(this), false);
                break;
            default:
                showHome();
        }
    }

    /**
     * Troca a tela. O botão único de três traços só aparece onde ele
     * tem função: HOME e FOLDER (acesso às configurações); oculto em
     * SETTINGS (já estamos nelas) e VIEWER (mídia em tela cheia).
     */
    private void swap(View view, boolean menuVisible) {
        // Remove só a tela anterior; o botão único mora no mesmo
        // contêiner seguro e não pode ser removido junto.
        for (int i = content.getChildCount() - 1; i >= 0; i--) {
            View child = content.getChildAt(i);
            if (child != menuButton) content.removeViewAt(i);
        }
        content.addView(view, 0, new FrameLayout.LayoutParams(-1, -1));
        // Troca de tela elástica e discreta (spring iOS), sem custo
        // por quadro depois da entrada.
        view.setAlpha(0f);
        view.setScaleX(0.985f);
        view.setScaleY(0.985f);
        view.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260)
                .setInterpolator(Glass.spring()).start();
        // Visualizador de ponta a ponta; demais telas na área segura.
        content.setTag(screen != Screen.VIEWER);
        content.requestApplyInsets();
        menuButton.setVisibility(menuVisible ? View.VISIBLE : View.GONE);
        menuButton.bringToFront();
        // Reaplica o imersivo a cada troca de tela: todas em tela cheia.
        Immersive.apply(this);
    }

    /**
     * Tinta do botão de três traços na cor de texto efetiva do tema:
     * o PNG é branco transparente e sumiria sobre fundo claro; com a
     * tinta ele acompanha a cor da fonte escolhida (sem borda, tile
     * ou moldura). No AMOLED com fonte escura salva, força branco —
     * mesma regra de exibição das configurações, sem apagar a
     * preferência.
     */
    private void updateMenuTint() {
        Prefs prefs = Prefs.get(this);
        int color = prefs.fontColor();
        if (prefs.amoled() && isDark(color)) {
            color = 0xFFFFFFFF;
        }
        menuButton.setColorFilter(color);
        // Bolha de vidro translúcida com especular e borda luminosa,
        // tingida pelo tema (vidro escuro no AMOLED).
        menuButton.setBackground(Glass.circle(this, ThemeEngine.colors(prefs), 0.55f));
        Glass.elevate(menuButton, this, 10f);
    }

    /** Luminância percebida baixa demais para fundo preto. */
    private static boolean isDark(int color) {
        double luminance = (0.299 * ((color >> 16) & 0xFF)
                + 0.587 * ((color >> 8) & 0xFF)
                + 0.114 * (color & 0xFF)) / 255.0;
        return luminance < 0.40;
    }

    /**
     * Voltar único para os dois modos do POCO: botão voltar e gesto de
     * voltar das bordas (inclusive o callback preditivo do Android 13+)
     * caem aqui e têm exatamente o mesmo comportamento — fecha a janela
     * flutuante do topo, volta de configurações/pasta/visualizador e,
     * na raiz, sai do app.
     */
    private void handleBack() {
        if (FloatingWindow.hasOpen(this)) {
            FloatingWindow.dismissTop(this);
            return;
        }
        if (screen == Screen.SETTINGS && SettingsScreen.handleBack()) return;
        switch (screen) {
            case VIEWER:
                if (currentFolder != null) openFolder(currentFolder);
                else showHome();
                break;
            case FOLDER:
            case SETTINGS:
                showHome();
                break;
            default:
                finish();
        }
    }

    @Override
    public void onBackPressed() {
        handleBack();
    }

    /** Registra o voltar preditivo (gesto) apontando para o mesmo caminho do botão. */
    private void registerBackCallback() {
        if (Build.VERSION.SDK_INT >= 33) {
            OnBackInvokedCallback callback = this::handleBack;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
        }
    }

    // ---------- resultados ----------
    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        // 7001 é o código usado pelas telas (home/pasta) no fluxo de
        // permissão delas; REQ_PERMISSION fica por compatibilidade.
        if (requestCode == REQ_PERMISSION || requestCode == 7001) rebuildCurrent();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        // Seletor de pasta de destino dos Sites (REQ_DOWNLOAD_FOLDER):
        // repassa antes do guarda de RESULT_OK, porque o cancelamento
        // também precisa chegar lá (aviso + limpeza do pendente).
        if (TrashManager.handleActivityResult(requestCode, resultCode)) return;
        if (SitesScreen.handleActivityResult(requestCode, resultCode, data)) return;
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQ_BACKGROUND) {
            saveBackground(uri);
        } else if (requestCode == REQ_FONT_FOLDER) {
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) { }
            toast("Instalando fontes…");
            FontStore.installBatch(this, uri, result -> {
                toast("Fontes instaladas: " + result.installed
                        + " · já existiam: " + result.skipped);
                refreshTheme();
            });
        }
    }

    /** Copia o fundo escolhido (interna/SD) reduzido para o armazenamento do app. */
    private void saveBackground(Uri uri) {
        AppExecutors.io().execute(() -> {
            try {
                Bitmap bmp;
                int orientation = ExifInterface.ORIENTATION_NORMAL;
                try (InputStream exifIn = getContentResolver().openInputStream(uri)) {
                    if (exifIn != null) {
                        orientation = new ExifInterface(exifIn).getAttributeInt(
                                ExifInterface.TAG_ORIENTATION,
                                ExifInterface.ORIENTATION_NORMAL);
                    }
                } catch (Exception ignored) { }
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    BitmapFactory.Options bounds = new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    BitmapFactory.decodeStream(in, null, bounds);
                    int sample = 1;
                    while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1440) {
                        sample *= 2;
                    }
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inSampleSize = sample;
                    try (InputStream in2 = getContentResolver().openInputStream(uri)) {
                        bmp = BitmapFactory.decodeStream(in2, null, opts);
                    }
                }
                if (bmp == null) throw new IllegalStateException("imagem inválida");
                bmp = applyExifOrientation(bmp, orientation);
                File out = new File(getFilesDir(), "fundo.jpg");
                try (FileOutputStream fos = new FileOutputStream(out)) {
                    bmp.compress(Bitmap.CompressFormat.JPEG, 90, fos);
                }
                Prefs.get(this).setBackgroundPath(out.getAbsolutePath());
                AppExecutors.post(this::refreshTheme);
            } catch (Exception e) {
                AppExecutors.post(() -> FloatingWindow.message(this, "Imagem de fundo",
                        "Não consegui usar essa imagem como fundo."));
            }
        });
    }

    /** Aplica a orientação EXIF antes de gravar o fundo (senão foto girada salva deitada). */
    private static Bitmap applyExifOrientation(Bitmap bmp, int orientation) {
        Matrix matrix = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_ROTATE_90: matrix.postRotate(90); break;
            case ExifInterface.ORIENTATION_ROTATE_180: matrix.postRotate(180); break;
            case ExifInterface.ORIENTATION_ROTATE_270: matrix.postRotate(270); break;
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: matrix.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL: matrix.postScale(1, -1); break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                matrix.postRotate(90); matrix.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                matrix.postRotate(270); matrix.postScale(-1, 1); break;
            default: return bmp;
        }
        try {
            Bitmap rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), matrix, true);
            if (rotated != bmp) bmp.recycle();
            return rotated;
        } catch (Exception e) {
            return bmp;
        }
    }
}
