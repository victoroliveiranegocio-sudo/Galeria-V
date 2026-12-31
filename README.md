# GaleriaV

App de galeria do Victor, interface no espírito do Pinterest: grade masonry,
miniaturas justas, pastas com capa panorama. Nome provisório (troca fácil:
`android:label` no manifesto e textos do Sobre).

**Versão 1.05 — lote 5 (visual Pinterest + iOS Liquid Glass)**

- Tela única inicial de pastas (memória interna e cartão SD), capa panorama
  com as 4 primeiras mídias mescladas por desfoque gaussiano com
  transparência real, e panorama horizontal.
- Mostragens das pastas e das mídias: Pinterest, 2x2, 3x3, 4x4, lista
  detalhada, feed estilo Instagram, panorama e panorama horizontal.
- Formatos de miniatura: quadrada, circular, squircle, cantos
  arredondados, Pinterest e feed.
- Um único botão: três traços no canto inferior direito, abrindo as
  configurações em lista por tópicos.
- Temas por cor com harmonias (análoga, complementar, monocromática,
  tríade, quádrupla, dividida), AMOLED preto, texto com sombra gaussiana.
- Imagem de fundo para o app inteiro, desfoque configurável e paralaxe
  por movimento do celular ligável/desligável.
- Fontes instaladas em lote de uma pasta, sem duplicar; cor da fonte.
- Lixeira de 30 dias ativável/desativável, com restaurar e esvaziar.
- Visualizador com transições configuráveis.
- Ícone: mascote segurando uma câmera fotográfica.

- Sites salvos de qualquer tipo (redes sociais, Pinterest, Google
  Imagens, +18), navegador interno com leitura da tela registrando
  imagens na rolagem, adaptados do DrawingV.
- Download em lote ou manual sempre na melhor qualidade disponível,
  direto na pasta escolhida em janela flutuante: segurar numa imagem,
  pausar a leitura ou ao final, com seleção manual ou em lote. Fila
  com progresso, retomada e sem duplicar o já baixado.

Código raiz salvo localmente; o repositório `Galeria-V` existe no
GitHub, mas a integração ainda não tem escrita nele — push e CI
aguardam Victor liberar o acesso.

## Build

Sem Gradle, no padrão da casa: `bash tools/verificar.sh` (trava) e
`bash tools/build-ci.sh` (APK). No GitHub Actions, cada push na `main`
gera APK e Release. Assinatura de release pelos secrets
`VICTORCRIA_KEYSTORE_BASE64`, `VICTORCRIA_KEYSTORE_PASSWORD`,
`VICTORCRIA_KEY_ALIAS` e `VICTORCRIA_KEY_PASSWORD`; sem eles, o CI assina
debug (instala, mas não atualiza por cima de uma release assinada).

## Lote 3 — 1.03: tela cheia, botões e gestos (POCO M6 Pro 4G)

Pedido do Victor: todo o app em tela cheia, funcionando com botões e por
gesto no POCO M6 Pro 4G (HyperOS).

- Imersivo em todas as telas (pastas, pasta, visualizador,
  configurações, sites/navegador e janelas flutuantes): barras de status
  e navegação ocultas, revelando temporariamente ao deslizar da borda e
  sumindo de novo sozinhas (`BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`;
  Android 9/10 usa imersivo sticky). Reaplicado ao trocar de tela, ao
  retomar e ao recuperar o foco (diálogos do sistema).
- Edge-to-edge com barras transparentes e desenho sob o recorte da
  câmera: fundo e mídia de ponta a ponta.
- Insets seguros combinando barras atuais e reservadas, recorte, gestos
  obrigatórios e teclado: conteúdo interativo e o botão único de três
  traços nunca ficam atrás da barra de botões nem da área de gestos, nos
  dois modos de navegação. No visualizador a foto vai de ponta a ponta
  e só contador/barra de informações respeitam a área segura; nas
  janelas flutuantes o véu cobre tudo e o cartão fica na área segura.
- Voltar único: botão voltar, gesto de voltar das bordas e callback
  preditivo (Android 13+) caem no mesmo caminho — fecha a janela
  flutuante do topo, volta de configurações/pasta/visualizador e sai na
  raiz. O botão de três traços é excluído dos gestos do sistema para o
  toque nunca virar gesto; grades, visualizador e navegador NÃO são
  excluídos, então o gesto de voltar das bordas continua funcionando
  sobre eles e o swipe interno acontece fora da faixa da borda.
- Só o POCO confirma: revelar/sumir das barras nos dois modos, área
  segura sobre a barra de botões e sobre a área de gestos, gesto de
  voltar sem conflito com swipe do visualizador/rolagem/leitura de
  sites, e o botão de três traços tocável nos dois modos.

## Lote 4 — 1.04: editar em outro app, compartilhar e girar a tela

Pedido do Victor, ao finalizar o lote anterior:

- **Editar em outro app** na janela flutuante do clique e segurar
  (pasta e visualizador, só imagem): na primeira vez o seletor de apps
  que editam imagem aparece em janela flutuante e a escolha, feita com
  um toque, fica salva; nas próximas abre direto no app escolhido.
  Tópico novo **App de edição** nas configurações para trocar o app ou
  voltar a perguntar. App desinstalado/desativado ou que não aceita o
  tipo limpa a escolha e o seletor volta. URI content:// com permissão
  temporária de leitura e escrita (ClipData + concessão ao pacote),
  nunca caminho cru.
- **Compartilhar** na mesma janela: seletor do Android para qualquer
  app que aceite compartilhamento, com URI e tipo corretos — imagem ou
  vídeo.
- **Girar a tela** no visualizador: ícone no canto inferior esquerdo,
  dentro da área segura e excluído dos gestos do sistema, alternando
  retrato/paisagem (sensor nos dois lados) sem recriar a tela; ao sair
  do visualizador a orientação volta ao normal, sem prender o app na
  horizontal. Não briga com o botão único de três traços (canto
  inferior direito, oculto no visualizador) nem com botões/gestos.
- Visibilidade de pacotes no manifesto (`<queries>` EDIT/SEND
  image/* e SEND video/*) para enxergar editores e destinos.
- Só o POCO confirma: seletor com os editores reais dele, edição
  salvando por cima, compartilhamento para os apps dele, e o giro
  retrato/paisagem nos dois modos de navegação.

## Lote 5 — 1.05: visual Pinterest + iOS (Liquid Glass)

Amostras aprovadas pelo Victor (masonry + vidro, pastas panorama de
vidro, janela flutuante de vidro com girar no canto inferior
esquerdo) aplicadas ao app inteiro, sem regredir funções:

- Estrutura Pinterest mantida: masonry de miniaturas justas com
  alturas variadas, pastas panorama/horizontal e demais mostragens,
  tela única e botão único de três traços.
- Vidro translúcido tingido pelo tema, brilho especular suave vindo
  do topo, borda luminosa fina, cantos bem arredondados e sombras
  difusas: janelas flutuantes, botão de três traços (bolha de
  vidro), ícone de girar, contador e barra do visualizador, cartões
  de pastas (aro de vidro sobre a capa), superfícies de
  configurações e de sites, barra e chip do navegador.
- Frosted de verdade nas janelas flutuantes: retrato da tela
  reduzido a 1/8 e borrado uma única vez na abertura, guardado como
  fundo do cartão. Superfícies que rolam usam vidro translúcido sem
  blur por quadro, para a rolagem não travar no POCO (performance é
  prioridade). Sem captura possível, cai para o vidro translúcido.
- Animações elásticas (spring): entrada das janelas, troca de tela,
  entrada de mídia no visualizador, páginas de configurações e o
  giro do ícone de girar. Tela cheia imersiva, botões e gestos do
  POCO M6 Pro 4G preservados.
- Temas por cor/harmonias tingem o vidro; no AMOLED, vidro escuro
  sobre preto puro, sem tingimento.
- Só o POCO confirma: sensação do vidro sobre as fotos dele,
  fluidez das grades com o aro especular, abertura das janelas
  frosted e as animações elásticas nos dois modos de navegação.

## Lote 6 — 1.06: correção de abertura + ícone do mascote

- Crash ao abrir no POCO: inicialização endurecida (fallbacks, trabalho
  de fundo após o primeiro frame e protegido, getters de prefs seguros,
  fonte fora da thread principal, tetos de memória/fila, registro local
  do último erro em Configurações > Sobre).
- Ícone refeito: mascote com câmera sem deformar, proporções originais,
  dentro da zona segura adaptativa, fundo teal de vidro.
