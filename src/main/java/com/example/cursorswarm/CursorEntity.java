package com.example.cursorswarm;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/** Um cursor do enxame. Movido pelo Swarm no servidor; só é desenhado no cliente. */
public class CursorEntity extends Entity {
    public static final TrackedData<ItemStack> HELD = DataTracker.registerData(CursorEntity.class, TrackedDataHandlerRegistry.ITEM_STACK);
    public static final TrackedData<Integer> COLOR = DataTracker.registerData(CursorEntity.class, TrackedDataHandlerRegistry.INTEGER);

    public static final TrackedData<Integer> LINK = DataTracker.registerData(CursorEntity.class, TrackedDataHandlerRegistry.INTEGER);

    public int role = -1, baseColor = 0xFFFFFF, stuck = 0;
    public float angle = 2.06f;   // só cliente
    public net.minecraft.item.Item heldItem = null;
    public Vec3d vel = Vec3d.ZERO;
    public Vec3d offset = Vec3d.ZERO;
    public double phase;

    public CursorEntity(EntityType<?> type, World world) {
        super(type, world);
        this.noClip = true;
        this.setNoGravity(true);
    }

    @Override protected void initDataTracker(DataTracker.Builder b) {
        b.add(HELD, ItemStack.EMPTY);
        b.add(COLOR, 0xFFFFFF);
        b.add(LINK, -1);
    }
    public ItemStack getHeld() { return dataTracker.get(HELD); }
    public void setHeld(ItemStack s) { dataTracker.set(HELD, s); }
    public int getLink() { return dataTracker.get(LINK); }
    public void setLink(int id) { dataTracker.set(LINK, id); }
    public void holdItem(net.minecraft.item.Item i) {
        if (i == heldItem) return;
        heldItem = i;
        setHeld(i == null ? ItemStack.EMPTY : new ItemStack(i));
    }
    public int getColor() { return dataTracker.get(COLOR); }
    public void setColor(int c) { dataTracker.set(COLOR, c); }

    @Override public void tick() { /* movimento feito pelo Swarm */ }
    @Override public boolean shouldSave() { return false; }
    @Override public boolean isInvulnerableTo(DamageSource s) { return true; }
    @Override public boolean damage(DamageSource s, float a) { return false; }
    @Override protected void readCustomDataFromNbt(NbtCompound n) {}
    @Override protected void writeCustomDataToNbt(NbtCompound n) {}
}
