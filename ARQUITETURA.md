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
