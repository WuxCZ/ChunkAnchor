package cz.bob.chunkanchor;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.RespawnAnchor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.io.File;
import java.util.*;

public class ChunkAnchor extends JavaPlugin implements Listener {

    static final int[] SIZES = {1, 3, 5};
    static final String[] ANCHOR = {"STRED", "ROH +X+Z", "ROH -X+Z", "ROH +X-Z", "ROH -X-Z"};
    static final Material BLOCK_MAT = Material.RESPAWN_ANCHOR;   // jiný vzhled + žhne když aktivní

    NamespacedKey TAG;
    File dataFile;
    final Map<String, int[]> loaders = new HashMap<>();   // "world,x,y,z" -> {size, anchor}
    final Set<String> active = new HashSet<>();           // klíče loaderů co jsou POD REDSTONEM
    final Set<String> forced = new HashSet<>();           // "world,cx,cz" force-loaded

    @Override
    public void onEnable() {
        TAG = new NamespacedKey(this, "chunkanchor");
        dataFile = new File(getDataFolder(), "loaders.yml");
        getServer().getPluginManager().registerEvents(this, this);
        registerRecipe();
        load();
        startParticles();
        startPowerCheck();
        // jednorázové vyhodnocení po startu (nahraje chunky loaderů a obnoví aktivní stav po restartu)
        new BukkitRunnable() {
            public void run() {
                for (String k : new HashSet<>(loaders.keySet())) evaluate(k, true);
            }
        }.runTaskLater(this, 40L);
        getLogger().info("ChunkAnchor zapnut - " + loaders.size() + " loaderu.");
    }

    @Override
    public void onDisable() { save(); }

    // ---------- item + recept ----------
    ItemStack makeItem() {
        ItemStack it = new ItemStack(BLOCK_MAT);
        ItemMeta m = it.getItemMeta();
        m.setDisplayName(ChatColor.AQUA + "" + ChatColor.BOLD + "Chunk Loader");
        m.setLore(Arrays.asList(
            ChatColor.GRAY + "Udrzi oblast chunku nactenou i offline.",
            ChatColor.RED + "Aktivni jen pod REDSTONOVYM signalem.",
            ChatColor.GRAY + "Pravy klik = kotva (stred/roh).",
            ChatColor.GRAY + "Shift + pravy klik = velikost (1-3-5).",
            ChatColor.AQUA + "Sviti + modry okraj = aktivni."));
        m.getPersistentDataContainer().set(TAG, PersistentDataType.BYTE, (byte) 1);
        it.setItemMeta(m);
        return it;
    }

    boolean isLoaderItem(ItemStack it) {
        if (it == null || it.getType() != BLOCK_MAT || !it.hasItemMeta()) return false;
        Byte b = it.getItemMeta().getPersistentDataContainer().get(TAG, PersistentDataType.BYTE);
        return b != null && b == 1;
    }

    void registerRecipe() {
        NamespacedKey key = new NamespacedKey(this, "chunk_loader");
        try { Bukkit.removeRecipe(key); } catch (Throwable ignored) {}
        ShapelessRecipe r = new ShapelessRecipe(key, makeItem());
        r.addIngredient(3, Material.REDSTONE_BLOCK);
        r.addIngredient(2, Material.LIGHTNING_ROD);   // "copper rod"
        r.addIngredient(1, Material.COMPASS);
        Bukkit.addRecipe(r);
    }

    // ---------- eventy ----------
    @EventHandler
    public void onPlace(BlockPlaceEvent e) {
        if (!isLoaderItem(e.getItemInHand())) return;
        Block b = e.getBlockPlaced();
        loaders.put(keyOf(b.getLocation()), new int[]{3, 0});
        setCharge(b, 0);
        save();
        e.getPlayer().sendMessage(ChatColor.AQUA + "Chunk Loader polozen (3x3). "
            + ChatColor.RED + "Aktivuje se redstonovym signalem. "
            + ChatColor.GRAY + "Pravy klik=kotva, Shift+pravy=velikost.");
    }

    @EventHandler
    public void onBreak(BlockBreakEvent e) {
        String k = keyOf(e.getBlock().getLocation());
        if (!loaders.containsKey(k)) return;
        loaders.remove(k);
        active.remove(k);
        e.setDropItems(false);
        e.getBlock().getWorld().dropItemNaturally(e.getBlock().getLocation().add(0.5, 0.2, 0.5), makeItem());
        save();
        recompute();
        e.getPlayer().sendMessage(ChatColor.GRAY + "Chunk Loader vypnut.");
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND) return;
        Block b = e.getClickedBlock();
        if (b == null) return;
        String k = keyOf(b.getLocation());
        int[] st = loaders.get(k);
        if (st == null) return;
        e.setCancelled(true);   // zruš vanilla interakci respawn anchoru (žádný výbuch)
        if (e.getPlayer().isSneaking()) {
            st[0] = SIZES[(indexOf(SIZES, st[0]) + 1) % SIZES.length];
            if (st[0] == 1) st[1] = 0;
        } else {
            st[1] = (st[1] + 1) % ANCHOR.length;
        }
        save();
        if (active.contains(k)) recompute();
        e.getPlayer().sendMessage(ChatColor.AQUA + "Chunk Loader: " + st[0] + "x" + st[0]
            + " chunku, kotva " + ANCHOR[st[1]] + (active.contains(k) ? "" : ChatColor.RED + " (neaktivni - chybi redstone)"));
    }

    // ---------- redstone power check ----------
    void startPowerCheck() {
        new BukkitRunnable() {
            public void run() {
                for (String k : new HashSet<>(loaders.keySet())) evaluate(k, false);
            }
        }.runTaskTimer(this, 30L, 10L);
    }

    void evaluate(String key, boolean loadChunk) {
        String[] p = key.split(",");
        World w = Bukkit.getWorld(p[0]);
        if (w == null) return;
        int x = Integer.parseInt(p[1]), y = Integer.parseInt(p[2]), z = Integer.parseInt(p[3]);
        int cx = x >> 4, cz = z >> 4;
        if (!loadChunk && !w.isChunkLoaded(cx, cz)) return;   // neaktivní + nikdo poblíž → přeskoč
        Block b = w.getBlockAt(x, y, z);
        if (b.getType() != BLOCK_MAT) {                       // blok zmizel jinak než breakem
            loaders.remove(key);
            if (active.remove(key)) recompute();
            save();
            return;
        }
        boolean powered = b.isBlockPowered() || b.isBlockIndirectlyPowered();
        boolean was = active.contains(key);
        if (powered && !was) {
            active.add(key);
            setCharge(b, 4);
            w.playSound(b.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1.0f, 1.5f);
            recompute();
        } else if (!powered && was) {
            active.remove(key);
            setCharge(b, 0);
            recompute();
        } else {
            setCharge(b, was ? 4 : 0);   // srovnej vzhled se stavem (např. po restartu)
        }
    }

    void setCharge(Block b, int n) {
        try {
            BlockData d = b.getBlockData();
            if (d instanceof RespawnAnchor) {
                RespawnAnchor ra = (RespawnAnchor) d;
                int want = Math.min(n, ra.getMaximumCharges());
                if (ra.getCharges() != want) {
                    ra.setCharges(want);
                    b.setBlockData(ra, false);
                }
            }
        } catch (Throwable ignored) {}
    }

    // ---------- chunk math ----------
    Set<String> chunksFor(String key, int[] st) {
        Set<String> out = new HashSet<>();
        String[] p = key.split(",");
        String w = p[0];
        int cx = Integer.parseInt(p[1]) >> 4, cz = Integer.parseInt(p[3]) >> 4;
        int n = st[0], a = st[1], gx, gz;
        if (a == 0)      { gx = (n - 1) / 2; gz = (n - 1) / 2; }
        else if (a == 1) { gx = 0;     gz = 0; }
        else if (a == 2) { gx = n - 1; gz = 0; }
        else if (a == 3) { gx = 0;     gz = n - 1; }
        else             { gx = n - 1; gz = n - 1; }
        int minX = cx - gx, minZ = cz - gz;
        for (int dx = 0; dx < n; dx++)
            for (int dz = 0; dz < n; dz++)
                out.add(w + "," + (minX + dx) + "," + (minZ + dz));
        return out;
    }

    void recompute() {
        Set<String> want = new HashSet<>();
        for (String key : active) {
            int[] st = loaders.get(key);
            if (st != null) want.addAll(chunksFor(key, st));
        }
        for (String c : new HashSet<>(forced))
            if (!want.contains(c)) { setForced(c, false); forced.remove(c); }
        for (String c : want)
            if (!forced.contains(c)) { setForced(c, true); forced.add(c); }
    }

    void setForced(String chunkKey, boolean on) {
        String[] p = chunkKey.split(",");
        World w = Bukkit.getWorld(p[0]);
        if (w != null) w.setChunkForceLoaded(Integer.parseInt(p[1]), Integer.parseInt(p[2]), on);
    }

    // ---------- hustý modrý border (jen pro aktivní) ----------
    void startParticles() {
        new BukkitRunnable() {
            public void run() {
                if (active.isEmpty()) return;
                Particle.DustOptions blue = new Particle.DustOptions(Color.fromRGB(0, 150, 255), 1.3f);
                for (String key : new HashSet<>(active)) {
                    int[] st = loaders.get(key);
                    if (st != null) drawBorder(key, st, blue);
                }
            }
        }.runTaskTimer(this, 20L, 8L);
    }

    void drawBorder(String key, int[] st, Particle.DustOptions blue) {
        String[] p = key.split(",");
        World w = Bukkit.getWorld(p[0]);
        if (w == null) return;
        int by = Integer.parseInt(p[2]);
        int minCX = Integer.MAX_VALUE, maxCX = Integer.MIN_VALUE, minCZ = Integer.MAX_VALUE, maxCZ = Integer.MIN_VALUE;
        for (String c : chunksFor(key, st)) {
            String[] cp = c.split(",");
            int cx = Integer.parseInt(cp[1]), cz = Integer.parseInt(cp[2]);
            minCX = Math.min(minCX, cx); maxCX = Math.max(maxCX, cx);
            minCZ = Math.min(minCZ, cz); maxCZ = Math.max(maxCZ, cz);
        }
        double x0 = minCX * 16, x1 = (maxCX + 1) * 16;
        double z0 = minCZ * 16, z1 = (maxCZ + 1) * 16;
        double y = by + 1.1;
        Location center = new Location(w, (x0 + x1) / 2, y, (z0 + z1) / 2);
        boolean near = false;
        for (Player pl : w.getPlayers())
            if (pl.getLocation().distanceSquared(center) < 120 * 120) { near = true; break; }
        if (!near) return;
        double step = 0.5;   // hustý okraj
        for (double x = x0; x <= x1; x += step) {
            w.spawnParticle(Particle.DUST, x, y, z0, 1, 0, 0, 0, 0, blue);
            w.spawnParticle(Particle.DUST, x, y, z1, 1, 0, 0, 0, 0, blue);
        }
        for (double z = z0; z <= z1; z += step) {
            w.spawnParticle(Particle.DUST, x0, y, z, 1, 0, 0, 0, 0, blue);
            w.spawnParticle(Particle.DUST, x1, y, z, 1, 0, 0, 0, 0, blue);
        }
    }

    // ---------- ukládání ----------
    String keyOf(Location l) {
        return l.getWorld().getName() + "," + l.getBlockX() + "," + l.getBlockY() + "," + l.getBlockZ();
    }

    void load() {
        if (!dataFile.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(dataFile);
        for (String s : y.getStringList("loaders")) {
            String[] p = s.split(",");
            if (p.length >= 6)
                loaders.put(p[0] + "," + p[1] + "," + p[2] + "," + p[3],
                            new int[]{Integer.parseInt(p[4]), Integer.parseInt(p[5])});
        }
    }

    void save() {
        try {
            if (!getDataFolder().exists()) getDataFolder().mkdirs();
            List<String> list = new ArrayList<>();
            for (Map.Entry<String, int[]> en : loaders.entrySet())
                list.add(en.getKey() + "," + en.getValue()[0] + "," + en.getValue()[1]);
            YamlConfiguration y = new YamlConfiguration();
            y.set("loaders", list);
            y.save(dataFile);
        } catch (Exception ex) { getLogger().warning("save: " + ex); }
    }

    static int indexOf(int[] a, int v) {
        for (int i = 0; i < a.length; i++) if (a[i] == v) return i;
        return 0;
    }
}
