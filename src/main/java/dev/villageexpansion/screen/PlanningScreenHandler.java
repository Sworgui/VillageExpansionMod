package dev.villageexpansion.screen;

import dev.villageexpansion.ModContent;
import dev.villageexpansion.core.PlanCatalog;
import dev.villageexpansion.item.BlueprintItem;
import java.util.List;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.ArrayPropertyDelegate;
import net.minecraft.screen.PropertyDelegate;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ScreenHandlerContext;
import net.minecraft.screen.slot.Slot;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;

/**
 * Mesa de Planejamento, no mesmo molde da Mesa de Encantamento: papel num slot, redstone no outro, três
 * ofertas escritas numa língua que ninguém lê e uma dica embaixo. Clicar numa oferta gasta o material e
 * entrega a Planta de Obra.
 *
 * <p>As três ofertas são sorteadas por uma semente da mesa e trocam quando uma planta sai — como os
 * encantamentos trocam quando um é usado.
 */
public class PlanningScreenHandler extends ScreenHandler {
    public static final int SLOT_PAPER = 0;
    public static final int SLOT_REDSTONE = 1;
    private static final int SLOTS = 2;

    private final ScreenHandlerContext context;
    private final PlayerEntity player;
    private final PropertyDelegate offers = new ArrayPropertyDelegate(3);
    private long seed;

    private final Inventory input = new SimpleInventory(SLOTS) {
        @Override
        public void markDirty() {
            super.markDirty();
            onContentChanged(this);
        }
    };

    public PlanningScreenHandler(int syncId, PlayerInventory inventory) {
        this(syncId, inventory, ScreenHandlerContext.EMPTY);
    }

    public PlanningScreenHandler(int syncId, PlayerInventory inventory, ScreenHandlerContext context) {
        super(ModContent.PLANNING_SCREEN, syncId);
        this.context = context;
        this.player = inventory.player;
        this.seed = player.getUuid().getLeastSignificantBits() ^ player.getWorld().getTime();

        addSlot(new Slot(input, SLOT_PAPER, 15, 47) {
            @Override
            public boolean canInsert(ItemStack stack) {
                return stack.isOf(Items.PAPER);
            }
        });
        addSlot(new Slot(input, SLOT_REDSTONE, 35, 47) {
            @Override
            public boolean canInsert(ItemStack stack) {
                return stack.isOf(Items.REDSTONE);
            }
        });
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inventory, col + row * 9 + 9, 8 + col * 18, 84 + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inventory, col, 8 + col * 18, 142));
        }
        addProperties(offers);
        roll();
    }

    /** Índice no catálogo da oferta {@code i}, ou -1 se não houver. */
    public int offerIndex(int i) {
        return i < 0 || i > 2 ? -1 : offers.get(i);
    }

    public PlanCatalog.Entry offer(int i) {
        int idx = offerIndex(i);
        List<PlanCatalog.Entry> all = PlanCatalog.all();
        return idx < 0 || idx >= all.size() ? null : all.get(idx);
    }

    public int paperCount() {
        return input.getStack(SLOT_PAPER).getCount();
    }

    public int redstoneCount() {
        return input.getStack(SLOT_REDSTONE).getCount();
    }

    /** Sem papel e redstone nos encaixes não há lista nenhuma: a mesa fica apagada. */
    public boolean hasMaterials() {
        return paperCount() >= PlanCatalog.paperCost() && redstoneCount() > 0;
    }

    public boolean affordable(int i) {
        PlanCatalog.Entry e = offer(i);
        return e != null && paperCount() >= PlanCatalog.paperCost() && redstoneCount() >= e.redstone();
    }

    private void roll() {
        List<PlanCatalog.Entry> all = PlanCatalog.all();
        List<PlanCatalog.Entry> three = PlanCatalog.offers(seed);
        for (int i = 0; i < 3; i++) {
            offers.set(i, all.indexOf(three.get(i)));
        }
    }

    @Override
    public void onContentChanged(Inventory inventory) {
        super.onContentChanged(inventory);
        sendContentUpdates();
    }

    @Override
    public boolean onButtonClick(PlayerEntity clicker, int id) {
        PlanCatalog.Entry plan = offer(id);
        if (plan == null || !affordable(id)) {
            return false;
        }
        input.getStack(SLOT_PAPER).decrement(PlanCatalog.paperCost());
        input.getStack(SLOT_REDSTONE).decrement(plan.redstone());
        input.markDirty();
        ItemStack out = BlueprintItem.of(plan);
        if (!clicker.getInventory().insertStack(out)) {
            clicker.dropItem(out, false);
        }
        context.run((world, pos) -> world.playSound(null, pos, SoundEvents.BLOCK_ENCHANTMENT_TABLE_USE,
                SoundCategory.BLOCKS, 0.8f, 1.0f));
        seed = seed * 31L + 17L + clicker.getWorld().getTime();
        roll();
        sendContentUpdates();
        return true;
    }

    @Override
    public ItemStack quickMove(PlayerEntity clicker, int index) {
        ItemStack moved = ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (slot == null || !slot.hasStack()) {
            return moved;
        }
        ItemStack stack = slot.getStack();
        moved = stack.copy();
        if (index < SLOTS) {
            if (!insertItem(stack, SLOTS, slots.size(), true)) {
                return ItemStack.EMPTY;
            }
        } else if (stack.isOf(Items.PAPER)) {
            if (!insertItem(stack, SLOT_PAPER, SLOT_PAPER + 1, false)) {
                return ItemStack.EMPTY;
            }
        } else if (stack.isOf(Items.REDSTONE)) {
            if (!insertItem(stack, SLOT_REDSTONE, SLOT_REDSTONE + 1, false)) {
                return ItemStack.EMPTY;
            }
        } else {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) {
            slot.setStack(ItemStack.EMPTY);
        } else {
            slot.markDirty();
        }
        return moved;
    }

    @Override
    public void onClosed(PlayerEntity closer) {
        super.onClosed(closer);
        context.run((world, pos) -> dropInventory(closer, input));
    }

    @Override
    public boolean canUse(PlayerEntity user) {
        return canUse(context, user, ModContent.PLANNING_TABLE);
    }
}
