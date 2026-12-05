# Testes e verificação

## Testes automatizados (`gradle test`, JUnit 5)
Cobrem o núcleo puro (sem Minecraft): planejador de receitas, regras de ferramentas, fórmula de mineração,
paleta/migração de bioma, leases, detector de travamento, varredura em anéis.

Receitas: Wooden Shovel com Oak/Spruce/Birch, dependências recursivas, receitas impossíveis, ciclos
(inclusive Wooden Shovel→Oak Planks→Wooden Shovel), vanilla vs modded, cadeia madeira→pedra→ferro,
limites de profundidade.
Ferramentas: hierarquia, famílias incompatíveis, ouro (rápido, nível de madeira), picareta de ferro × Diamond Ore,
diamante × Obsidian.

Mina: `MinePlanTest` (profundidade mínima da rampa, células andáveis e sem sobreposição em 4 rodadas + nível mais fundo,
todo trecho alcançável a partir de células já abertas, ramais ligados à espinha, suportes/tochas/baús dentro do volume)
e `SearchHopsTest` (zona da vila, salto de um diâmetro, rejeição de pontos já buscados e longe demais).

## Não coberto por testes automatizados
O código da mina que usa o Minecraft (`MineSite`, `MineWork`, `MineGather`, `MineHazards`, `Walker`, `GatherTask`)
só teve verificação de sintaxe e de tipos próprios; precisa de teste em jogo (entrada, descida, vedação de lava/água,
teletransporte de segurança, vários construtores na mesma mina).
Tudo que depende do jogo (IA em ticks, navegação, colocação de blocos, estruturas reais, salvar/carregar,
desempenho com 5/10/20 construtores, receitas de outros mods). Os itens de §14.3–14.6 da spec precisam de
teste manual em jogo. Sugestão: `/villageexpansion debug true`, crie um mundo Criativo, `/villageexpansion builder`
num villager e observe o texto de debug.
