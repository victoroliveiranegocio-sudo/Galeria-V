# PEDIDOS — GaleriaV

## Lote 1 — 1.01 (entregue local, aguardando repositório no GitHub)

Pedido do Victor: app de galeria com interface no espírito do Pinterest,
arquitetura aprovada em camadas e amostras aprovadas (pastas panorama,
masonry AMOLED, feed, configurações). Inclui o lembrete dele: todos os
estilos de mostragem das pastas além do panorama, e panorama horizontal.

Entregue: estrutura raiz por camadas; tela única de pastas com capa
panorama (4 primeiras mídias, desfoque gaussiano com transparência) e
panorama horizontal; mostragens Pinterest/2x2/3x3/4x4/lista detalhada/
feed para pastas e mídias; formatos de miniatura; um único botão de três
traços; configurações por tópicos; temas por cor com harmonias e AMOLED;
fundo com desfoque e paralaxe ligável/desligável; fontes em lote sem
duplicar; lixeira de 30 dias ativável/desativável; visualizador com
transições; janelas flutuantes estilo DrawingV; ícone do mascote com
câmera; trava e CI no padrão da casa.

Pendência de infraestrutura: criar o repositório `Galeria-V` no GitHub do
Victor e selecioná-lo no app do Muse (a integração não tem permissão
para criar repositórios), para o push e o CI gerarem o APK/Release.
Opcional: cadastrar os secrets de assinatura `VICTORCRIA_*` no repo novo
para o APK sair assinado com a chave de release.

## Lote 2 — 1.02 (entregue local, aguardando acesso de escrita ao repositório)

Decisão do Victor: fazer localmente, importar o necessário do DrawingV
e salvar o código raiz; ele vê o repositório depois. Sem push neste lote.

Entregue: sites copiados e adaptados do DrawingV (salvar qualquer site,
navegador interno, leitura da tela registrando imagens na rolagem,
coletor com upgrade para melhor qualidade, bloqueador de anúncios);
download em lote/manual na melhor qualidade, três caminhos (segurar
numa imagem, pausar a leitura, ao final), destino em janela flutuante
(interna/SD via SAF ou Pictures/GaleriaV), fila com progresso, retomada
persistida e sem duplicar. Auditoria do lote 1 e lacunas fechadas:
consentimento de exclusão da lixeira e restauração na origem, formatos
Pinterest/Feed de verdade, harmonias com 3ª/4ª cor usadas, AMOLED
vencendo o fundo, botão único fora das configurações, cancelamento e
teto de células no masonry, fontes com dedupe por conteúdo, EXIF do
fundo, permissão de acesso parcial declarada.

Pendência: liberar escrita da integração no repositório `Galeria-V`
para push/CI/APK; validação visual no POCO.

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
