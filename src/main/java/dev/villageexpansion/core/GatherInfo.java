package dev.villageexpansion.core;

/** Como um item é obtido diretamente do mundo. toolRequired: sem a ferramenta o bloco não dropa. */
public record GatherInfo(Kind kind, ToolFamily family, int minLevel, boolean toolRequired) {
    public enum Kind { BLOCK, SHEEP }

    public static GatherInfo block(ToolFamily family, int minLevel, boolean toolRequired) {
        return new GatherInfo(Kind.BLOCK, family, minLevel, toolRequired);
    }

    public static GatherInfo sheep() {
        return new GatherInfo(Kind.SHEEP, null, 0, false);
    }
}
