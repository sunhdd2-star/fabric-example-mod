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
import net.minecraft.world.entity.Mob;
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
    static final Map<UUID, UUID> BUDDY = new HashMap<>();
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
            if (server.getTickCount() % 10 != 0) return;
            for (ServerPlayer p : server.getPlayerList().getPlayers()) tickBuddy(server, p);
        });
    }

    // ---------- ผู้ช่วยตามติด + ปกป้อง ----------
    static Mob findBuddy(MinecraftServer s, UUID id) {
        for (ServerLevel l : s.getAllLevels()) {
            Entity e = l.getEntity(id);
            if (e instanceof Mob m) return m;
        }
        return null;
    }

    static void spawnBuddy(ServerPlayer p) {
        ServerLevel lv = (ServerLevel) p.level();
        var g = EntityType.IRON_GOLEM.create(lv, EntitySpawnReason.COMMAND);
        if (g == null) return;
        g.setPlayerCreated(true); // ไม่ตีผู้เล่น
        g.setCustomName(Component.literal("AI ของ " + p.getName().getString()));
        g.setCustomNameVisible(true);
        g.setPersistenceRequired();
        g.setPos(p.getX() + 1.5, p.getY(), p.getZ() + 1.5);
        lv.addFreshEntity(g);
        BUDDY.put(p.getUUID(), g.getUUID());
    }

    static void tickBuddy(MinecraftServer s, ServerPlayer p) {
        UUID id = BUDDY.get(p.getUUID());
        if (id == null) return;
        ServerLevel pl = (ServerLevel) p.level();
        Mob b = findBuddy(s, id);
        if (b == null || b.level() != pl) { // ตามข้ามมิติ (นรก/เอนด์)
            if (b != null) b.discard();
            spawnBuddy(p);
            return;
        }
        float d = b.distanceTo(p);
        if (d > 24) {
            b.setPos(p.getX() + 1, p.getY(), p.getZ() + 1);
            b.getNavigation().stop();
        } else if (d > 5) {
            b.getNavigation().moveTo(p, 1.25);
        }
        if (!GUARD_OFF.contains(p.getUUID())) {
            Mob best = null;
            double bd = 1e9;
            for (Mob m : pl.getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(14),
                    m -> m instanceof Enemy && m.isAlive())) {
                double dd = m.distanceToSqr(p);
                if (dd < bd) { bd = dd; best = m; }
            }
            if (best != null) b.setTarget(best);
        }
    }


    // ---------- Gemini (ตัวเลือก: ต้องใส่ API key ใน config/aibuddy.txt) ----------
    static final HttpClient HTTP = HttpClient.newHttpClient();

    static Path cfgPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("aibuddy.txt");
    }

    static void ensureCfg() {
        try {
            Path f = cfgPath();
            if (!Files.exists(f)) {
                Files.writeString(f, "ใส่_API_KEY_ตรงนี้\ngemini-2.5-flash-lite\n", StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            LOGGER.warn("สร้างไฟล์ตั้งค่าไม่ได้", e);
        }
    }

    /** คืน [key, model] หรือ null ถ้ายังไม่ได้ใส่ key */
    static String[] loadCfg() {
        try {
            List<String> lines = Files.readAllLines(cfgPath(), StandardCharsets.UTF_8);
            if (lines.isEmpty()) return null;
            String key = lines.get(0).trim();
            if (key.isEmpty() || key.startsWith("ใส่_")) return null;
            String model = lines.size() > 1 && !lines.get(1).trim().isEmpty()
                    ? lines.get(1).trim() : "gemini-2.5-flash-lite";
            return new String[]{key, model};
        } catch (Exception e) {
            return null;
        }
    }

    static void askGemini(ServerPlayer p, String text) {
        MinecraftServer s = ((ServerLevel) p.level()).getServer();
        String[] cfg = loadCfg();
        if (cfg == null) {
            say(p, "ยังไม่ได้ใส่ API key ในไฟล์ config/aibuddy.txt (บรรทัดแรกคือ key)");
            return;
        }
        try {
            String sys = "คุณคือผู้ช่วยในเกม Minecraft ตอบภาษาไทย สั้นๆ ไม่เกิน 3 ประโยค ไม่ใช้ markdown";
            JsonObject body = new JsonObject();
            JsonObject si = new JsonObject();
            JsonArray sp = new JsonArray();
            JsonObject spt = new JsonObject();
            spt.addProperty("text", sys);
            sp.add(spt);
            si.add("parts", sp);
            body.add("system_instruction", si);
            JsonArray contents = new JsonArray();
            JsonObject c = new JsonObject();
            c.addProperty("role", "user");
            JsonArray parts = new JsonArray();
            JsonObject pt = new JsonObject();
            pt.addProperty("text", text);
            parts.add(pt);
            c.add("parts", parts);
            contents.add(c);
            body.add("contents", contents);

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create("https://generativelanguage.googleapis.com/v1beta/models/"
                            + cfg[1] + ":generateContent"))
                    .header("Content-Type", "application/json")
                    .header("x-goog-api-key", cfg[0])
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                    .build();
            say(p, "กำลังคิด...");
            HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                    .thenAccept(r -> {
                        String out;
                        try {
                            JsonObject o = JsonParser.parseString(r.body()).getAsJsonObject();
                            if (r.statusCode() != 200) {
                                String m = o.has("error") ? o.getAsJsonObject("error").get("message").getAsString() : r.body();
                                out = "Gemini error " + r.statusCode() + ": " + (m.length() > 160 ? m.substring(0, 160) : m);
                            } else {
                                out = o.getAsJsonArray("candidates").get(0).getAsJsonObject()
                                        .getAsJsonObject("content").getAsJsonArray("parts").get(0)
                                        .getAsJsonObject().get("text").getAsString().trim().replace("\n", " ");
                            }
                        } catch (Exception e) {
                            out = "อ่านคำตอบไม่ได้: " + e.getMessage();
                        }
                        final String msg = out;
                        s.execute(() -> say(p, msg));
                    })
                    .exceptionally(e -> {
                        s.execute(() -> say(p, "ต่อเน็ตไม่ได้: " + e.getMessage()));
                        return null;
                    });
        } catch (Exception e) {
            say(p, "เกิดข้อผิดพลาด: " + e.getMessage());
        }
    }

    // ---------- คำสั่งแชท ----------
    static void say(ServerPlayer p, String t) {
        p.sendSystemMessage(Component.literal("[AI] " + t));
    }

    static void run(ServerPlayer p, String cmd, boolean show) {
        ServerLevel lv = (ServerLevel) p.level();
        MinecraftServer s = lv.getServer();
        CommandSource out = new CommandSource() {
            public void sendSystemMessage(Component c) { if (show) p.sendSystemMessage(c); }
            public boolean acceptsSuccess() { return show; }
            public boolean acceptsFailure() { return show; }
            public boolean shouldInformAdmins() { return false; }
        };
        CommandSourceStack src = s.createCommandSourceStack()
                .withSource(out).withEntity(p).withPosition(p.position()).withLevel(lv);
        s.getCommands().performPrefixedCommand(src, cmd);
    }

    static boolean has(String t, String... k) {
        for (String x : k) if (t.contains(x)) return true;
        return false;
    }

    static void handle(ServerPlayer p, String t) {
        ServerLevel lv = (ServerLevel) p.level();
        String name = p.getName().getString();
        String low = t.toLowerCase(Locale.ROOT);

        if (t.startsWith("ถาม")) { askGemini(p, t.substring(3).trim()); return; }

        if (t.isEmpty() || has(t, "ช่วยอะไร", "คำสั่ง", "เมนู", "help")) {
            say(p, "พิมพ์ 'บอท ...' เช่น: มา | หา เพชร | หา ป้อมนรก | หา ปีก | เก็บของ | ขอ เพชร 5 | "
                    + "ปกป้อง เปิด/ปิด | ช่วยนรก | ช่วยจบเกม | ทำลายคริสตัล | หาปีก");
            return;
        }
        if (has(t, "มา", "เรียก", "อยู่ไหน")) {
            UUID id = BUDDY.get(p.getUUID());
            Mob b = id == null ? null : findBuddy(lv.getServer(), id);
            if (b == null) { spawnBuddy(p); say(p, "มาแล้วครับ! จะคอยตามและปกป้องนะ"); }
            else { b.setPos(p.getX() + 1, p.getY(), p.getZ() + 1); say(p, "มาแล้ว!"); }
            return;
        }
        if (has(t, "ปกป้อง")) {
            if (has(t, "ปิด")) { GUARD_OFF.add(p.getUUID()); say(p, "ปิดโหมดปกป้องแล้ว"); }
            else { GUARD_OFF.remove(p.getUUID()); say(p, "เปิดโหมดปกป้อง จะคอยจัดการมอนสเตอร์ให้"); }
            return;
        }
        if (has(t, "ช่วยนรก", "ไปนรก")) {
            run(p, "effect give " + name + " minecraft:fire_resistance 1200 0 true", false);
            say(p, "ให้ต้านไฟ 20 นาทีแล้ว กำลังหาป้อมนรก (เบลซ) ...");
            run(p, "locate structure minecraft:fortress", true);
            say(p, "ถ้าอยากได้ซากโบราณ ให้ขุดที่ Y 15 แล้วหาเศษโบราณ: พิมพ์ 'บอท หา เศษโบราณ'");
            return;
        }
        if (has(t, "ทำลายคริสตัล", "คริสตัล")) {
            if (lv.dimension() != Level.END) { say(p, "ต้องอยู่ในดิ เอนด์ก่อนนะ"); return; }
            int n = 0;
            for (Entity e : lv.getEntities((Entity) null, p.getBoundingBox().inflate(120),
                    e -> e.getType() == EntityType.END_CRYSTAL)) { e.discard(); n++; }
            say(p, "กำจัดคริสตัลไป " + n + " ลูก มังกรจะไม่ฟื้นเลือดแล้ว");
            return;
        }
        if (has(t, "จบเกม", "ช่วยเอนด์", "ช่วยดีเอน", "ดีเอน", "เอนด์")) {
            if (lv.dimension() == Level.END) {
                run(p, "effect give " + name + " minecraft:slow_falling 600 0 true", false);
                run(p, "effect give " + name + " minecraft:resistance 600 1 true", false);
                say(p, "ให้ลอยช้า+ต้านทานแล้ว! พิมพ์ 'บอท ทำลายคริสตัล' แล้วตีมังกรตอนมันลงมาเกาะที่น้ำพุ");
            } else {
                say(p, "ขั้นตอน: 1) ทำตาเอนเดอร์ 12+ อัน 2) 'บอท หา สตรอง' 3) กระโดดเข้าพอร์ทัล "
                        + "4) พิมพ์ 'บอท ช่วยจบเกม' ในเอนด์");
                run(p, "locate structure minecraft:stronghold", true);
            }
            return;
        }
        if (has(t, "เก็บของ", "เอาของ", "ดูดของ")) {
            int n = 0;
            for (ItemEntity ie : lv.getEntitiesOfClass(ItemEntity.class, p.getBoundingBox().inflate(40))) {
                ie.setPos(p.getX(), p.getY(), p.getZ()); n++;
            }
            say(p, n == 0 ? "ไม่เจอของตกอยู่ในรัศมี 40 บล็อก" : "เก็บของมาให้ " + n + " กอง");
            return;
        }
        if (has(t, "ขอ", "เอา", "ให้")) {
            if (!ALLOW_GIVE) { say(p, "ปิดคำสั่งขอของไว้"); return; }
            String item = null;
            for (var e : ITEMS.entrySet()) if (t.contains(e.getKey())) { item = e.getValue(); break; }
            if (item == null) {
                for (String w : low.split("\\s+")) if (w.matches("[a-z_]+") && w.length() > 2 && !w.equals("give")) item = w;
            }
            int n = 1;
            for (String w : t.split("\\s+")) if (w.matches("\\d{1,3}")) n = Integer.parseInt(w);
            if (item == null) { say(p, "ขออะไรดี? เช่น 'บอท ขอ เพชร 5'"); return; }
            run(p, "give " + name + " minecraft:" + item + " " + n, false);
            say(p, "ให้ " + item + " x" + n + " แล้ว");
            return;
        }
        if (has(t, "หา")) {
            for (var e : STRUCT.entrySet()) {
                if (t.contains(e.getKey())) {
                    say(p, "กำลังหา " + e.getKey() + " ...");
                    run(p, "locate structure " + e.getValue(), true);
                    if (e.getValue().endsWith("end_city"))
                        say(p, "ปีกอยู่ในกรอบรูปที่หัวเรือ (End Ship) ในเมืองเอนด์ ต้องข้ามเกาะนอกด้วยไข่มุก/บล็อก");
                    return;
                }
            }
            String kw = null;
            for (var e : BLOCKS.entrySet()) if (t.contains(e.getKey())) { kw = e.getValue(); break; }
            if (kw == null) {
                for (String w : low.split("\\s+")) if (w.matches("[a-z_]+") && w.length() > 2) kw = w;
            }
            if (kw == null) { say(p, "จะหาอะไร? เช่น 'บอท หา เพชร' หรือ 'บอท หา ป้อมนรก'"); return; }
            findBlock(p, lv, kw);
            return;
        }
        if (loadCfg() != null) { askGemini(p, t); return; }
        say(p, "ยังไม่เข้าใจคำว่า \"" + t + "\" พิมพ์ 'บอท คำสั่ง' ดูสิ่งที่ทำได้");
    }

    static void findBlock(ServerPlayer p, ServerLevel lv, String kw) {
        BlockPos o = p.blockPosition();
        BlockPos best = null;
        double bd = 1e18;
        for (BlockPos q : BlockPos.betweenClosed(o.offset(-24, -24, -24), o.offset(24, 24, 24))) {
            var st = lv.getBlockState(q);
            if (st.isAir()) continue;
            String id = BuiltInRegistries.BLOCK.getKey(st.getBlock()).getPath();
            if (id.contains(kw)) {
                double d = q.distSqr(o);
                if (d < bd) { bd = d; best = q.immutable(); }
            }
        }
        if (best == null) { say(p, "ไม่เจอ \"" + kw + "\" ในรัศมี 24 บล็อก ลองขยับไปที่อื่นแล้วสั่งใหม่"); return; }
        say(p, "เจอ " + kw + " ที่ X=" + best.getX() + " Y=" + best.getY() + " Z=" + best.getZ()
                + " (ห่าง ~" + (int) Math.sqrt(bd) + " บล็อก)");
        UUID id = BUDDY.get(p.getUUID());
        Mob b = id == null ? null : findBuddy(lv.getServer(), id);
        if (b != null) b.getNavigation().moveTo(best.getX() + 0.5, best.getY(), best.getZ() + 0.5, 1.2);
    }
			}
			
