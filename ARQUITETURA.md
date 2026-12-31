# App de Galeria — Arquitetura Completa

Proposta para o novo app de galeria do Victor, com interface no espírito do Pinterest (grade masonry, miniaturas justas, alturas variadas), sem copiar marca ou elementos protegidos. Prioridades declaradas: **otimização, estabilidade e estrutura raiz organizada por camadas**.

Ícone do app: o mascote enviado por Victor segurando uma câmera fotográfica.

## 1. Princípios

- Uma única tela inicial, sempre a tela de pastas.
- Um único botão visível: canto inferior direito, três traços em PNG de fundo transparente, sem borda, sem tile, sem moldura. Ele abre a página de configurações.
- Configurações em lista por tópicos; tocar num tópico abre as opções daquele tópico.
- Miniaturas sempre justas umas às outras, sem espaçamento largo, em qualquer estilo de mostragem.
- Janelas flutuantes no mesmo estilo e configurações do DrawingV, adaptadas.
- Função de sites copiada e adaptada do DrawingV.
- Nada de biblioteca pesada sem necessidade; o app nasce leve, com cache de miniaturas e decodificação fora da thread principal.

## 2. Estrutura raiz por camadas

```
app/
  core/          utilidades, constantes, resultado/erro, executores
  data/          MediaStore, arquivos, banco local, preferências, lixeira
  domain/        modelos e regras (pasta, mídia, tema, fonte, site, download)
  media/         miniaturas, cache, decodificação, desfoque, panorama de capa
  theme/         cor base, harmonias, AMOLED, fundo, paralaxe, tipografia
  ui/
    home/        tela única de pastas
    folder/      mídias da pasta
    viewer/      visualizador e transições
    settings/    página de configurações por tópicos
    sites/       sites salvos e navegador interno
    windows/     janelas flutuantes estilo DrawingV
  download/      fila de downloads, melhor qualidade, lote e manual
```

Regra de dependência: `ui` depende de `domain` e `theme`; `domain` não conhece Android; `data` e `media` implementam o que `domain` pede. Nenhuma tela acessa arquivo ou banco direto.

## 3. Camada de dados

- **Fonte das mídias:** MediaStore do Android (memória interna e cartão SD), com observação de mudanças para a galeria se atualizar sozinha.
- **Pastas:** agrupamento por pasta real do aparelho; capa em panorama com as 4 primeiras mídias adicionadas, referência na mídia mais antiga.
- **Banco local leve:** metadados que o MediaStore não guarda (ordem manual, favoritos futuros, sites salvos, registro da lixeira, fontes instaladas).
- **Preferências:** tema, cor base, esquema de harmonia, mostragem, formato de miniatura, fonte e cor da fonte, fundo e desfoque, paralaxe ligada/desligada, lixeira ativada/desativada, transição escolhida.
- **Permissões:** leitura de imagens/vídeos no padrão atual do Android, acesso a pastas escolhidas pelo seletor do sistema quando necessário (fontes, destino de download, fundo).

## 4. Lixeira

- Ao deletar, o arquivo vai para a lixeira do app com data de exclusão.
- Retenção padrão de **30 dias**; depois disso, exclusão definitiva automática.
- Pode ser **ativada e desativada** quando o usuário quiser; desativada, deletar é definitivo na hora (com confirmação na janela flutuante).
- Tela da lixeira dentro das configurações, com restaurar e esvaziar.

## 5. Mostragens e formatos

Estilos de mostragem das mídias e das pastas:

- **Pinterest:** masonry com alturas variadas pela proporção real, miniaturas justas.
- **2x2, 3x3, 4x4:** grades fixas, miniaturas justas.
- **Lista detalhada:** miniatura ao lado de nome, tamanho do ficheiro, tipo do ficheiro, data de criação e proporções.
- **Feed estilo Instagram:** uma mídia abaixo da outra, com nome, tamanho, data de criação, dimensões e formato logo abaixo da mídia.

Formatos de miniatura: quadrada, circular, squircle, quadrada com cantos arredondados, igual ao Pinterest, igual ao feed do Instagram, lista, 3x3, 2x2, 4x4.

Pastas na tela inicial seguem o mesmo formato de organização das mídias; capa em panorama com as 4 primeiras mídias, separadas por desfoque gaussiano com transparência real entre as miniaturas para mescla suave.

Estilos de mostragem **das pastas** (além do panorama): os mesmos estilos das mídias — Pinterest, 2x2, 3x3, 4x4, lista detalhada e feed — aplicados às pastas, com miniaturas justas. E o estilo panorâmico ganha também a **variação horizontal**: capa larga com as 4 primeiras mídias lado a lado na horizontal, mescladas pelo mesmo desfoque gaussiano com transparência real, além do panorama da amostra.

## 6. Visualizador e transições

- Abrir mídia em tela cheia com gestos (zoom, arrastar, passar para a próxima).
- Estilos de transição entre imagens configuráveis, aplicados a todas as mídias do app.
- Informações da mídia acessíveis sem poluir a tela (janela flutuante).

## 7. Temas por cor

- O usuário escolhe a **cor padrão** do tema.
- Esquemas de harmonia gerados a partir dela: **análoga, complementar, monocromática, tríade, quádrupla** e demais esquemas clássicos, harmonizando fundos, cartões, janelas, acentos e textos.
- **Tema preto AMOLED:** fundo preto puro, textos brancos.
- Nos demais temas: textos brancos com sombra projetada atrás, deslocada um pouco para baixo, desfoque gaussiano e **50% de transparência**.
- Cor da fonte configurável separadamente.

## 8. Fundo do app

- Imagem de fundo escolhida da memória interna, das imagens acessíveis ao app e do cartão SD.
- Vale como fundo base de todas as páginas e de todo o app.
- Configuração de **desfoque igual à do DrawingV**.
- **Paralaxe por movimento:** opção de o fundo se mover ao movimentar o celular, com ligar/desligar; sensor com suavização e limite de deslocamento para não enjoar nem gastar bateria.

## 9. Fontes

- Instalação em lote a partir de uma pasta da memória do celular.
- A pasta é escolhida por janela flutuante que mostra a frase **“escolher pasta” uma única vez**.
- Fontes já instaladas são barradas na instalação em lote (sem duplicar).
- Fonte aplicada ao app inteiro; cor da fonte configurável.

## 10. Sites (copiado e adaptado do DrawingV)

- Salvar sites de qualquer tipo: redes sociais, Pinterest, Google Imagens, +18 e outros.
- Navegador interno com leitura da tela e registro das imagens durante a rolagem.
- Download **em lote ou manual**, sempre na **melhor qualidade possível e disponível** para aquele site.
- Destino escolhido em janela flutuante, direto na pasta que o usuário escolher.
- Três caminhos de download: clicar e segurar numa imagem específica; pausar a leitura da tela; ou ao final da leitura, com todas as imagens que a rolagem registrou.
- Fila de downloads com progresso, retomada e registro do que já foi baixado para não duplicar.

## 11. Janelas flutuantes

Mesmo estilo e configurações das janelas do DrawingV, adaptados: véu, desfoque, cantos, sombra, comportamento de abrir/fechar e de empilhar. Usadas para escolher pasta, destino de download, confirmações, informações da mídia e opções rápidas.

## 12. Otimização e estabilidade

- Miniaturas geradas no tamanho exato da célula, cache em memória e em disco, decodificação fora da thread principal, cancelamento ao sair da tela.
- Listas recicladas; nada de decodificar imagem cheia para mostrar miniatura.
- Fundo e desfoque pré-renderizados e em cache, como no DrawingV; paralaxe só redesenha o fundo, não a tela.
- Banco e preferências com escrita assíncrona; nenhuma operação de arquivo na thread principal.
- Trava de verificação no padrão da casa (tools/verificar.sh), versão controlada, entrega por CI/Release, validação final no POCO.
- Sem coleta de dados; sites e downloads ficam no aparelho.

## 13. Fases sugeridas

1. **Amostras:** telas principais para aprovação visual (pastas panorama, masonry, feed, configurações, temas).
2. **Lote 1 — raiz:** estrutura em camadas, galeria e pastas, mostragens e formatos, visualizador com transições, temas por cor e AMOLED, fundo com desfoque e paralaxe, fontes, lixeira, configurações por tópicos, ícone do mascote com câmera.
3. **Lote 2 — sites:** função de sites do DrawingV adaptada, download em lote/manual na melhor qualidade, janelas flutuantes completas.
4. **Lotes seguintes:** refinamentos a partir do teste no POCO.

## 14. Decisões em aberto

- Nome do app e do repositório novo no GitHub.
- Linguagem: seguir o padrão do DrawingV (Java/Android) para reaproveitar sites, janelas e desfoque.
- Vídeos na galeria desde o lote 1 ou só imagens primeiro.

## Estado da implementação

- **Lote 1 (1.01)** implementa as seções 1–9, 11 e 12: raiz em camadas
  (`core`, `data`, `domain`, `media`, `theme`, `ui`, `download`
  reservado), pastas e mídias em todos os estilos de mostragem
  (incluindo panorama horizontal), temas por cor, fundo com desfoque e
  paralaxe, fontes em lote, lixeira de 30 dias, visualizador com
  transições e janelas flutuantes. Vídeos entram na galeria desde o
  lote 1 (miniatura; reprodução no player do sistema).
- **Lote 2 (1.02)** implementa a seção 10: sites e downloads
  importados/adaptados do DrawingV (coletor, seleção, bloqueador,
  fila com retomada e anti-duplicação), mais as lacunas da auditoria
  do lote 1 fechadas (consentimento da lixeira, formatos, harmonias,
  AMOLED, masonry). Código local; push aguarda acesso ao repositório.
- Nome provisório: **GaleriaV**. Linguagem: Java/Android, padrão do
  DrawingV, sem Gradle e sem AndroidX (build manual no CI).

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
