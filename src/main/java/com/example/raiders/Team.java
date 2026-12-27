package com.example.raiders;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;

/** 部隊全体の管理: 出現、撤退、常時読み込み、保存 */
public class Team {
    static final int RESPAWN_TICKS = 20 * 30;
    private static final int APPEAR_TICKS = 20 * 60;

    private final List<Raider> raiders = new ArrayList<>();
    private final Set<Chunk> forced = new HashSet<>();
    private BlockPos base;
    private int elapsed;
    private BlockPos lastOverworld; // プレイヤーが地上で最後にいた場所
    private int threshold = 3;
    boolean retreating;

    private record Chunk(int dim, int x, int z) {}
    private record Spot(int dim, BlockPos pos) {}
    private record Gate(BlockPos from, BlockPos to) {}
    private final Map<UUID, Spot> lastSpots = new HashMap<>(); // 各プレイヤーの直前の場所
    private final Map<Integer, Gate> gates = new HashMap<>(); // 次元を移動した場所

    private static Path file(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("raiders.properties");
    }

    boolean hasEnchanter() { return raiders.stream().anyMatch(Raider::hasEnchanter); }

    boolean enchanterNear(BlockPos p) { return raiders.stream().anyMatch(r -> r.lendsEnchanter(p)); }

    void load(MinecraftServer server) {
        raiders.clear();
        forced.clear();
        lastSpots.clear();
        gates.clear();
        lastOverworld = null;
        base = null;
        elapsed = 0;
        retreating = false;
        Path path = file(server);
        if (!Files.exists(path)) return;
        Properties data = new Properties();
        try (Reader in = Files.newBufferedReader(path)) {
            data.load(in);
        } catch (IOException e) {
            throw new IllegalStateException("raiders.properties を読み込めません", e);
        }
        elapsed = Integer.parseInt(data.getProperty("elapsed", "0"));
        threshold = Integer.parseInt(data.getProperty("threshold", "3"));
        retreating = Boolean.parseBoolean(data.getProperty("retreating", "false"));
        if (!data.containsKey("base")) return;
        base = BlockPos.of(Long.parseLong(data.getProperty("base")));
        for (int i = 0; i < 16; i++) {
            Raider r = new Raider(this, i, i < 10 || i == 15);
            r.load(data.getProperty("r" + i));
            raiders.add(r);
        }
    }

    private void save(MinecraftServer server) {
        Properties data = new Properties();
        data.setProperty("elapsed", "" + elapsed);
        data.setProperty("threshold", "" + threshold);
        data.setProperty("retreating", "" + retreating);
        if (base != null) {
            data.setProperty("base", "" + base.asLong());
            for (int i = 0; i < raiders.size(); i++) data.setProperty("r" + i, raiders.get(i).save());
        }
        try (Writer out = Files.newBufferedWriter(file(server))) {
            data.store(out, "raiders");
        } catch (IOException e) {
            System.err.println("[raiders] 保存に失敗: " + e);
        }
    }

    void stop(MinecraftServer server) {
        save(server);
        for (Raider r : raiders) r.discard(world(server, r.dim()));
        for (Chunk c : forced) world(server, c.dim()).setChunkForced(c.x(), c.z(), false);
        forced.clear();
        raiders.clear();
    }

    void tick(MinecraftServer server) {
        ServerLevel level = server.overworld();
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        if (players.isEmpty() || level.getDifficulty() == Difficulty.PEACEFUL) return;
        elapsed++;
        if (base == null) {
            if (elapsed < APPEAR_TICKS) return;
            if (!appear(level, players)) return;
            say(server, "どこかで何かが動き出した…");
        }
        trackPlayers(server, players);
        for (ServerPlayer p : players)
            if (p.level() == level && p.isAlive() && !p.isSpectator()) lastOverworld = p.blockPosition();
        if (raiders.stream().anyMatch(Raider::aboutToRespawn)) keepBaseNear(level);
        if (elapsed % 100 == 0 && players.stream().anyMatch(p -> p.level() == level)) recallFar(level);
        if (elapsed % 10 == 0) updateChunks(server);
        for (Raider r : raiders) {
            ServerLevel here = world(server, r.dim());
            ServerPlayer target = nearestPlayer(here, players);
            r.tick(here, target, base);
            if (r.dim() == 1) r.follow(here, null, null, 0); // ネザーに残っている兵は拠点へ戻す
            else if (target == null && r.isDeployed() && !retreating) chase(server, here, r, players);
            else r.stopFollowing();
        }
        if (elapsed % 100 == 0 && raiders.size() == 16) { // 5秒ごとに資材を配る。精鋭が先
            Raider miner = raiders.get(15);
            for (int i = 0; i < 15; i += 3) miner.supply(raiders.get(i));
            for (int i = 0; i < 15; i++) miner.supply(raiders.get(i));
        }
        updateRetreat(server, level);
        if (elapsed % 1200 == 0) save(server);
    }

    private boolean appear(ServerLevel level, List<ServerPlayer> players) {
        ServerPlayer player = players.stream().filter(p -> p.level() == level).findFirst().orElse(null);
        if (player == null) return false;
        double angle = level.getRandom().nextDouble() * Math.PI * 2;
        int x = player.getBlockX() + (int) (Math.cos(angle) * 96);
        int z = player.getBlockZ() + (int) (Math.sin(angle) * 96);
        level.getChunk(x >> 4, z >> 4);
        base = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
        for (int i = 0; i < 16; i++) raiders.add(new Raider(this, i, i < 10 || i == 15));
        return true;
    }

    /** 生存が1〜3体まで減ったら撤退し、10体以上に戻ったら再び攻める */
    private void updateRetreat(MinecraftServer server, ServerLevel level) {
        long alive = raiders.stream().filter(r -> r.isAlive() && !r.miner()).count();
        if (!retreating && alive >= 1 && alive <= threshold) {
            retreating = true;
            say(server, "襲撃部隊が撤退していく…");
        } else if (retreating && alive >= 10) {
            retreating = false;
            threshold = 1 + level.getRandom().nextInt(3);
        }
    }

    /** 復活地点は必ずプレイヤーから500ブロック以内。離れすぎたら拠点を約200ブロック先へ移す */
    private void keepBaseNear(ServerLevel level) {
        if (lastOverworld == null) return;
        double dx = base.getX() - lastOverworld.getX(), dz = base.getZ() - lastOverworld.getZ();
        if (dx * dx + dz * dz <= 490 * 490) return; // 出現位置のずれの分だけ余裕を持たせる
        double angle = level.getRandom().nextDouble() * Math.PI * 2;
        int x = lastOverworld.getX() + (int) (Math.cos(angle) * 200);
        int z = lastOverworld.getZ() + (int) (Math.sin(angle) * 200);
        level.getChunk(x >> 4, z >> 4);
        base = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
    }

    /** 1000ブロック以上離れた兵は、プレイヤーから250〜600ブロックの地上へ移す */
    private void recallFar(ServerLevel level) {
        if (lastOverworld == null || raiders.stream().noneMatch(r -> r.tooFar(lastOverworld))) return;
        double dx = base.getX() - lastOverworld.getX(), dz = base.getZ() - lastOverworld.getZ();
        double d = Math.sqrt(dx * dx + dz * dz);
        if (d < 260 || d > 590) newBase(level, 300 + level.getRandom().nextInt(250));
        for (Raider r : raiders)
            if (r.tooFar(lastOverworld)) r.relocate(level);
    }

    private void newBase(ServerLevel level, int distance) {
        double angle = level.getRandom().nextDouble() * Math.PI * 2;
        int x = lastOverworld.getX() + (int) (Math.cos(angle) * distance);
        int z = lastOverworld.getZ() + (int) (Math.sin(angle) * distance);
        level.getChunk(x >> 4, z >> 4);
        base = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
    }

    private static void say(MinecraftServer server, String text) {
        server.getPlayerList().broadcastSystemMessage(Component.literal(text), false);
    }

    private ServerPlayer nearestPlayer(ServerLevel level, List<ServerPlayer> players) {
        ServerPlayer best = null;
        double bestDist = Double.MAX_VALUE;
        for (ServerPlayer p : players) {
            if (p.level() != level || p.isSpectator() || !p.isAlive()) continue;
            double d = p.blockPosition().distSqr(base);
            if (d < bestDist) { best = p; bestDist = d; }
        }
        return best;
    }

    private static ServerLevel world(MinecraftServer server, int dim) {
        ServerLevel level = dim == 1 ? server.getLevel(Level.NETHER) : dim == 2 ? server.getLevel(Level.END) : null;
        return level != null ? level : server.overworld();
    }

    private static int dimOf(MinecraftServer server, ServerPlayer p) {
        return p.level() == world(server, 1) ? 1 : p.level() == world(server, 2) ? 2 : 0;
    }

    /** プレイヤーが次元を移動した場所を覚える */
    private void trackPlayers(MinecraftServer server, List<ServerPlayer> players) {
        for (ServerPlayer p : players) {
            if (!p.isAlive()) { // 死んで戻った場合は移動扱いにしない
                lastSpots.remove(p.getUUID());
                continue;
            }
            Spot now = new Spot(dimOf(server, p), p.blockPosition());
            Spot before = lastSpots.put(p.getUUID(), now);
            if (before != null && before.dim() != now.dim())
                gates.put(before.dim() * 3 + now.dim(), new Gate(before.pos(), now.pos()));
        }
    }

    private void chase(MinecraftServer server, ServerLevel here, Raider r, List<ServerPlayer> players) {
        ServerPlayer p = players.stream().filter(q -> q.isAlive() && !q.isSpectator()).findFirst().orElse(null);
        if (p == null || dimOf(server, p) == r.dim()) return;
        int to = dimOf(server, p);
        if (to == 1) { // ネザーへは追わない
            r.stopFollowing();
            return;
        }
        Gate gate = gates.get(r.dim() * 3 + to);
        if (gate == null && r.dim() != 0 && to != 0) { // ネザーとエンドの間は地上を経由
            to = 0;
            gate = gates.get(r.dim() * 3);
        }
        if (gate != null) r.follow(here, gate.from(), gate.to(), to);
        else r.follow(here, null, to == 0 ? null : p.blockPosition(), to); // 道が不明なら少し待って移動
    }

    /** 各メンバーの周囲3x3チャンクを強制読み込みして、遠くでも動けるようにする */
    private void updateChunks(MinecraftServer server) {
        Set<Chunk> wanted = new HashSet<>();
        for (Raider r : raiders) {
            BlockPos p = r.position(base);
            for (int dx = -1; dx <= 1; dx++)
                for (int dz = -1; dz <= 1; dz++)
                    wanted.add(new Chunk(r.dim(), (p.getX() >> 4) + dx, (p.getZ() >> 4) + dz));
        }
        for (Chunk c : wanted)
            if (!forced.contains(c) && world(server, c.dim()).setChunkForced(c.x(), c.z(), true)) forced.add(c);
        forced.removeIf(c -> {
            if (wanted.contains(c)) return false;
            world(server, c.dim()).setChunkForced(c.x(), c.z(), false);
            return true;
        });
    }
}
