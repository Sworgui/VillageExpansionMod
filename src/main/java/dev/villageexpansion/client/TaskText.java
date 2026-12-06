package dev.villageexpansion.client;

import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

/**
 * Monta no cliente a frase do que um construtor está fazendo, a partir do estado e do complemento que o
 * servidor mandou. Fica aqui, e não no servidor, para a frase sair no idioma de quem está lendo.
 */
public final class TaskText {
    private TaskText() {
    }

    public static Text of(String state, String detail) {
        return Text.translatable("task.villageexpansion." + state, pretty(detail));
    }

    /** Troca os ids de item do complemento pelo nome traduzido deles; o resto passa como está. */
    private static Text pretty(String detail) {
        MutableText out = Text.empty();
        if (detail == null || detail.isEmpty()) {
            return out;
        }
        String[] parts = detail.split(" ");
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                out.append(" ");
            }
            out.append(nameOf(parts[i]));
        }
        return out;
    }

    private static Text nameOf(String token) {
        if (token.indexOf(':') <= 0) {
            return Text.literal(token);
        }
        Identifier id = Identifier.tryParse(token);
        if (id == null || !Registries.ITEM.containsId(id)) {
            return Text.literal(token);
        }
        Item item = Registries.ITEM.get(id);
        return item.getName();
    }
}
