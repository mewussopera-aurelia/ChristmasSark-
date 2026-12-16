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
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class SpawnMusic extends JavaPlugin implements TabExecutor {

    private static final LegacyComponentSerializer LEGACY =
            LegacyComponentSerializer.builder().character('&').hexColors().build();

    private static final String[] MELODIES = {
            // 1 - Jingle Bells (AYNEN KORUNDU)
            "E2 E2 E4 E2 E2 E4 E2 G2 C3 D1 E8 "
                    + "F2 F2 F3 F1 F2 E2 E2 E1 E1 E2 D2 D2 E2 D4 G4 "
                    + "E2 E2 E4 E2 E2 E4 E2 G2 C3 D1 E8 "
                    + "F2 F2 F3 F1 F2 E2 E2 E1 E1 G2 G2 F2 D2 C8",

            // 2 - Silent Night
            "G4 A2 G4 E8 "
                    + "G4 A2 G4 E8 "
                    + "D8 D8 B8 "
                    + "C8 C8 G8 "
                    + "A8 A8 C4 B2 A2 G4 "
                    + "A2 G4 E8 "
                    + "A2 G4 E8 "
                    + "D8 D8 F4 D4 B8 "
                    + "C8 E8 C4 G4 E4 G4 F4 D4 C8",

            // 3 - Joy to the World
            "C4 B2 A2 G2 F2 E2 D2 C8 "
                    + "G2 A2 A2 B2 B2 C4 "
                    + "C2 C2 B2 A2 A2 G4 "
                    + "G2 G2 F2 E2 E2 D4 "
                    + "D2 D2 C2 B2 B2 A4 "
                    + "G2 G2 F2 E2 D2 C8",

            // 4 - O Christmas Tree
            "G4 C2 C2 C4 D2 E2 E4 "
                    + "E2 E2 E4 D2 E2 F2 G4 "
                    + "G2 G2 G2 G2 A2 G2 F2 E2 "
                    + "E2 E2 E2 E2 D2 E2 F2 D4 "
                    + "G4 C2 C2 C4 D2 E2 E4 "
                    + "E2 E2 E4 D2 E2 F2 G4",

            // 5 - Dance of the Sugar Plum Fairy (sadeleştirilmiş)
            "E2 E2 E2 B2 E2 G2 E2 D2 "
                    + "C2 E2 G2 B2 E2 D2 C2 B2 "
                    + "A2 C2 E2 A2 G2 E2 D2 C2 "
                    + "B2 D2 F2 B2 A2 F2 E2 D2 "
                    + "E2 G2 B2 E2 D2 B2 A2 G2 "
                    + "F2 A2 C3 F2 E2 C2 B2 A2 "
                    + "G2 B2 D3 G2 F2 D2 C2 B2 "
                    + "E4 E4 B4 E8"
    };

    private static final String[] MUSIC_NAMES = {
            "Jingle Bells",
            "Silent Night",
            "Joy to the World",
            "O Christmas Tree",
            "Dance of the Sugar Plum Fairy"
    };

    private static int noteIndex(char c) {
        return switch (c) {
            case 'C' -> 6;
            case 'D' -> 8;
            case 'E' -> 10;
            case 'F' -> 11;
            case 'G' -> 13;
            case 'A' -> 15;
            case 'B' -> 17;
            default -> -1;
        };
    }

    private final Set<UUID> disabled = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Integer> selectedMusic = new ConcurrentHashMap<>();
    private final Object saveLock = new Object();

    private YamlConfiguration messages = new YamlConfiguration();
    private File dataFile;
    private ScheduledTask timer;

    private final int[][] noteAtStep = new int[5][];
    private final int[] totalSteps = new int[5];
    private final long[] counters = new long[5];

    private int pauseSteps;

    private volatile String worldName = "world";
    private volatile float volume = 0.5f;
    private volatile int transpose = 0;
    private volatile boolean bell = true;
    private volatile int radius = 0;
    private volatile Sound instrument = Sound.BLOCK_NOTE_BLOCK_HARP;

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

    private void loadSettings() {
        reloadConfig();
        loadMessages();

        worldName = getConfig().getString("settings.world", "world");
        volume = (float) Math.max(0, Math.min(100,
                getConfig().getInt("settings.volume", 50))) / 100f;

        transpose = Math.max(-6, Math.min(6,
                getConfig().getInt("settings.transpose", 0)));

        bell = getConfig().getBoolean("settings.bell-layer", true);
        radius = Math.max(0, getConfig().getInt("settings.radius", 0));

        instrument = instrumentOf(
                getConfig().getString("settings.instrument", "HARP"));

        int bpm = Math.max(60, Math.min(200,
                getConfig().getInt("settings.bpm", 120)));

        int stepTicks = Math.max(1, Math.round(1200f / (bpm * 2f)));

        int pauseSeconds = Math.max(0,
                getConfig().getInt("settings.loop-pause-seconds", 10));

        pauseSteps = (pauseSeconds * 20) / stepTicks;

        buildMelodies();

        if (timer != null) {
            timer.cancel();
        }

        for (int i = 0; i < counters.length; i++) {
            counters[i] = 0;
        }

        timer = Bukkit.getGlobalRegionScheduler().runAtFixedRate(
                this, task -> tick(), 20L, stepTicks);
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

    private void buildMelodies() {
        for (int i = 0; i < MELODIES.length; i++) {
            String[] parts = MELODIES[i].split(" ");
            int total = 0;

            for (String part : parts) {
                total += part.charAt(1) - '0';
            }

            int[] steps = new int[total];
            java.util.Arrays.fill(steps, -1);

            int at = 0;

            for (String part : parts) {
                steps[at] = noteIndex(part.charAt(0));
                at += part.charAt(1) - '0';
            }

            noteAtStep[i] = steps;
            totalSteps[i] = total;
        }
    }

    private void loadMessages() {
        File file = new File(getDataFolder(), "messages.yml");

        if (!file.exists()) {
            saveResource("messages.yml", false);
        }

        messages = YamlConfiguration.loadConfiguration(file);

        try (InputStream in = getResource("messages.yml")) {
            if (in != null) {
                messages.setDefaults(
                        YamlConfiguration.loadConfiguration(
                                new InputStreamReader(in, StandardCharsets.UTF_8)));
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

        if (y.isConfigurationSection("music")) {
            for (String s : y.getConfigurationSection("music").getKeys(false)) {
                try {
                    UUID id = UUID.fromString(s);
                    int track = y.getInt("music." + s, 1);

                    if (track >= 1 && track <= 5) {
                        selectedMusic.put(id, track);
                    }
                } catch (IllegalArgumentException ex) {
                    getLogger().warning("Gecersiz muzik UUID atlandi: " + s);
                }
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

            for (Map.Entry<UUID, Integer> entry : selectedMusic.entrySet()) {
                y.set("music." + entry.getKey(), entry.getValue());
            }

            try {
                y.save(dataFile);
            } catch (IOException ex) {
                getLogger().warning("data.yml kaydedilemedi: " + ex.getMessage());
            }
        }
    }

    // ------------------------------------------------ muzik sistemi

    private void tick() {
        for (int track = 1; track <= 5; track++) {
            int index = track - 1;
            int cycle = totalSteps[index] + pauseSteps;

            int step = (int) (counters[index] % cycle);
            counters[index]++;

            if (step >= totalSteps[index] || noteAtStep[index][step] < 0) {
                continue;
            }

            int nb = Math.max(0, Math.min(24,
                    noteAtStep[index][step] + transpose));

            float pitch = (float) Math.max(0.5,
                    Math.min(2.0, Math.pow(2.0, (nb - 12) / 12.0)));

            playToWorld(track, pitch);
        }
    }

    private void playToWorld(int track, float pitch) {
        final String wn = worldName;
        final float vol = volume;

        if (vol <= 0f) {
            return;
        }

        final int r = radius;
        final Sound main = instrument;
        final boolean withBell = bell;

        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id = p.getUniqueId();

            if (disabled.contains(id)) {
                continue;
            }

            if (selectedMusic.getOrDefault(id, 1) != track) {
                continue;
            }

            p.getScheduler().run(this, task -> {
                if (!p.isOnline()
                        || disabled.contains(id)
                        || selectedMusic.getOrDefault(id, 1) != track
                        || !p.getWorld().getName().equals(wn)) {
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
                    p.playSound(loc, Sound.BLOCK_NOTE_BLOCK_BELL,
                            SoundCategory.RECORDS, vol * 0.6f, pitch);
                }
            }, null);
        }
    }

    // ------------------------------------------------ komutlar

    private boolean admin(CommandSender s) {
        if (!s.hasPermission("spawnmusic.admin")) {
            send(s, "no-permission");
            return false;
        }

        return true;
    }

    private void selectMusic(CommandSender sender, int track) {
        if (!(sender instanceof Player p)) {
            send(sender, "player-only");
            return;
        }

        selectedMusic.put(p.getUniqueId(), track);
        disabled.remove(p.getUniqueId());
        saveData();

        p.sendMessage(comp(
                "&#F6BD4Dᴍᴜᴢɪᴋ &7» &#E3952D" + MUSIC_NAMES[track - 1]
                        + " &#F6BD4Dᴄᴀʟɪɴɪʏᴏʀ!"));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command,
                              String label, String[] args) {

        String sub = args.length == 0
                ? "" : args[0].toLowerCase(Locale.ROOT);

        switch (sub) {
            case "1", "2", "3", "4", "5" -> {
                selectMusic(sender, Integer.parseInt(sub));
            }

            case "ac", "kapat" -> {
                if (!(sender instanceof Player p)) {
                    send(sender, "player-only");
                    return true;
                }

                if (sub.equals("ac")) {
                    disabled.remove(p.getUniqueId());
                    p.sendMessage(comp("&#F6BD4Dᴍᴜᴢɪᴋ &7» &#E3952Dᴍᴜᴢɪᴋ ᴀᴄɪʟᴅɪ!"));
                } else {
                    disabled.add(p.getUniqueId());
                    p.sendMessage(comp("&#F6BD4Dᴍᴜᴢɪᴋ &7» &#D65F00ᴍᴜᴢɪᴋ ᴋᴀᴘᴀᴛɪʟᴅɪ!"));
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
                boolean on = !(sender instanceof Player p)
                        || !disabled.contains(p.getUniqueId());

                int track = sender instanceof Player p
                        ? selectedMusic.getOrDefault(p.getUniqueId(), 1) : 1;

                send(sender, "status",
                        "world", worldName,
                        "volume", String.valueOf(Math.round(volume * 100)),
                        "state", msg(on ? "labels.on" : "labels.off"));

                sender.sendMessage(comp(
                        "&#F6BD4Dᴍᴇᴠᴄᴜᴛ ᴍᴜᴢɪᴋ: &#E3952D"
                                + MUSIC_NAMES[track - 1]));

                sender.sendMessage(comp(
                        "&#F6BD4D/muzik 1-5 &7| &#F6BD4D/muzik ac &7| &#D65F00/muzik kapat"));

                String[] lines = msg("messages.help").split("\n");

                for (String line : lines) {
                    if (!line.isEmpty()) {
                        sender.sendMessage(comp(line));
                    }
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
    public List<String> onTabComplete(CommandSender sender, Command command,
                                      String alias, String[] args) {

        List<String> out = new ArrayList<>();

        if (args.length == 1) {
            String typed = args[0].toLowerCase(Locale.ROOT);

            List<String> options = new ArrayList<>(
                    List.of("1", "2", "3", "4", "5", "ac", "kapat"));

            if (sender.hasPermission("spawnmusic.admin")) {
                options.addAll(List.of("ses", "hiz", "dunya", "reload"));
            }

            for (String option : options) {
                if (option.startsWith(typed)) {
                    out.add(option);
                }
            }
        } else if (args.length == 2
                && args[0].equalsIgnoreCase("dunya")
                && sender.hasPermission("spawnmusic.admin")) {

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
