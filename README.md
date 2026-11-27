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
- Furnace/Crafting Table são **virtuais** (tempo simulado) com reserva (lease) para a Furnace.

## Estrutura
Ver `docs/ARCHITECTURE.md` (spec → código) e `docs/TESTING.md` (o que foi e o que não foi verificado).
