# Arquitetura (spec → código)

| Spec | Onde |
|---|---|
| §2 Construção, plano persistente | `world/Project`, `ai/Blueprint`, `ai/BuilderController.PlaceTask` |
| §2.1.1 Nova vila / Sino | `BuilderController.villageFor`, `createBellProject` |
| §3 Biomas e migração de paleta | `core/BiomePalette`, `ai/BiomeResolver`, `BuilderController.refreshPalette` |
| §3.3 Recursos naturais / outros villagers | `ai/Sources`, `ai/VillagerSupply` |
| §4 Ferramentas | `core/ToolRules`, `ai/Tools` |
| §5 Receitas, ciclos, mods | `core/RecipePlanner`, `ai/RecipeIndex`, `ai/WorldOracle` |
| §6 Estações e leases | `BuilderController.CraftTask`, `core/LeaseManager` |
| Espaço sólido para a estação (inclusive saindo da água) | `ai/Stand.placeSpot/placeable/standNextTo`, `CraftTask.prepareStation` |
| Busca em altura (colinas) | `ai/ResourceFinder` (faixa vertical pela superfície da coluna) |
| Pilar de terra (subir/descer, sair de buraco) | `ai/Pillar`, `BuilderController.unstick/findBuildStand` |
| Abrir caminho quebrando blocos | `ai/PathClear`, `ai/Walker` |
| Fila do depósito (vizinhos do mesmo recurso) | `GatherTask.refillPatch` |
| Zona por tipo de recurso | `BuilderController.zoneProtects/nearBuilding` |
| Estações temporárias (bancada + fornalha) | `BuilderRecord.tempStations`, `CraftTask.prepareStation`, `tidyTempStations` |
| Varredura ampla + caminhada até o alvo | `GatherTask.tickSearch/onFound/tickTargetWalk`, `ai/Walker` |
| Árvore inteira (subindo no tronco) | `ai/Natural.treeLogs`, `GatherTask.tickCut/reachableOrClimb/endTree` |
| Materiais equivalentes | `core/BlockSwap` (testado), `Project.substitutes`, `BuilderController.effItem/effState/trySubstitute`, `Blueprint.swap` |
| Terminar a árvore começada | `GatherTask.keepFinishingTree/treeRemnant`, `Natural.outsideProjects` |
| §7 Coleta e mineração | `ai/ResourceFinder`, `ai/MineSession`, `core/MiningMath` |
| §8 Navegação / Brain vanilla | `ai/Nav`, `BuilderController.yielding` |
| §9 Estados / travamentos | `core/BuilderState`, `core/StuckDetector`, `core/RepeatTracker`, `recover()` |
| §10 Desempenho | lotes: `RecipeIndex.step`, `ResourceFinder.tick`, `SiteSearchTask`; índice e leases compartilhados |
| §11 Profissão | `ModContent` + textura/lang em `resources/assets` |
| §12 Persistência | `world/BuilderSavedData` |
| §13 Debug | `BuilderController.label/updateLabel`, `ModConfig.verbose` |

## Vila v3: profissões, caminhos, cascalheira
| Peça | Onde |
|---|---|
| Traçado de caminhos (A* puro) | `core/PathGrid` (testado) |
| Geometria da cascalheira | `core/PitPlan` (testado) |
| Bloco/estilo do caminho, rota, rede | `ai/PathBuild` |
| Execução do caminho (pá, vegetação, material) | `BuilderController.PathTask` |
| Cascalheira (local, células, progresso) | `ai/TerrainPit`, `VillageRecord.pit/pitDone` |
| Classificação moradia × profissão | `ai/Blueprint.jobSite/doorRel`, `ai/HouseTemplates.pick(..., job)` |
| Fila de obras (casa → caminho → profissão → sino) | `BuilderController.queueNewWork/queuePath/needsJobSite` |
| Ordem estrutura → acabamento | `Blueprint.isTrim/trimStart/ORDER_VERSION`, `PlaceTask`, `resyncProgress` |
| Retomada de obra incompleta | `BuilderController.completeProject`, `Project.retries` |
| Zona de coleta que cresce com a vila | `BuilderController.zoneRadius`, `SitePlanner.spread` |
| Expansão por distância entre construções | `SitePlanner.evaluate(..., keepAway)`, `SiteSearchTask.searchLimit` |
| Fundação de vila (zona zero) e limpeza do terreno | `BuilderController.founding`, `ClearSiteTask`, `Project.cleared` |
| Memória do último local (ponto de partida da busca) | `VillageRecord.lastResource`, `recall/remember`, `GatherTask.beginSearch` |
| Recursos de caverna → mina | `Sources.MINABLE/MINE_FIRST`, `GatherTask.nextArea` (0 saltos) |
| Replantio e colheita de folhas | `BuilderController.harvestLeafNear/replantIfTreeGone` |
| Afloramento (não cavar para baixo) e desenterro | `ai/ResourceFinder.outcrop`, `BuilderController.buried/unstick` |

## Mina e busca em saltos
| Peça | Onde |
|---|---|
| Geometria pura (rampa, corredores, suportes, tochas, baús) | `core/MinePlan` (testado) |
| Saltos de busca e zona da vila | `core/SearchHops` (testado) |
| Mina salva (trechos, níveis, progresso) | `world/MineRecord`, `BuilderSavedData.mineOf` |
| Entrada, níveis, corredores, escolha do trecho | `ai/MineSite` |
| Escavar coluna, suportes, tochas, baús | `ai/MineWork` |
| Água/lava: pedregulho + placa vazia | `ai/MineHazards` (chamado também por `MineSession` no subsolo) |
| Rota ir/voltar | `ai/MineRoute` (árvore de trechos), `ai/Walker` (pontos de passagem) |
| Ciclo de coleta na mina | `ai/MineGather` |
| Veio guardado / veio inteiro | `VillageRecord.veins`, `MineGather.queueVein/finish` |
| Casa antes da mina (corredores por ida) | `MineGather.route`, `ModConfig.mineCorridorsPerTrip`, `currentProject` |
| Desvio da escada por água | `MineSite.rerouteIfFlooded`, `MinePlan.turn`, `MineRecord.SegData.dead` |
| Acabamento em pedregulho | `MinePlan.shell`, `MineWork.finishShell` |
| Boca enfeitada da mina | `ai/MineEntrance`, `MineRecord.entranceDone` |
| Dormentes de tábua | `MinePlan.FType.SLEEPER`, `MineWork.placeFeatures` |
| Ferramentas de ferro | `BuilderController.tierOrder/planSupply`, `ModConfig.ironTools` |
| Busca de superfície e saltos | `BuilderController.GatherTask` |
| Saída da mina | `BuilderController.ExitMineTask`, `insideMine()` |

Estados novos: `TRAVELING_TO_MINE`, `DIGGING_MINE`, `EXITING_MINE`.

## Integração com o Brain vanilla (sem Mixins)
A cada tick de mundo, depois das entidades, o controlador escreve `WALK_TARGET` (o `MoveToTargetTask`
vanilla faz o pathfinding). Com a memória sempre presente, as tarefas vanilla de passeio (que exigem
`WALK_TARGET` ausente) não disputam o movimento. O construtor **cede** ao Brain em `REST`, `PANIC`, `HIDE`,
`PRE_RAID`, `RAID`, `MEET`, dormindo ou negociando. `JOB_SITE`/`POTENTIAL_JOB_SITE` são esquecidos a cada tick e
a experiência é mantida ≥ 1, então ele não troca nem perde a profissão.

## Recursos naturais e obra (regras)
- **Só recursos naturais** (`ai/Natural`): tronco só conta se ligado a folhas naturais (árvore) ou a um conjunto grande
  de troncos; arenito só se houver areia por cima (o de casas de deserto não); nada dentro da área de projetos do mod.
  `cobblestone` NÃO é fonte (só `stone` natural). Paredes de construções nunca são escavadas para alcançar um recurso.
- **Terreno livre** (`SitePlanner.clear`): o volume da casa (+1 de margem) só pode ter ar, vegetação, árvores, terra,
  pedra, areia ou neve; qualquer outra coisa é tratada como construção existente e o local é descartado.
- **Materiais primeiro** (`BuilderController.gateShortage`): a obra só começa com todos os materiais em mãos.
  Itens sem solução 3 vezes são ignorados junto com suas metades dependentes.
- **Porta e cama são uma unidade** (`Blueprint.parentOf/dependentOf`): a metade de cima/cabeceira é colocada no mesmo
  instante que a principal e nunca sozinha.
- **Planejador não repete item falho**: itens marcados sem recurso acessível saem das opções do planejador e os
  materiais disponíveis na região são preferidos (`WorldOracle.rank`).

## Interface, comércio e encomendas (v4)
Sem `ScreenHandler`: as telas são **movidas por pacotes**, o que corta pela metade a superfície de API em risco.

- `net/ModNet` — quatro payloads (`CustomPayload` + `PacketCodec`, registrados em `PayloadTypeRegistry`):
  `ReportS2C` (relatório), `PlanOptionsS2C` (3 ofertas), `PlanPickC2S` (escolha), `TaskHintS2C` (tarefa atual).
- `report/Report` — monta o relatório num protocolo de linhas (`H|…`, `P|…`, `B|…`), ordenado por tipo, distância
  e conclusão. Toda a regra de prioridade mora aqui, não no cliente.
- `block/BuildersTable.onUse` → `ReportS2C`; `client/ReportScreen` desenha painel, ícones (`drawItem`), barra de
  progresso, rosto do encomendante e linhas de construtor expansíveis.
- `block/PlanningTable` abre um `ScreenHandler` de verdade (`screen/PlanningScreenHandler`), via
  `SimpleNamedScreenHandlerFactory` — sem BlockEntity. Dois slots (`Items.PAPER`, `Items.REDSTONE`), as três
  ofertas viajam como `PropertyDelegate` (índices no catálogo) e a escolha usa `onButtonClick`, o mesmo caminho
  da mesa de encantamento. `core/PlanCatalog` (puro: 14 plantas em `PlanCatalog.Entry`, raridade, custo,
  nome/dica e as palavras Galactic determinísticas) decide o que aparece; `client/PlanningScreen` é um
  `HandledScreen` sobre `textures/gui/planning.png`.
- `item/BlueprintItem` — guarda id e tamanho em `DataComponentTypes.CUSTOM_DATA`; só aceita face `UP`;
  `ai/SiteCommission` acha a vila, resolve a paleta do bioma, tenta a estrutura vanilla
  (`minecraft:village/<estilo>/houses/…`) com reserva em `HouseTemplates` e valida com `SitePlanner.evaluate`.
- `client/PlanHighlight` — `WorldRenderEvents.AFTER_TRANSLUCENT` + `WorldRenderer.drawBox`.
- `ModTrades` — todas as chamadas de `TradeOffer` isoladas em dois helpers (`buy`/`sell`), para que uma mudança de
  assinatura na API seja um conserto de uma linha. `advance(villager, stack)` → `controller.donate`.
- `BuilderController.absorbInventory()` — a cada 20 ticks o que está no inventário vanilla do villager (o que você
  vendeu a ele) entra no estoque da obra; é por aí que a troca adianta a tarefa.

## Proteção, conserto e depósito
- `world/PlacedBlocks` — `PersistentState` com os blocos colocados pelo jogador por chunk (teto de 4096 por chunk
  e marca de "chunk inteiro" como reserva), alimentado por `UseBlockCallback` e `PlayerBlockBreakEvents.AFTER`.
- `ai/BuiltProtection.isBuilt` — consulta `PlacedBlocks`, depois varre um cubo procurando blocos manufaturados;
  `ai/Natural.isNatural` começa por ele, então a proteção vale para toda coleta.
- `ai/Depot` — baú da vila (cacheado em `VillageRecord.depot`); `storeSurplus` recusa guardar enquanto houver obra
  ativa (anti-exploração).
- `BuilderController.queueRepair` — a cada 1200 ticks compara mundo × blueprint (aceitando os substitutos já
  usados), limpa os bits de "pronto" do que falta e reabre o projeto.
- `world/BuilderSavedData` — cache de `projectsOf` por vila (invalidado por `bumpCache()` em `put`, lista devolvida
  imutável) e `pruneAbandoned()` chamado a cada 24000 ticks em `BuilderManager.onWorldTick`.

## Plano no chão, cancelamento e nivelamento
- `block/BlueprintPlanBlock` — bloco fino (1 pixel) com apoio obrigatório embaixo, como o tapete. **Sem
  BlockEntity**: quem guarda "este plano é daquela obra" é `world/PlacedPlans` (`PersistentState`, posição →
  id do projeto). Isso evita o `MapCodec` de `BlockWithEntity` e mantém o vínculo com o chunk descarregado.
- O cancelamento sai de graça desse desenho: o mod **apaga o registro antes** de tirar o bloco (obra pronta, ou
  a construção passando por cima daquela célula), então `onStateReplaced` só encontra projeto quando quem
  quebrou foi alguém — e aí `SiteCommission.onPlanBroken` tira a obra da fila, solta o construtor
  (`BuilderManager.release`) e devolve o papel se `Project.started()` for falso.
- `SitePlanner.commissionProblem` valida as obras encomendadas: aceita terreno torto até
  `ModConfig.maxLevelDiff`, só recusa construção no caminho, e devolve o motivo em português em vez de null.
- `ai/Terraform` planeja o nivelamento (cortes acima do nível, enchimentos até ele) e
  `BuilderController.LevelSiteTask` executa, entre a limpeza do terreno e a construção. O corte usa
  `MineSession` com `wantDrops=false` e credita **o próprio bloco** no estoque: terra movida, não criada.
  Faltando material, `acquireThen(item, lote, agora, new LevelSiteTask())` manda buscar e volta para o
  nivelamento — o mesmo caminho do `planAcquire`, que agora é um caso particular dele.
- Dois cuidados de desempenho aprendidos aqui: `Terraform.movable` consulta só `PlacedBlocks.isPlayerPlaced`
  (hash), nunca `BuiltProtection.isBuilt`, que varre um cubo por chamada — a varredura cara acontece **uma
  vez**, em `commissionProblem`; e o nivelamento tem orçamento por tick, onde pular célula pronta custa 1 e
  quebrar bloco custa 100.
- A profissão vem do caminho vanilla: o POI está em
  `data/minecraft/tags/point_of_interest_type/acquirable_job_site.json`, então villager desempregado perto da
  mesa vira Construtor sozinho. O número de fichas do POI é `ModConfig.buildersPerTable` — é isso que limita a
  mesa a 3 construtores.
