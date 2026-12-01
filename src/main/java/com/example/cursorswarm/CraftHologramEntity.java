package com.example.cursorswarm;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.world.World;

import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.Optional;
import java.util.List;

/** Interface de crafting flutuante: slots 0-8 = grade 3x3, slot 9 = resultado. */
public class CraftHologramEntity extends Entity {
    public static final List<TrackedData<ItemStack>> SLOTS = new ArrayList<>();
    static {
        for (int i = 0; i < 10; i++) SLOTS.add(DataTracker.registerData(CraftHologramEntity.class, TrackedDataHandlerRegistry.ITEM_STACK));
    }

    public static final TrackedData<Integer> MODE = DataTracker.registerData(CraftHologramEntity.class, TrackedDataHandlerRegistry.INTEGER);
    public static final TrackedData<Optional<BlockPos>> TARGET = DataTracker.registerData(CraftHologramEntity.class, TrackedDataHandlerRegistry.OPTIONAL_BLOCK_POS);
    private boolean shown = false;

    public CraftHologramEntity(EntityType<?> type, World world) {
        super(type, world);
        this.noClip = true;
        this.setNoGravity(true);
    }

    @Override protected void initDataTracker(DataTracker.Builder b) {
        for (TrackedData<ItemStack> t : SLOTS) b.add(t, ItemStack.EMPTY);
        b.add(MODE, 0);
        b.add(TARGET, Optional.empty());
    }
    /** 0 = crafting 3x3, 1 = crafting 2x2, 2 = fornalha */
    public Optional<BlockPos> getTarget() { return dataTracker.get(TARGET); }
    public void setTarget(BlockPos p) { dataTracker.set(TARGET, Optional.ofNullable(p)); }
    public int getMode() { return dataTracker.get(MODE); }
    public void setMode(int m) { dataTracker.set(MODE, m); }
    public ItemStack getSlot(int i) { return dataTracker.get(SLOTS.get(i)); }
    public void setSlot(int i, ItemStack s) { dataTracker.set(SLOTS.get(i), s); shown = true; }
    public void clear() {
        if (!shown) return;
        for (int i = 0; i < 10; i++) dataTracker.set(SLOTS.get(i), ItemStack.EMPTY);
        shown = false;
    }

    @Override public void tick() {}
    @Override public boolean shouldSave() { return false; }
    @Override public boolean isInvulnerableTo(DamageSource s) { return true; }
    @Override public boolean damage(DamageSource s, float a) { return false; }
    @Override protected void readCustomDataFromNbt(NbtCompound n) {}
    @Override protected void writeCustomDataToNbt(NbtCompound n) {}
}
