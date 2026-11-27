# Testes e verificação

## Testes automatizados (`gradle test`, JUnit 5)
Cobrem o núcleo puro (sem Minecraft): planejador de receitas, regras de ferramentas, fórmula de mineração,
paleta/migração de bioma, leases, detector de travamento, varredura em anéis.

Receitas: Wooden Shovel com Oak/Spruce/Birch, dependências recursivas, receitas impossíveis, ciclos
(inclusive Wooden Shovel→Oak Planks→Wooden Shovel), vanilla vs modded, cadeia madeira→pedra→ferro,
limites de profundidade.
Ferramentas: hierarquia, famílias incompatíveis, ouro (rápido, nível de madeira), picareta de ferro × Diamond Ore,
diamante × Obsidian.

## Não coberto por testes automatizados
Tudo que depende do jogo (IA em ticks, navegação, colocação de blocos, estruturas reais, salvar/carregar,
desempenho com 5/10/20 construtores, receitas de outros mods). Os itens de §14.3–14.6 da spec precisam de
teste manual em jogo. Sugestão: `/villageexpansion debug true`, crie um mundo Criativo, `/villageexpansion builder`
num villager e observe o texto de debug.
