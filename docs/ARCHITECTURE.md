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
