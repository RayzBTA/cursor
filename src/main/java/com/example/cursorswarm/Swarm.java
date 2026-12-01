package com.example.cursorswarm;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.recipe.*;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.collection.DefaultedList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.world.RaycastContext;

import java.util.*;
import java.util.function.Predicate;

/**
 * Cérebro do enxame de um jogador. O jogador só anda; o enxame procura alvos no mundo todo,
 * segue uma ordem de progressão (pulando o que o inventário já cobre), luta contra mobs próximos
 * e usa interfaces de crafting/fornalha flutuantes.
 */
public class Swarm {
    record Gather(String name, Predicate<BlockState> block, Predicate<ItemStack> counted, int count, int vert) {}
    record Craft(String name, Predicate<ItemStack> result, int times) {}
    record Smelt() {}
    record Carry(ItemStack stack, int deadline) {}

    private static final int[] COLORS = {0xF2C9A0, 0xFFE08A, 0xF5B7A0, 0xFFD3B0};
    private static final int C_CARRY = 0x8CE6E6, C_CRAFT = 0xB9A6FF, C_FIGHT = 0xFF9EB5;

    private final ServerPlayerEntity p;
    private final List<CursorEntity> cursors = new ArrayList<>();
    private final CraftHologramEntity holo;
    private final List<Object> steps = new ArrayList<>();
    private final Map<CursorEntity, Carry> carriers = new HashMap<>();
    private final Random rnd = new Random();

    private int step = 0, t = 0, lastSearch = 0;
    private Vec3d focus;
    private Item toolItem = Items.WOODEN_PICKAXE;
    private LivingEntity foe;
    private BlockPos sentTarget;
    private Vec3d panelRight = new Vec3d(1, 0, 0);
    // gather
    private BlockPos target; private double progress; private int ticksOn, lost;
    private Vec3d approach = Vec3d.ZERO, normal = new Vec3d(0, 1, 0);
    // craft / smelt
    private int phase = 0, timer = 0, done = 0;
    private Ingredient[] layout; private ItemStack craftResult = ItemStack.EMPTY; private boolean small;
    private boolean finished = false;

    public Swarm(ServerPlayerEntity player, int count) {
        this.p = player;
        ServerWorld w = player.getServerWorld();
        steps.add(new Gather("madeira", s -> s.isIn(BlockTags.LOGS), s -> s.isIn(ItemTags.LOGS), 3, 14));
        steps.add(new Craft("tábuas", s -> s.isIn(ItemTags.PLANKS), 3));
        steps.add(new Craft("gravetos", s -> s.isOf(Items.STICK), 4));
        steps.add(new Craft("picareta de madeira", s -> s.isOf(Items.WOODEN_PICKAXE), 1));
        steps.add(new Gather("pedra", s -> s.isOf(Blocks.STONE) || s.isOf(Blocks.COBBLESTONE), s -> s.isOf(Items.COBBLESTONE), 16, 16));
        steps.add(new Craft("picareta de pedra", s -> s.isOf(Items.STONE_PICKAXE), 1));
        steps.add(new Craft("machado de pedra", s -> s.isOf(Items.STONE_AXE), 1));
        steps.add(new Craft("espada de pedra", s -> s.isOf(Items.STONE_SWORD), 1));
        steps.add(new Craft("fornalha", s -> s.isOf(Items.FURNACE), 1));
        steps.add(new Gather("carvão", s -> s.isIn(BlockTags.COAL_ORES), s -> s.isOf(Items.COAL), 2, 28));
        steps.add(new Gather("ferro", s -> s.isIn(BlockTags.IRON_ORES), s -> s.isOf(Items.RAW_IRON), 5, 28));
        steps.add(new Smelt());
        steps.add(new Craft("picareta de ferro", s -> s.isOf(Items.IRON_PICKAXE), 1));
        steps.add(new Craft("espada de ferro", s -> s.isOf(Items.IRON_SWORD), 1));
        steps.add(new Gather("diamante", s -> s.isIn(BlockTags.DIAMOND_ORES), s -> s.isOf(Items.DIAMOND), 5, 28));
        steps.add(new Craft("picareta de diamante", s -> s.isOf(Items.DIAMOND_PICKAXE), 1));
        steps.add(new Craft("espada de diamante", s -> s.isOf(Items.DIAMOND_SWORD), 1));

        holo = new CraftHologramEntity(CursorSwarmMod.HOLO, w);
        holo.refreshPositionAndAngles(p.getX(), p.getY() + 2, p.getZ(), 0, 0);
        w.spawnEntity(holo);
        for (int i = 0; i < count; i++) {
            CursorEntity c = new CursorEntity(CursorSwarmMod.CURSOR, w);
            c.refreshPositionAndAngles(p.getX() + rnd.nextGaussian() * 2, p.getY() + 2 + rnd.nextDouble() * 2, p.getZ() + rnd.nextGaussian() * 2, 0, 0);
            c.baseColor = COLORS[rnd.nextInt(COLORS.length)];
            c.setColor(c.baseColor);
            c.phase = rnd.nextDouble() * Math.PI * 2;
            c.offset = new Vec3d(rnd.nextGaussian(), rnd.nextGaussian(), rnd.nextGaussian()).normalize().multiply(0.6 + rnd.nextDouble() * 1.2);
            w.spawnEntity(c);
            cursors.add(c);
        }
        if (cursors.size() > 1)
            for (CursorEntity c : cursors) { CursorEntity o = cursors.get(rnd.nextInt(cursors.size())); if (o != c) c.setLink(o.getId()); }
        focus = orbitCenter();
        msg("Cursores a caminho! Pode andar.");
    }

    public void stop() {
        for (Map.Entry<CursorEntity, Carry> e : carriers.entrySet()) p.getInventory().offerOrDrop(e.getValue().stack.copy());
        carriers.clear();
        for (CursorEntity c : cursors) c.discard();
        cursors.clear();
        holo.discard();
        if (target != null) p.getServerWorld().setBlockBreakingInfo(p.getId(), target, -1);
        CursorSwarmMod.SWARMS.remove(p.getUuid());
    }

    private void msg(String s) { p.sendMessage(Text.literal("§b[Cursores]§r " + s), true); }
    private Vec3d orbitCenter() { return p.getPos().add(0, 2.2, 0); }

    // ---------- tick ----------
    public void tick() {
        if (p.isRemoved() || p.isDead() || p.getServerWorld() != holo.getWorld()) { stop(); return; }
        t++;
        ServerWorld w = p.getServerWorld();
        Vec3d look = p.getRotationVec(1f); Vec3d flat = new Vec3d(look.x, 0, look.z).normalize();
        Vec3d right = new Vec3d(-flat.z, 0, flat.x);
        if (right.lengthSquared() > 0.01) panelRight = right;
        holo.setPosition(p.getEyePos().add(flat.multiply(2.3)).add(right.multiply(0.95)).add(0, -0.2, 0));
        focus = orbitCenter();

        foe = findFoe(w);
        if (foe != null) {
            tickFight(w);
        } else if (step >= steps.size()) {
            if (!finished) { finished = true; msg("Pronto! Ferramentas de diamante feitas."); }
        } else {
            Object s = steps.get(step);
            if (s instanceof Gather g) tickGather(w, g);
            else if (s instanceof Craft c) tickCraft(w, c);
            else tickSmelt(w);
        }
        BlockPos tp = foe == null ? target : null;
        if (!Objects.equals(tp, sentTarget)) { holo.setTarget(tp); sentTarget = tp; }
        updateCarriers(w);
        moveCursors();
        applyRoles();
    }

    // ---------- combate ----------
    private boolean visible(LivingEntity e) {
        Vec3d d = e.getPos().add(0, e.getHeight() / 2, 0).subtract(p.getEyePos());
        double len = d.length();
        return len < 24 && len > 0.1 && d.multiply(1 / len).dotProduct(p.getRotationVec(1f)) > 0.5 && p.canSee(e);
    }

    private LivingEntity findFoe(ServerWorld w) {
        if (foe != null && foe.isAlive() && (t % 10 != 0 || visible(foe))) return foe;
        if (t % 10 != 0) return null;
        LivingEntity best = null; double bd = Double.MAX_VALUE;
        for (HostileEntity h : w.getEntitiesByClass(HostileEntity.class, p.getBoundingBox().expand(20), e -> e.isAlive() && visible(e))) {
            double d = h.squaredDistanceTo(p); if (d < bd) { bd = d; best = h; }
        }
        if (best == null && p.getHungerManager().getFoodLevel() < 14) {
            for (AnimalEntity a : w.getEntitiesByClass(AnimalEntity.class, p.getBoundingBox().expand(20), e -> e.isAlive() && !e.isBaby() && visible(e))) {
                double d = a.squaredDistanceTo(p); if (d < bd) { bd = d; best = a; }
            }
        }
        return best;
    }

    private void tickFight(ServerWorld w) {
        if (target != null) clearTarget(w);
        if (t % 10 != 0) return;
        Vec3d fp = foe.getPos().add(0, foe.getHeight() / 2, 0);
        int n = 0;
        for (int i = 0; i < cursors.size(); i += 2) if (cursors.get(i).getPos().squaredDistanceTo(fp) < 16) n++;
        if (n > 0) foe.damage(w.getDamageSources().playerAttack(p), Math.min(n, 6));
    }

    // ---------- coletar (só o que o jogador vê) ----------
    private void tickGather(ServerWorld w, Gather g) {
        if (count(g.counted) >= g.count) { next(); msg(g.name + " ok"); return; }
        if (target != null) {
            if (!g.block.test(w.getBlockState(target))) clearTarget(w);
            else if (t % 5 == 0) { if (refreshFace(w, target, 0.5)) lost = 0; else if (++lost >= 6) clearTarget(w); }
        }
        if (target == null) {
            if (t - lastSearch >= 10) { lastSearch = t; findTarget(w, g); }
            if (target == null) { if (t % 100 == 0) msg("olhe para: " + g.name); return; }
        }
        BlockState st = w.getBlockState(target);
        ItemStack tool = bestTool(st);
        if (tool == null) { clearTarget(w); return; }
        toolItem = tool.isEmpty() ? Items.WOODEN_AXE : tool.getItem();

        int nearN = 0;
        for (CursorEntity c : cursors) if (c.getPos().squaredDistanceTo(approach) < 4) nearN++;
        // tempo base = o do jogador com a mão/ferramenta; o enxame acelera conforme quantos cursores estão no bloco
        if (nearN > 0) { progress += Math.min(12.0, 1 + nearN / 4.0); ticksOn++; }
        double need = breakTicks(w, st);
        w.setBlockBreakingInfo(p.getId(), target, (int) Math.min(9, progress * 10 / need));
        if (progress >= need && ticksOn >= 6) {
            List<ItemStack> drops = Block.getDroppedStacks(st, w, target, w.getBlockEntity(target), p, tool);
            Vec3d from = approach;
            BlockPos broken = target;
            clearTarget(w);
            w.breakBlock(broken, false, p);
            for (ItemStack d : drops) assignCarrier(d, from);
            lastSearch = t - 100;
        }
    }

    /** Tempo de quebra igual ao do jogador: usa a mão/ferramenta que ele está segurando. */
    private double breakTicks(ServerWorld w, BlockState st) {
        float hard = Math.max(0.05f, st.getHardness(w, target));
        boolean can = !st.isToolRequired() || p.getMainHandStack().isSuitableFor(st);
        float sp = Math.max(0.1f, p.getBlockBreakingSpeed(st));
        return Math.max(5, hard * (can ? 30 : 100) / sp);
    }

    private void clearTarget(ServerWorld w) {
        if (target != null) w.setBlockBreakingInfo(p.getId(), target, -1);
        target = null; progress = 0; ticksOn = 0; lost = 0;
    }

    /** Visível = dentro do cone de visão, até 26 blocos, e o raio do olho acerta este bloco. Atualiza a face de aproximação. */
    private boolean refreshFace(ServerWorld w, BlockPos pos, double minDot) {
        Vec3d eye = p.getEyePos(), c = Vec3d.ofCenter(pos), d = c.subtract(eye);
        double len = d.length();
        if (len > 26 || d.multiply(1 / Math.max(len, 1e-6)).dotProduct(p.getRotationVec(1f)) < minDot) return false;
        BlockHitResult r = w.raycast(new RaycastContext(eye, c, RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, p));
        if (r.getType() != HitResult.Type.BLOCK || !r.getBlockPos().equals(pos)) return false;
        normal = Vec3d.of(r.getSide().getVector());
        approach = r.getPos().add(normal.multiply(0.45));
        return true;
    }

    private void findTarget(ServerWorld w, Gather g) {
        // 1) bloco da mira tem prioridade
        HitResult hr = p.raycast(24, 0f, false);
        if (hr instanceof BlockHitResult bh && hr.getType() == HitResult.Type.BLOCK) {
            BlockPos bp = bh.getBlockPos(); BlockState st = w.getBlockState(bp);
            if (g.block.test(st) && st.getHardness(w, bp) >= 0 && bestTool(st) != null) {
                target = bp; progress = 0; ticksOn = 0; lost = 0;
                normal = Vec3d.of(bh.getSide().getVector()); approach = bh.getPos().add(normal.multiply(0.45));
                return;
            }
        }
        // 2) blocos dentro do campo de visão, do mais perto ao mais longe, com linha de visão livre
        Vec3d eye = p.getEyePos(), look = p.getRotationVec(1f);
        BlockPos o = p.getBlockPos();
        List<BlockPos> cand = new ArrayList<>();
        for (BlockPos pos : BlockPos.iterate(o.add(-24, -24, -24), o.add(24, 24, 24))) {
            BlockState st = w.getBlockState(pos);
            if (!g.block.test(st) || st.getHardness(w, pos) < 0) continue;
            Vec3d d = Vec3d.ofCenter(pos).subtract(eye);
            double len = d.length();
            if (len > 24 || d.multiply(1 / Math.max(len, 1e-6)).dotProduct(look) < 0.65) continue;
            if (bestTool(st) == null) continue;
            cand.add(pos.toImmutable());
        }
        cand.sort(Comparator.comparingDouble(pos -> pos.getSquaredDistance(eye)));
        int tries = 0;
        for (BlockPos pos : cand) {
            if (tries++ > 40) break;
            if (refreshFace(w, pos, 0.65)) { target = pos; progress = 0; ticksOn = 0; lost = 0; return; }
        }
    }

    private ItemStack bestTool(BlockState st) {
        ItemStack best = null; float bs = -1;
        for (ItemStack s : p.getInventory().main) {
            if (s.isEmpty()) continue;
            if (st.isToolRequired() && !s.isSuitableFor(st)) continue;
            float sp = s.getMiningSpeedMultiplier(st);
            if (sp > bs) { bs = sp; best = s; }
        }
        if (best == null && !st.isToolRequired()) return ItemStack.EMPTY;
        return best;
    }

    // ---------- carregadores ----------
    private void assignCarrier(ItemStack drop, Vec3d from) {
        CursorEntity best = null; double bd = Double.MAX_VALUE;
        for (CursorEntity c : cursors) {
            if (carriers.containsKey(c)) continue;
            double d = c.getPos().squaredDistanceTo(from); if (d < bd) { bd = d; best = c; }
        }
        if (best == null) p.getInventory().offerOrDrop(drop.copy());
        else carriers.put(best, new Carry(drop.copy(), t + 120));
    }

    private void updateCarriers(ServerWorld w) {
        Iterator<Map.Entry<CursorEntity, Carry>> it = carriers.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            if (e.getKey().getPos().squaredDistanceTo(p.getEyePos()) < 6.25 || t > e.getValue().deadline) {
                p.getInventory().offerOrDrop(e.getValue().stack.copy());
                w.playSound(null, p.getBlockPos(), SoundEvents.ENTITY_ITEM_PICKUP, SoundCategory.PLAYERS, 0.3f, 1.4f);
                it.remove();
            }
        }
    }

    // ---------- craftar ----------
    private void tickCraft(ServerWorld w, Craft c) {
        switch (phase) {
            case 0 -> {
                if (done == 0 && count(c.result) >= (c.times == 1 ? 1 : c.times * 4)) { next(); return; }
                if (done >= c.times) { next(); msg(c.name + " ok"); return; }
                if (!findRecipe(w, c.result)) { msg("sem material para " + c.name + ", pulando"); next(); return; }
                ItemStack[] used = match(layout);
                holo.setMode(small ? 1 : 0);
                for (int i = 0; i < 9; i++) {
                    if (used[i].isEmpty()) continue;
                    int row = i / 3, col = i % 3;
                    holo.setSlot(small ? row * 2 + col : i, used[i]);
                }
                phase = 1; timer = 10;
            }
            case 1 -> {
                if (--timer > 0) break;
                if (match(layout) == null) { holo.clear(); phase = 0; next(); return; }
                consume(layout);
                holo.setSlot(9, craftResult.copy());
                assignCarrierToPlayer(craftResult);
                w.playSound(null, p.getBlockPos(), SoundEvents.ENTITY_ITEM_PICKUP, SoundCategory.PLAYERS, 0.4f, 1.2f);
                phase = 2; timer = 6;
            }
            default -> { if (--timer <= 0) { holo.clear(); done++; phase = 0; } }
        }
        focus = holo.getPos();
    }

    private void assignCarrierToPlayer(ItemStack s) { p.getInventory().offerOrDrop(s.copy()); }

    private boolean findRecipe(ServerWorld w, Predicate<ItemStack> result) {
        for (RecipeEntry<CraftingRecipe> e : w.getRecipeManager().listAllOfType(RecipeType.CRAFTING)) {
            CraftingRecipe r = e.value();
            ItemStack res = r.getResult(w.getRegistryManager());
            if (res.isEmpty() || !result.test(res)) continue;
            Ingredient[] lay = new Ingredient[9]; Arrays.fill(lay, Ingredient.EMPTY);
            DefaultedList<Ingredient> ing = r.getIngredients();
            boolean sm;
            if (r instanceof ShapedRecipe sr) {
                if (sr.getWidth() > 3 || sr.getHeight() > 3) continue;
                for (int i = 0; i < ing.size(); i++) lay[(i / sr.getWidth()) * 3 + (i % sr.getWidth())] = ing.get(i);
                sm = sr.getWidth() <= 2 && sr.getHeight() <= 2;
            } else if (r instanceof ShapelessRecipe) {
                if (ing.size() > 9) continue;
                for (int i = 0; i < ing.size(); i++) lay[i] = ing.get(i);
                sm = ing.size() <= 4;
            } else continue;
            if (match(lay) == null) continue;
            layout = lay; craftResult = res.copy(); small = sm;
            return true;
        }
        return false;
    }

    private ItemStack[] match(Ingredient[] lay) {
        DefaultedList<ItemStack> inv = p.getInventory().main;
        int[] av = new int[inv.size()];
        for (int i = 0; i < av.length; i++) av[i] = inv.get(i).getCount();
        ItemStack[] used = new ItemStack[9]; Arrays.fill(used, ItemStack.EMPTY);
        for (int g = 0; g < 9; g++) {
            if (lay[g].isEmpty()) continue;
            boolean ok = false;
            for (int i = 0; i < av.length; i++) {
                if (av[i] > 0 && lay[g].test(inv.get(i))) { av[i]--; used[g] = inv.get(i).copyWithCount(1); ok = true; break; }
            }
            if (!ok) return null;
        }
        return used;
    }

    private void consume(Ingredient[] lay) {
        for (int g = 0; g < 9; g++) {
            if (lay[g].isEmpty()) continue;
            for (ItemStack s : p.getInventory().main) if (!s.isEmpty() && lay[g].test(s)) { s.decrement(1); break; }
        }
    }

    // ---------- fornalha (interface própria; gasta carvão se houver) ----------
    private void tickSmelt(ServerWorld w) {
        if (phase == 0) {
            int n = count(s -> s.isOf(Items.RAW_IRON));
            if (n == 0) { next(); return; }
            holo.setMode(2);
            holo.setSlot(0, new ItemStack(Items.RAW_IRON, Math.min(n, 64)));
            int coal = (n + 7) / 8;
            if (count(s -> s.isOf(Items.COAL) || s.isOf(Items.CHARCOAL)) >= coal) {
                removeItems(s -> s.isOf(Items.COAL) || s.isOf(Items.CHARCOAL), coal);
                holo.setSlot(1, new ItemStack(Items.COAL, coal));
            }
            phase = 1; timer = 25;
        } else if (phase == 1) {
            if (--timer <= 0) {
                int n = removeItems(s -> s.isOf(Items.RAW_IRON), Integer.MAX_VALUE);
                p.getInventory().offerOrDrop(new ItemStack(Items.IRON_INGOT, n));
                holo.setSlot(9, new ItemStack(Items.IRON_INGOT, Math.min(n, 64)));
                phase = 2; timer = 8;
            }
        } else if (--timer <= 0) { holo.clear(); next(); msg("ferro fundido"); }
        focus = holo.getPos();
    }

    // ---------- utilidades ----------
    private void next() { step++; phase = 0; done = 0; clearTarget(p.getServerWorld()); holo.clear(); }

    private int count(Predicate<ItemStack> f) {
        int n = 0;
        for (ItemStack s : p.getInventory().main) if (!s.isEmpty() && f.test(s)) n += s.getCount();
        return n;
    }

    private int removeItems(Predicate<ItemStack> f, int max) {
        int left = max, removed = 0;
        for (ItemStack s : p.getInventory().main) {
            if (left <= 0) break;
            if (s.isEmpty() || !f.test(s)) continue;
            int r = Math.min(left, s.getCount()); s.decrement(r); left -= r; removed += r;
        }
        return removed;
    }

    private Item swordItem() {
        for (Item i : new Item[]{Items.DIAMOND_SWORD, Items.IRON_SWORD, Items.STONE_SWORD, Items.WOODEN_SWORD})
            if (count(s -> s.isOf(i)) > 0) return i;
        return Items.WOODEN_SWORD;
    }

    /** Define o papel (cor + item na mão) de cada cursor. */
    private void applyRoles() {
        boolean crafting = foe == null && step < steps.size() && phase > 0
            && (steps.get(step) instanceof Craft || steps.get(step) instanceof Smelt);
        Item sword = foe != null ? swordItem() : null;
        for (int i = 0; i < cursors.size(); i++) {
            CursorEntity c = cursors.get(i);
            Carry cy = carriers.get(c);
            int role; int col; Item hold;
            if (cy != null) { role = 1; col = C_CARRY; hold = cy.stack.getItem(); }
            else if (foe != null && i % 2 == 0) { role = 3; col = C_FIGHT; hold = sword; }
            else if (crafting && i % 3 == 0) { role = 2; col = C_CRAFT; hold = null; }
            else { role = 0; col = c.baseColor; hold = toolItem; }
            if (c.role != role) { c.role = role; c.setColor(col); }
            c.holdItem(hold);
        }
    }

    /** Cursores roxos pairam sobre os slots ocupados da interface flutuante. */
    private Vec3d crafterSpot(int i) {
        List<Integer> occ = new ArrayList<>();
        for (int s = 0; s < 10; s++) if (!holo.getSlot(s).isEmpty()) occ.add(s);
        float[] sp = occ.isEmpty() ? new float[]{48, 28} : PanelLayout.slotPos(holo.getMode(), occ.get((i / 3) % occ.size()));
        Vec3d rt = panelRight.normalize();
        return holo.getPos().add(rt.multiply((sp[0] - 48) * PanelLayout.K + 0.02)).add(0, (28 - sp[1]) * PanelLayout.K + 0.02, 0);
    }

    private void moveCursors() {
        ServerWorld w = p.getServerWorld();
        boolean gathering = step < steps.size() && steps.get(step) instanceof Gather;
        boolean blockMode = foe == null && gathering && target != null;
        boolean focusMode = foe == null && step < steps.size() && !gathering;
        for (int i = 0; i < cursors.size(); i++) {
            CursorEntity c = cursors.get(i);
            double a = t * 0.04 + c.phase;
            Vec3d desired;
            if (carriers.containsKey(c)) desired = p.getEyePos().add(0, 0.2, 0);
            else if (foe != null && i % 2 == 0)
                desired = foe.getPos().add(0, foe.getHeight() / 2, 0).add(c.offset.multiply(0.6).rotateY((float) (t * 0.1)));
            else if (blockMode) {
                // espalhados na face do bloco, "cutucando" em direção a ele (nunca para dentro)
                Vec3d off = c.offset.subtract(normal.multiply(c.offset.dotProduct(normal))).multiply(0.8);
                double poke = 0.5 + 0.5 * Math.sin(t * 0.6 + c.phase * 3);
                desired = approach.add(off).add(normal.multiply(-0.3 * poke));
            }
            else if (focusMode && c.role == 2) desired = crafterSpot(i);
            else if (focusMode) desired = focus.add(0, 0.4, 0).add(c.offset.multiply(1.7).rotateY((float) (t * 0.05)));
            else {   // ocioso: espalhados à frente do jogador, dentro do campo de visão
                Vec3d eye = p.getEyePos(), lk = p.getRotationVec(1f);
                Vec3d rt = panelRight.normalize();
                double d0 = 4 + 8 * ((c.phase * 1.7) % 1.0);
                double lat = Math.sin(a * 0.7 + c.phase * 2) * d0 * 0.55;
                double vert = (Math.cos(a * 0.9 + c.phase) * 0.3 - 0.05) * d0;
                desired = eye.add(lk.multiply(d0)).add(rt.multiply(lat)).add(0, vert, 0);
            }

            Vec3d pos = c.getPos();
            if (pos.squaredDistanceTo(desired) > 90 * 90) { c.setPosition(desired); c.vel = Vec3d.ZERO; continue; }
            Vec3d v = c.vel.multiply(0.82).add(desired.subtract(pos).multiply(0.045))
                .add(rnd.nextGaussian() * 0.004, rnd.nextGaussian() * 0.004, rnd.nextGaussian() * 0.004);
            if (v.length() > 0.9) v = v.normalize().multiply(0.9);
            Vec3d np = pos.add(v);
            BlockHitResult hit = w.raycast(new RaycastContext(pos, np, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, c));
            if (hit.getType() == HitResult.Type.MISS) { c.setPosition(np); c.vel = v; }
            else {   // não atravessa blocos: encosta e desliza
                Vec3d n = Vec3d.of(hit.getSide().getVector());
                c.setPosition(hit.getPos().add(n.multiply(0.05)));
                c.vel = v.subtract(n.multiply(v.dotProduct(n)));
            }
            // preso atrás de parede → volta para perto do jogador
            if (c.getPos().squaredDistanceTo(desired) > 4 && pos.squaredDistanceTo(c.getPos()) < 0.0009) c.stuck++; else c.stuck = 0;
            if (c.stuck > 40) {
                c.setPosition(p.getEyePos().add(rnd.nextGaussian() * 0.5, 0.3, rnd.nextGaussian() * 0.5));
                c.vel = Vec3d.ZERO; c.stuck = 0;
            }
        }
    }
}
