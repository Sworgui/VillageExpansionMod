# Village Expansion (Fabric, Minecraft 1.21.1)

Villagers **Construtores** autônomos: planejam, coletam recursos, fabricam ferramentas, constroem casas
(templates de vila vanilla/mods) conforme o bioma e expandem a própria vila até colocar o Sino.

## Compilar pelo GitHub
1. Suba esta pasta para um repositório no GitHub.
2. A aba **Actions** roda `.github/workflows/build.yml` (`gradle clean test build`, Java 21).
3. Baixe o `.jar` em **Artifacts → village-expansion-jar** (use o arquivo sem `-sources`).

Localmente: Gradle 8.10+ e JDK 21 → `gradle clean test build` (jar em `build/libs/`).
O *wrapper* (`gradlew`) não está incluso; o workflow usa `gradle/actions/setup-gradle`.
Para gerar: `gradle wrapper --gradle-version 8.10.2`.

## Versões
Alvo: **Minecraft 1.21.1** (Yarn `1.21.1+build.3`, Loader 0.16.10, Fabric API 0.114.0+1.21.1).
Os mapeamentos mudam entre versões, então o jar de 1.21.1 **não** carrega em 1.21.2+.
Para outra versão, altere `gradle.properties` e `fabric.mod.json` e corrija o que o compilador apontar
(o mod evita Mixins justamente para reduzir essa superfície).

## Como usar
- Craft da **Mesa do Construtor** (mesa de trabalho + 3 tábuas) e coloque-a perto de um villager sem profissão, ou
- `/villageexpansion builder` perto de um villager (nível de permissão 2).
- `/villageexpansion status`, `/villageexpansion debug <true|false>`, `/villageexpansion reset`.
- O texto acima da cabeça mostra estado/objetivo/alvo/erro (config `debug`).
- Config: `config/villageexpansion.properties`.

## Vila: casas, profissões e caminhos (v3)
- **Casas de moradia e prédios de profissão**: a vila ganha um prédio com estação de trabalho (açougue, biblioteca,
  ferreiro, pastor...) a cada duas moradias, usando os templates vanilla do estilo do bioma. O mod não vai pelo nome
  do template: ele lê o conteúdo e classifica (cama = moradia, estação de trabalho = profissão), o que também funciona
  com templates de mods. Fazendas e currais ficam de fora (pedem água e plantio). Desligue com `jobHouses=false`.
- **Caminhos no padrão vanilla** (`pathsEnabled`): ao terminar uma obra, o construtor abre um caminho ligando a porta
  dela ao sino (ou à rede de caminhos já feita). Em planície, savana, taiga e neve é *dirt path* feito com a pá, sem
  material; no deserto é *smooth sandstone* (com material, como no jogo). O traçado segue o relevo (sobe no máximo
  1 bloco por passo), desvia das casas e da água e deixa pequenas falhas de grama, como as ruas geradas pelo jogo.
- **Ordem da obra: estrutura antes do acabamento.** A casa é levantada inteira de baixo para cima (piso, paredes,
  telhado) e só então vêm tocha, cama, porta, alçapão, placa, tapete, vaso e mobília. Enquanto houver buraco na
  estrutura, o acabamento não começa, e uma passada que esbarre em material faltando para a estrutura é
  interrompida ali mesmo — nada de telhado e tochas sobre parede nenhuma. Na última tentativa o acabamento entra
  assim mesmo, para a casa não ficar eternamente pela metade.
- Obras começadas em versões anteriores do mod recalculam o que já está pronto olhando o mundo, bloco a bloco.
- **Obra incompleta não é obra pronta**: blocos deixados de lado por falta de material não concluem a casa. A obra
  volta para a fila com 2 minutos de espera e é retomada (até 3 tentativas); a tag diz
  "casa incompleta: faltam N blocos". Antes disso o construtor podia ficar com "nenhuma construção necessária"
  tendo uma casa pela metade.
- **A vila cresce por distância, não por raio fixo** (`minBuildingGap`, 10): um terreno serve se ficar a 10+ blocos
  de qualquer construção vinculada à vila — casas, prédios de profissão, sino, entrada da mina e cascalheira.
  Cada construção empurra a fronteira da busca, então a vila se expande em vez de travar num limite. A zona onde
  nada é colhido (`villageRadius`, 48 no mínimo) acompanha o alcance real das construções, assim como a mina e a
  cascalheira, que continuam sempre além dela.
- **Fundação de vila nova**: enquanto não houver nenhuma obra concluída, a zona de proteção é zero — o construtor
  prioriza o espaço para a própria casa, podendo usar as árvores do lugar onde vai fundar a vila. Antes de construir
  ele **limpa o terreno** da obra (volume da casa + 1 de margem, só acima do nível do piso, para não abrir vala em
  volta) e guarda tudo o que cai: a madeira e a terra do próprio terreno entram no estoque. Depois da primeira obra
  concluída a regra normal de proteção volta a valer.
- **Replantio**: ao derrubar uma árvore, o construtor quebra uma folha ao lado (que cairia sozinha) para pegar mudas
  e planta uma muda da mesma madeira na base do tronco.
- A varredura **acompanha onde o villager está**: se ele se afasta do ponto de partida (caminhada falhou, susto,
  teletransporte), a busca recomeça de onde ele está em vez de continuar varrendo anéis em volta de um ponto
  distante. Um último local em chunk não carregado é ignorado pela busca daquela vez, pelo mesmo motivo.
- **Memória de recursos**: existindo um **último local** daquele recurso, o construtor vai até lá e procura mais
  por ali (a tag mostra "(último local)"); cada coleta na superfície atualiza esse ponto. Sem último local, o raio
  parte da posição atual. Se não achar nada no ponto de partida, seguem os saltos de um diâmetro. Para os recursos
  de caverna o "último local" é a própria mina da vila, que é persistida e reaproveitada.

## Busca de recursos e mina (v2)
**Terra, areia, cascalho e argila**: saem de uma **cascalheira** da vila (poço aberto de 7x7 e 2 camadas, fora da zona
da vila) em vez de buracos de 1 bloco espalhados pelo terreno. O poço é raso de propósito: o villager entra e sai
andando. Quando acaba, outro é aberto perto. Se o poço não tiver o bloco procurado (areia numa vila de planície),
a busca normal de superfície assume.

**Pedra e minérios na superfície** valem só em **afloramento** (parede de morro, com face lateral livre e espaço para
ficar de pé ao lado). Sem isso o construtor mineraria o bloco de cima, depois o de baixo, e acabaria num poço de 1x1
sem saída — era o que acontecia ao procurar cobblestone. Sem afloramento por perto, a pedra vem da **mina planejada**
(com entrada na superfície). Há ainda uma trava geral: se durante uma coleta de superfície ele ficar 3 blocos abaixo
do terreno em volta, ele para de cavar e vai para a mina; e se mesmo assim ficar preso num buraco, a recuperação o
tira de lá.

**Superfície — varredura, não caminhada às cegas.** O construtor varre o terreno em anéis crescentes a partir do
ponto de partida (o último local conhecido daquele recurso, senão onde ele está), examinando poucas colunas por tick
e só em chunks carregados. Achado o alvo acessível mais próximo, **aí** ele caminha até lá por pontos de passagem.
Não existe mais "escolher uma direção e andar 60 blocos para tentar de novo", que rendia mais problema que solução.
- Raio da varredura: `surfaceMaxRadius` (96) para madeira, areia e lã; `surfaceSearchRadius` (30) para recursos de
  caverna — se não há afloramento perto, o caso é de mina, não de caminhada. Limite geral a partir do centro da
  vila: `surfaceMaxDistance` (300).
- A zona da vila protege **o que faz a vila**: árvores e minérios. Areia, cascalho, argila e terra podem vir de
  perto (um lago de areia ao lado dele não é "da vila"), desde que a `minBuildingGap` (10) de qualquer construção.
  Antes a zona valia para tudo, e o construtor ignorava a areia a 8 blocos para ir varrer 90 blocos de terreno.
  Ovelhas de criadouros valem normalmente.
- Achado um bloco, os **vizinhos do mesmo recurso entram na fila** e o centro da próxima varredura passa a ser ali.
  Antes ele pegava um bloco e refazia a varredura inteira para pegar o bloco do lado.
- A varredura olha **em altura** também: a faixa vertical de cada coluna acompanha a superfície daquela coluna
  (até 18 blocos acima), então árvore no alto de colina e afloramento em encosta entram na busca mesmo com o
  construtor num vale.
- Blocos de **todos os biomas próximos** entram; se a madeira do bioma da casa não existir por perto e a casa ainda
  não tem blocos colocados, ela passa a usar a madeira mais comum das árvores ao redor.
- **Madeira é cortada por árvore inteira**, de cima para baixo: ele se apoia no próprio tronco (um bloco acima do
  alvo) e desce cortando. Antes ele só alcançava uns 5 blocos de altura a partir do chão e o alto da árvore ficava
  de pé. No fim ele desce, colhe uma folha e replanta a muda na base.

**Mina compartilhada** (uma por vila; `mineEnabled`): recursos de caverna — pedra, carvão, ferro, cobre, ouro,
redstone, lápis, esmeralda, diamante, deepslate — vão para a mina **assim que** não houver nenhum em afloramento
no ponto de partida da busca, sem ficar andando pela superfície. Deepslate, diamante, redstone e lápis vão direto,
sem nem procurar na superfície. Se a mina já existe, ele entra nela e procura lá dentro; se ela não existe, procura
um lugar adequado e começa a construí-la. Precisar cavar para pegar pedra é, por definição, caso de mina.
A descida é feita **por etapas de 24 blocos** (um novo nível por vez), então ele minera o que aparece no caminho em
vez de cavar 100 blocos antes de aproveitar nada.
- A **entrada** fica entre `mineMinDistance` (60, sempre além de `villageRadius`+14) e `mineMaxDistance` (110) do
  centro da vila, para não tocar nas casas.
- Estrutura de mina abandonada: **rampa de 3 de largura por 4 de altura**, diagonal (1:1), com patamares e curvas,
  de **pelo menos 22 blocos** de profundidade; no fundo um patamar-central de onde saem **corredores 3x4** com
  **suportes de madeira** (dois pilares de 3 blocos + viga de tábuas) a cada 4 blocos, **tochas** na altura dos
  olhos e **baús** com o loot de `abandoned_mineshaft`.
- **Boca enfeitada**: a entrada ganha dois postes de cerca ladeando o vão, viga de tábuas por cima, tocha no alto
  de cada poste e soleira de pedregulho — uma entrada de mina, não um buraco quadrado no chão. Falta de madeira
  não trava nada: o acabamento é tentado de novo nas próximas passagens.
- **Dentro dela**: molduras de madeira a cada 4 blocos (dois pilares de cerca + viga de tábuas no teto) e
  **dormentes de tábua no piso** sob cada moldura, como os trilhos velhos das minas abandonadas.
- **Acabamento em pedregulho**: a cada coluna escavada, os buracos da parede, do piso e do teto são fechados com
  pedregulho (o que a mina mesmo produz). Isso tapa brechas para cavernas e deixa o túnel com cara de obra feita.
  Sem pedregulho de sobra, o acabamento fica para a revisita.
- **Desvio por água**: encontrando um mar ou rio subterrâneo logo à frente (16+ blocos de fluido nas próximas 6
  colunas), a escada **vira** em vez de tentar vedar tudo: um **patamar 3x3** na direção nova e a descida continua
  por ali, pelo lado com menos água. O resto da rampa antiga é descartado e o patamar-central passa a ser o novo.
  Água dos dois lados, ou pouca água, segue na vedação com pedregulho e placa.
- **Ir e voltar**: a mina é uma árvore de trechos salva no mundo; o construtor entra/sai pela rota (pontos de passagem).
  Se o caminho travar, ele é teletransportado ao próximo ponto (`mineTeleportFallback`).
- **A casa vem primeiro**: a mina só ganha corredor novo se houver obra pendente precisando de material, e no
  máximo `mineCorridorsPerTrip` (2) por ida. Alcançado o limite, ele volta para a obra com o que conseguiu e a
  mina continua na próxima vez que faltar material. Sem obra pendente, a mina é deixada como está — ela fica
  salva no mundo e é retomada quando a vila precisar.
- **Veios pela metade ficam guardados**: saindo da mina com minério ainda no lugar (carvão, ferro...), a vila
  lembra onde ele estava e o construtor vai direto para lá na próxima vez. Ao chegar, ele mina o veio inteiro
  antes de sair procurando outro.
- Na fila de obras, casa vem antes de prédio de profissão, que vem antes do sino e dos caminhos.
- **Todos os construtores usam a mesma mina**; cada um reserva um trecho por vez e, no máximo, abre novos corredores
  (ou um nível mais fundo se o minério preferido estiver abaixo).
- **Água e lava**: antes de quebrar um bloco no subsolo, fluidos encostados nele são trocados por **pedregulho**.
  Quando o vazamento vinha de uma **parede**, uma **placa sem texto** é pregada ali, como contenção à vista.
  Chão e teto não levam placa.
- Suprimentos (tochas, cercas, tábuas) são planejados antes de entrar na mina e nunca tiram da casa em construção;
  se não houver, a mina é escavada sem eles e eles são colocados numa revisita quando houver material.

## Ferramentas de ferro
Com ferro de sobra no estoque, o construtor sobe picareta, pá e machado para **ferro** antes de descer à mina
(`ironTools`), e as ferramentas que o planejador fabrica saem no melhor material que o estoque permitir — ferro,
depois pedra, depois madeira. Ele não sai à caça de ferro só para isso: usa o que a mina já deu.

## Subir, descer e abrir caminho
- **Pilar de terra** (`pillarEnabled`): para alcançar o alto de uma árvore ou a parte alta de uma obra, o construtor
  coloca um bloco sob os próprios pés e sobe, como um jogador — e depois desce desfazendo o pilar e **recuperando os
  blocos**. Usa o que tiver de sobra (terra, terra grossa, pedregulho, pedra), nunca o material reservado da obra.
  Teletransporte virou último recurso, só quando não há material nenhum.
- **Sair de buraco**: preso num buraco que ele mesmo cavou, primeiro ele se empilha para fora (o que de quebra tapa
  o buraco); se não tiver material, abre um degrau na parede e sobe; teletransporte só em último caso.
- **Abrir caminho** (`pathDigging`): se não consegue chegar a um ponto, ele quebra os blocos naturais que estão na
  frente (pés, cabeça e o degrau acima) em vez de ficar parado — nunca blocos de obras da vila nem de construções
  de jogador, e o que cai vai para o estoque.

## Materiais equivalentes (em vez de blocos faltando)
Quando o material do template não existe na região, a obra **troca por um equivalente da mesma família** em vez de
ignorar os blocos: `red_sand` → `sand`, `red_sandstone_stairs` → `sandstone_stairs`, `cobbled_deepslate` →
`cobblestone`, `deepslate_bricks` → `stone_bricks`, terracotta colorida → lisa, `coarse_dirt`/`podzol`/`mud` →
`dirt`, granito/diorito/andesito → `stone`, e o contrário também (numa vila de badlands, `sand` → `red_sand`).
A troca vale para todas as variantes (escada, laje, parede, polido, liso) porque é feita por pedaços do nome, e a
forma do bloco é preservada. A escolha é por projeto, fica salva no mundo, e só acontece quando o material original
não está por perto nem tem receita. Era isso que faltava no caso do *red sand*.

## Mods e datapacks
- **Receitas**: lidas do RecipeManager (qualquer mod), com preferência a receitas vanilla viáveis.
- **Biomas**: `BiomePalette.register(biomeId, madeira, estilo)` (ou tags de bioma como reserva).
- **Casas de outros mods**: `data/<ns>/villageexpansion/house_templates/*.json`
  `{"style":"desert","templates":["meumod:village/desert/houses/casa_1"]}`
- **Ferramentas fora do padrão**: `ToolRules.registerTool(...)`.

## Interação com o jogador (v4)

### Mesa do Construtor: o quadro de obras
Clique com a mão vazia na Mesa do Construtor para abrir o **quadro de obras** (só leitura, não pausa o jogo):

- no alto, quantas obras estão em andamento, quantos construtores a vila tem, e uma **picareta** que é a mina;
- a **lista de obras em ordem de prioridade** (casas primeiro, depois prédios de profissão, sino e caminhos;
  dentro do mesmo tipo, as mais perto do centro da vila na frente; concluídas no fim). Cada obra mostra só o
  **nome** — não qual variante do modelo saiu no sorteio —, uma **barra de progresso com a porcentagem** se já
  começou, ou a situação ("Ainda não começou", "Esperando material") se não;
- o **ícone é o bloco da profissão** da obra: bigorna de ferreiro vira alto-forno, biblioteca vira estante de
  livros, açougue vira defumador. Casas comuns levam a cama;
- obras encomendadas por um jogador levam a **cabeça dele no canto direito** — passe o mouse para ver
  "Encomendada por \<nome\>". Essa cabeça de jogador aparece **só** nessas;
- **clique numa obra** para abrir, logo abaixo dela, `feito/total` com a situação e a lista de construtores: a
  **cabeça do Construtor** e o que cada um está fazendo agora ("Crafting Oak Planks", "Going to the Mine").
  Clique de novo para fechar. A lista rola quando não cabe.

Passar o mouse na **picareta** abre a ficha da mina, com o título "Mina da vila": onde fica a entrada, quantos
andares e corredores tem, qual o andar mais fundo e quanto já foi escavado. Se a vila ainda não cavou nenhuma,
a ficha diz só **"Não existe ainda"**.

Todo o texto do quadro sai no **idioma do jogador**, inclusive o que cada construtor está fazendo: o servidor
manda chaves de tradução e nomes de item, nunca frases prontas.

Cada Mesa do Construtor sustenta no máximo **3 construtores** (`buildersPerTable`), e é um **local de
trabalho de verdade**: villager sem profissão que passar perto vira Construtor sozinho, como acontece com a
bigorna ou o tear.

### Comércio
O construtor é um villager com profissão, então ele **negocia como qualquer outro** — e a tela de troca mostra,
embaixo dela, **"Estava fazendo: <tarefa>"**. Enquanto a tela está aberta o construtor para o que estava fazendo
(regra vanilla de `hasCustomer`) e retoma depois.

| Nível | O que faz |
|---|---|
| Aprendiz | Compra pilhas de material (deepslate, areia, carvão, ferro) por esmeralda |
| Oficial | Vende tochas, picareta de pedra, andaime |
| Perito | Vende a **Mesa do Construtor**, baús, escadas, tocha de redstone, repetidor |
| Mestre | Vende a **Mesa de Planejamento**, papel e redstone |

Trocar com ele **adianta a obra**: o que você vende (ou dá) entra no estoque do construtor na hora, e se era o
bloco que ele estava procurando, a busca termina ali mesmo. Vale também para 64 de deepslate ou de tronco de
carvalho trocados por esmeralda nos dois sentidos.

### Mesa de Planejamento: encomendar uma construção
Bloco novo (papel + redstone), com a mesma tela da **Mesa de Encantamento**: um **encaixe para o papel** e
outro **para a redstone** à esquerda, três ofertas à direita.

- **com os encaixes vazios não há lista**: o ícone do plano no painel fica cinza e as três linhas ficam
  apagadas, com as sombras de papel e redstone marcando onde vai cada material. Pondo os dois, o ícone acende
  e as ofertas aparecem;
- cada oferta é uma **língua ilegível** (a fonte Galactic do jogo) com o **custo em redstone escrito na própria
  linha**, em vermelho. A **dica** do que é aquela construção ("feito com blocos de tijolos…") aparece na
  tooltip ao passar o mouse;
- construções raras pedem **mais redstone** — nenhuma comum passa de 4, as incomuns ficam entre 7 e 10, as raras
  de 12 a 18, e as três ofertas nunca se repetem. Sem redstone suficiente, a linha fica rebaixada e sem clique;
- clicar gasta o papel e a redstone dos encaixes e entrega a **Planta de Obra**, com o nome real no tooltip
  (Igreja, Ferraria, Casa comum pequena…). As ofertas são re-sorteadas a cada planta retirada.

### Planta de Obra
- Segurando a planta, o chão que você está mirando ganha uma **quadrícula X × Z** do tamanho da construção, uma
  célula por bloco, rente ao chão — verde onde dá para pôr, vermelha em parede e teto. Some quando você não
  está mirando em nada.
- Usar a planta **gasta o papel** e deixa a folha no chão como um **bloco fino, igual a um tapete**: marca o
  lugar da obra e mostra, no relatório, quem encomendou.
- Pode ir em **qualquer chão**, mesmo torto: o limite é o desnível (`maxLevelDiff`, 3 blocos por padrão) em
  relação à altura onde você a colocou. Se o lugar não servir (desnível demais, construção no caminho, muito
  perto de outra obra, sem vila por perto), **a planta não é gasta** e o motivo aparece na tela.
- **Quebrar a planta no chão cancela a obra** e a tira da fila. O papel volta se nada tiver sido feito ainda;
  se o terreno já foi mexido ou um bloco já foi posto, o papel se perde. Quando a obra fica pronta, a planta
  some junto, sem devolver nada.

### Nivelamento do terreno
Antes da primeira parede, os construtores **deixam o chão plano na altura em que a planta foi posta**: cortam o
que passa, enchem o que falta e deixam uma plataforma com um bloco de margem em volta da casa.

O acabamento sai **do mesmo bloco em que a planta foi posta** — planta na grama, plataforma de grama. Isso
funciona porque a terra é **movida, não criada**: o que é cortado volta para o estoque como o próprio bloco
(cortar um morro de grama devolve grama). Quando o corte não dá conta, o construtor vai buscar o material na
região como faz com qualquer outro, e só se não houver mesmo é que usa o parente mais próximo (grama vira terra,
arenito vira areia) em vez de deixar a obra parada. Água e lava não são aterradas: esses lugares já são
recusados na hora de pôr a planta.

## A vila continua sem você
- **Nada do jogador é matéria-prima** (`protectPlayerBuilds`): o mod anota os blocos que *você* colocou e nunca
  os coleta; além disso, qualquer bloco "de construção" (tábua, escada, porta, vidro, lã, baú, estação…) num raio
  de `builtScanRadius` marca a região como obra e os recursos naturais ali ficam de fora.
- **Conserto** (`repairBuildings`): se um bloco de uma casa pronta sumir (creeper, fogo, mineração), o construtor
  reabre a obra e repõe só o que falta.
- **Excedente no baú da vila** (`Depot`): um baú até 6 blocos da Mesa do Construtor virava o depósito da vila. O
  construtor guarda o que sobrou **só quando nenhuma obra está pendente** — senão daria para comprar material
  dele e tirar de volta do baú.
- **Horário de trabalho** (`workHours`): de noite e em tempestade ao ar livre o construtor cede ao Brain vanilla
  (vai dormir, se esconde) em vez de martelar de madrugada.
- **Sino ao terminar** (`ringBellOnFinish`): a vila toca o sino quando uma obra fica pronta.

## Para onde o mod pode ir
`docs/ROADMAP.md` tem a análise do estado atual, o que já foi feito (as quatro fases do plano) e o que ficou
de fora de propósito — com o motivo.

## Decisões de projeto (leia)
- **Cama/tapete/lã coloridos viram brancos** (lã branca vem de ovelhas/pastor, sem corantes).
- **O Sino não tem receita vanilla**: o mod adiciona `villageexpansion:bell` (ferro + 3 tábuas). Jogadores também podem usá-la.
- Materiais em massa ficam num **estoque persistente** do construtor (não nos 8 slots do villager);
  ferramentas/estações usam mão e inventário do villager. Excedente é largado no chão, nunca apagado.
- Blocos em altura acima do alcance usam um **teletransporte curto** até o topo da obra (`allowElevatedTeleport`).
- Furnace/Crafting Table são **virtuais** (tempo simulado) com reserva (lease) para a Furnace. Cada estação
  temporária **fica em pé até a obra terminar**, no seu próprio espaço: antes elas eram quebradas e recolocadas a
  cada receita e as duas disputavam o mesmo lugar. A bancada e a fornalha nunca são colocadas no mesmo espaço (nem
  colada uma na outra), e são recolhidas — voltando ao estoque — quando a obra acaba ou o construtor se afasta.
  A estação temporária é colocada no **espaço livre mais próximo** com base sólida e seca — se o construtor estiver na água, o espaço
  escolhido é em terra. Se o espaço for ocupado nesse meio tempo, se não der para chegar nele ou se a colocação
  falhar, ele descarta aquele espaço e procura outro (até 8 tentativas); e se a estação desaparecer durante o
  trabalho, ele arruma outra em vez de travar.

## Verificar antes de compilar
`python3 tools/check_symbols.py .` acha import faltando, tipo de retorno, número de argumentos e lambda usando
variável não final nas chamadas do próprio mod — os erros que o javac sem os jars do Minecraft não mostra. `docs/TESTING.md` explica o
que ele pega e o que só o build pega.

## Estrutura
Ver `docs/ARCHITECTURE.md` (spec → código) e `docs/TESTING.md` (o que foi e o que não foi verificado).
