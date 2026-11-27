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
| §7 Coleta e mineração | `ai/ResourceFinder`, `ai/MineSession`, `core/MiningMath` |
| §8 Navegação / Brain vanilla | `ai/Nav`, `BuilderController.yielding` |
| §9 Estados / travamentos | `core/BuilderState`, `core/StuckDetector`, `core/RepeatTracker`, `recover()` |
| §10 Desempenho | lotes: `RecipeIndex.step`, `ResourceFinder.tick`, `SiteSearchTask`; índice e leases compartilhados |
| §11 Profissão | `ModContent` + textura/lang em `resources/assets` |
| §12 Persistência | `world/BuilderSavedData` |
| §13 Debug | `BuilderController.label/updateLabel`, `ModConfig.verbose` |

## Integração com o Brain vanilla (sem Mixins)
A cada tick de mundo, depois das entidades, o controlador escreve `WALK_TARGET` (o `MoveToTargetTask`
vanilla faz o pathfinding). Com a memória sempre presente, as tarefas vanilla de passeio (que exigem
`WALK_TARGET` ausente) não disputam o movimento. O construtor **cede** ao Brain em `REST`, `PANIC`, `HIDE`,
`PRE_RAID`, `RAID`, `MEET`, dormindo ou negociando. `JOB_SITE`/`POTENTIAL_JOB_SITE` são esquecidos a cada tick e
a experiência é mantida ≥ 1, então ele não troca nem perde a profissão.
