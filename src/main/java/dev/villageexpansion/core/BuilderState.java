package dev.villageexpansion.core;

/** Estados explícitos do construtor. timeoutTicks == 0 significa "sem espera, decide a cada ciclo". */
public enum BuilderState {
    IDLE(0),
    PLANNING(600),
    CHECKING_MATERIALS(200),
    SEARCHING_RESOURCE(1800),
    TRAVELING_TO_RESOURCE(1200),
    GATHERING_RESOURCE(2400),
    RETURNING_TO_BASE(600),
    CHECKING_TOOL(200),
    CRAFTING(200),
    USING_WORKSTATION(4000),
    TRAVELING_TO_VILLAGER(1200),
    TRAVELING_TO_BUILD_SITE(1200),
    PLACING_BLOCK(1200),
    RECOVERING(400),
    TRAVELING_TO_MINE(2400),
    DIGGING_MINE(3000),
    EXITING_MINE(2400),
    COMPLETED(100);

    private final int timeoutTicks;

    BuilderState(int timeoutTicks) {
        this.timeoutTicks = timeoutTicks;
    }

    public int timeout() {
        return timeoutTicks;
    }
}
