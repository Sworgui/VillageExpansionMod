package dev.villageexpansion.core;

import java.util.Locale;

/** Famílias de ferramentas. Famílias diferentes nunca são intercambiáveis. */
public enum ToolFamily {
    PICKAXE, AXE, SHOVEL, HOE, SWORD;

    public String suffix() {
        return name().toLowerCase(Locale.ROOT);
    }
}
