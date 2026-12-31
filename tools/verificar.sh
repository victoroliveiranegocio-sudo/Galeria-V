#!/bin/bash
# Trava anti-regressão do GaleriaV. Roda antes do build no CI e local.
set -e
cd "$(dirname "$0")/.."
# Ícones e botão são binários em base64: restaura os faltantes (idempotente).
if [ ! -f app/src/main/res/mipmap-xxxhdpi/ic_launcher.png ] || \
   [ ! -f app/src/main/res/drawable-nodpi/menu_tres_tracos.png ]; then
  base64 -d tools/icones-launcher.tar.gz.b64 | tar xzf - -C .
fi
fail() { echo "TRAVA: $1"; exit 1; }
JAVA=app/src/main/java/com/victor/galeriav
# Estrutura raiz por camadas
for p in core data domain media theme download ui/home ui/folder ui/viewer ui/settings ui/sites ui/windows; do
  test -d "$JAVA/$p" || fail "falta camada $p"
done
# Arquivos do lote 1
for f in MainActivity.java core/AppExecutors.java core/Host.java core/Ui.java \
  domain/MediaItem.java domain/FolderItem.java domain/DisplayStyle.java \
  domain/ThumbShape.java domain/Harmony.java domain/TransitionStyle.java \
  data/Prefs.java data/MediaRepository.java data/TrashManager.java data/FontStore.java \
  media/ThumbLoader.java media/Blur.java media/PanoramaLoader.java \
  theme/ThemeEngine.java theme/BackgroundView.java \
  ui/home/HomeScreen.java ui/folder/FolderScreen.java ui/viewer/ViewerScreen.java \
  ui/settings/SettingsScreen.java ui/sites/SitesScreen.java \
  ui/windows/FloatingWindow.java download/DownloadQueue.java; do
  test -f "$JAVA/$f" || fail "falta $f"
done
# domain é Java puro
if grep -rq "^import android" "$JAVA/domain"; then fail "domain importando android"; fi
# Versão do lote 3
grep -q "^4 1.03$" tools/versao.txt || fail "versao.txt fora do lote 3"
# Manifesto e ícone do mascote
grep -q 'android:label="GaleriaV"' app/src/main/AndroidManifest.xml || fail "label"
grep -q 'android:icon="@mipmap/ic_launcher"' app/src/main/AndroidManifest.xml || fail "icon"
grep -q 'android:roundIcon="@mipmap/ic_launcher_round"' app/src/main/AndroidManifest.xml || fail "roundIcon"
grep -q 'READ_MEDIA_IMAGES' app/src/main/AndroidManifest.xml || fail "permissao imagens"
test -f app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml || fail "adaptive icon"
for d in mdpi hdpi xhdpi xxhdpi xxxhdpi; do
  test -f "app/src/main/res/mipmap-$d/ic_launcher.png" || fail "falta icone $d"
  test -f "app/src/main/res/mipmap-$d/ic_launcher_foreground.png" || fail "falta foreground $d"
done
test -f app/src/main/res/drawable-nodpi/menu_tres_tracos.png || fail "falta botao tres tracos"
# Pontos do lote 1
grep -q "PANORAMA_H" "$JAVA/domain/DisplayStyle.java" || fail "panorama horizontal"
grep -q "PINTEREST" "$JAVA/domain/DisplayStyle.java" || fail "estilo pinterest"
grep -q "QUADRUPLA" "$JAVA/domain/Harmony.java" || fail "harmonia quadrupla"
grep -rq "30" "$JAVA/data/TrashManager.java" || fail "lixeira 30 dias"
grep -q "menu_tres_tracos" "$JAVA/MainActivity.java" || fail "botao unico"
grep -rqi "escolher pasta" "$JAVA/ui/settings" || fail "janela escolher pasta"
# Lote 2: sites e download de verdade (sem placeholder)
for f in ui/sites/BrowserScreen.java ui/sites/ImagePickerScreen.java \
  ui/sites/ImageCollector.java ui/sites/AdBlock.java ui/sites/SitesUi.java \
  data/SiteStore.java domain/SiteItem.java domain/CollectedImage.java \
  download/BestQuality.java download/DownloadRegistry.java; do
  test -f "$JAVA/$f" || fail "falta lote2 $f"
done
if grep -rqi "em breve" "$JAVA/ui/sites" "$JAVA/download"; then fail "placeholder lote 2"; fi
grep -q "INTERNET" app/src/main/AndroidManifest.xml || fail "permissao internet sites"
grep -q "READ_MEDIA_VISUAL_USER_SELECTED" app/src/main/AndroidManifest.xml || fail "acesso parcial"
grep -q "createDeleteRequest" "$JAVA/data/TrashManager.java" || fail "consentimento lixeira"
grep -q "DownloadQueue.get" "$JAVA/MainActivity.java" || fail "retomada fila download"
grep -q "handleActivityResult" "$JAVA/ui/sites/SitesScreen.java" || fail "destino saf sites"
# Sem dependências externas
if grep -rq "^import androidx" app/src/main/java; then fail "androidx entrou"; fi
if grep -rq "^import com.google" app/src/main/java; then fail "dependencia externa entrou"; fi
# Docs da casa
for f in README.md LEIA-ME-PARA-OUTRA-IA.md ARQUITETURA.md PEDIDOS.md \
  tools/build-ci.sh .github/workflows/build-apk.yml tools/icones-launcher.tar.gz.b64; do
  test -f "$f" || fail "falta $f"
done
# Lote 3 (1.03): tela cheia imersiva, botões e gestos (POCO M6 Pro 4G)
test -f "$JAVA/core/Immersive.java" || fail "falta Immersive"
grep -q "BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE" "$JAVA/core/Immersive.java" || fail "revelar transitorio"
grep -q "SYSTEM_UI_FLAG_IMMERSIVE_STICKY" "$JAVA/core/Immersive.java" || fail "imersivo legado"
grep -q "setDecorFitsSystemWindows(false)" "$JAVA/core/Immersive.java" || fail "edge-to-edge"
grep -q "getInsetsIgnoringVisibility" "$JAVA/core/Immersive.java" || fail "insets reservados"
grep -q "getMandatorySystemGestureInsets" "$JAVA/core/Immersive.java" || fail "gestos obrigatorios"
grep -q "setSystemGestureExclusionRects" "$JAVA/core/Immersive.java" || fail "exclusao gesto menu"
grep -q "Immersive.apply(this)" "$JAVA/MainActivity.java" || fail "imersivo na activity"
grep -q "applySafePadding(content" "$JAVA/MainActivity.java" || fail "conteudo seguro"
grep -q "excludeFromSystemGestures(menuButton)" "$JAVA/MainActivity.java" || fail "menu fora do gesto"
grep -q "onWindowFocusChanged" "$JAVA/MainActivity.java" || fail "restaura imersivo no foco"
grep -q "registerOnBackInvokedCallback" "$JAVA/MainActivity.java" || fail "voltar preditivo"
grep -q "private void handleBack()" "$JAVA/MainActivity.java" || fail "voltar unico"
grep -q "Immersive.safeInsets" "$JAVA/ui/viewer/ViewerScreen.java" || fail "overlays viewer seguros"
grep -q "applySafePadding(veil" "$JAVA/ui/windows/FloatingWindow.java" || fail "janela flutuante segura"
grep -q 'android:enableOnBackInvokedCallback="true"' app/src/main/AndroidManifest.xml || fail "callback voltar manifesto"
grep -q "shortEdges" app/src/main/res/values/styles.xml || fail "recorte camera"
grep -q "@android:color/transparent" app/src/main/res/values/styles.xml || fail "barras transparentes"
echo "verificar: OK 1.03"
