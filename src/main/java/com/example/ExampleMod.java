package com.example;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** AI Buddy - ผู้ช่วยพูดไทย (Fabric 1.21.11, Mojang mappings). พิมพ์แชทขึ้นต้นด้วย "บอท" */
public class ExampleMod implements ModInitializer {

    public static final String MOD_ID = "modid";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }

    static final boolean ALLOW_GIVE = true; // เปิด/ปิดคำสั่ง "บอท ขอ ..." (สร้างของให้)
    static final Set<UUID> GUARD_OFF = new HashSet<>();

    static final Map<String, String> STRUCT = new LinkedHashMap<>();
    static final Map<String, String> BLOCKS = new LinkedHashMap<>();
    static final Map<String, String> ITEMS = new LinkedHashMap<>();

    static {
        STRUCT.put("ป้อมนรก", "minecraft:fortress");
        STRUCT.put("เนเธอร์ฟอร์เทรส", "minecraft:fortress");
        STRUCT.put("บาสเตี้ยน", "minecraft:bastion_remnant");
        STRUCT.put("บาสเตียน", "minecraft:bastion_remnant");
        STRUCT.put("สตรอง", "minecraft:stronghold");
        STRUCT.put("ป้อมปราการ", "minecraft:stronghold");
        STRUCT.put("พอร์ทัลเอนด์", "minecraft:stronghold");
        STRUCT.put("เมืองเอนด์", "minecraft:end_city");
        STRUCT.put("เรือเอนด์", "minecraft:end_city");
        STRUCT.put("ปีก", "minecraft:end_city");
        STRUCT.put("เอลีตรา", "minecraft:end_city");
        STRUCT.put("หมู่บ้าน", "#minecraft:village");
        STRUCT.put("คฤหาสน์", "minecraft:mansion");
        STRUCT.put("วิหารใต้น้ำ", "minecraft:monument");
        STRUCT.put("เมืองโบราณ", "minecraft:ancient_city");
        STRUCT.put("ห้องทดลอง", "minecraft:trial_chambers");
        STRUCT.put("ปิรามิด", "minecraft:desert_pyramid");
        STRUCT.put("ซากเรือ", "minecraft:shipwreck");

        BLOCKS.put("เพชร", "diamond");
        BLOCKS.put("ทองแดง", "copper");
        BLOCKS.put("ทอง", "gold");
        BLOCKS.put("เหล็ก", "iron");
        BLOCKS.put("ถ่าน", "coal");
        BLOCKS.put("มรกต", "emerald");
        BLOCKS.put("ลาพิส", "lapis");
        BLOCKS.put("เรดสโตน", "redstone");
        BLOCKS.put("เศษโบราณ", "ancient_debris");
        BLOCKS.put("ควอตซ์", "quartz");
        BLOCKS.put("หีบ", "chest");
        BLOCKS.put("เตียง", "bed");
        BLOCKS.put("ลาวา", "lava");
        BLOCKS.put("สปอว์นเนอร์", "spawner");

        ITEMS.put("เพชร", "diamond");
        ITEMS.put("ทอง", "gold_ingot");
        ITEMS.put("เหล็ก", "iron_ingot");
        ITEMS.put("ถ่าน", "coal");
        ITEMS.put("มรกต", "emerald");
        ITEMS.put("ไม้", "oak_log");
        ITEMS.put("อาหาร", "cooked_beef");
        ITEMS.put("ดาบ", "diamond_sword");
        ITEMS.put("ขวาน", "diamond_axe");
        ITEMS.put("พลั่ว", "diamond_shovel");
        ITEMS.put("อีเธอร์", "ender_pearl");
        ITEMS.put("เพิร์ล", "ender_pearl");
        ITEMS.put("เบลซ", "blaze_rod");
        ITEMS.put("ตาเอนเดอร์", "ender_eye");
        ITEMS.put("ปีก", "elytra");
        ITEMS.put("ธนู", "bow");
        ITEMS.put("ลูกธนู", "arrow");
        ITEMS.put("เกราะ", "diamond_chestplate");
        ITEMS.put("โอบซิเดียน", "obsidian");
        ITEMS.put("น้ำ", "water_bucket");
        ITEMS.put("ทอทีม", "totem_of_undying");
    }

    @Override
    public void onInitialize() {
        ensureCfg();
        ServerMessageEvents.CHAT_MESSAGE.register((msg, sender, params) -> {
            String t = msg.signedContent().trim();
            if (t.startsWith("บอท")) {
                handle(sender, t.substring(3).trim());
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                try { tickBot(server, p); } catch (Exception ex) { LOGGER.warn("bot tick error", ex); }
            }
        });
    }

    // ---------- ผู้เล่นปลอม (Mannequin สกินเริ่มต้น) ตามติด ปกป้อง ขุด ตัดไม้ ----------
    static class Bot {
        UUID id;
        Deque<BlockPos> targets = new ArrayDeque<>();
        BlockPos digging;
        BlockPos blocker;
        int progress, stuck, pullLeft;
        Map<String, Integer> rank = new HashMap<>();
    }

    static final Map<UUID, Bot> BOTS = new HashMap<>();

    static Entity findEntity(MinecraftServer s, UUID id) {
        for (ServerLevel l : s.getAllLevels()) {
            Entity e = l.getEntity(id);
            if (e != null) return e;
        }
        return null;
    }

    static boolean solid(ServerLevel lv, BlockPos p) {
        return !lv.getBlockState(p).getCollisionShape(lv, p).isEmpty();
    }

    static Bot spawnBot(ServerPlayer p) {
        ServerLevel lv = (ServerLevel) p.level();
        UUID id = UUID.randomUUID();
        long m = id.getMostSignificantBits(), l = id.getLeastSignificantBits();
        String uuidNbt = "[I;" + (int) (m >> 32) + "," + (int) m + "," + (int) (l >> 32) + "," + (int) l + "]";
        double x = Math.floor(p.getX()) + 1.5, y = Math.floor(p.getY()), z = Math.floor(p.getZ()) + 1.5;
        run(p, "summon minecraft:mannequin " + x + " " + y + " " + z
                + " {UUID:" + uuidNbt + ",NoGravity:1b,Invulnerable:1b,CustomName:{text:\"AI\"},"
                + "CustomNameVisible:1b,hide_description:1b}", true);
        Entity e = lv.getEntity(id);
        if (e == null) {
            say(p, "สร้างตัวละครไม่สำเร็จ (ดูข้อความ error ด้านบน)");
            return null;
        }
        Bot b = new Bot();
        b.id = id;
        BOTS.put(p.getUUID(), b);
        return b;
    }

    static void face(Entity e, double tx, double ty, double tz) {
        double dx = tx - e.getX(), dz = tz - e.getZ(), dy = ty - (e.getY() + 1.6);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        e.setYRot(yaw);
        e.setXRot(pitch);
        if (e instanceof LivingEntity le) le.setYHeadRot(yaw);
    }

    /** เดินไปทาง (tx,tz) 1 สเต็ป คืน true ถ้าขยับได้ ถ้า dig=true แล้วถูกบล็อกจะตั้ง b.blocker */
    static boolean walk(ServerLevel lv, Entity e, Bot b, double tx, double tz, double speed, boolean dig) {
        double dx = tx - e.getX(), dz = tz - e.getZ();
        double d = Math.sqrt(dx * dx + dz * dz);
        if (d < 0.05) return false;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        e.setYRot(yaw);
        e.setXRot(0);
        if (e instanceof LivingEntity le) le.setYHeadRot(yaw);
        double step = Math.min(speed, d);
        double nx = e.getX() + dx / d * step, nz = e.getZ() + dz / d * step;
        double ny = Math.floor(e.getY() + 0.01);
        BlockPos feet = BlockPos.containing(nx, ny, nz);
        boolean f = solid(lv, feet), h = solid(lv, feet.above());
        if (f || h) {
            if (f && !h && !solid(lv, feet.above(2))) {
                ny += 1; // ก้าวขึ้นบล็อกเดียว
            } else if (dig) {
                b.blocker = f ? feet : feet.above();
                return false;
            } else {
                return false;
            }
        }
        e.setPos(nx, ny, nz);
        return true;
    }

    /** แรงโน้มถ่วงแบบง่าย: ถ้าใต้เท้าว่างให้ตกลง 1 บล็อก */
    static void settle(ServerLevel lv, Entity e) {
        BlockPos under = BlockPos.containing(e.getX(), Math.floor(e.getY() + 0.01) - 1, e.getZ());
        if (!solid(lv, under)) {
            e.setPos(e.getX(), Math.floor(e.getY() + 0.01) - 1, e.getZ());
        }
    }

    static void pull(ServerLevel lv, Entity e, ServerPlayer p) {
        for (ItemEntity ie : lv.getEntitiesOfClass(ItemEntity.class, e.getBoundingBox().inflate(6))) {
            ie.setPos(p.getX(), p.getY(), p.getZ());
        }
    }

    static boolean guard(ServerPlayer p, ServerLevel lv, Bot b, Entity e, long tick) {
        Mob best = null;
        double bd = 1e9;
        for (Mob m : lv.getEntitiesOfClass(Mob.class, e.getBoundingBox().inflate(12),
                m -> m instanceof Enemy && m.isAlive() && m.distanceToSqr(p) < 400)) {
            double dd = m.distanceToSqr(e);
            if (dd < bd) { bd = dd; best = m; }
        }
        if (best == null) return false;
        double d = Math.sqrt(bd);
        face(e, best.getX(), best.getY() + 1.0, best.getZ());
        if (d <= 3.5) {
            if (tick % 10 == 0) {
                if (e instanceof LivingEntity le) le.swing(InteractionHand.MAIN_HAND);
                run(p, "damage " + best.getUUID() + " 5 minecraft:mob_attack by " + b.id, false);
            }
        } else if (b.targets.isEmpty()) {
            walk(lv, e, b, best.getX(), best.getZ(), 0.25, false);
        }
        return true;
    }

    static void mine(ServerPlayer p, ServerLevel lv, Bot b, Entity e, BlockPos pos) {
        var st = lv.getBlockState(pos);
        float h = st.getDestroySpeed(lv, pos);
        if (h < 0) { // ขุดไม่ได้ (เช่น บีดร็อก)
            b.targets.remove(pos);
            b.blocker = null;
            return;
        }
        if (b.digging == null || !b.digging.equals(pos)) { b.digging = pos; b.progress = 0; }
        Vec3 c = Vec3.atCenterOf(pos);
        face(e, c.x, c.y, c.z);
        b.progress++;
        if (b.progress % 6 == 1 && e instanceof LivingEntity le) le.swing(InteractionHand.MAIN_HAND);
        int need = (int) Math.min(80, 6 + h * 8);
        if (b.progress >= need) {
            run(p, "setblock " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " minecraft:air destroy", false);
            b.digging = null;
            b.progress = 0;
            b.blocker = null;
        }
    }

    static void workTick(ServerPlayer p, ServerLevel lv, Bot b, Entity e) {
        BlockPos t = b.targets.peekFirst();
        while (t != null && lv.getBlockState(t).isAir()) {
            b.targets.pollFirst();
            t = b.targets.peekFirst();
            b.digging = null;
        }
        if (t == null) {
            say(p, "เสร็จแล้ว!");
            b.pullLeft = 40;
            return;
        }
        Vec3 eye = new Vec3(e.getX(), e.getY() + 1.6, e.getZ());
        Vec3 c = Vec3.atCenterOf(t);
        double hd = Math.hypot(c.x - e.getX(), c.z - e.getZ());
        BlockPos work = null;
        if (eye.distanceTo(c) <= 4.8) {
            work = t;
        } else if (hd <= 2.5 && c.y > eye.y) { // สูงเกินเอื้อม ข้าม
            b.targets.pollFirst();
            return;
        } else if (hd <= 2.5) { // เป้าหมายอยู่ลึกลงไป ขุดลงใต้เท้า
            BlockPos under = BlockPos.containing(e.getX(), Math.floor(e.getY() + 0.01) - 1, e.getZ());
            if (solid(lv, under)) work = under;
            else b.stuck = 0;
        } else {
            boolean moved = walk(lv, e, b, c.x, c.z, 0.2, true);
            if (moved) { b.stuck = 0; b.blocker = null; }
            else if (b.blocker != null) work = b.blocker;
            else if (++b.stuck > 100) {
                say(p, "ไปไม่ถึงเป้าหมาย เลยหยุดก่อน");
                b.targets.clear();
                return;
            }
        }
        if (work != null) mine(p, lv, b, e, work);
    }

    static void tickBot(MinecraftServer s, ServerPlayer p) {
        Bot b = BOTS.get(p.getUUID());
        if (b == null) return;
        ServerLevel pl = (ServerLevel) p.level();
        Entity e = findEntity(s, b.id);
        if (e == null || e.level() != pl) { // ตามข้ามมิติ
            if (e != null) e.discard();
            BOTS.remove(p.getUUID());
            spawnBot(p);
            return;
        }
        long tick = s.getTickCount();
        settle(pl, e);
        boolean busy = false;
        if (!GUARD_OFF.contains(p.getUUID())) busy = guard(p, pl, b, e, tick);
        if (!b.targets.isEmpty()) {
            if (!busy) workTick(p, pl, b, e);
            if (tick % 5 == 0) pull(pl, e, p);
            return;
        }
        if (b.pullLeft > 0) {
            b.pullLeft--;
            if (tick % 5 == 0) pull(pl, e, p);
        }
        if (busy) return;
        double dist = e.distanceTo(p);
        if (dist > 40) {
            e.setPos(Math.floor(p.getX()) + 1.5, Math.floor(p.getY()), Math.floor(p.getZ()) + 1.5);
        } else if (dist > 3.5) {
            boolean moved = walk(pl, e, b, p.getX(), p.getZ(), dist > 10 ? 0.3 : 0.2, false);
            if (moved) b.stuck = 0;
            else if (++b.stuck > 60) {
                b.stuck = 0;
                e.setPos(Math.floor(p.getX()) + 1.5, Math.floor(p.getY()), Math.floor(p.getZ()) + 1.5);
            }
        } else {
            face(e, p.getX(), p.getEyeY(), p.getZ());
        }
    }

    static boolean matches(ServerLevel lv, BlockPos q, String kw) {
        var st = lv.getBlockState(q);
        if (st.isAir()) return false;
        return BuiltInRegistries.BLOCK.getKey(st.getBlock()).getPath().contains(kw);
    }

    static BlockPos nearest(ServerLevel lv, BlockPos o, String kw, int r) {
        BlockPos best = null;
        double bd = 1e18;
        for (BlockPos q : BlockPos.betweenClosed(o.offset(-r, -r, -r), o.offset(r, r, r))) {
            if (matches(lv, q, kw)) {
                double d = q.distSqr(o);
                if (d < bd) { bd = d; best = q.immutable(); }
            }
        }
        return best;
    }

    static void startBreak(ServerPlayer p, ServerLevel lv, String kw, boolean tree) {
        Bot b = BOTS.get(p.getUUID());
        if (b == null || findEntity(lv.getServer(), b.id) == null) {
            b = spawnBot(p);
            if (b == null) return;
        }
        BlockPos start = nearest(lv, p.blockPosition(), kw, 24);
        if (start == null) { say(p, "ไม่เจอ \"" + kw + "\" ในรัศมี 24 บล็อก"); return; }
        List<BlockPos> found = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        Deque<BlockPos> q = new ArrayDeque<>();
        q.add(start);
        seen.add(start);
        int cap = tree ? 80 : 40;
        while (!q.isEmpty() && found.size() < cap) {
            BlockPos c = q.poll();
            found.add(c);
            for (int dx = -1; dx <= 1; dx++)
                for (int dy = -1; dy <= 1; dy++)
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        BlockPos n = c.offset(dx, dy, dz);
                        if (seen.add(n) && matches(lv, n, kw)) q.add(n);
                    }
        }
        if (tree) found.sort(Comparator.comparingInt(BlockPos::getY));
        b.targets = new ArrayDeque<>(found);
        b.digging = null;
        b.blocker = null;
        b.progress = 0;
        b.stuck = 0;
        say(p, "ไปเลย! เจอ " + found.size() + " บล็อกที่จะ" + (tree ? "ตัด" : "ขุด"));
    }

    // ---------- คราฟของ + ใส่เกราะ (ใช้วัตถุดิบจากกระเป๋าของผู้เล่น) ----------
    static final Map<String, String> TIERS = new LinkedHashMap<>();
    static final Map<String, String> MAT = new HashMap<>();
    static final Map<String, String> PREFIX = new HashMap<>();
    static final Map<String, Integer> RANK = new HashMap<>();
    static final Map<String, Integer> COST = new HashMap<>();
    static final Map<String, Integer> STICKS = new HashMap<>();
    static final Map<String, String> SLOT = new HashMap<>();
    static final List<String[]> KINDS = new ArrayList<>();
    static final List<String> ARMOR_KINDS = List.of("helmet", "chestplate", "leggings", "boots");

    static {
        TIERS.put("เหล็ก", "iron");
        TIERS.put("เพชร", "diamond");
        TIERS.put("ทอง", "gold");
        TIERS.put("หิน", "stone");
        TIERS.put("ไม้", "wood");
        MAT.put("wood", "#minecraft:planks");
        MAT.put("stone", "minecraft:cobblestone");
        MAT.put("iron", "minecraft:iron_ingot");
        MAT.put("gold", "minecraft:gold_ingot");
        MAT.put("diamond", "minecraft:diamond");
        PREFIX.put("wood", "wooden");
        PREFIX.put("stone", "stone");
        PREFIX.put("iron", "iron");
        PREFIX.put("gold", "golden");
        PREFIX.put("diamond", "diamond");
        RANK.put("gold", 1); RANK.put("iron", 2); RANK.put("diamond", 3);
        COST.put("sword", 2); COST.put("axe", 3); COST.put("pickaxe", 3); COST.put("shovel", 1); COST.put("hoe", 2);
        COST.put("helmet", 5); COST.put("chestplate", 8); COST.put("leggings", 7); COST.put("boots", 4);
        STICKS.put("sword", 1); STICKS.put("axe", 2); STICKS.put("pickaxe", 2); STICKS.put("shovel", 2); STICKS.put("hoe", 2);
        SLOT.put("helmet", "armor.head"); SLOT.put("chestplate", "armor.chest");
        SLOT.put("leggings", "armor.legs"); SLOT.put("boots", "armor.feet");
        KINDS.add(new String[]{"ที่ขุด", "pickaxe"});
        KINDS.add(new String[]{"พิค", "pickaxe"});
        KINDS.add(new String[]{"พิก", "pickaxe"});
        KINDS.add(new String[]{"จอบ", "hoe"});
        KINDS.add(new String[]{"ขวาน", "axe"});
        KINDS.add(new String[]{"ดาบ", "sword"});
        KINDS.add(new String[]{"พลั่ว", "shovel"});
        KINDS.add(new String[]{"หมวก", "helmet"});
        KINDS.add(new String[]{"เสื้อ", "chestplate"});
        KINDS.add(new String[]{"กางเกง", "leggings"});
        KINDS.add(new String[]{"รองเท้า", "boots"});
        KINDS.add(new String[]{"เกราะ", "chestplate"});
    }

    /** รันคำสั่งแบบเงียบ คืนค่าผลลัพธ์ของคำสั่ง (0 ถ้าล้มเหลว) */
    static int exec(ServerPlayer p, String cmd) {
        ServerLevel lv = (ServerLevel) p.level();
        MinecraftServer s = lv.getServer();
        CommandSource quiet = new CommandSource() {
            public void sendSystemMessage(Component c) { }
            public boolean acceptsSuccess() { return false; }
            public boolean acceptsFailure() { return false; }
            public boolean shouldInformAdmins() { return false; }
        };
        CommandSourceStack src = s.createCommandSourceStack()
                .withSource(quiet).withEntity(p).withPosition(p.position()).withLevel(lv);
        try {
            return s.getCommands().getDispatcher().execute(cmd, src);
        } catch (Exception e) {
            return 0;
        }
    }

    static int count(ServerPlayer p, String pred) {
        return exec(p, "clear " + p.getName().getString() + " " + pred + " 0");
    }

    static void take(ServerPlayer p, String pred, int n) {
        if (n > 0) exec(p, "clear " + p.getName().getString() + " " + pred + " " + n);
    }

    static void give(ServerPlayer p, String id, int n) {
        exec(p, "give " + p.getName().getString() + " minecraft:" + id + " " + n);
    }

    /** ใช้ไม้กระดาน/ไม้ท่อน/ไม้เท้า + วัสดุหลัก ถ้ามีครบ (แปลงไม้ท่อนเป็นกระดานและไม้เท้าให้เอง) */
    static boolean co
