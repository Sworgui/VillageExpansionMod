# Testes e verificação

## Testes automatizados (`gradle test`, JUnit 5)
Cobrem o núcleo puro (sem Minecraft): planejador de receitas, regras de ferramentas, fórmula de mineração,
paleta/migração de bioma, leases, detector de travamento, varredura em anéis.

Receitas: Wooden Shovel com Oak/Spruce/Birch, dependências recursivas, receitas impossíveis, ciclos
(inclusive Wooden Shovel→Oak Planks→Wooden Shovel), vanilla vs modded, cadeia madeira→pedra→ferro,
limites de profundidade.
Ferramentas: hierarquia, famílias incompatíveis, ouro (rápido, nível de madeira), picareta de ferro × Diamond Ore,
diamante × Obsidian.

Mina: `MinePlanTest` (altura livre de 4 e largura 3, casca que envolve o túnel sem invadi-lo e encostando nele,
curva com patamar 3x3 na direção nova, profundidade mínima da rampa, células andáveis e sem sobreposição em 4 rodadas + nível mais fundo,
todo trecho alcançável a partir de células já abertas, ramais ligados à espinha, suportes/tochas/baús dentro do volume)
e `SearchHopsTest` (zona da vila, salto de um diâmetro, rejeição de pontos já buscados e longe demais).

Materiais equivalentes: `BlockSwapTest` (famílias nos dois sentidos, variantes como escada/laje/parede seguindo a
família, cor irrelevante na terracotta, nunca sugerir a si mesmo, madeira fora do escopo, namespace de mod preservado).
Caminhos: `PathGridTest` (rota reta em terreno plano, desvio de obstáculo, recusa de degrau maior que 1, sem rota
quando cercado, falhas de grama só em trechos retos e planos, nunca nas pontas).
Cascalheira: `PitPlanTest` (cobre cada célula uma vez, só 2 camadas, células consecutivas vizinhas, primeira camada
inteira antes da segunda).

Nada disso roda sem o Minecraft: pilar, abertura de caminho, saída de buraco, fila do depósito e estações
temporárias (`Pillar`, `PathClear`, `GatherTask.refillPatch`, `CraftTask`) só têm verificação de sintaxe.

A classificação estrutura × acabamento (`Blueprint.isTrim`) usa tags do jogo e só tem verificação de sintaxe.

Plantas: `PlanCatalogTest` (três ofertas distintas por semente, raridade crescente no custo em redstone, palavras
Galactic determinísticas e estáveis, obra rara custa mais redstone, todo id com nome e dica).

## Verificação sem o Minecraft (`tools/check_symbols.py`)
O javac local não tem os jars do Minecraft, então "cannot find symbol" aparece para *toda* classe do jogo — e um
**import que falta** se esconde exatamente aí. Pior: quando o corpo de um método usa um tipo do jogo que não resolve, o javac **para de relatar** os outros
erros daquele trecho. Foi assim que passaram três erros seguidos: `SoundEvents` sem import,
`List<Sign> = MineHazards.prepare(...)` (que devolve `Prep`) e `vil` capturado por lambda sem ser efetivamente
final. O script confere quatro coisas sem precisar compilar:

1. **import faltando** — todo tipo com inicial maiúscula usado no arquivo tem de estar importado, declarado ali,
   no mesmo pacote ou em `java.lang`;
2. **tipo de retorno** — em `Alvo x = MinhaClasse.metodo(...)`, compara com o retorno declarado do método
   (ignora encadeamento `.get(0)` e ternário, que mudam o tipo final);
3. **número de argumentos** — nas chamadas `MinhaClasse.metodo(...)` com o que foi declarado (pula varargs);
4. **lambda com local não final** — variável local atribuída duas vezes e usada dentro de uma lambda (ignora
   declaração dentro da própria lambda e `case X ->` de switch, que não é lambda).

```
python3 tools/check_symbols.py .     # 0 = limpo
```

O que ele **não** pega, e por isso o build do GitHub continua sendo a palavra final: constante de registro que não
existe (`Blocks.ITEM_FRAME` — moldura é entidade, não bloco), assinatura de método do Minecraft que mudou, e
qualquer erro de tipo que envolva só classes do jogo.

## Não coberto por testes automatizados
A expansão por distância, a limpeza do terreno e a ordem da busca (`SitePlanner.evaluate`, `ClearSiteTask`,
`GatherTask.nextArea`) também dependem do jogo e só têm verificação de sintaxe.

O código de caminhos, cascalheira, replantio, prédios de profissão e retomada de obra que usa o Minecraft
(`PathBuild`, `PathTask`, `TerrainPit`, `HouseTemplates`, `Blueprint.jobSite`, `queuePath`, `completeProject`)
também só teve verificação de sintaxe e de tipos próprios.

O código da mina que usa o Minecraft (`MineSite`, `MineWork`, `MineGather`, `MineHazards`, `Walker`, `GatherTask`)
só teve verificação de sintaxe e de tipos próprios; precisa de teste em jogo (entrada, descida, vedação de lava/água,
teletransporte de segurança, vários construtores na mesma mina).
Tudo que depende do jogo (IA em ticks, navegação, colocação de blocos, estruturas reais, salvar/carregar,
desempenho com 5/10/20 construtores, receitas de outros mods). Os itens de §14.3–14.6 da spec precisam de
teste manual em jogo. Sugestão: `/villageexpansion debug true`, crie um mundo Criativo, `/villageexpansion builder`
num villager e observe o texto de debug.

As telas, os pacotes, o comércio e a encomenda (`net/ModNet`, `client/*`, `ModTrades`, `block/BuildersTable`,
`block/PlanningTable`, `item/BlueprintItem`, `ai/SiteCommission`, `report/Report`) dependem do jogo e só têm
verificação de sintaxe e de tipos próprios. Em jogo, vale conferir: o relatório abrindo e expandindo numa vila com
2–3 obras; o rosto do encomendante; a tela de troca mostrando a tarefa e o construtor retomando depois; vender um
bloco que ele está procurando (a busca deve terminar na hora); o destaque da planta mudando de verde para vermelho
numa parede; e a recusa da planta com o motivo na tela.

A proteção do que o jogador construiu (`world/PlacedBlocks`, `ai/BuiltProtection`), o conserto (`queueRepair`) e o
depósito (`ai/Depot`) também só têm verificação de sintaxe. Teste manual sugerido: construa uma casa sua a 20
blocos da vila e confirme que nada dela é coletado; quebre um bloco de uma casa pronta e veja a obra reabrir;
tente comprar material e tirar do baú com uma obra pendente (deve estar vazio).

O Plano de Obra no chão, o nivelamento e a tela com encaixes (`block/BlueprintPlanBlock`, `world/PlacedPlans`,
`ai/Terraform`, `LevelSiteTask`, `screen/PlanningScreenHandler`, `client/PlanningScreen`) dependem do jogo e só
têm verificação de sintaxe e de tipos próprios. Em jogo, vale conferir nesta ordem: a quadrícula verde virando
vermelha ao mirar numa parede; a planta recusada num barranco (desnível acima de `maxLevelDiff`) **sem gastar o
papel**; a plataforma saindo do mesmo bloco em que a planta foi posta; quebrar a planta antes de tudo (papel
volta) e depois do nivelamento (papel some); a obra pronta levando a planta junto; e um villager sem profissão
virando Construtor ao passar perto da mesa.
