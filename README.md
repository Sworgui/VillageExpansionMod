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
- Árvores, minérios e demais blocos dentro da zona da vila são **ignorados** (ovelhas de criadouros valem).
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
- Estrutura de mina abandonada: **rampa larga 3x3, diagonal (1:1)**, com patamares e curvas, de **pelo menos 22 blocos**
  de profundidade; no fundo um patamar-central de onde saem **corredores 3x3** com **suportes de madeira** (cercas +
  tábuas) a cada 4 blocos, **tochas** nas paredes e **baús** com o loot de `abandoned_mineshaft`.
- **Ir e voltar**: a mina é uma árvore de trechos salva no mundo; o construtor entra/sai pela rota (pontos de passagem).
  Se o caminho travar, ele é teletransportado ao próximo ponto (`mineTeleportFallback`).
- **Todos os construtores usam a mesma mina**; cada um reserva um trecho por vez e, no máximo, abre novos corredores
  (ou um nível mais fundo se o minério preferido estiver abaixo).
- **Água e lava**: antes de quebrar um bloco no subsolo, fluidos encostados nele são trocados por **pedregulho** e,
  depois, uma **placa sem texto** é colocada no ponto.
- Suprimentos (tochas, cercas, tábuas) são planejados antes de entrar na mina e nunca tiram da casa em construção;
  se não houver, a mina é escavada sem eles e eles são colocados numa revisita quando houver material.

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

## Decisões de projeto (leia)
- **Cama/tapete/lã coloridos viram brancos** (lã branca vem de ovelhas/pastor, sem corantes).
- **O Sino não tem receita vanilla**: o mod adiciona `villageexpansion:bell` (ferro + 3 tábuas). Jogadores também podem usá-la.
- Materiais em massa ficam num **estoque persistente** do construtor (não nos 8 slots do villager);
  ferramentas/estações usam mão e inventário do villager. Excedente é largado no chão, nunca apagado.
- Blocos em altura acima do alcance usam um **teletransporte curto** até o topo da obra (`allowElevatedTeleport`).
- Furnace/Crafting Table são **virtuais** (tempo simulado) com reserva (lease) para a Furnace. A estação temporária
  é colocada no **espaço livre mais próximo** com base sólida e seca — se o construtor estiver na água, o espaço
  escolhido é em terra. Se o espaço for ocupado nesse meio tempo, se não der para chegar nele ou se a colocação
  falhar, ele descarta aquele espaço e procura outro (até 8 tentativas); e se a estação desaparecer durante o
  trabalho, ele arruma outra em vez de travar.

## Estrutura
Ver `docs/ARCHITECTURE.md` (spec → código) e `docs/TESTING.md` (o que foi e o que não foi verificado).
