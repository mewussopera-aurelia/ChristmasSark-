package net.spawnmusic;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * SpawnMusic: belirlenen dunyada Jingle Bells nakaratini nota blogu sesleriyle dongude calar.
 * Folia uyumlu: ana zamanlayici global, ses her oyuncunun kendi zamanlayicisinda calinir.
 */
public class SpawnMusic extends JavaPlugin implements TabExecutor {

    private static final LegacyComponentSerializer LEGACY =
            LegacyComponentSerializer.builder().character('&').hexColors().build();

    /** Nakarat: harf = nota (C D E F G, 4. oktav), rakam = sure (1 = sekizlik, 2 = dortluk, 4 = ikilik, 8 = birlik). */
    private static final String MELODY =
            "E2 E2 E4 E2 E2 E4 E2 G2 C3 D1 E8 "
                    + "F2 F2 F3 F1 F2 E2 E2 E1 E1 E2 D2 D2 E2 D4 G4 "
                    + "E2 E2 E4 E2 E2 E4 E2 G2 C3 D1 E8 "
                    + "F2 F2 F3 F1 F2 E2 E2 E1 E1 G2 G2 F2 D2 C8";

    /** Nota blogu indeksi (F#3 = 0). 4. oktav: C=6, D=8, E=10, F=11, G=13. */
    private static int noteIndex(char c) {
        return switch (c) {
            case 'C' -> 6;
            case 'D' -> 8;
            case 'E' -> 10;
            case 'F' -> 11;
            case 'G' -> 13;
            default -> -1;
        };
    }

    private final Set<UUID> disabled = ConcurrentHashMap.newKeySet();
    private final Object saveLock = new Object();

    private YamlConfiguration messages = new YamlConfiguration();
    private File dataFile;
    private ScheduledTask timer;

    private int[] noteAtStep = new int[0];
    private int totalSteps;
    private int pauseSteps;
    private long counter;

    private volatile String worldName = "world";
    private volatile float volume = 0.5f;
    private volatile int transpose = 0;
    private volatile boolean bell = true;
    private volatile int radius = 0;
    private volatile Sound instrument = Sound.BLOCK_NOTE_BLOCK_HARP;

    // ------------------------------------------------------------------ yasam dongusu

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getDataFolder().mkdirs();
        dataFile = new File(getDataFolder(), "data.yml");
        loadData();
        loadSettings();

        PluginCommand cmd = getCommand("muzik");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        }
        getLogger().info("SpawnMusic etkinlestirildi. Dunya: " + worldName);
    }

    @Override
    public void onDisable() {
        if (timer != null) {
            timer.cancel();
        }
    }

    // ------------------------------------------------------------------ ayarlar

    private void loadSettings() {
        reloadConfig();
        loadMessages();

        worldName = getConfig().getString("settings.world", "world");
        volume = (float) Math.max(0, Math.min(100, getConfig().getInt("settings.volume", 50))) / 100f;
        transpose = Math.max(-6, Math.min(6, getConfig().getInt("settings.transpose", 0)));
        bell = getConfig().getBoolean("settings.bell-layer", true);
        radius = Math.max(0, getConfig().getInt("settings.radius", 0));
        instrument = instrumentOf(getConfig().getString("settings.instrument", "HARP"));

        int bpm = Math.max(60, Math.min(200, getConfig().getInt("settings.bpm", 120)));
        int stepTicks = Math.max(1, Math.round(1200f / (bpm * 2f)));
        int pauseSeconds = Math.max(0, getConfig().getInt("settings.loop-pause-seconds", 10));
        pauseSteps = (pauseSeconds * 20) / stepTicks;

        buildMelody();

        if (timer != null) {
            timer.cancel();
        }
        counter = 0;
        timer = Bukkit.getGlobalRegionScheduler().runAtFixedRate(this, task -> tick(), 20L, stepTicks);
    }

    private Sound instrumentOf(String name) {
        return switch (name == null ? "" : name.toUpperCase(Locale.ROOT)) {
            case "BELL" -> Sound.BLOCK_NOTE_BLOCK_BELL;
            case "FLUTE" -> Sound.BLOCK_NOTE_BLOCK_FLUTE;
            case "CHIME" -> Sound.BLOCK_NOTE_BLOCK_CHIME;
            case "GUITAR" -> Sound.BLOCK_NOTE_BLOCK_GUITAR;
            case "PLING" -> Sound.BLOCK_NOTE_BLOCK_PLING;
            case "XYLOPHONE" -> Sound.BLOCK_NOTE_BLOCK_XYLOPHONE;
            case "BIT" -> Sound.BLOCK_NOTE_BLOCK_BIT;
            case "BANJO" -> Sound.BLOCK_NOTE_BLOCK_BANJO;
            default -> Sound.BLOCK_NOTE_BLOCK_HARP;
        };
    }

    private void buildMelody() {
        String[] parts = MELODY.split(" ");
        int total = 0;
        for (String p : parts) {
            total += p.charAt(1) - '0';
        }
        int[] steps = new int[total];
        java.util.Arrays.fill(steps, -1);
        int at = 0;
        for (String p : parts) {
            steps[at] = noteIndex(p.charAt(0));
            at += p.charAt(1) - '0';
        }
        noteAtStep = steps;
        totalSteps = total;
    }

    private void loadMessages() {
        File file = new File(getDataFolder(), "messages.yml");
        if (!file.exists()) {
            saveResource("messages.yml", false);
        }
        messages = YamlConfiguration.loadConfiguration(file);
        try (InputStream in = getResource("messages.yml")) {
            if (in != null) {
                messages.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)));
            }
        } catch (IOException ex) {
            getLogger().warning("Varsayilan mesajlar okunamadi: " + ex.getMessage());
        }
    }

    private String msg(String path) {
        String s = messages.getString(path);
        return s == null ? "" : s;
    }

    private Component comp(String text) {
        return LEGACY.deserialize(text).decoration(TextDecoration.ITALIC, false);
    }

    private void send(CommandSender to, String key, String... kv) {
        String text = msg("prefix") + " " + msg("messages." + key);
        for (int i = 0; i + 1 < kv.length; i += 2) {
            text = text.replace("%" + kv[i] + "%", kv[i + 1]);
        }
        to.sendMessage(comp(text));
    }

    // ------------------------------------------------------------------ kalici veri (oyuncu ac/kapat)

    private void loadData() {
        if (!dataFile.exists()) {
            return;
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(dataFile);
        for (String s : y.getStringList("disabled")) {
            try {
                disabled.add(UUID.fromString(s));
            } catch (IllegalArgumentException ex) {
                getLogger().warning("Gecersiz UUID atlandi: " + s);
            }
        }
    }

    private void saveData() {
        synchronized (saveLock) {
            YamlConfiguration y = new YamlConfiguration();
            List<String> list = new ArrayList<>();
            for (UUID id : disabled) {
                list.add(id.toString());
            }
            y.set("disabled", list);
            try {
                y.save(dataFile);
            } catch (IOException ex) {
                getLogger().warning("data.yml kaydedilemedi: " + ex.getMessage());
            }
        }
    }

    // ------------------------------------------------------------------ muzik

    private void tick() {
        int cycle = totalSteps + pauseSteps;
        int s = (int) (counter % cycle);
        counter++;
        if (s >= totalSteps || noteAtStep[s] < 0) {
            return;
        }
        int nb = Math.max(0, Math.min(24, noteAtStep[s] + transpose));
        float pitch = (float) Math.max(0.5, Math.min(2.0, Math.pow(2.0, (nb - 12) / 12.0)));
        playToWorld(pitch);
    }

    private void playToWorld(float pitch) {
        final String wn = worldName;
        final float vol = volume;
        if (vol <= 0f) {
            return;
        }
        final int r = radius;
        final Sound main = instrument;
        final boolean withBell = bell;

        for (Player p : Bukkit.getOnlinePlayers()) {
            if (disabled.contains(p.getUniqueId())) {
                continue;
            }
            p.getScheduler().run(this, task -> {
                if (!p.isOnline() || !p.getWorld().getName().equals(wn)) {
                    return;
                }
                Location loc = p.getLocation();
                if (r > 0) {
                    World w = p.getWorld();
                    if (loc.distanceSquared(w.getSpawnLocation()) > (double) r * r) {
                        return;
                    }
                }
                p.playSound(loc, main, SoundCategory.RECORDS, vol, pitch);
                if (withBell) {
                    p.playSound(loc, Sound.BLOCK_NOTE_BLOCK_BELL, SoundCategory.RECORDS, vol * 0.6f, pitch);
                }
            }, null);
        }
    }

    // ------------------------------------------------------------------ komutlar

    private boolean admin(CommandSender s) {
        if (!s.hasPermission("spawnmusic.admin")) {
            send(s, "no-permission");
            return false;
        }
        return true;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "ac", "kapat" -> {
                if (!(sender instanceof Player p)) {
                    send(sender, "player-only");
                    return true;
                }
                if (sub.equals("ac")) {
                    disabled.remove(p.getUniqueId());
                    send(sender, "enabled");
                } else {
                    disabled.add(p.getUniqueId());
                    send(sender, "disabled");
                }
                saveData();
            }
            case "ses" -> {
                if (!admin(sender)) {
                    return true;
                }
                Integer v = args.length >= 2 ? parseInt(args[1]) : null;
                if (v == null || v < 0 || v > 100) {
                    send(sender, "invalid-number", "range", "0-100");
                    return true;
                }
                getConfig().set("settings.volume", v);
                saveConfig();
                volume = v / 100f;
                send(sender, "volume-set", "volume", String.valueOf(v));
            }
            case "hiz" -> {
                if (!admin(sender)) {
                    return true;
                }
                Integer v = args.length >= 2 ? parseInt(args[1]) : null;
                if (v == null || v < 60 || v > 200) {
                    send(sender, "invalid-number", "range", "60-200");
                    return true;
                }
                getConfig().set("settings.bpm", v);
                saveConfig();
                loadSettings();
                send(sender, "bpm-set", "bpm", String.valueOf(v));
            }
            case "dunya" -> {
                if (!admin(sender)) {
                    return true;
                }
                if (args.length < 2 || Bukkit.getWorld(args[1]) == null) {
                    send(sender, "world-not-found");
                    return true;
                }
                getConfig().set("settings.world", args[1]);
                saveConfig();
                worldName = args[1];
                send(sender, "world-set", "world", args[1]);
            }
            case "reload" -> {
                if (!admin(sender)) {
                    return true;
                }
                loadSettings();
                send(sender, "reloaded");
            }
            default -> {
                boolean on = !(sender instanceof Player p) || !disabled.contains(p.getUniqueId());
                send(sender, "status", "world", worldName, "volume", String.valueOf(Math.round(volume * 100)),
                        "state", msg(on ? "labels.on" : "labels.off"));
                String[] lines = msg("messages.help").split("\n");
                for (String line : lines) {
                    sender.sendMessage(comp(line));
                }
            }
        }
        return true;
    }

    private Integer parseInt(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            String typed = args[0].toLowerCase(Locale.ROOT);
            List<String> options = new ArrayList<>(List.of("ac", "kapat"));
            if (sender.hasPermission("spawnmusic.admin")) {
                options.addAll(List.of("ses", "hiz", "dunya", "reload"));
            }
            for (String o : options) {
                if (o.startsWith(typed)) {
                    out.add(o);
                }
            }
        } else if (args.length == 2 && args[0].equalsIgnoreCase("dunya") && sender.hasPermission("spawnmusic.admin")) {
            String typed = args[1].toLowerCase(Locale.ROOT);
            for (World w : Bukkit.getWorlds()) {
                if (w.getName().toLowerCase(Locale.ROOT).startsWith(typed)) {
                    out.add(w.getName());
                }
            }
        }
        return out;
    }
}
