package com.example.raiders;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.skeleton.Skeleton;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SwingAnimationType;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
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
    private static final Item[] SHOVELS = {null, Items.WOODEN_SHOVEL, Items.STONE_SHOVEL, Items.IRON_SHOVEL, Items.DIAMOND_SHOVEL};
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
    private int sharpness, power, efficiency; // エンチャントのレベル
    private final int[] prot = new int[4]; // 防具ごとのダメージ軽減
    private Entity boat;
    private BlockPos boatGoal, door, shelter;
    private int doorTicks, noDoorUntil;
    private BlockPos stepTarget; // ジャンプで乗ろうとしている場所
    private double prevX, prevZ, moveX, moveZ; // 直近の移動(ダッシュ攻撃の判定)
    private int movedAt = -100;
    private double aimX, aimZ, aimVX, aimVZ; // 相手の位置と速度
    private int aimedAt = -100;
    private int dim; // 0:地上 1:ネザー 2:エンド
    private int followTicks, anchorAge, lastTravel;
    private float carryHealth;
    private BlockPos anchor, detour; // detour は回り道の行き先
    private int detourUntil, lostTicks, exploreStep, noRouteUntil, hurtAt;
    private float lastHealth;
    private final ArrayDeque<BlockPos> waterPath = new ArrayDeque<>(); // 水中でたどるマス
    private BlockPos waterGoal;
    private int waterPlannedAt, waterMovedAt;
    private Vec3 waterLast = Vec3.ZERO;
    private Direction escapeDir; // 埋められたときに掘り進む向き
    private Vec3 hopDir; // ダッシュジャンプ中の向き
    private int wallTicks; // 水中で岸にぶつかり続けている時間
    private boolean routed, fleeTower; // 歩ける道がある / 逃げながら積んでいる
    private BlockPos routeFrom;
    private static long lastDashHit; // 部隊全体で最後にダッシュ攻撃した時刻
    private int xp, age;

    // 一時的な状態
    private BlockPos breaking, resource, pillar, placedBlock;
    private final Set<BlockPos> skipped = new HashSet<>();
    private boolean deployed; // 装備が揃って出撃中
    private boolean fleeing; // 体力が少なくて逃げている
    private BlockPos landingWater; // 着地用に置いた水
    private Integer towerY; // ゴーレム用の足場を積み始めた高さ
    private int beef, steak, eatTicks; // 生肉、焼いた肉、食べ終わるまで
    private int nextCraft;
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

    int dim() { return dim; }

    boolean isDeployed() { return deployed; }

    boolean tooFar(BlockPos p) {
        if (mob == null || dim != 0) return false;
        double dx = mob.getX() - p.getX(), dz = mob.getZ() - p.getZ();
        return dx * dx + dz * dz >= 1000 * 1000;
    }

    /** 体力と持ち物はそのまま、拠点に出し直す */
    void relocate(ServerLevel level) {
        carryHealth = mob.getHealth();
        discard(level);
        savedPos = null;
        respawnIn = 0;
    }

    boolean aboutToRespawn() { return mob == null && savedPos == null && respawnIn <= 1; }

    /** 別の次元へ行った相手を追う。gate まで歩いて arrival に出る */
    void follow(ServerLevel level, BlockPos gate, BlockPos arrival, int newDim) {
        if (mob == null || !mob.isAlive() || mob.isRemoved()) return;
        followTicks++;
        boolean arrived = false;
        if (gate != null) {
            double dx = gate.getX() + 0.5 - mob.getX(), dz = gate.getZ() + 0.5 - mob.getZ();
            arrived = dx * dx + dz * dz < 16;
            if (!arrived) travel(level, gate);
        }
        if (!arrived && followTicks < (gate == null ? 200 : 1200)) return;
        carryHealth = mob.getHealth();
        discard(level);
        dim = newDim;
        savedPos = arrival;
        respawnIn = 0;
        followTicks = 0;
    }

    void stopFollowing() { followTicks = 0; }

    // ---------- 保存 ----------

    String save() {
        StringBuilder s = new StringBuilder();
        for (int n : inv) s.append(n).append(',');
        for (int n : new int[] {pick, axe, sword, bow, armor[0], armor[1], armor[2], armor[3],
                sharpness, power, efficiency, prot[0], xp, age, respawnIn}) s.append(n).append(',');
        s.append(isAlive() ? mob.blockPosition().asLong() : savedPos != null ? savedPos.asLong() : 0L);
        s.append(',').append(deployed ? 1 : 0).append(',').append(beef).append(',').append(steak);
        for (int a = 1; a < 4; a++) s.append(',').append(prot[a]);
        s.append(',').append(dim);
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
        prot[0] = Integer.parseInt(s[i++]);
        xp = Integer.parseInt(s[i++]);
        age = Integer.parseInt(s[i++]);
        respawnIn = Integer.parseInt(s[i++]);
        long pos = Long.parseLong(s[i]);
        savedPos = pos == 0 ? null : BlockPos.of(pos);
        deployed = i + 1 < s.length && s[i + 1].equals("1"); // 旧版の保存データには無い
        if (i + 3 < s.length) {
            beef = Integer.parseInt(s[i + 2]);
            steak = Integer.parseInt(s[i + 3]);
        }
        if (i + 6 < s.length) for (int a = 1; a < 4; a++) prot[a] = Integer.parseInt(s[i + 3 + a]);
        if (i + 7 < s.length) dim = Integer.parseInt(s[i + 7]);
    }

    // ---------- 出現と死亡 ----------

    void discard(ServerLevel level) {
        leaveBoat();
        removeWater(level);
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
        Mob m = zombie
            ? new Zombie(level) {
                @Override public int getMaxFallDistance() { return 3; }
                @Override protected boolean convertsInWater() { return false; } // 溺死ゾンビにならない
            }
            : new Skeleton(EntityTypes.SKELETON, level) { @Override public int getMaxFallDistance() { return 3; } };
        m.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        m.addTag(TAG);
        m.setPersistenceRequired();
        m.getAttribute(Attributes.FALL_DAMAGE_MULTIPLIER).setBaseValue(0.5); // 落下ダメージ半分
        m.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0.34); // プレイヤーの歩きとダッシュの間
        m.getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(48); // 遠くまで経路を考える
        m.getNavigation().setCanFloat(true);
        if (miner()) { // ダイヤ一式相当の硬さと耐性I
            m.getAttribute(Attributes.ARMOR).setBaseValue(11);
            m.getAttribute(Attributes.ARMOR_TOUGHNESS).setBaseValue(8);
            m.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, -1, 0));
        }
        m.setCanPickUpLoot(false);
        m.setCustomName(Component.literal(miner() ? "採掘ゾンビ" : (zombie ? "襲撃ゾンビ " : "襲撃スケルトン ") + (id + 1)));
        if (!level.addFreshEntity(m)) return;
        mob = m;
        uuid = m.getUUID();
        lastHealth = 0;
        waterPath.clear();
        waterGoal = null;
        escapeDir = null;
        hurtAt = age;
        if (carryHealth > 0) m.setHealth(carryHealth);
        carryHealth = 0;
        anchor = null;
        detourUntil = 0;
        savedPos = null;
        stuckTicks = craftTicks = eatTicks = noDoorUntil = 0;
        door = shelter = boatGoal = stepTarget = null;
        boat = null;
        fleeing = false;
        landingWater = null;
        towerY = null;
        breaking = resource = pillar = placedBlock = null;
        skipped.clear();
        nextCraft = 0;
        equip(level);
    }

    private void die(ServerLevel level) {
        leaveBoat();
        removeWater(level);
        stopBreaking(level);
        clearPlaced(level);
        BlockPos at = mob.blockPosition();
        if (beef > 0) Block.popResource(level, at, new ItemStack(Items.BEEF, Math.min(beef, 64)));
        if (steak > 0) Block.popResource(level, at, new ItemStack(Items.COOKED_BEEF, Math.min(steak, 64)));
        beef = steak = 0;
        for (int i = 0; i < ITEMS.length; i++) {
            for (int left = inv[i]; left > 0; ) {
                int n = Math.min(left, new ItemStack(ITEMS[i]).getMaxStackSize());
                Block.popResource(level, at, new ItemStack(ITEMS[i], n));
                left -= n;
            }
            inv[i] = 0;
        }
        for (ItemStack stack : new ItemStack[] {tool(level, PICKS, pick), tool(level, AXES, axe),
                tool(level, SHOVELS, pick), tool(level, SWORDS, sword), bowStack(level)})
            if (!stack.isEmpty()) Block.popResource(level, at, stack);
        for (int a = 0; a < 4; a++) {
            ItemStack stack = armorStack(level, a);
            if (!miner() && !stack.isEmpty()) Block.popResource(level, at, stack);
            armor[a] = 0;
        }
        pick = axe = sword = bow = sharpness = power = efficiency = xp = age = 0;
        java.util.Arrays.fill(prot, 0);
        deployed = false;
        for (EquipmentSlot slot : EquipmentSlot.values()) mob.setItemSlot(slot, ItemStack.EMPTY);
        mob = null;
        savedPos = null;
        respawnIn = Team.RESPAWN_TICKS;
        dim = 0; // 復活は地上の拠点
    }

    // ---------- 毎tickの行動 ----------

    void tick(ServerLevel level, ServerPlayer player, BlockPos base) {
        if (mob != null && mob.isRemoved()) {
            var reason = mob.getRemovalReason();
            if (reason != null && !reason.shouldDestroy()) {
                // 読み込み直しや次元移動なら、全ての次元から探し直す
                var server = level.getServer();
                for (ServerLevel other : server.getAllLevels()) {
                    if (other.getEntity(uuid) instanceof Mob found && !found.isRemoved()) {
                        mob = found;
                        dim = other == server.getLevel(net.minecraft.world.level.Level.NETHER) ? 1
                            : other == server.getLevel(net.minecraft.world.level.Level.END) ? 2 : 0;
                        lostTicks = 0;
                        return;
                    }
                }
                if (++lostTicks > 100) { // 5秒見つからなければ、最後の場所に作り直す
                    savedPos = mob.blockPosition();
                    carryHealth = mob.getHealth();
                    mob = null;
                    boat = null;
                    respawnIn = 0;
                    lostTicks = 0;
                }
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
        // 10秒間ダメージがなければ、4秒ごとにハート半分回復
        if (mob.getHealth() < lastHealth) hurtAt = age;
        if (age - hurtAt >= 200 && age % 80 == 0) mob.heal(1);
        lastHealth = mob.getHealth();
        if (cooldown > 0) cooldown--;
        double mx = mob.getX() - prevX, mz = mob.getZ() - prevZ;
        prevX = mob.getX();
        prevZ = mob.getZ();
        double step = mx * mx + mz * mz;
        if (step > 0.08 * 0.08 && step < 1) { // 瞬間移動は数えない
            moveX = mx;
            moveZ = mz;
            movedAt = age;
        }
        if (inv[PLANKS] < 16) inv[PLANKS] = 16; // 板材は常に使える(砂漠でも止まらない)
        if (mob.isInWater() || level.getBlockState(BlockPos.containing(mob.getX(), mob.getY() - 0.6, mob.getZ())).is(Blocks.WATER)
                || level.getBlockState(BlockPos.containing(mob.getX(), mob.getY() - 1.2, mob.getZ())).is(Blocks.WATER))
            mob.resetFallDistance();
        waterLanding(level);
        // 速さは属性の2乗にほぼ比例する。採掘係は1.75倍、逃走中はダッシュジャンプより少し速く
        mob.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(miner() ? 0.45 : fleeing ? 0.415 : 0.34);
        mob.removeAllGoals(goal -> true); // 普通のAIは使わない
        if (!mob.isInLava()) mob.clearFire(); // 日光で燃えない
        if (mob.isInWater()) {
            // 水流の勢いを毎tick打ち消し、顔が沈んだら浮き上がる
            double up = mob.isUnderWater() ? 0.12 : mob.getDeltaMovement().y;
            // 横の勢いは消さない(消すと掘りに行く移動まで止まる)。泳ぐ処理が速度を直接決める
            mob.setDeltaMovement(mob.getDeltaMovement().x, up, mob.getDeltaMovement().z);
        }
        if (age % 10 == 0) pickUp(level);
        if (age % 4 == 0) solidifyLava(level);
        if (boat != null && rideBoat(level, player, base)) return;

        BlockPos feet = mob.blockPosition();
        for (BlockPos p : new BlockPos[] {feet, feet.above()}) {
            String n = name(level.getBlockState(p));
            if (n.endsWith("_fence_gate")) openDoor(level, p);
            else if (level.getBlockState(p).is(Blocks.COBWEB) || n.endsWith("_fence") || n.endsWith("_wall")) { // 重なった柵は壊す
                mine(level, p);
                return;
            }
        }

        LivingEntity enemy = mob.getLastHurtByMob();
        if (enemy == null || !enemy.isAlive() || enemy instanceof Zombie || enemy instanceof Skeleton
                || mob.distanceToSqr(enemy) > 144)
            enemy = player;
        if (!zombie && inv[ARROW] == 0 && dim == 0) deployed = false; // 矢切れは戻って作り直す
        if (!deployed && fullyEquipped()) {
            deployed = true;
            resource = null;
        }
        if (mob.getHealth() <= 8) fleeing = true; // ハート4個以下
        if (mob.getHealth() >= 14) fleeing = false;
        if (!fleeing) {
            shelter = null;
            fleeTower = false;
        }
        if (fleeing && buildShelter(level, enemy)) return;
        if (eatTicks == 0 && (steak > 0 && (fleeing || mob.getHealth() <= mob.getMaxHealth() - 8)
                || fleeing && beef > 0)) {
            eatTicks = 32; // プレイヤーと同じ約1.6秒
            clearPlaced(level);
            craftTicks = 0;
            stopBreaking(level);
        }
        if (eatTicks > 0) {
            eat(level, enemy);
            return;
        }
        if (fleeing) {
            if (shelter != null) { // 囲いの中で回復を待つ
                mob.getNavigation().stop();
                return;
            }
            flee(level, enemy);
            return;
        }
        if (!miner() && fightGolem(level)) return;
        // 準備中と撤退中は5ブロック以内の敵にだけ自衛する
        double range = deployed && !team.retreating ? 16 : 5;
        if (!miner() && enemy != null && mob.distanceToSqr(enemy) <= range * range && mob.hasLineOfSight(enemy)) {
            clearPlaced(level);
            craftTicks = 0;
            stopBreaking(level);
            fight(level, enemy);
            return;
        }
        if (team.retreating && dim == 0 && feet.distSqr(base) > 24 * 24 && deployed) {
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
        if (age >= nextCraft) {
            nextCraft = age + 40;
            if (startCraft(level)) return;
        }

        if (digOut(level, deployed && player != null && !team.retreating ? player.blockPosition() : base)) return;
        if (!deployed) gather(level, base);
        else if (team.retreating && dim == 0) travel(level, base);
        else if (beef + steak < 2 && hunt(level, true, 16)) return;
        else if (player != null) travel(level, player.blockPosition());
    }

    /** 敵から離れ、安全なら食料を探して回復を待つ */
    private void flee(ServerLevel level, LivingEntity enemy) {
        towerY = null;
        stopBreaking(level);
        if (enemy == null || mob.distanceToSqr(enemy) >= 24 * 24) {
            if (craftTicks > 0) {
                mob.getNavigation().stop();
                if (--craftTicks == 0) finishCraft(level);
                return;
            }
        } else {
            craftTicks = 0;
            clearPlaced(level);
        }
        if (enemy != null && mob.distanceToSqr(enemy) < 24 * 24) {
            escape(level, enemy);
            return;
        }
        if (age >= nextCraft) { // 生肉があれば焼く
            nextCraft = age + 40;
            if (startCraft(level)) return;
        }
        if (craftTicks > 0 || beef + steak >= 4 || !hunt(level, true, 32)) mob.getNavigation().stop();
    }

    /** 壊さずに逃げる。逃げ道がなければ、相手との間をブロックで塞ぐ */
    private void escape(ServerLevel level, LivingEntity enemy) {
        mob.getNavigation().stop();
        // 空中では向きを変えず、踏み切った方向へそのまま跳ぶ
        if (hopDir != null && !mob.onGround() && !mob.isInWater()) {
            mob.setDeltaMovement(hopDir.x * 0.36, mob.getDeltaMovement().y, hopDir.z * 0.36);
            return;
        }
        hopDir = null;
        double ax = mob.getX() - enemy.getX(), az = mob.getZ() - enemy.getZ();
        double flat = Math.max(0.01, Math.sqrt(ax * ax + az * az));
        ax /= flat;
        az /= flat;
        BlockPos feet = BlockPos.containing(mob.getX(), mob.getY() + 0.5, mob.getZ());
        BlockPos best = null;
        int bestDx = 0, bestDz = 0;
        double bestScore = -0.2; // 相手の方へは向かわない
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                double score = (dx * ax + dz * az) / Math.sqrt(dx * dx + dz * dz);
                if (score <= bestScore) continue;
                BlockPos end = openPath(level, feet, dx, dz, 3);
                if (end != null) {
                    bestScore = score;
                    best = end;
                    bestDx = dx;
                    bestDz = dz;
                }
            }
        }
        // 積んでいる途中なら置き終える
        if (pillar != null) {
            if (mob.getY() >= pillar.getY() + 1.0) {
                place(level, pillar);
                pillar = null;
            } else if (mob.onGround()) pillar = null;
            return;
        }
        if (fleeTower && mob.getY() >= enemy.getY() + 4) return; // 十分な高さなら待つ
        if (best != null && !fleeTower) {
            if (mob.isInWater()) swim(level, best);
            else {
                // 先が5ブロック以上開けていればダッシュジャンプ、狭ければ走る
                if (mob.onGround() && !solid(level, feet.above(2))
                        && openPath(level, feet, bestDx, bestDz, 5) != null) {
                    hopDir = new Vec3(bestDx, 0, bestDz).normalize();
                    mob.getJumpControl().jump();
                    mob.setDeltaMovement(hopDir.x * 0.36, mob.getDeltaMovement().y, hopDir.z * 0.36);
                } else {
                    move(best);
                    if (mob.onGround() && mob.horizontalCollision) mob.getJumpControl().jump(); // 段差
                }
            }
            return;
        }
        fleeTower = true;
        if (age % 4 != 0) return; // 1個ずつ置く
        int tx = (int) Math.signum(Math.round(-ax)), tz = (int) Math.signum(Math.round(-az));
        for (BlockPos side : new BlockPos[] {feet.offset(tx, 0, 0), feet.offset(0, 0, tz)}) {
            if (side.equals(feet)) continue;
            for (BlockPos p : new BlockPos[] {side, side.above()}) {
                if (level.getBlockState(p).canBeReplaced() && (!occupied(level, p) || playerAt(level, p) != null)) {
                    place(level, p);
                    return;
                }
            }
        }
        // 塞いだら上へ積んで離れる
        if (mob.onGround() && !solid(level, feet.above(2)) && hasBlocks()) {
            pillar = feet;
            mob.getJumpControl().jump();
        }
    }

    /** 掘らずに3ブロック進めるなら行き先を返す(1段の上りはOK、穴は不可) */
    private BlockPos openPath(ServerLevel level, BlockPos from, int dx, int dz, int length) {
        BlockPos p = from;
        for (int i = 0; i < length; i++) {
            // 斜めは角をすり抜けられないので両側も空いている必要がある
            if (dx != 0 && dz != 0 && (blocking(level, p.offset(dx, 0, 0)) || blocking(level, p.offset(0, 0, dz))))
                return null;
            BlockPos next = p.offset(dx, 0, dz);
            if (solid(level, next) && blocking(level, next)) next = next.above();
            if (solid(level, next) && blocking(level, next) || solid(level, next.above())) return null;
            if (!solid(level, next) && !safeBelow(level, next)) return null;
            p = next;
        }
        return p;
    }

    /** 敵が近ければ離れながら食べる。肉1個でハート4個分回復 */
    private void eat(ServerLevel level, LivingEntity enemy) {
        mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(steak > 0 ? Items.COOKED_BEEF : Items.BEEF));
        if (shelter == null && enemy != null && mob.distanceToSqr(enemy) < 144) {
            escape(level, enemy);
        } else mob.getNavigation().stop();
        if (eatTicks % 8 == 0) swingArm();
        if (--eatTicks == 0) {
            if (steak > 0) { steak--; mob.heal(8); }
            else if (beef > 0) { beef--; mob.heal(3); } // 生肉は回復が少ない
            equip(level);
        }
    }

    /** アイアンゴーレムは3ブロック積んで、届かない高さから攻撃する */
    private boolean fightGolem(ServerLevel level) {
        BlockPos feet = mob.blockPosition();
        var golems = level.getEntitiesOfClass(LivingEntity.class, mob.getBoundingBox().inflate(8),
            e -> e.getType() == EntityTypes.IRON_GOLEM && e.isAlive());
        if (golems.isEmpty()) {
            if (towerY == null) return false;
            if (feet.getY() > towerY) { // 足場を崩して降りる(ブロックは回収)
                if (mob.onGround()) mine(level, feet.below());
                return true;
            }
            towerY = null;
            return false;
        }
        LivingEntity golem = golems.get(0);
        if (towerY == null) {
            if (inv[DIRT] + inv[COBBLE] + inv[PLANKS] < 3 || !mob.hasLineOfSight(golem)) return false;
            stopBreaking(level);
            clearPlaced(level);
            craftTicks = 0;
            pillar = null;
            towerY = feet.getY();
        }
        mob.getNavigation().stop();
        mob.setDeltaMovement(0, mob.getDeltaMovement().y, 0);
        if (pillar != null) {
            if (mob.getY() >= pillar.getY() + 1.0) {
                place(level, pillar);
                pillar = null;
            } else if (mob.onGround()) pillar = null;
            return true;
        }
        if (feet.getY() < towerTop(level, golem)) {
            if (!hasBlocks()) {
                towerY = null;
                return false;
            }
            if (solid(level, feet.above(2))) mine(level, feet.above(2));
            else if (mob.onGround()) {
                pillar = feet;
                mob.getJumpControl().jump();
            }
            return true;
        }
        mob.getLookControl().setLookAt(golem, 30, 30);
        watch(golem);
        if (!zombie && bow > 0 && inv[ARROW] > 0) {
            mob.setItemSlot(EquipmentSlot.MAINHAND, bowStack(level));
            if (cooldown == 0) {
                shoot(level, golem);
                inv[ARROW]--;
                cooldown = 20; // 弓を引き切る時間
            }
        } else {
            mob.setItemSlot(EquipmentSlot.MAINHAND, tool(level, SWORDS, sword));
            if (cooldown == 0 && reaches(golem)) attack(level, golem);
        }
        return true;
    }

    /** ゴーレムの位置と周りの段差より3ブロック高くする(最大6段) */
    private int towerTop(ServerLevel level, LivingEntity golem) {
        BlockPos feet = mob.blockPosition();
        int ground = Math.max(towerY, golem.blockPosition().getY());
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                if (dx == 0 && dz == 0) continue;
                for (int y = towerY + 3; y > ground; y--) {
                    BlockPos q = new BlockPos(feet.getX() + dx, y - 1, feet.getZ() + dz);
                    if (solid(level, q) && !solid(level, q.above())) {
                        ground = y;
                        break;
                    }
                }
            }
        }
        return Math.min(ground + 3, towerY + 6);
    }

    boolean miner() { return id == 15; } // 採掘して仲間に届ける係

    private boolean elite() { return id % 3 == 0 && !miner(); }

    private int ironShortage() {
        int need = 0;
        for (int a = 0; a < 4; a++) if (armor[a] == 0) need += ARMOR_COST[a];
        if (sword < 3) need += 2;
        if (elite() && pick < 3) need += 3;
        if (inv[BUCKET] == 0) need += 3;
        return Math.max(0, need - inv[IRON] - inv[RAW_IRON]);
    }

    private int diamondShortage() {
        int need = 0;
        for (int a = 0; a < 4; a++) if (armor[a] < 2) need += ARMOR_COST[a];
        if (sword < 4) need += 2;
        if (elite() && inv[ENCHANTER] == 0) need += 2;
        return Math.max(0, need - inv[DIAMOND]);
    }

    /** 採掘係が、足りない仲間へ遠くから資材を送る */
    void supply(Raider to) {
        if (to == this || !isAlive() || !to.isAlive()) return;
        give(to, IRON, to.ironShortage(), pick < 3 ? 3 : 0);
        give(to, DIAMOND, to.diamondShortage(), pick < 4 ? 3 : 0);
        give(to, STICK, 4 - to.inv[STICK], 4);
        if (to.weaponNeedsEnchant() || to.armorToEnchant() >= 0) give(to, LAPIS, 3 - to.inv[LAPIS], 0);
    }

    private void give(Raider to, int item, int wanted, int keep) {
        int n = Math.min(wanted, inv[item] - keep);
        if (n <= 0) return;
        inv[item] -= n;
        to.inv[item] += n;
    }

    private boolean fullyEquipped() {
        if (miner()) return false; // 採掘係は出撃しない
        int need = elite() ? 2 : 1;
        for (int piece : armor) if (piece < need) return false;
        if (inv[BUCKET] == 0) return false;
        if (elite() && (weaponNeedsEnchant() || armorToEnchant() >= 0)) return false;
        if (zombie) return sword >= (elite() ? 4 : 3);
        return bow > 0 && inv[ARROW] >= 16 && sword >= 2;
    }

    /** 出撃前の準備。材料が見えなければ掘るか探しに行く */
    private void gather(ServerLevel level, BlockPos base) {
        if (pick > 0 && beef + steak < 4 && hunt(level, true, 32)) return;
        if (resource != null) {
            if (level.getBlockState(resource).isAir()) resource = null;
            else if (++resourceTicks > 600) giveUp();
        }
        if (resource == null && age % 40 == 20) {
            resource = findResource(level);
            resourceTicks = 0;
        }
        if (resource != null) {
            if (mob.getEyePosition().distanceTo(Vec3.atCenterOf(resource)) < 4.5) {
                if (level.getBlockState(resource).is(Blocks.LAVA)) { // 水をかけて黒曜石にする
                    level.setBlockAndUpdate(resource, Blocks.OBSIDIAN.defaultBlockState());
                    swingArm();
                } else mine(level, resource);
            } else travel(level, resource);
            return;
        }
        if (needsLeather() && hunt(level, false, 24)) return;

        boolean outOfWood = inv[LOG] == 0 && inv[PLANKS] < 4 && (inv[STICK] < 2 || inv[TABLE] == 0);
        if (!outOfWood) {
            Integer depth = miningDepth();
            if (depth != null) {
                digDown(level, depth);
                return;
            }
        }
        // 拠点の周りを探す(時間がたつほど遠くまで)
        double angle = (id + exploreStep + age / 600) * 1.3;
        int radius = 24 + Math.min(72, age / 1200 * 8);
        int x = base.getX() + (int) (Math.cos(angle) * radius);
        int z = base.getZ() + (int) (Math.sin(angle) * radius);
        double ex = x - mob.getX(), ez = z - mob.getZ();
        if (ex * ex + ez * ez < 16) exploreStep++; // 着いたらすぐ次の場所へ
        travel(level, new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z));
    }

    private void giveUp() {
        if (skipped.size() > 64) skipped.clear();
        skipped.add(resource);
        resource = null;
    }

    /** 掘りに行く高さ。掘る必要がなければ null */
    private Integer miningDepth() {
        if (pick == 0) return null;
        int here = mob.blockPosition().getY();
        if (inv[COBBLE] < (inv[FURNACE] == 0 ? 11 : 3)) return here - 3;
        if (pick < 2) return null;
        if (miner() && pick >= 2 && inv[IRON] + inv[RAW_IRON] < 16) return 16;
        if ((elite() || miner()) && pick >= 3) {
            if (needsDiamond() || needsObsidian()) return -52;
            if (needsLapis()) return 0;
        }
        return needsIron() ? 16 : null;
    }

    private boolean needsIron() {
        if (miner()) return inv[IRON] + inv[RAW_IRON] < 32;
        return ironShortage() > 0;
    }

    private boolean needsObsidian() {
        return elite() && pick == 4 && inv[ENCHANTER] == 0 && inv[OBSIDIAN] < 4;
    }

    private boolean needsLapis() {
        if (miner()) return pick >= 3 && inv[LAPIS] < 18;
        return (elite() ? pick == 4 : team.hasEnchanter()) && inv[LAPIS] < 3 && (weaponNeedsEnchant() || armorToEnchant() >= 0);
    }

    private boolean needsDiamond() {
        if (miner()) return pick < 4 || inv[DIAMOND] < 32;
        if (!elite()) return false;
        return pick < 4 || sword < 4 || armor[0] < 2 || armor[1] < 2 || armor[2] < 2 || armor[3] < 2
            || (inv[ENCHANTER] == 0 && inv[DIAMOND] < 2);
    }

    private boolean needsLeather() {
        return false; // エンチャント台に本(革)は不要にした
    }

    private boolean needsCane() {
        return false; // サトウキビも不要
    }

    private boolean hunt(ServerLevel level, boolean food, double radius) {
        // 落ちた革を先に拾いに行く
        var hides = level.getEntitiesOfClass(ItemEntity.class, mob.getBoundingBox().inflate(8),
            e -> e.isAlive() && (e.getItem().is(Items.LEATHER) || isRawMeat(e.getItem()) || isCookedMeat(e.getItem())));
        if (!hides.isEmpty()) {
            travel(level, hides.get(0).blockPosition());
            return true;
        }
        var cows = level.getEntitiesOfClass(LivingEntity.class, mob.getBoundingBox().inflate(radius),
            e -> (e.getType() == EntityTypes.COW || food && (e.getType() == EntityTypes.PIG || e.getType() == EntityTypes.SHEEP))
                && e.isAlive() && !e.isBaby());
        if (cows.isEmpty()) return false;
        LivingEntity cow = cows.get(0);
        if (reaches(cow)) {
            if (cooldown == 0) {
                attack(level, cow);
                if (!cow.isAlive()) xp += 2;
            }
        } else travel(level, cow.blockPosition());
        return true;
    }

    /** 階段状に掘り下げ、深い所では横に掘り進む */
    private void digDown(ServerLevel level, int depth) {
        if (mob.isInWater()) { // 水の中では掘り下げず、先に岸へ上がる
            BlockPos shore = findShore(level);
            if (shore != null) {
                swim(level, shore);
                return;
            }
        }
        BlockPos feet = mob.blockPosition();
        Direction dir = Direction.from2DDataValue((id + turn) % 4);
        BlockPos front = feet.relative(dir);
        boolean deep = feet.getY() <= depth;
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

    private static boolean isRawMeat(ItemStack s) {
        return s.is(Items.BEEF) || s.is(Items.PORKCHOP) || s.is(Items.MUTTON);
    }

    private static boolean isCookedMeat(ItemStack s) {
        return s.is(Items.COOKED_BEEF) || s.is(Items.COOKED_PORKCHOP) || s.is(Items.COOKED_MUTTON);
    }

    private void pickUp(ServerLevel level) {
        for (ItemEntity drop : level.getEntitiesOfClass(ItemEntity.class, mob.getBoundingBox().inflate(1.5), e -> e.isAlive())) {
            ItemStack stack = drop.getItem();
            if (isRawMeat(stack) || isCookedMeat(stack)) {
                if (isRawMeat(stack)) beef += stack.getCount();
                else steak += stack.getCount();
                drop.discard();
                continue;
            }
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
        watch(enemy);
        mob.setTarget(enemy);
        mob.getLookControl().setLookAt(enemy, 30, 30);
        double dist = mob.distanceTo(enemy);
        boolean shooting = !zombie && bow > 0 && inv[ARROW] > 0;
        mob.setItemSlot(EquipmentSlot.MAINHAND, shooting ? bowStack(level) : tool(level, SWORDS, sword));
        if (shooting) {
            mob.getNavigation().stop();
            if (cooldown == 0) {
                shoot(level, enemy);
                inv[ARROW]--;
                cooldown = (int) Math.max(10, Math.min(30, dist * 2)); // 近いほど連射
            }
        } else {
            // 開けた場所で近ければ、下がって踏み込むダッシュ攻撃を繰り返す
            boolean open = dist < 6 && Math.abs(enemy.getY() - mob.getY()) < 1.5
                    && !mob.isInWater() && mob.hasLineOfSight(enemy) && clearLine(level, enemy);
            if (cooldown == 0 && reaches(enemy)) attack(level, enemy);
            if (open) rush(level, enemy);
            else if (!reaches(enemy)) travel(level, enemy.blockPosition());
        }
    }

    /** 相手の速度を位置の変化から調べる */
    private void watch(LivingEntity target) {
        if (age - aimedAt == 1) {
            aimVX = (aimVX + target.getX() - aimX) / 2;
            aimVZ = (aimVZ + target.getZ() - aimZ) / 2;
        } else aimVX = aimVZ = 0;
        aimX = target.getX();
        aimZ = target.getZ();
        aimedAt = age;
    }

    /** 矢が届くまでの相手の移動と落下を計算し、ブレなしで撃つ */
    private void shoot(ServerLevel level, LivingEntity target) {
        Arrow arrow = new Arrow(level, mob, new ItemStack(Items.ARROW), bowStack(level));
        for (int t = 1; t <= 60; t++) {
            double f = (1 - Math.pow(0.99, t)) / 0.01; // 空気抵抗
            double vx = (target.getX() + aimVX * t - arrow.getX()) / f;
            double vy = (target.getY(0.5) - arrow.getY() + 5 * (t - f)) / f; // 重力
            double vz = (target.getZ() + aimVZ * t - arrow.getZ()) / f;
            double speed = Math.sqrt(vx * vx + vy * vy + vz * vz);
            if (speed <= 1.6 || t == 60) {
                arrow.shoot(vx, vy, vz, (float) Math.min(speed, 1.6), 0);
                break;
            }
        }
        level.addFreshEntity(arrow);
        level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.SKELETON_SHOOT, SoundSource.HOSTILE, 1.0F, 1.0F);
    }

    /** 相手まで、段差も穴もなくまっすぐ行けるか。違えば経路探索で追う(段差は跳ぶ) */
    private boolean clearLine(ServerLevel level, LivingEntity enemy) {
        double dx = enemy.getX() - mob.getX(), dz = enemy.getZ() - mob.getZ();
        double flat = Math.max(0.01, Math.sqrt(dx * dx + dz * dz));
        for (double d = 0.5; d < flat; d += 0.5) {
            BlockPos p = BlockPos.containing(mob.getX() + dx / flat * d, mob.getY() + 0.5, mob.getZ() + dz / flat * d);
            if (blocking(level, p) || !solid(level, p) && !safeBelow(level, p)) return false;
        }
        return true;
    }

    /** 殴った直後は少し下がり、次の攻撃の前に踏み込む */
    private void rush(ServerLevel level, LivingEntity enemy) {
        mob.getNavigation().stop();
        double dx = enemy.getX() - mob.getX();
        double dz = enemy.getZ() - mob.getZ();
        double flat = Math.max(0.01, Math.sqrt(dx * dx + dz * dz));
        boolean back = cooldown > 5 && flat < 2.2;
        double sign = back ? -1 : 1;
        BlockPos next = BlockPos.containing(mob.getX() + sign * dx / flat, mob.getY() + 0.5, mob.getZ() + sign * dz / flat);
        if (!solid(level, next) && !safeBelow(level, next)) return; // 穴や溶岩には踏み込まない
        mob.getMoveControl().setWantedPosition(
                back ? mob.getX() - dx / flat : enemy.getX(), mob.getY(),
                back ? mob.getZ() - dz / flat : enemy.getZ(), back ? 1.0 : 1.06);
    }

    /** 装備の反映を待たず、剣のランクからダメージを直接与える */
    private void attack(ServerLevel level, LivingEntity target) {
        float damage = 3 + sword; // 素手3 木4 石5 鉄6 ダイヤ7
        if (sword > 0 && sharpness > 0) damage += 1.0F + 0.5F * (sharpness - 1);
        swingArm();
        if (target instanceof ServerPlayer) { // 難易度で増減する分を打ち消し、表の値どおりにする
            if (level.getDifficulty() == Difficulty.EASY) damage = (damage - 1) * 2;
            else if (level.getDifficulty() == Difficulty.HARD) damage /= 1.5F;
        }
        // 相手に向かって動いている時だけ、ダッシュ攻撃になる
        double tx = target.getX() - mob.getX(), tz = target.getZ() - mob.getZ();
        double flat = Math.max(0.01, Math.sqrt(tx * tx + tz * tz));
        boolean dashing = age - movedAt <= 3 && moveX * tx + moveZ * tz > 0;
        if (target.hurtServer(level, level.damageSources().mobAttack(mob), damage) && dashing
                && Math.abs(level.getGameTime() - lastDashHit) >= 10) { // 吹き飛ばしを重ねない
            lastDashHit = level.getGameTime();
            target.push(tx / flat * 0.2, 0, tz / flat * 0.2); // 追加のノックバック
            if (target instanceof ServerPlayer p) p.connection.send(new ClientboundSetEntityMotionPacket(p));
            level.playSound(null, mob.getX(), mob.getY(), mob.getZ(),
                    SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.HOSTILE, 1.0F, 1.0F);
        }
        cooldown = sword > 0 ? 13 : 6; // プレイヤー(剣12.5tick、素手5tick)より少し長い
    }

    /** 目の位置から2.5ブロック以内 */
    private boolean reaches(LivingEntity t) {
        var box = t.getBoundingBox();
        Vec3 eye = mob.getEyePosition();
        Vec3 near = new Vec3(Math.max(box.minX, Math.min(eye.x, box.maxX)),
            Math.max(box.minY, Math.min(eye.y, box.maxY)), Math.max(box.minZ, Math.min(eye.z, box.maxZ)));
        return eye.distanceTo(near) <= 2.5 && mob.hasLineOfSight(t);
    }

    private void swingArm() {
        mob.swing(InteractionHand.MAIN_HAND, new SwingAnimation(SwingAnimationType.WHACK, 6));
    }

    // ---------- 移動 ----------

    private void travel(ServerLevel level, BlockPos goal) {
        openDoors(level);
        boolean bobbing = !mob.onGround()
                && level.getBlockState(BlockPos.containing(mob.getX(), mob.getY() - 0.6, mob.getZ())).is(Blocks.WATER);
        boolean deep = mob.isUnderWater() || mob.isInWater()
                && !solid(level, BlockPos.containing(mob.getX(), mob.getY() - 0.6, mob.getZ()));
        if (deep || bobbing || mob.isInWater()) {
            if (!farFrom(goal) || !startBoat(level, goal)) swim(level, goal);
            return;
        }
        if (stepUp(level, goal)) return;
        if (door != null) {
            goThroughDoor(level);
            return;
        }
        if (followRoute(level, goal)) return;
        if (mob.onGround() && farFrom(goal) && crossWater(level, goal)) return;
        if (goal.getY() < mob.blockPosition().getY() - 3 && mob.onGround() && dropDown(level, goal, 4)) return;
        if (age < detourUntil) {
            if (age % 10 == 0) mob.getNavigation().moveTo(detour.getX() + 0.5, detour.getY(), detour.getZ() + 0.5, 1.0);
            return;
        }
        if (mob.onGround() && leaveEdge(level, goal)) return;
        if (unstick(level, goal)) return;
        if (age % 20 == 0) {
            if (mob.position().distanceTo(lastPos) < 1.0) stuckTicks = 80;
            lastPos = mob.position();
        }
        if (stuckTicks > 0 || pillar != null) {
            stuckTicks--;
            forceStep(level, goal);
            return;
        }
        if (age % 20 != 0 && !mob.getNavigation().isDone() || age % 10 != 0) return;
        double dx = goal.getX() - mob.getX();
        double dz = goal.getZ() - mob.getZ();
        double flat = Math.sqrt(dx * dx + dz * dz);
        BlockPos way = goal;
        if (flat > 32) {
            int x = (int) Math.floor(mob.getX() + dx / flat * 32);
            int z = (int) Math.floor(mob.getZ() + dz / flat * 32);
            // ネザーの地表判定は天井になるので使わない
            int y = dim == 0 ? level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) : mob.blockPosition().getY();
            way = new BlockPos(x, y, z);
        }
        if (!mob.getNavigation().moveTo(way.getX() + 0.5, way.getY(), way.getZ() + 0.5, 1.0)) stuckTicks = 40;
    }

    /** 近い順に、立てる陸地を探す */
    private BlockPos findShore(ServerLevel level) {
        BlockPos c = mob.blockPosition();
        for (int r = 1; r <= 24; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    for (int dy = -1; dy <= 6; dy++) {
                        BlockPos p = c.offset(dx, dy, dz);
                        if (solid(level, p.below()) && !solid(level, p) && !solid(level, p.above())
                                && level.getBlockState(p).getFluidState().isEmpty()) return p;
                    }
                }
            }
        }
        return null;
    }

    /** 道順のマスの中心を1つずつたどる。道がなければ掘る。どちらもできなければ false */
    private boolean followWater(ServerLevel level, BlockPos goal) {
        if (mob.position().distanceTo(waterLast) > 0.5) {
            waterLast = mob.position();
            waterMovedAt = age;
        }
        boolean stale = waterGoal == null || waterGoal.distSqr(goal) > 16 || age - waterPlannedAt > 100
                || age - waterMovedAt > 30 && age - waterPlannedAt > 30;
        if (waterPath.isEmpty() && age - waterPlannedAt >= 5 || stale) planWater(level, goal);
        BlockPos next = waterPath.peek();
        if (next != null && mob.position().distanceTo(Vec3.atBottomCenterOf(next)) < 0.15) {
            waterPath.poll();
            next = waterPath.peek();
        }
        if (next == null) return digThrough(level, goal);
        Vec3 to = Vec3.atBottomCenterOf(next).subtract(mob.position());
        Vec3 v = to.length() > 0.2 ? to.normalize().scale(0.2) : to;
        mob.getLookControl().setLookAt(next.getX() + 0.5, next.getY() + 1.5, next.getZ() + 0.5);
        mob.setDeltaMovement(v.x, v.y, v.z);
        wallTicks = 0;
        return true;
    }

    /** 水のマスを広く調べて、目的地に一番近づける道順を作る */
    private void planWater(ServerLevel level, BlockPos goal) {
        waterPath.clear();
        waterGoal = goal;
        waterPlannedAt = waterMovedAt = age;
        BlockPos start = mob.blockPosition();
        Map<BlockPos, BlockPos> from = new HashMap<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        from.put(start, start);
        queue.add(start);
        BlockPos best = start;
        while (!queue.isEmpty() && from.size() < 3000) {
            BlockPos p = queue.poll();
            if (p.distSqr(goal) < best.distSqr(goal)) best = p;
            if (p.equals(goal)) break;
            if (!p.equals(start) && !swimmable(level, p)) continue; // 陸に出たらそこまで
            for (Direction d : Direction.values()) {
                BlockPos n = p.relative(d);
                if (from.containsKey(n)) continue;
                boolean land = solid(level, n.below()) && !solid(level, n) && !solid(level, n.above());
                if (!swimmable(level, n) && !land) continue;
                from.put(n, p);
                queue.add(n);
            }
        }
        if (best.equals(start)) return;
        for (BlockPos p = best; !p.equals(start); p = from.get(p)) waterPath.addFirst(p);
        waterPath.addFirst(start); // まず今いるマスの中心にそろえる
    }

    /** 泳げる道がないとき(1マスの隙間など)は、目的地の方向を掘る */
    private boolean digThrough(ServerLevel level, BlockPos goal) {
        BlockPos feet = mob.blockPosition();
        int dx = goal.getX() - feet.getX(), dz = goal.getZ() - feet.getZ();
        Direction d = Math.abs(dx) > Math.abs(dz)
            ? (dx > 0 ? Direction.EAST : Direction.WEST)
            : (dz > 0 ? Direction.SOUTH : Direction.NORTH);
        BlockPos front = feet.relative(d);
        for (BlockPos p : new BlockPos[] {front.above(), front}) {
            if (solid(level, p) && canMine(level, p)) {
                mine(level, p);
                return true;
            }
        }
        return false;
    }

    private boolean canMine(ServerLevel level, BlockPos p) {
        BlockState state = level.getBlockState(p);
        float hardness = state.getDestroySpeed(level, p);
        return hardness >= 0 && !state.hasBlockEntity() && (hardness < 20 || pick == 4);
    }

    /** 壊せない蓋(黒曜石など)で埋められたら、横を掘って出る */
    private boolean digOut(ServerLevel level, BlockPos goal) {
        BlockPos feet = BlockPos.containing(mob.getX(), mob.getY() + 0.5, mob.getZ());
        BlockPos cap = solid(level, feet.above()) ? feet.above() : feet.above(2);
        boolean capped = solid(level, cap) && !canMine(level, cap);
        if (!capped) {
            escapeDir = null;
            return false;
        }
        Direction toward = Math.abs(goal.getX() - feet.getX()) > Math.abs(goal.getZ() - feet.getZ())
            ? (goal.getX() > feet.getX() ? Direction.EAST : Direction.WEST)
            : (goal.getZ() > feet.getZ() ? Direction.SOUTH : Direction.NORTH);
        for (Direction d : new Direction[] {escapeDir, toward, toward.getClockWise(),
                toward.getCounterClockWise(), toward.getOpposite()}) {
            if (d == null) continue;
            BlockPos low = feet.relative(d), high = low.above();
            if (solid(level, low) && !canMine(level, low) || solid(level, high) && !canMine(level, high)) continue;
            escapeDir = d;
            if (solid(level, high)) mine(level, high);
            else if (solid(level, low)) mine(level, low);
            else move(low);
            return true;
        }
        return false;
    }

    /** 体(高さ2マス)が入り、水の中か水面のマス */
    private static boolean swimmable(ServerLevel level, BlockPos p) {
        if (solid(level, p) || solid(level, p.above())) return false;
        BlockState state = level.getBlockState(p);
        return !state.is(Blocks.LAVA)
                && (state.is(Blocks.WATER) || level.getBlockState(p.below()).is(Blocks.WATER));
    }

        /** 水中・浅瀬・水中洞窟すべてで止まらず泳いで岸や地上へ出る */
    private void swim(ServerLevel level, BlockPos goal) {
        mob.getNavigation().stop();
        pillar = null;
        stuckTicks = 0;
        double dx = goal.getX() + 0.5 - mob.getX();
        double dz = goal.getZ() + 0.5 - mob.getZ();
        double flat = Math.max(0.01, Math.sqrt(dx * dx + dz * dz));
        BlockPos feet = mob.blockPosition();
        if (mob.horizontalCollision && wallTicks > 25) {
            if (digThrough(level, goal)) return;
        }
        if (mob.horizontalCollision) wallTicks++;
        else if (wallTicks > 0) wallTicks--;
        if (wallTicks > 20 && hasBlocks() && !solid(level, feet.above()) && !solid(level, feet.above(2))
                && level.getBlockState(feet).canBeReplaced()) {
            mob.snapTo(mob.getX(), feet.getY() + 1, mob.getZ(), mob.getYRot(), mob.getXRot());
            place(level, feet);
            wallTicks = 12;
            return;
        }
        double up = mob.getDeltaMovement().y;
        boolean roofed = solid(level, feet.above(2));
        if (mob.horizontalCollision) up = roofed ? 0.0 : 0.35;
        else if (goal.getY() < mob.getY() - 1 && flat < 2) up = -0.15;
        else if (mob.isUnderWater()) up = roofed ? -0.05 : 0.12;
        mob.getLookControl().setLookAt(goal.getX() + 0.5, mob.getEyeY(), goal.getZ() + 0.5);
        double speed = flat < 0.4 ? 0 : Math.min(0.22, flat * 0.2);
        mob.setDeltaMovement(dx / flat * speed, up, dz / flat * speed);
    }


    /** 足場の端にはみ出していたら、下へ行くなら降り、そうでなければ足場の上に戻る */
    private boolean leaveEdge(ServerLevel level, BlockPos goal) {
        double y = mob.getY();
        BlockPos under = BlockPos.containing(mob.getX(), y - 0.2, mob.getZ());
        if (solid(level, under) || solid(level, BlockPos.containing(mob.getX(), y - 0.6, mob.getZ()))) return false;
        var box = mob.getBoundingBox();
        for (double x : new double[] {box.minX, box.maxX}) {
            for (double z : new double[] {box.minZ, box.maxZ}) {
                BlockPos support = BlockPos.containing(x, y - 0.2, z);
                if (!solid(level, support)) continue;
                double dx = support.getX() + 0.5 - mob.getX();
                double dz = support.getZ() + 0.5 - mob.getZ();
                double flat = Math.max(0.01, Math.sqrt(dx * dx + dz * dz));
                boolean wantDown = goal.getY() < y - 1;
                double gx = goal.getX() + 0.5 - mob.getX(), gz = goal.getZ() + 0.5 - mob.getZ();
                if (dx * gx + dz * gz > 0) { // 足場が進行方向にある=乗り上げた直後なので、上へ進み切る
                    mob.getNavigation().stop();
                    mob.setDeltaMovement(dx / flat * 0.15, mob.getDeltaMovement().y, dz / flat * 0.15);
                } else if (wantDown && (inv[BUCKET] > 0 || safeBelow(level, under.above()))) { // 外へ踏み出して降りる
                    mob.getNavigation().stop();
                    mob.setDeltaMovement(-dx / flat * 0.2, mob.getDeltaMovement().y, -dz / flat * 0.2);
                } else if (hasBlocks() && (!wantDown || gx * gx + gz * gz > 9)
                        && level.getBlockState(under).canBeReplaced()) { // 足元に置いて橋を伸ばす
                    place(level, under);
                } else startDetour(goal);
                return true;
            }
        }
        return false;
    }

    /** 端で進めないときは、横へ6ブロックほど回り込む */
    private void startDetour(BlockPos goal) {
        double dx = goal.getX() + 0.5 - mob.getX(), dz = goal.getZ() + 0.5 - mob.getZ();
        double flat = Math.max(0.01, Math.sqrt(dx * dx + dz * dz));
        double side = mob.getRandom().nextBoolean() ? 6 : -6;
        detour = BlockPos.containing(mob.getX() - dz / flat * side - dx / flat * 3, mob.getY(),
                mob.getZ() + dx / flat * side - dz / flat * 3);
        detourUntil = age + 80;
        stuckTicks = 0;
    }

    /** 5秒以上進めていなければ、横から降りるか、目的地へ跳ぶ */
    private boolean unstick(ServerLevel level, BlockPos goal) {
        if (anchor == null || age - lastTravel > 2 || mob.blockPosition().distSqr(anchor) > 2) {
            anchor = mob.blockPosition();
            anchorAge = age;
        }
        lastTravel = age;
        int waited = age - anchorAge;
        if (waited < 100 || breaking != null) return false;
        if (waited > 110) anchor = null;
        if (mob.onGround() && goal.getY() <= mob.blockPosition().getY() && dropDown(level, goal, 1)) return true;
        double dx = goal.getX() + 0.5 - mob.getX(), dz = goal.getZ() + 0.5 - mob.getZ();
        double flat = Math.max(0.01, Math.sqrt(dx * dx + dz * dz));
        BlockPos next = BlockPos.containing(mob.getX() + dx / flat, mob.getY() + 0.5, mob.getZ() + dz / flat);
        if (!safeBelow(level, next) && hasBlocks()) place(level, next.below());
        if (mob.onGround()) mob.getJumpControl().jump();
        mob.setDeltaMovement(dx / flat * 0.2, mob.getDeltaMovement().y, dz / flat * 0.2);
        return true;
    }

    /** 周りの溶岩は水で固める(水源は黒曜石、流れは丸石) */
    private void solidifyLava(ServerLevel level) {
        BlockPos feet = mob.blockPosition();
        for (BlockPos p : BlockPos.betweenClosed(feet.offset(-3, -2, -3), feet.offset(3, 2, 3))) {
            BlockState state = level.getBlockState(p);
            if (!state.is(Blocks.LAVA)) continue;
            boolean inside = occupied(level, p); // 誰かの体がある場所は埋めずに消す
            Block block = inside ? Blocks.AIR : state.getFluidState().isSource() ? Blocks.OBSIDIAN : Blocks.COBBLESTONE;
            level.setBlockAndUpdate(p, block.defaultBlockState());
        }
    }

    /** 目的地が下なら、水か耐えられる高さへ飛び降りる */
    private boolean dropDown(ServerLevel level, BlockPos goal, int minHeight) {
        BlockPos feet = mob.blockPosition();
        // 落下ダメージ半分で、体力が6以上残る高さまで
        int limit = inv[BUCKET] > 0 ? 64 : 3 + Math.max(0, (int) (2 * (mob.getHealth() - 6)));
        Direction best = null;
        double bestScore = Double.MAX_VALUE;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos side = feet.relative(d);
            if (solid(level, side) || solid(level, side.above())) continue;
            boolean water = false;
            boolean ok = false;
            int height = 0;
            for (int i = 1; i <= 64; i++) {
                BlockState state = level.getBlockState(side.below(i));
                if (state.is(Blocks.LAVA)) break;
                if (state.is(Blocks.WATER)) { water = true; ok = true; height = i; break; }
                if (solid(level, side.below(i))) { height = i - 1; ok = height <= limit; break; }
            }
            if (!ok || height < minHeight) continue;
            double score = side.distSqr(goal) - (water ? 100000 : 0); // 水を優先
            if (score < bestScore) {
                bestScore = score;
                best = d;
            }
        }
        if (best == null) return false;
        mob.getNavigation().stop();
        stuckTicks = 0;
        mob.setDeltaMovement(best.getStepX() * 0.25, mob.getDeltaMovement().y, best.getStepZ() * 0.25);
        return true;
    }

    private boolean farFrom(BlockPos goal) {
        double dx = goal.getX() - mob.getX();
        double dz = goal.getZ() - mob.getZ();
        return dx * dx + dz * dz > 24 * 24;
    }

    /** 海の手前: ボートの材料があれば水へ入り、なければブロックで橋をかける */
    private boolean crossWater(ServerLevel level, BlockPos goal) {
        double dx = goal.getX() - mob.getX();
        double dz = goal.getZ() - mob.getZ();
        Direction dir = Math.abs(dx) > Math.abs(dz)
            ? (dx > 0 ? Direction.EAST : Direction.WEST)
            : (dz > 0 ? Direction.SOUTH : Direction.NORTH);
        BlockPos front = BlockPos.containing(mob.getX(), mob.getY() + 0.5, mob.getZ()).relative(dir);
        if (!level.getBlockState(front.below()).is(Blocks.WATER) || !level.getBlockState(front.below(2)).is(Blocks.WATER))
            return false;
        mob.getNavigation().stop();
        if (inv[PLANKS] + inv[LOG] * 4 < 5 && hasBlocks()) place(level, front.below());
        move(front);
        return true;
    }

    private boolean startBoat(ServerLevel level, BlockPos goal) {
        if (boat != null || mob.isUnderWater()) return false;
        while (inv[PLANKS] < 5 && inv[LOG] > 0) { inv[LOG]--; inv[PLANKS] += 4; }
        if (inv[PLANKS] < 5) return false;
        Entity b = EntityTypes.OAK_BOAT.create(level, EntitySpawnReason.TRIGGERED);
        if (b == null) return false;
        b.snapTo(mob.getX(), mob.getY() + 0.3, mob.getZ(), mob.getYRot(), 0);
        if (!level.addFreshEntity(b)) return false;
        if (!mob.startRiding(b)) {
            b.discard();
            return false;
        }
        inv[PLANKS] -= 5;
        boat = b;
        boatGoal = goal;
        return true;
    }

    private void leaveBoat() {
        if (boat == null) return;
        if (mob != null) mob.stopRiding();
        if (!boat.isRemoved()) {
            boat.discard();
            inv[PLANKS] += 5;
        }
        boat = null;
    }

    /** ボートをこぐ。降りたら false */
    private boolean rideBoat(ServerLevel level, ServerPlayer player, BlockPos base) {
        if (boat.isRemoved() || mob.getVehicle() != boat
                || player != null && mob.distanceToSqr(player) < 25) {
            leaveBoat();
            return false;
        }
        if (team.retreating) boatGoal = base;
        else if (deployed && player != null) boatGoal = player.blockPosition();
        double dx = boatGoal.getX() - boat.getX();
        double dz = boatGoal.getZ() - boat.getZ();
        double flat = Math.sqrt(dx * dx + dz * dz);
        if (flat < 6) {
            leaveBoat();
            return false;
        }
        BlockPos ahead = BlockPos.containing(boat.getX() + dx / flat * 1.5, boat.getY() + 0.2, boat.getZ() + dz / flat * 1.5);
        boolean shore = solid(level, ahead) || solid(level, ahead.above());
        boolean noWater = !level.getBlockState(ahead).is(Blocks.WATER) && !level.getBlockState(ahead.below()).is(Blocks.WATER);
        if (shore || noWater) {
            leaveBoat();
            BlockPos land = solid(level, ahead) ? ahead.above() : ahead;
            if (!solid(level, land) && !solid(level, land.above()) && solid(level, land.below()))
                mob.snapTo(land.getX() + 0.5, land.getY(), land.getZ() + 0.5, mob.getYRot(), 0);
            return true;
        }
        boat.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
        boat.setDeltaMovement(dx / flat * 0.4, boat.getDeltaMovement().y, dz / flat * 0.4); // 秒速約8ブロック
        return true;
    }

    /** 壊す前に、近くの手で開くドアを探す */
    private boolean findDoor(ServerLevel level, BlockPos goal) {
        if (age < noDoorUntil || farFrom(goal)) return false;
        BlockPos center = mob.blockPosition();
        double best = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.betweenClosed(center.offset(-10, -2, -10), center.offset(10, 2, 10))) {
            String n = name(level.getBlockState(p));
            if (!n.endsWith("_door") || n.equals("iron_door") || name(level.getBlockState(p.below())).equals(n)) continue;
            if (p.distSqr(center) < best) {
                best = p.distSqr(center);
                door = p.immutable();
            }
        }
        if (door == null) {
            noDoorUntil = age + 100;
            return false;
        }
        doorTicks = 200;
        stuckTicks = 0;
        return true;
    }

    private void goThroughDoor(ServerLevel level) {
        if (mob.position().distanceTo(Vec3.atBottomCenterOf(door)) < 1.6) {
            openDoor(level, door);
            door = null;
            noDoorUntil = age + 200;
        } else if (--doorTicks <= 0) { // たどり着けないので諦めて壊す
            door = null;
            noDoorUntil = age + 600;
        } else if (age % 10 == 0) {
            mob.getNavigation().moveTo(door.getX() + 0.5, door.getY(), door.getZ() + 0.5, 1.0);
        }
    }

    private void openDoor(ServerLevel level, BlockPos p) {
        BlockState state = level.getBlockState(p);
        String n = name(state);
        if ((n.endsWith("_door") || n.endsWith("_fence_gate")) && !n.equals("iron_door") && !state.getValue(BlockStateProperties.OPEN)) {
            level.setBlockAndUpdate(p, state.setValue(BlockStateProperties.OPEN, true));
            swingArm();
        }
    }

    /** 葉が近くにある原木だけを木とみなす */
    private static boolean isTree(ServerLevel level, BlockPos p) {
        for (int up = 0; up <= 6; up++)
            for (Direction d : Direction.values())
                if (name(level.getBlockState(p.above(up).relative(d))).endsWith("_leaves")) return true;
        return false;
    }

    /** 体力が少ないとき、周りと頭の上をブロックで囲う。積んでいる間は true */
    private boolean buildShelter(ServerLevel level, LivingEntity enemy) {
        if (shelter == null) {
            if (beef + steak == 0 || enemy == null || mob.distanceToSqr(enemy) > 100 || !mob.onGround()
                    || inv[DIRT] + inv[COBBLE] + inv[PLANKS] < 9) return false;
            shelter = BlockPos.containing(mob.getX(), mob.getY() + 0.5, mob.getZ());
            mob.snapTo(shelter.getX() + 0.5, mob.getY(), shelter.getZ() + 0.5, mob.getYRot(), 0);
            stopBreaking(level);
            clearPlaced(level);
            craftTicks = eatTicks = 0;
            towerY = null;
            pillar = door = null;
        }
        if (beef + steak == 0 && eatTicks == 0) { // 食料が尽きたら囲いを出て逃げる
            shelter = null;
            return false;
        }
        if (mob.distanceToSqr(Vec3.atBottomCenterOf(shelter)) > 2) {
            shelter = null;
            return false;
        }
        mob.getNavigation().stop();
        mob.setDeltaMovement(0, mob.getDeltaMovement().y, 0);
        for (int up = 0; up <= 1; up++) {
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos p = shelter.relative(d).above(up);
                if (level.getBlockState(p).canBeReplaced() && (!occupied(level, p) || playerAt(level, p) != null) && hasBlocks()) {
                    if (age % 4 == 0) place(level, p); // 1個ずつ置く
                    return true;
                }
            }
        }
        BlockPos roof = shelter.above(2);
        if (level.getBlockState(roof).canBeReplaced() && (!occupied(level, roof) || playerAt(level, roof) != null) && hasBlocks()) {
            if (age % 4 == 0) place(level, roof);
            return true;
        }
        return false;
    }

    /** 1段の壁にぶつかったら、どの移動方法の途中でも跳び乗る */
    private boolean stepUp(ServerLevel level, BlockPos goal) {
        if (!mob.onGround() || !mob.horizontalCollision) return false;
        BlockPos feet = BlockPos.containing(mob.getX(), mob.getY() + 0.5, mob.getZ());
        if (solid(level, feet.above(2))) return false;
        double gx = goal.getX() + 0.5 - mob.getX(), gz = goal.getZ() + 0.5 - mob.getZ();
        Direction first = Math.abs(gx) > Math.abs(gz) ? (gx > 0 ? Direction.EAST : Direction.WEST)
                : (gz > 0 ? Direction.SOUTH : Direction.NORTH);
        Direction second = Math.abs(gx) > Math.abs(gz) ? (gz > 0 ? Direction.SOUTH : Direction.NORTH)
                : (gx > 0 ? Direction.EAST : Direction.WEST);
        for (Direction d : new Direction[] {first, second}) {
            BlockPos front = feet.relative(d);
            var shape = level.getBlockState(front).getCollisionShape(level, front);
            if (shape.isEmpty() || solid(level, front.above())) continue;
            double height = front.getY() + shape.max(Direction.Axis.Y) - mob.getY();
            if (height <= 0.6 || height > 1.25) continue;
            mob.getJumpControl().jump();
            mob.setDeltaMovement(d.getStepX() * 0.15, mob.getDeltaMovement().y, d.getStepZ() * 0.15);
            stepTarget = front.above();
            move(stepTarget);
            return true;
        }
        return false;
    }

    /** 目的地(遠ければ途中)まで歩いて行ける道があれば、橋や掘削より優先する */
    private boolean followRoute(ServerLevel level, BlockPos goal) {
        if (age < noRouteUntil) return false;
        if (age % 40 == 0) { // 道があるのに進めていなければ、しばらく別の方法にする
            if (routed && routeFrom != null && mob.blockPosition().distSqr(routeFrom) < 2) {
                routed = false;
                noRouteUntil = age + 100;
                return false;
            }
            routeFrom = mob.blockPosition();
        }
        if (age % 20 != 0 || !mob.onGround() && !mob.isInWater()) return routed && !mob.getNavigation().isDone();
        double dx = goal.getX() - mob.getX(), dz = goal.getZ() - mob.getZ();
        double flat = Math.sqrt(dx * dx + dz * dz);
        BlockPos way = goal;
        if (flat > 32) {
            int x = (int) Math.floor(mob.getX() + dx / flat * 32);
            int z = (int) Math.floor(mob.getZ() + dz / flat * 32);
            int y = dim == 0 ? level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) : mob.blockPosition().getY();
            way = new BlockPos(x, y, z);
        }
        var path = mob.getNavigation().createPath(way, 1);
        routed = path != null && path.canReach();
        if (routed) {
            mob.getNavigation().moveTo(path, 1.0);
            stuckTicks = 0;
        }
        return routed;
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

        // 空中では掘る・置くを決め直さず、乗ろうとした場所へ進み続ける
        if (!mob.onGround()) {
            if (stepTarget != null) move(stepTarget);
            return;
        }
        stepTarget = null;

        int dx = goal.getX() - feet.getX();
        int dz = goal.getZ() - feet.getZ();
        int dy = goal.getY() - feet.getY();
        boolean under = Math.abs(dx) <= 2 && Math.abs(dz) <= 2;

        if (under && dy > 1) {
            if (solid(level, feet.above(2))) mine(level, feet.above(2));
            else if (mob.onGround() && hasBlocks()) {
                pillar = feet;
                mob.getJumpControl().jump();
            } else if (!hasBlocks() && resource != null) giveUp();
            return;
        }
        if (under && dy < -1 && safeBelow(level, feet.below())) {
            if (findDoor(level, goal)) return;
            if (!lavaNear(level, feet.below(2))) mine(level, feet.below());
            return;
        }

        Direction dir = Math.abs(dx) > Math.abs(dz)
            ? (dx > 0 ? Direction.EAST : Direction.WEST)
            : (dz > 0 ? Direction.SOUTH : Direction.NORTH);
        feet = BlockPos.containing(mob.getX(), mob.getY() + 0.5, mob.getZ());
        BlockPos front = feet.relative(dir);

        if (level.getBlockState(front).is(Blocks.COBWEB)) { mine(level, front); return; }
        if (level.getBlockState(front.above()).is(Blocks.COBWEB)) { mine(level, front.above()); return; }

        if (dy > 3) { // 地下からは階段状に掘り上がる
            for (BlockPos p : new BlockPos[] {feet.above(2), front.above(2), front.above()})
                if (solid(level, p)) { mine(level, p); return; }
            if (!solid(level, front)) place(level, front);
            mob.getJumpControl().jump();
            stepTarget = front.above();
            move(stepTarget);
            return;
        }

        String frontName = name(level.getBlockState(front));
        if (frontName.endsWith("_fence_gate")) openDoor(level, front);
        else if (frontName.endsWith("_fence") || frontName.endsWith("_wall")) { // 高さ1.5は跳べないので壊す
            mine(level, front);
            return;
        }
        if ((blocking(level, front) && blocking(level, front.above())) && findDoor(level, goal)) return;
        if (blocking(level, front)) {
            if (!blocking(level, front.above()) && !blocking(level, front.above(2)) && !solid(level, feet.above(2))) {
                mob.getJumpControl().jump();
                stepTarget = front.above();
            move(stepTarget);
            } else if (solid(level, feet.above(2))) mine(level, feet.above(2));
            else if (blocking(level, front.above(2))) mine(level, front.above(2));
            else if (blocking(level, front.above())) mine(level, front.above());
            else mine(level, front);
            return;
        }
        if (blocking(level, front.above())) { mine(level, front.above()); return; }

        if (!solid(level, front) && !safeBelow(level, front)) {
            if (hasBlocks()) {
                place(level, front.below());
                if (solid(level, front.below())) move(front);
                return;
            }
            for (int d = 2; d <= 3 && mob.onGround(); d++) {
                BlockPos land = feet.relative(dir, d);
                if (solid(level, land.below()) && !solid(level, land) && !solid(level, land.above())) {
                    double speed = d / 7.0;
                    mob.getJumpControl().jump();
                    mob.setDeltaMovement(dir.getStepX() * speed, 0.45, dir.getStepZ() * speed);
                    stuckTicks = 0;
                    return;
                }
            }
            startDetour(goal);
            return;
        }
        move(front);
    }

    /** p の下3ブロック以内に着地できる場所(地面か水)があるか。溶岩は不可 */
    private static boolean safeBelow(ServerLevel level, BlockPos p) {
        for (int i = 1; i <= 3; i++) {
            BlockPos q = p.below(i);
            BlockState state = level.getBlockState(q);
            if (state.is(Blocks.LAVA)) return false;
            if (state.is(Blocks.WATER) || solid(level, q)) return true;
        }
        return false;
    }

    /** 歩いて越えられない高さ(0.6より上)の障害物か。開いたドアは通れる扱い */
    private boolean blocking(ServerLevel level, BlockPos p) {
        BlockState state = level.getBlockState(p);
        if (name(state).endsWith("_door") && state.getValue(BlockStateProperties.OPEN)) return false;
        var shape = state.getCollisionShape(level, p);
        return !shape.isEmpty() && p.getY() + shape.max(Direction.Axis.Y) - mob.getY() > 0.6;
    }

    /** 隣の閉じたドアを開ける(鉄のドアは手で開かないので対象外) */
    private void openDoors(ServerLevel level) {
        BlockPos feet = BlockPos.containing(mob.getX(), mob.getY() + 0.5, mob.getZ());
        for (BlockPos p : new BlockPos[] {feet, feet.north(), feet.south(), feet.east(), feet.west()})
            openDoor(level, p);
    }

    private void move(BlockPos p) {
        mob.getMoveControl().setWantedPosition(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 1.0);
    }

    // ---------- ブロック操作 ----------

    private static boolean solid(ServerLevel level, BlockPos p) {
        return !level.getBlockState(p).getCollisionShape(level, p).isEmpty();
    }

    private static String name(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
    }

    /** 掘る音・置く音(壊れた瞬間の音はゲーム側で鳴る) */
    private void blockSound(ServerLevel level, BlockPos p, BlockState state, boolean placing) {
        String n = name(state);
        String kind = n.endsWith("_log") || n.endsWith("_planks") || n.equals("crafting_table") ? "wood"
            : n.endsWith("dirt") || n.equals("grass_block") || n.equals("gravel") || n.endsWith("sand") ? "gravel" : "stone";
        // 26.4の音の定数に頼らず、音の名前で指定する
        SoundEvent sound = SoundEvent.createVariableRangeEvent(
                Identifier.withDefaultNamespace("block." + kind + (placing ? ".place" : ".hit")));
        level.playSound(null, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, sound, SoundSource.BLOCKS,
                placing ? 1.0F : 0.4F, 0.8F);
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
        if (p.equals(mob.blockPosition().below()) && !safeBelow(level, p)) { // 下が深い穴なら掘らない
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
        for (ItemStack stack : new ItemStack[] {tool(level, PICKS, pick), tool(level, AXES, Math.max(axe, pick)),
                tool(level, SHOVELS, pick), tool(level, SWORDS, sword)}) {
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
        if (miner()) speed *= 3;
        if (mob.isUnderWater()) speed /= 5; // 顔まで沈んでいる時だけ遅くする(空中の減速はなし)

        mob.getNavigation().stop();
        if (mob.isInWater()) mob.setDeltaMovement(0, mob.getDeltaMovement().y, 0);
        mob.setItemSlot(EquipmentSlot.MAINHAND, best);
        mob.getLookControl().setLookAt(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5);
        if (breakTicks % 4 == 0) blockSound(level, p, state, false);
        if (breakTicks++ % 5 == 0) swingArm();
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

    /** プレイヤーや味方などの体が重なっている場所か */
    private static boolean occupied(ServerLevel level, BlockPos p) {
        return !level.getEntitiesOfClass(LivingEntity.class, new AABB(p), e -> e.isAlive() && !e.isSpectator()).isEmpty();
    }

    /** そのマスに体がある、殴れるプレイヤー(採掘係は戦わない) */
    private ServerPlayer playerAt(ServerLevel level, BlockPos p) {
        if (miner()) return null;
        var found = level.getEntitiesOfClass(ServerPlayer.class, new AABB(p),
            q -> q.isAlive() && !q.isSpectator() && !q.isCreative());
        return found.isEmpty() ? null : found.get(0);
    }

    private void place(ServerLevel level, BlockPos p) {
        if (!level.getBlockState(p).canBeReplaced()) return;
        if (occupied(level, p)) { // プレイヤーなら殴ってどかし、空いてから置く
            ServerPlayer player = playerAt(level, p);
            if (player != null && cooldown == 0 && reaches(player)) attack(level, player);
            return;
        }
        Block block;
        if (inv[DIRT] > 0) { inv[DIRT]--; block = Blocks.DIRT; }
        else if (inv[COBBLE] > 0) { inv[COBBLE]--; block = Blocks.COBBLESTONE; }
        else if (inv[PLANKS] > 0) { inv[PLANKS]--; block = Blocks.OAK_PLANKS; }
        else return;
        level.setBlockAndUpdate(p, block.defaultBlockState());
        blockSound(level, p, block.defaultBlockState(), true);
        swingArm();
    }

    private BlockPos findResource(ServerLevel level) {
        boolean wood = false; // 板材があるので木は集めない
        boolean stone = pick >= 1 && inv[COBBLE] < 24;
        boolean iron = pick >= 2 && needsIron();
        boolean coal = pick >= 1 && inv[COAL] < 16;
        boolean diamond = pick >= 3 && needsDiamond();
        boolean lapis = needsLapis();
        boolean obsidian = needsObsidian();
        boolean cane = needsCane();
        boolean dirt = inv[DIRT] < 16;
        BlockPos center = mob.blockPosition();
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.betweenClosed(center.offset(-12, -6, -12), center.offset(12, 6, 12))) {
            BlockState state = level.getBlockState(p);
            if (state.isAir() || skipped.contains(p) || level.getBlockState(p.above()).is(Blocks.WATER)) continue;
            String n = name(state);
            int penalty;
            if (diamond && n.endsWith("diamond_ore")) penalty = -200;
            else if (obsidian && (n.equals("obsidian")
                    || inv[BUCKET] > 0 && n.equals("lava") && state.getFluidState().isSource())) penalty = -100;
            else if (lapis && n.endsWith("lapis_ore")) penalty = -50;
            else if (iron && n.endsWith("iron_ore")) penalty = 0;
            else if (coal && n.endsWith("coal_ore")) penalty = 0;
            else if (wood && (n.endsWith("_log") || n.endsWith("_stem")) && isTree(level, p)) penalty = 0;
            else if (cane && n.equals("sugar_cane")) penalty = 0;
            else if (stone && isStone(n) && !n.equals("cobblestone")) penalty = 20;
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
        // 近くの仲間のエンチャント台を借りる
        if (inv[ENCHANTER] == 0 && team.enchanterNear(mob.blockPosition()) && enchant(true)) {
            swingArm();
            equip(level);
        }
        while (inv[PLANKS] < 8 && inv[LOG] > 0) { inv[LOG]--; inv[PLANKS] += 4; }
        if (inv[STICK] < (miner() ? 16 : 6) && inv[PLANKS] >= 2) { inv[PLANKS] -= 2; inv[STICK] += 4; }
        if (inv[TABLE] == 0 && inv[PLANKS] >= 4) { inv[PLANKS] -= 4; inv[TABLE]++; }
        if (!mob.onGround()) return false;

        // エンチャントできるならエンチャント台、そうでなければ作業台を置く
        boolean enchant = inv[ENCHANTER] > 0 && enchant(false);
        if (!enchant && (inv[TABLE] == 0 || !nextRecipe(level, false))) return false;

        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos p = mob.blockPosition().relative(dir);
            if (level.getBlockState(p).canBeReplaced() && !occupied(level, p) && solid(level, p.below())) {
                inv[enchant ? ENCHANTER : TABLE]--;
                Block block = enchant ? Blocks.ENCHANTING_TABLE : Blocks.CRAFTING_TABLE;
                level.setBlockAndUpdate(p, block.defaultBlockState());
                blockSound(level, p, block.defaultBlockState(), true);
                placedBlock = p;
                craftTicks = enchant ? 60 : 30;
                return true;
            }
        }
        // 狭い坑道などで置き場所がなければ、その場で作る
        if (enchant) enchant(true);
        else nextRecipe(level, true);
        equip(level);
        return false;
    }

    private void finishCraft(ServerLevel level) {
        if (level.getBlockState(placedBlock).is(Blocks.ENCHANTING_TABLE)) enchant(true);
        else if (level.getBlockState(placedBlock).is(Blocks.CRAFTING_TABLE)) nextRecipe(level, true);
        swingArm();
        clearPlaced(level);
        equip(level);
    }

    private void removeWater(ServerLevel level) {
        if (landingWater == null) return;
        if (level.getBlockState(landingWater).is(Blocks.WATER)) level.setBlockAndUpdate(landingWater, Blocks.AIR.defaultBlockState());
        landingWater = null;
    }

    /** 落下中、地面の直前で水を置き、着地したら回収する */
    private void waterLanding(ServerLevel level) {
        if (landingWater != null) {
            if (mob.onGround() || mob.isInWater()) removeWater(level);
            return;
        }
        if (inv[BUCKET] == 0 || mob.onGround() || mob.isInWater() || mob.fallDistance <= 3) return;
        var box = mob.getBoundingBox();
        int reach = (int) Math.ceil(-mob.getDeltaMovement().y) + 2;
        for (int i = 0; i <= reach; i++) { // 体の四隅の下で、一番高い地面を探す
            for (double x : new double[] {box.minX, box.maxX}) {
                for (double z : new double[] {box.minZ, box.maxZ}) {
                    BlockPos ground = BlockPos.containing(x, box.minY - i, z);
                    if (!solid(level, ground)) continue;
                    if (level.getBlockState(ground.above()).isAir()) {
                        landingWater = ground.above();
                        level.setBlockAndUpdate(landingWater, Blocks.WATER.defaultBlockState());
                        swingArm();
                    }
                    return;
                }
            }
        }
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
    boolean hasEnchanter() { return mob != null && inv[ENCHANTER] > 0; }

    boolean lendsEnchanter(BlockPos p) { return hasEnchanter() && mob.blockPosition().distSqr(p) <= 256; }

    private boolean weaponNeedsEnchant() {
        return zombie ? sword >= (elite() ? 4 : 3) && sharpness == 0 : bow > 0 && power == 0;
    }

    private int armorToEnchant() {
        for (int a = 0; a < 4; a++) if (armor[a] >= (elite() ? 2 : 1) && prot[a] == 0) return a;
        return -1;
    }

    /** 経験値10と ラピス3 で1回。apply=false は確認だけ */
    private boolean enchant(boolean apply) {
        if (xp < 10 || inv[LAPIS] < 3) return false;
        boolean weapon = weaponNeedsEnchant();
        int piece = armorToEnchant();
        boolean digger = pick == 4 && efficiency == 0;
        if (!weapon && piece < 0 && !digger) return false;
        if (apply) {
            xp -= 10;
            inv[LAPIS] -= 3;
            int lv = 1 + mob.getRandom().nextInt(3);
            if (weapon && zombie) sharpness = lv;
            else if (weapon) power = lv;
            else if (piece >= 0) prot[piece] = lv;
            else efficiency = lv + 1;
        }
        return true;
    }

    private boolean nextRecipe(ServerLevel level, boolean craft) {
        // 1. 最初の道具とかまど
        if (pick == 0) return make(craft, PLANKS, 3, STICK, 2, () -> pick = 1);
        if (pick == 1 && has(COBBLE, 3, STICK, 2)) return make(craft, COBBLE, 3, STICK, 2, () -> pick = 2);
        if (inv[FURNACE] == 0 && inv[COBBLE] >= 8) return make(craft, COBBLE, 8, COBBLE, 0, () -> inv[FURNACE]++);

        // 2. 武器 (ダイヤ > 鉄 > 石)
        if (!miner() && sword < 4 && has(DIAMOND, 2, STICK, 1))
            return make(craft, DIAMOND, 2, STICK, 1, () -> { sword = 4; sharpness = 0; });
        if (!miner() && sword < 3 && has(IRON, 2, STICK, 1)) return make(craft, IRON, 2, STICK, 1, () -> { sword = 3; sharpness = 0; });
        if (!miner() && sword < 2 && has(COBBLE, 2, STICK, 1)) return make(craft, COBBLE, 2, STICK, 1, () -> sword = 2);
        if (!zombie && bow == 0 && has(STICK, 3, PLANKS, 3)) return make(craft, STICK, 3, PLANKS, 3, () -> bow = 1);
        if (!zombie && bow > 0 && inv[ARROW] < 16 && has(COBBLE, 1, STICK, 1))
            return make(craft, COBBLE, 1, STICK, 1, () -> inv[ARROW] += 4);

        // 3. 防具4部位 (精鋭はダイヤ優先)
        for (int i = 0; i < 4 && !miner(); i++) {
            final int a = i;
            if (armor[a] < 2 && inv[DIAMOND] >= ARMOR_COST[a])
                return make(craft, DIAMOND, ARMOR_COST[a], DIAMOND, 0, () -> { armor[a] = 2; prot[a] = 0; });
            if (armor[a] == 0 && inv[IRON] >= ARMOR_COST[a])
                return make(craft, IRON, ARMOR_COST[a], IRON, 0, () -> armor[a] = 1);
        }

        // 肉を焼く
        if (inv[FURNACE] > 0 && beef > 0 && (inv[COAL] > 0 || inv[PLANKS] > 0)) {
            int fuel = inv[COAL] > 0 ? COAL : PLANKS;
            return make(craft, fuel, 1, fuel, 0, () -> { beef--; steak++; });
        }

        // 4. 精錬
        if (inv[FURNACE] > 0 && inv[RAW_IRON] > 0 && (inv[COAL] > 0 || inv[PLANKS] > 0)) {
            int fuel = inv[COAL] > 0 ? COAL : PLANKS;
            return make(craft, RAW_IRON, 1, fuel, 1, () -> inv[IRON]++);
        }

        // 5. 道具 (精鋭はダイヤを掘るために鉄ツルハシが必要)
        if (pick == 2 && has(IRON, 3, STICK, 2)) return make(craft, IRON, 3, STICK, 2, () -> pick = 3);
        if ((elite() || miner()) && pick == 3 && has(DIAMOND, 3, STICK, 2)) return make(craft, DIAMOND, 3, STICK, 2, () -> pick = 4);
        if (axe < 2 && has(COBBLE, 3, STICK, 2)) return make(craft, COBBLE, 3, STICK, 2, () -> axe = 2);

        // 6. 水バケツ(全員)とエンチャント台(精鋭のみ)
        if (!miner() && inv[BUCKET] == 0 && inv[IRON] >= 3) return make(craft, IRON, 3, IRON, 0, () -> inv[BUCKET]++);
        if (!elite()) return false;
        if (inv[PAPER] < 3 && inv[CANE] >= 3) return make(craft, CANE, 3, CANE, 0, () -> inv[PAPER] += 3);
        if (inv[BOOK] == 0 && has(PAPER, 3, LEATHER, 1)) return make(craft, PAPER, 3, LEATHER, 1, () -> inv[BOOK]++);
        if (inv[ENCHANTER] == 0 && has(DIAMOND, 2, OBSIDIAN, 4))
            return make(craft, DIAMOND, 2, OBSIDIAN, 4, () -> inv[ENCHANTER]++);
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
        if (items == SWORDS && tier >= 3 && sharpness > 0) stack.enchant(holder(level, Enchantments.SHARPNESS), sharpness);
        return stack;
    }

    private ItemStack bowStack(ServerLevel level) {
        if (bow == 0) return ItemStack.EMPTY;
        ItemStack stack = new ItemStack(Items.BOW);
        if (power > 0) stack.enchant(holder(level, Enchantments.POWER), power);
        return stack;
    }

    private ItemStack armorStack(ServerLevel level, int a) {
        if (miner()) { // 常に金一式(ダメージ軽減V)
            Item[] gold = {Items.GOLDEN_CHESTPLATE, Items.GOLDEN_LEGGINGS, Items.GOLDEN_HELMET, Items.GOLDEN_BOOTS};
            ItemStack stack = new ItemStack(gold[a]);
            stack.enchant(holder(level, Enchantments.PROTECTION), 5);
            return stack;
        }
        if (armor[a] == 0) return ItemStack.EMPTY;
        ItemStack stack = new ItemStack(ARMOR[a][armor[a]]);
        if (prot[a] > 0) stack.enchant(holder(level, Enchantments.PROTECTION), prot[a]);
        return stack;
    }

    private void equip(ServerLevel level) {
        mob.setItemSlot(EquipmentSlot.MAINHAND, !zombie && bow > 0 ? bowStack(level) : tool(level, SWORDS, sword));
        for (int a = 0; a < 4; a++) mob.setItemSlot(SLOTS[a], armorStack(level, a));
        for (EquipmentSlot slot : EquipmentSlot.values()) mob.setDropChance(slot, 0); // 落とす処理は自前
    }
}
