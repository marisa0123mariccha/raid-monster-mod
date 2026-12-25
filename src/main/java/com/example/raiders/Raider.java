package com.example.raiders;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.item.component.SwingAnimationType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.skeleton.Skeleton;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** 1体分の頭脳と持ち物 */
public class Raider {
    private static final String TAG = "raiders_member";

    // 持ち物の番号 (ITEMS と順番をそろえる)
    private static final int LOG = 0, PLANKS = 1, STICK = 2, COBBLE = 3, DIRT = 4, TABLE = 5, FURNACE = 6,
        RAW_IRON = 7, COAL = 8, IRON = 9, DIAMOND = 10, LAPIS = 11, OBSIDIAN = 12, CANE = 13, PAPER = 14,
        LEATHER = 15, BOOK = 16, ENCHANTER = 17, BUCKET = 18, STRING = 19, ARROW = 20;
    private static final Item[] ITEMS = {
        Items.OAK_LOG, Items.OAK_PLANKS, Items.STICK, Items.COBBLESTONE, Items.DIRT, Items.CRAFTING_TABLE,
        Items.FURNACE, Items.RAW_IRON, Items.COAL, Items.IRON_INGOT, Items.DIAMOND, Items.LAPIS_LAZULI,
        Items.OBSIDIAN, Items.SUGAR_CANE, Items.PAPER, Items.LEATHER, Items.BOOK, Items.ENCHANTING_TABLE,
        Items.WATER_BUCKET, Items.STRING, Items.ARROW};

    // 道具の段階 0:なし 1:木 2:石 3:鉄 4:ダイヤ
    private static final Item[] PICKS = {null, Items.WOODEN_PICKAXE, Items.STONE_PICKAXE, Items.IRON_PICKAXE, Items.DIAMOND_PICKAXE};
    private static final Item[] AXES = {null, Items.WOODEN_AXE, Items.STONE_AXE, Items.IRON_AXE, Items.DIAMOND_AXE};
    private static final Item[] SWORDS = {null, Items.WOODEN_SWORD, Items.STONE_SWORD, Items.IRON_SWORD, Items.DIAMOND_SWORD};
    // 防具 [部位][段階: 0なし 1鉄 2ダイヤ]
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.HEAD, EquipmentSlot.FEET};
    private static final Item[][] ARMOR = {
        {null, Items.IRON_CHESTPLATE, Items.DIAMOND_CHESTPLATE},
        {null, Items.IRON_LEGGINGS, Items.DIAMOND_LEGGINGS},
        {null, Items.IRON_HELMET, Items.DIAMOND_HELMET},
        {null, Items.IRON_BOOTS, Items.DIAMOND_BOOTS}};
    private static final int[] ARMOR_COST = {8, 7, 5, 4};

    private final Team team;
    private final int id;
    private final boolean zombie;

    private Mob mob;
    private UUID uuid;
    private BlockPos savedPos;
    private int respawnIn;

    // 保存される状態 (死ぬと全部落として0になる)
    private final int[] inv = new int[ITEMS.length];
    private int pick, axe, sword, bow;
    private final int[] armor = new int[4];
    private int sharpness, power, efficiency, protection; // エンチャントのレベル
    private int xp, age;

    // 一時的な状態
    private BlockPos breaking, resource, skipped, pillar, placedBlock;
    private float progress;
    private int breakTicks, resourceTicks, craftTicks, cooldown, stuckTicks, turn;
    private Vec3 lastPos = Vec3.ZERO;

    Raider(Team team, int id, boolean zombie) {
        this.team = team;
        this.id = id;
        this.zombie = zombie;
    }

    boolean isAlive() { return mob != null && mob.isAlive(); }

    BlockPos position(BlockPos base) {
        if (mob != null) return mob.blockPosition();
        return savedPos != null ? savedPos : base;
    }

    // ---------- 保存 ----------

    String save() {
        StringBuilder s = new StringBuilder();
        for (int n : inv) s.append(n).append(',');
        for (int n : new int[] {pick, axe, sword, bow, armor[0], armor[1], armor[2], armor[3],
                sharpness, power, efficiency, protection, xp, age, respawnIn}) s.append(n).append(',');
        s.append(isAlive() ? mob.blockPosition().asLong() : savedPos != null ? savedPos.asLong() : 0L);
        return s.toString();
    }

    void load(String text) {
        if (text == null) return;
        String[] s = text.split(",");
        int i = 0;
        for (; i < inv.length; i++) inv[i] = Integer.parseInt(s[i]);
        pick = Integer.parseInt(s[i++]);
        axe = Integer.parseInt(s[i++]);
        sword = Integer.parseInt(s[i++]);
        bow = Integer.parseInt(s[i++]);
        for (int a = 0; a < 4; a++) armor[a] = Integer.parseInt(s[i++]);
        sharpness = Integer.parseInt(s[i++]);
        power = Integer.parseInt(s[i++]);
        efficiency = Integer.parseInt(s[i++]);
        protection = Integer.parseInt(s[i++]);
        xp = Integer.parseInt(s[i++]);
        age = Integer.parseInt(s[i++]);
        respawnIn = Integer.parseInt(s[i++]);
        long pos = Long.parseLong(s[i]);
        savedPos = pos == 0 ? null : BlockPos.of(pos);
    }

    // ---------- 出現と死亡 ----------

    void discard(ServerLevel level) {
        clearPlaced(level);
        if (mob != null) {
            stopBreaking(level);
            mob.discard();
        }
        mob = null;
    }

    private void spawn(ServerLevel level, BlockPos base) {
        BlockPos at = savedPos;
        if (at == null) {
            int x = base.getX() + id % 5 - 2;
            int z = base.getZ() + id / 5 - 1;
            level.getChunk(x >> 4, z >> 4);
            at = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
        }
        level.getChunk(at.getX() >> 4, at.getZ() >> 4);
        Mob m = zombie ? new Zombie(level) : new Skeleton(EntityTypes.SKELETON, level);
        m.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        m.addTag(TAG);
        m.setPersistenceRequired();
        m.setCanPickUpLoot(false);
        m.setCustomName(Component.literal((zombie ? "襲撃ゾンビ " : "襲撃スケルトン ") + (id + 1)));
        if (!level.addFreshEntity(m)) return;
        mob = m;
        uuid = m.getUUID();
        savedPos = null;
        stuckTicks = craftTicks = 0;
        breaking = resource = skipped = pillar = placedBlock = null;
        equip(level);
    }

    private void die(ServerLevel level) {
        stopBreaking(level);
        clearPlaced(level);
        BlockPos at = mob.blockPosition();
        for (int i = 0; i < ITEMS.length; i++) {
            for (int left = inv[i]; left > 0; ) {
                int n = Math.min(left, new ItemStack(ITEMS[i]).getMaxStackSize());
                Block.popResource(level, at, new ItemStack(ITEMS[i], n));
                left -= n;
            }
            inv[i] = 0;
        }
        for (ItemStack stack : new ItemStack[] {tool(level, PICKS, pick), tool(level, AXES, axe),
                tool(level, SWORDS, sword), bowStack(level)})
            if (!stack.isEmpty()) Block.popResource(level, at, stack);
        for (int a = 0; a < 4; a++) {
            ItemStack stack = armorStack(level, a);
            if (!stack.isEmpty()) Block.popResource(level, at, stack);
            armor[a] = 0;
        }
        pick = axe = sword = bow = sharpness = power = efficiency = protection = xp = age = 0;
        for (EquipmentSlot slot : EquipmentSlot.values()) mob.setItemSlot(slot, ItemStack.EMPTY);
        mob = null;
        savedPos = null;
        respawnIn = Team.RESPAWN_TICKS;
    }

    // ---------- 毎tickの行動 ----------

    void tick(ServerLevel level, ServerPlayer player, BlockPos base) {
        if (mob != null && mob.isRemoved()) {
            var reason = mob.getRemovalReason();
            if (reason != null && !reason.shouldDestroy()) {
                Entity e = level.getEntity(uuid);
                if (e instanceof Mob found) mob = found;
                return;
            }
        }
        if (mob == null) {
            if (respawnIn > 0) respawnIn--;
            else spawn(level, base);
            return;
        }
        if (!mob.isAlive()) {
            die(level);
            return;
        }

        age++;
        if (cooldown > 0) cooldown--;
        mob.removeAllGoals(goal -> true); // 普通のAIは使わない
        if (!mob.isInLava()) mob.clearFire(); // 日光で燃えない
        if (mob.isInWater()) mob.getJumpControl().jump();
        if (age % 10 == 0) pickUp(level);

        BlockPos feet = mob.blockPosition();
        for (BlockPos p : new BlockPos[] {feet, feet.above()}) {
            if (level.getBlockState(p).is(Blocks.COBWEB)) {
                mine(level, p);
                return;
            }
        }

        LivingEntity enemy = mob.getLastHurtByMob();
        if (enemy == null || !enemy.isAlive() || enemy instanceof Zombie || enemy instanceof Skeleton
                || mob.distanceToSqr(enemy) > 144)
            enemy = player;
        double range = team.retreating ? 16 : 256;
        if (enemy != null && mob.distanceToSqr(enemy) < range && mob.hasLineOfSight(enemy)) {
            clearPlaced(level);
            craftTicks = 0;
            stopBreaking(level);
            fight(level, enemy);
            return;
        }
        if (team.retreating && feet.distSqr(base) > 24 * 24) {
            stopBreaking(level);
            clearPlaced(level);
            craftTicks = 0;
            travel(level, base);
            return;
        }
        if (breaking != null) {
            mine(level, breaking);
            return;
        }
        if (craftTicks > 0) {
            mob.getNavigation().stop();
            if (--craftTicks == 0) finishCraft(level);
            return;
        }
        if (age % 40 == id && startCraft(level)) return;

        // 3体に1体は「精鋭」で、装備がそろうまで(最大20分)準備する。他は先に攻める
        boolean elite = id % 3 == 0;
        boolean armed = zombie ? sword >= 2 : bow > 0 && inv[ARROW] > 0;
        boolean ready = elite
            ? armed && (protection > 0 && armor[0] == 2 || age > 20 * 60 * 20)
            : armed && age > 20 * 60 * 3 || age > 20 * 60 * 6;

        if ((!ready || team.retreating) && gather(level)) return;
        if (team.retreating) travel(level, base);
        else if (player != null) travel(level, player.blockPosition());
    }

    private boolean gather(ServerLevel level) {
        if (resource != null) {
            BlockState state = level.getBlockState(resource);
            if (state.isAir()) resource = null;
            else if (++resourceTicks > 600) { skipped = resource; resource = null; } // 届かないので諦める
        }
        if (resource == null && age % 40 == 20) {
            resource = findResource(level);
            resourceTicks = 0;
        }
        if (resource != null) {
            if (mob.position().distanceTo(Vec3.atCenterOf(resource)) < 4.0) {
                BlockState state = level.getBlockState(resource);
                if (state.is(Blocks.LAVA)) { // 水をかけて黒曜石にする
                    level.setBlockAndUpdate(resource, Blocks.OBSIDIAN.defaultBlockState());
                    mob.swing(InteractionHand.MAIN_HAND, new SwingAnimation(SwingAnimationType.WHACK, 6));
                } else mine(level, resource);
            } else travel(level, resource);
            return true;
        }
        if (needsLeather() && huntCow(level)) return true;
        if (pick >= 3 && (needsDiamond() || pick == 4 && inv[LAPIS] < 3)) {
            digDown(level);
            return true;
        }
        if (needsLeather() || needsCane()) { // 牛やサトウキビを探して歩き回る
            double a = (id + age / 1200) * 1.3;
            BlockPos p = mob.blockPosition();
            int x = p.getX() + (int) (Math.cos(a) * 24);
            int z = p.getZ() + (int) (Math.sin(a) * 24);
            travel(level, new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z));
            return true;
        }
        return false;
    }

    private boolean needsDiamond() {
        return pick < 4 || (zombie && sword < 4) || armor[0] < 2 || armor[1] < 2 || armor[2] < 2 || armor[3] < 2
            || (inv[ENCHANTER] == 0 && inv[DIAMOND] < 2);
    }

    private boolean needsLeather() {
        return pick == 4 && inv[ENCHANTER] == 0 && inv[BOOK] == 0 && inv[LEATHER] == 0;
    }

    private boolean needsCane() {
        return pick == 4 && inv[ENCHANTER] == 0 && inv[BOOK] == 0 && inv[PAPER] < 3 && inv[CANE] < 3;
    }

    private boolean huntCow(ServerLevel level) {
        var cows = level.getEntitiesOfClass(LivingEntity.class, mob.getBoundingBox().inflate(24),
            e -> e.getType() == EntityTypes.COW && e.isAlive());
        if (cows.isEmpty()) return false;
        LivingEntity cow = cows.get(0);
        if (mob.distanceTo(cow) < 2.3) {
            if (cooldown == 0) {
                mob.swing(InteractionHand.MAIN_HAND, new SwingAnimation(SwingAnimationType.WHACK, 6));
                mob.doHurtTarget(level, cow);
                cooldown = 20;
                if (!cow.isAlive()) xp += 2;
            }
        } else travel(level, cow.blockPosition());
        return true;
    }

    /** 階段状に掘り下げ、深い所では横に掘り進む */
    private void digDown(ServerLevel level) {
        BlockPos feet = mob.blockPosition();
        Direction dir = Direction.from2DDataValue((id + turn) % 4);
        BlockPos front = feet.relative(dir);
        boolean deep = feet.getY() <= -52;
        BlockPos[] way = deep ? new BlockPos[] {front.above(), front}
                              : new BlockPos[] {front.above(), front, front.below()};
        BlockPos under = deep ? front.below() : front.below(2);
        if (lavaNear(level, under) || lavaNear(level, front) || lavaNear(level, front.above())) {
            turn++;
            return;
        }
        for (BlockPos p : way) {
            if (solid(level, p)) {
                if (level.getBlockState(p).getDestroySpeed(level, p) < 0) turn++;
                else mine(level, p);
                return;
            }
        }
        if (!solid(level, under)) { turn++; return; } // 空洞には落ちない
        move(deep ? front : front.below());
    }

    private static boolean lavaNear(ServerLevel level, BlockPos p) {
        if (level.getBlockState(p).is(Blocks.LAVA)) return true;
        for (Direction d : Direction.values())
            if (level.getBlockState(p.relative(d)).is(Blocks.LAVA)) return true;
        return false;
    }

    private void pickUp(ServerLevel level) {
        for (ItemEntity drop : level.getEntitiesOfClass(ItemEntity.class, mob.getBoundingBox().inflate(1.5), e -> e.isAlive())) {
            ItemStack stack = drop.getItem();
            for (int i = 0; i < ITEMS.length; i++) {
                if (stack.is(ITEMS[i])) {
                    inv[i] += stack.getCount();
                    drop.discard();
                    break;
                }
            }
        }
    }

    // ---------- 戦闘 ----------

    private void fight(ServerLevel level, LivingEntity enemy) {
        mob.setTarget(enemy);
        mob.getLookControl().setLookAt(enemy, 30, 30);
        double dist = mob.distanceTo(enemy);
        boolean shooting = !zombie && bow > 0 && inv[ARROW] > 0 && dist > 3;
        mob.setItemSlot(EquipmentSlot.MAINHAND, shooting ? bowStack(level) : tool(level, SWORDS, sword));
        if (shooting) {
            mob.getNavigation().stop();
            if (cooldown == 0) {
                ((Skeleton) mob).performRangedAttack(enemy, 1.0F);
                inv[ARROW]--;
                cooldown = 40;
            }
        } else if (dist < 2.3) {
            if (cooldown == 0) {
                mob.swing(InteractionHand.MAIN_HAND, new SwingAnimation(SwingAnimationType.WHACK, 6));
                mob.doHurtTarget(level, enemy);
                cooldown = 20;
            }
        } else {
            travel(level, enemy.blockPosition());
        }
    }

    // ---------- 移動 ----------

    private void travel(ServerLevel level, BlockPos goal) {
        if (age % 20 == 0) {
            if (mob.position().distanceTo(lastPos) < 1.0) stuckTicks = 80;
            lastPos = mob.position();
        }
        if (stuckTicks > 0 || pillar != null) {
            stuckTicks--;
            forceStep(level, goal);
            return;
        }
        if (age % 10 != 0) return;
        double dx = goal.getX() - mob.getX();
        double dz = goal.getZ() - mob.getZ();
        double flat = Math.sqrt(dx * dx + dz * dz);
        BlockPos way = goal;
        if (flat > 14) {
            int x = (int) Math.floor(mob.getX() + dx / flat * 14);
            int z = (int) Math.floor(mob.getZ() + dz / flat * 14);
            way = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
        }
        if (!mob.getNavigation().moveTo(way.getX() + 0.5, way.getY(), way.getZ() + 0.5, 1.15)) stuckTicks = 40;
    }

    /** 道がないとき: 掘る・積む・橋をかける・跳ぶ */
    private void forceStep(ServerLevel level, BlockPos goal) {
        mob.getNavigation().stop();
        BlockPos feet = mob.blockPosition();

        if (pillar != null) {
            if (mob.getY() >= pillar.getY() + 1.0) {
                place(level, pillar);
                pillar = null;
            } else if (mob.onGround()) pillar = null;
            return;
        }

        int dx = goal.getX() - feet.getX();
        int dz = goal.getZ() - feet.getZ();
        int dy = goal.getY() - feet.getY();
        boolean under = Math.abs(dx) <= 2 && Math.abs(dz) <= 2;

        if (under && dy > 1) {
            if (solid(level, feet.above(2))) mine(level, feet.above(2));
            else if (mob.onGround() && hasBlocks()) {
                pillar = feet;
                mob.getJumpControl().jump();
            } else if (!hasBlocks()) mine(level, feet.below());
            return;
        }
        if (under && dy < -1) {
            if (!lavaNear(level, feet.below(2))) mine(level, feet.below());
            return;
        }

        Direction dir = Math.abs(dx) > Math.abs(dz)
            ? (dx > 0 ? Direction.EAST : Direction.WEST)
            : (dz > 0 ? Direction.SOUTH : Direction.NORTH);
        BlockPos front = feet.relative(dir);

        if (level.getBlockState(front).is(Blocks.COBWEB)) { mine(level, front); return; }
        if (level.getBlockState(front.above()).is(Blocks.COBWEB)) { mine(level, front.above()); return; }

        if (dy > 3) { // 地下からは階段状に掘り上がる
            for (BlockPos p : new BlockPos[] {feet.above(2), front.above(2), front.above()})
                if (solid(level, p)) { mine(level, p); return; }
            if (!solid(level, front)) place(level, front);
            mob.getJumpControl().jump();
            move(front.above());
            return;
        }

        if (solid(level, front)) {
            if (!solid(level, front.above()) && !solid(level, front.above(2)) && !solid(level, feet.above(2))) {
                mob.getJumpControl().jump();
                move(front.above());
            } else if (solid(level, feet.above(2))) mine(level, feet.above(2));
            else if (solid(level, front.above(2))) mine(level, front.above(2));
            else if (solid(level, front.above())) mine(level, front.above());
            else mine(level, front);
            return;
        }
        if (solid(level, front.above())) { mine(level, front.above()); return; }

        boolean gap = !solid(level, front.below()) && !solid(level, front.below(2)) && !solid(level, front.below(3));
        boolean lava = level.getBlockState(front.below()).is(Blocks.LAVA);
        if (gap || lava) {
            for (int d = 2; d <= 4 && mob.onGround(); d++) {
                BlockPos land = feet.relative(dir, d);
                if (solid(level, land.below()) && !solid(level, land) && !solid(level, land.above())) {
                    double speed = d / 7.0;
                    mob.getJumpControl().jump();
                    mob.setDeltaMovement(dir.getStepX() * speed, 0.45, dir.getStepZ() * speed);
                    stuckTicks = 0;
                    return;
                }
            }
            if (hasBlocks()) place(level, front.below());
            else resource = findResource(level);
        }
        move(front);
    }

    private void move(BlockPos p) {
        mob.getMoveControl().setWantedPosition(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 1.1);
    }

    // ---------- ブロック操作 ----------

    private static boolean solid(ServerLevel level, BlockPos p) {
        return !level.getBlockState(p).getCollisionShape(level, p).isEmpty();
    }

    private static String name(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
    }

    private void stopBreaking(ServerLevel level) {
        if (breaking != null) level.destroyBlockProgress(mob.getId(), breaking, -1);
        breaking = null;
        progress = 0;
        breakTicks = 0;
    }

    /** 壊れるまでの時間はプレイヤーと同じ計算 */
    private void mine(ServerLevel level, BlockPos p) {
        BlockState state = level.getBlockState(p);
        float hardness = state.getDestroySpeed(level, p);
        if (state.isAir() || hardness < 0 || state.hasBlockEntity()) {
            stopBreaking(level);
            resource = null;
            return;
        }
        if (!p.equals(breaking)) {
            stopBreaking(level);
            breaking = p.immutable();
        }

        // 持っている道具から一番速いものを選ぶ
        ItemStack best = ItemStack.EMPTY;
        float speed = 1;
        for (ItemStack stack : new ItemStack[] {tool(level, PICKS, pick), tool(level, AXES, axe), tool(level, SWORDS, sword)}) {
            if (!stack.isEmpty() && stack.getDestroySpeed(state) > speed) {
                speed = stack.getDestroySpeed(state);
                best = stack;
            }
        }
        boolean correct = !state.requiresCorrectToolForDrops() || best.isCorrectToolForDrops(state);
        if (hardness >= 20 && !correct) { // 黒曜石などは適正な道具がないと掘らない
            stopBreaking(level);
            resource = null;
            return;
        }
        if (speed > 1 && efficiency > 0) speed += efficiency * efficiency + 1;
        if (mob.isInWater()) speed /= 5;
        if (!mob.onGround()) speed /= 5;

        mob.getNavigation().stop();
        mob.setItemSlot(EquipmentSlot.MAINHAND, best);
        mob.getLookControl().setLookAt(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5);
        if (breakTicks++ % 5 == 0) mob.swing(InteractionHand.MAIN_HAND, new SwingAnimation(SwingAnimationType.WHACK, 6));
        progress += hardness == 0 ? 1 : speed / hardness / (correct ? 30 : 100);
        level.destroyBlockProgress(mob.getId(), p, Math.min(9, (int) (progress * 10)));
        if (progress < 1) return;

        if (correct) collect(state);
        level.destroyBlock(p, false, mob);
        stopBreaking(level);
        if (p.equals(resource)) resource = null;
    }

    private void collect(BlockState state) {
        String n = name(state);
        if (state.is(Blocks.COBWEB)) inv[STRING]++;
        else if (n.endsWith("_log") || n.endsWith("_stem")) inv[LOG]++;
        else if (n.endsWith("_planks")) inv[PLANKS]++;
        else if (n.equals("crafting_table")) inv[TABLE]++;
        else if (n.endsWith("iron_ore")) { inv[RAW_IRON]++; xp++; }
        else if (n.endsWith("coal_ore")) { inv[COAL]++; xp++; }
        else if (n.endsWith("diamond_ore")) { inv[DIAMOND]++; xp += 5; }
        else if (n.endsWith("lapis_ore")) { inv[LAPIS] += 6; xp += 3; }
        else if (n.endsWith("redstone_ore") || n.endsWith("gold_ore")) xp += 3;
        else if (n.equals("obsidian")) inv[OBSIDIAN]++;
        else if (n.equals("sugar_cane")) inv[CANE]++;
        else if (isStone(n)) inv[COBBLE]++;
        else if (n.endsWith("dirt") || n.endsWith("grass_block")) inv[DIRT]++;
    }

    private static boolean isStone(String n) {
        return n.equals("stone") || n.equals("cobblestone") || n.equals("deepslate") || n.equals("cobbled_deepslate")
            || n.equals("andesite") || n.equals("diorite") || n.equals("granite") || n.equals("tuff");
    }

    private boolean hasBlocks() {
        return inv[COBBLE] + inv[DIRT] + inv[PLANKS] > 0;
    }

    private void place(ServerLevel level, BlockPos p) {
        if (!level.getBlockState(p).canBeReplaced()) return;
        Block block;
        if (inv[DIRT] > 0) { inv[DIRT]--; block = Blocks.DIRT; }
        else if (inv[COBBLE] > 0) { inv[COBBLE]--; block = Blocks.COBBLESTONE; }
        else if (inv[PLANKS] > 0) { inv[PLANKS]--; block = Blocks.OAK_PLANKS; }
        else return;
        level.setBlockAndUpdate(p, block.defaultBlockState());
        mob.swing(InteractionHand.MAIN_HAND, new SwingAnimation(SwingAnimationType.WHACK, 6));
    }

    private BlockPos findResource(ServerLevel level) {
        boolean wood = inv[LOG] < 6;
        boolean stone = pick >= 1 && inv[COBBLE] < 24;
        boolean iron = pick >= 2 && inv[RAW_IRON] + inv[IRON] < 32;
        boolean coal = pick >= 1 && inv[COAL] < 16;
        boolean diamond = pick >= 3 && needsDiamond();
        boolean lapis = pick >= 3 && inv[LAPIS] < 3;
        boolean obsidian = pick == 4 && inv[ENCHANTER] == 0 && inv[OBSIDIAN] < 4;
        boolean cane = needsCane();
        boolean dirt = inv[DIRT] < 16;
        BlockPos center = mob.blockPosition();
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.betweenClosed(center.offset(-12, -6, -12), center.offset(12, 6, 12))) {
            BlockState state = level.getBlockState(p);
            if (state.isAir() || p.equals(skipped)) continue;
            String n = name(state);
            int penalty;
            if (diamond && n.endsWith("diamond_ore")) penalty = -200;
            else if (obsidian && (n.equals("obsidian")
                    || inv[BUCKET] > 0 && n.equals("lava") && state.getFluidState().isSource())) penalty = -100;
            else if (lapis && n.endsWith("lapis_ore")) penalty = -50;
            else if (iron && n.endsWith("iron_ore")) penalty = 0;
            else if (coal && n.endsWith("coal_ore")) penalty = 0;
            else if (wood && (n.endsWith("_log") || n.endsWith("_stem"))) penalty = 0;
            else if (cane && n.equals("sugar_cane")) penalty = 0;
            else if (stone && isStone(n)) penalty = 20;
            else if (dirt && (n.equals("dirt") || n.equals("grass_block"))) penalty = 100;
            else if (n.equals("cobweb")) penalty = 10;
            else continue;
            double score = p.distSqr(center) + penalty;
            if (score < bestScore) { bestScore = score; best = p.immutable(); }
        }
        return best;
    }

    // ---------- クラフトとエンチャント ----------

    private boolean startCraft(ServerLevel level) {
        while (inv[PLANKS] < 8 && inv[LOG] > 0) { inv[LOG]--; inv[PLANKS] += 4; }
        if (inv[STICK] < 6 && inv[PLANKS] >= 2) { inv[PLANKS] -= 2; inv[STICK] += 4; }
        if (inv[TABLE] == 0 && inv[PLANKS] >= 4) { inv[PLANKS] -= 4; inv[TABLE]++; }
        if (!mob.onGround()) return false;

        // エンチャントできるならエンチャント台、そうでなければ作業台を置く
        boolean enchant = inv[ENCHANTER] > 0 && enchant(false);
        if (!enchant && (inv[TABLE] == 0 || !nextRecipe(level, false))) return false;

        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos p = mob.blockPosition().relative(dir);
            if (level.getBlockState(p).canBeReplaced() && solid(level, p.below())) {
                inv[enchant ? ENCHANTER : TABLE]--;
                Block block = enchant ? Blocks.ENCHANTING_TABLE : Blocks.CRAFTING_TABLE;
                level.setBlockAndUpdate(p, block.defaultBlockState());
                placedBlock = p;
                craftTicks = enchant ? 60 : 30;
                return true;
            }
        }
        return false;
    }

    private void finishCraft(ServerLevel level) {
        if (level.getBlockState(placedBlock).is(Blocks.ENCHANTING_TABLE)) enchant(true);
        else if (level.getBlockState(placedBlock).is(Blocks.CRAFTING_TABLE)) nextRecipe(level, true);
        mob.swing(InteractionHand.MAIN_HAND, new SwingAnimation(SwingAnimationType.WHACK, 6));
        clearPlaced(level);
        equip(level);
    }

    private void clearPlaced(ServerLevel level) {
        if (placedBlock == null) return;
        BlockState state = level.getBlockState(placedBlock);
        int slot = state.is(Blocks.CRAFTING_TABLE) ? TABLE : state.is(Blocks.ENCHANTING_TABLE) ? ENCHANTER : -1;
        if (slot >= 0) {
            level.setBlockAndUpdate(placedBlock, Blocks.AIR.defaultBlockState());
            inv[slot]++;
        }
        placedBlock = null;
    }

    /** 経験値10と ラピス3 で1回。apply=false は確認だけ */
    private boolean enchant(boolean apply) {
        if (xp < 10 || inv[LAPIS] < 3) return false;
        boolean weapon = zombie ? sword == 4 && sharpness == 0 : bow > 0 && power == 0;
        boolean body = armor[0] == 2 && protection == 0;
        boolean digger = pick == 4 && efficiency == 0;
        if (!weapon && !body && !digger) return false;
        if (apply) {
            xp -= 10;
            inv[LAPIS] -= 3;
            int lv = 1 + mob.getRandom().nextInt(3);
            if (weapon && zombie) sharpness = lv;
            else if (weapon) power = lv;
            else if (body) protection = lv;
            else efficiency = lv + 1;
        }
        return true;
    }

    private boolean nextRecipe(ServerLevel level, boolean craft) {
        if (pick == 0) return make(craft, PLANKS, 3, STICK, 2, () -> pick = 1);
        if (pick == 1 && has(COBBLE, 3, STICK, 2)) return make(craft, COBBLE, 3, STICK, 2, () -> pick = 2);
        if (zombie && sword < 2 && has(COBBLE, 2, STICK, 1)) return make(craft, COBBLE, 2, STICK, 1, () -> sword = 2);
        if (!zombie && bow == 0 && has(STICK, 3, PLANKS, 3)) return make(craft, STICK, 3, PLANKS, 3, () -> bow = 1);
        if (!zombie && bow > 0 && inv[ARROW] < 16 && has(COBBLE, 1, STICK, 1))
            return make(craft, COBBLE, 1, STICK, 1, () -> inv[ARROW] += 4);
        if (axe < 2 && has(COBBLE, 3, STICK, 2)) return make(craft, COBBLE, 3, STICK, 2, () -> axe = 2);
        if (inv[FURNACE] == 0 && inv[COBBLE] >= 8) return make(craft, COBBLE, 8, COBBLE, 0, () -> inv[FURNACE]++);
        if (inv[FURNACE] > 0 && inv[RAW_IRON] > 0 && (inv[COAL] > 0 || inv[PLANKS] > 0)) {
            int fuel = inv[COAL] > 0 ? COAL : PLANKS;
            return make(craft, RAW_IRON, 1, fuel, 1, () -> inv[IRON]++);
        }
        if (pick == 2 && has(IRON, 3, STICK, 2)) return make(craft, IRON, 3, STICK, 2, () -> pick = 3);

        // ダイヤ装備を優先し、足りなければ鉄
        if (pick == 3 && has(DIAMOND, 3, STICK, 2)) return make(craft, DIAMOND, 3, STICK, 2, () -> pick = 4);
        if (pick == 4 && zombie && sword < 4 && has(DIAMOND, 2, STICK, 1))
            return make(craft, DIAMOND, 2, STICK, 1, () -> { sword = 4; sharpness = 0; });
        if (zombie && sword < 3 && has(IRON, 2, STICK, 1)) return make(craft, IRON, 2, STICK, 1, () -> sword = 3);
        if (inv[BUCKET] == 0 && pick >= 3 && inv[IRON] >= 3) return make(craft, IRON, 3, IRON, 0, () -> inv[BUCKET]++);
        for (int i = 0; i < 4; i++) {
            final int a = i;
            if (pick == 4 && armor[a] < 2 && inv[DIAMOND] >= ARMOR_COST[a])
                return make(craft, DIAMOND, ARMOR_COST[a], DIAMOND, 0, () -> { armor[a] = 2; if (a == 0) protection = 0; });
            if (armor[a] == 0 && inv[IRON] >= ARMOR_COST[a])
                return make(craft, IRON, ARMOR_COST[a], IRON, 0, () -> armor[a] = 1);
        }

        // エンチャント台の準備
        if (inv[PAPER] < 3 && inv[CANE] >= 3) return make(craft, CANE, 3, CANE, 0, () -> inv[PAPER] += 3);
        if (inv[BOOK] == 0 && has(PAPER, 3, LEATHER, 1)) return make(craft, PAPER, 3, LEATHER, 1, () -> inv[BOOK]++);
        if (inv[ENCHANTER] == 0 && inv[OBSIDIAN] >= 4 && has(DIAMOND, 2, BOOK, 1))
            return make(craft, DIAMOND, 2, BOOK, 1, () -> { inv[OBSIDIAN] -= 4; inv[ENCHANTER]++; });
        return false;
    }

    private boolean has(int a, int na, int b, int nb) {
        return inv[a] >= na && inv[b] >= nb;
    }

    private boolean make(boolean craft, int a, int na, int b, int nb, Runnable result) {
        if (!has(a, na, b, nb)) return false;
        if (craft) {
            inv[a] -= na;
            inv[b] -= nb;
            result.run();
        }
        return true;
    }

    // ---------- 装備 ----------

    private static Holder<Enchantment> holder(ServerLevel level, ResourceKey<Enchantment> key) {
        return level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key);
    }

    private ItemStack tool(ServerLevel level, Item[] items, int tier) {
        if (items[tier] == null) return ItemStack.EMPTY;
        ItemStack stack = new ItemStack(items[tier]);
        if (items == PICKS && tier == 4 && efficiency > 0) stack.enchant(holder(level, Enchantments.EFFICIENCY), efficiency);
        if (items == SWORDS && tier == 4 && sharpness > 0) stack.enchant(holder(level, Enchantments.SHARPNESS), sharpness);
        return stack;
    }

    private ItemStack bowStack(ServerLevel level) {
        if (bow == 0) return ItemStack.EMPTY;
        ItemStack stack = new ItemStack(Items.BOW);
        if (power > 0) stack.enchant(holder(level, Enchantments.POWER), power);
        return stack;
    }

    private ItemStack armorStack(ServerLevel level, int a) {
        if (armor[a] == 0) return ItemStack.EMPTY;
        ItemStack stack = new ItemStack(ARMOR[a][armor[a]]);
        if (a == 0 && protection > 0) stack.enchant(holder(level, Enchantments.PROTECTION), protection);
        return stack;
    }

    private void equip(ServerLevel level) {
        mob.setItemSlot(EquipmentSlot.MAINHAND, !zombie && bow > 0 ? bowStack(level) : tool(level, SWORDS, sword));
        for (int a = 0; a < 4; a++) mob.setItemSlot(SLOTS[a], armorStack(level, a));
        for (EquipmentSlot slot : EquipmentSlot.values()) mob.setDropChance(slot, 0); // 落とす処理は自前
    }
}
