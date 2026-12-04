package lol.zipclient;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;

public final class Config {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("zipclient.json");

    public boolean glass = true;
    public int accent = 0xFFFFFFFF;
    public boolean blur = true;
    public boolean animations = true;
    public boolean zipFont = true;
    public boolean textShadow = true;
    public float uiScale = 1f;
    public boolean fastRender = true;
    public String profile = "auto";
    public boolean backgroundFps = true;
    public boolean particleLimit = true;
    public boolean blockCulling = true;
    public boolean occlusion = true;
    public boolean entityLimit = true;
    public boolean chunkOptimizer = true;
    public int chunkLoading;
    public int unloads;
    public boolean fastMath = true;
    public boolean threads = true;
    public boolean smartCache = true;
    public boolean autoAdjust = true;
    public Map<String, ModuleConfig> modules = new LinkedHashMap<>();
    public Map<String, String> boostBackup;

    public static final class ModuleConfig {
        public boolean enabled;
        public float x = -1;
        public float y = -1;
        public float scale = 1;
        public boolean background = true;
        public int color = 0xFFFFFFFF;
        public Map<String, Boolean> flags = new HashMap<>();
        public Map<String, Float> values = new HashMap<>();
    }

    public ModuleConfig module(String id) {
        ModuleConfig c = modules.computeIfAbsent(id, k -> new ModuleConfig());
        if (c.flags == null) c.flags = new HashMap<>();
        if (c.values == null) c.values = new HashMap<>();
        return c;
    }

    public static Config load() {
        if (Files.isRegularFile(FILE)) {
            try (Reader reader = Files.newBufferedReader(FILE)) {
                Config config = GSON.fromJson(reader, Config.class);
                if (config != null) {
                    if (config.modules == null) config.modules = new LinkedHashMap<>();
                    return config;
                }
            } catch (Exception e) {
                ZipClient.LOG.warn("Could not read zipclient.json, using defaults", e);
            }
        }
        return new Config();
    }

    public void save() {
        try {
            Files.createDirectories(FILE.getParent());
            Path tmp = FILE.resolveSibling("zipclient.json.tmp");
            try (Writer writer = Files.newBufferedWriter(tmp)) {
                GSON.toJson(this, writer);
            }
            Files.move(tmp, FILE, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            ZipClient.LOG.warn("Could not save zipclient.json", e);
        }
    }
}
