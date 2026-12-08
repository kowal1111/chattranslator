package ru.tr.chattr;

import net.minecraftforge.fml.loading.FMLPaths;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Properties;
import java.util.Set;

/** config/chattranslator.properties */
public final class Config {
    static final int VERSION = 3;

    /** Переводить то, что я пишу. */
    public static boolean send = true;
    /** Переводить чужие сообщения. */
    public static boolean read = true;
    /** На какой язык уходят мои сообщения (язык сервера). */
    public static String outLang = "ru";
    /** На какой язык переводить входящие. */
    public static String inLang = "ru";
    /** Движок для МОИХ сообщений: качество важнее (MyMemory 8/10). "auto" — самый быстрый. */
    public static String engineOut = "mymemory";
    /** Движок для ЧУЖИХ сообщений: скорость и без лимита (Google). */
    public static String engineIn = "auto";
    public static Set<String> disabledEngines = new LinkedHashSet<>();
    /** Кнопка-переключатель в окне чата. */
    public static boolean chatButton = true;
    /** Метка языка [EN] перед переведённым входящим сообщением. */
    public static boolean showTag = true;
    /** Язык интерфейса мода: "en" (по умолчанию) или "ru". */
    public static String uiLang = "en";

    /** Строка интерфейса на выбранном языке. */
    public static String L(String en, String ru) { return "ru".equals(uiLang) ? ru : en; }

    public static String deeplKey = "", azureKey = "", azureRegion = "", libreUrl = "", libreKey = "", lingvaUrl = "";

    private Config() {}

    private static Path file() { return FMLPaths.CONFIGDIR.get().resolve("chattranslator.properties"); }

    public static void load() {
        try {
            Path f = file();
            if (!Files.exists(f)) { save(); return; }
            Properties p = new Properties();
            try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) { p.load(r); }
            int ver = parseInt(p.getProperty("version"), 0);
            send = Boolean.parseBoolean(p.getProperty("send", "true"));
            read = Boolean.parseBoolean(p.getProperty("read", "true"));
            if (ver >= VERSION) { // старые конфиги (v1/v2 «ru→ko») не тащим: по умолчанию всё в русский
                outLang = lang(p.getProperty("outLang"), "ru");
                inLang = lang(p.getProperty("inLang"), "ru");
                engineOut = p.getProperty("engineOut", "mymemory");
                engineIn = p.getProperty("engineIn", "auto");
                disabledEngines = new LinkedHashSet<>();
                for (String s : p.getProperty("disabledEngines", "").split(",")) if (!s.isBlank()) disabledEngines.add(s.trim());
            }
            chatButton = Boolean.parseBoolean(p.getProperty("chatButton", "true"));
            showTag = Boolean.parseBoolean(p.getProperty("showTag", "true"));
            uiLang = "ru".equalsIgnoreCase(p.getProperty("uiLang", "en").trim()) ? "ru" : "en";
            deeplKey = p.getProperty("deeplKey", "").trim();
            azureKey = p.getProperty("azureKey", "").trim();
            azureRegion = p.getProperty("azureRegion", "").trim();
            libreUrl = p.getProperty("libreUrl", "").trim();
            libreKey = p.getProperty("libreKey", "").trim();
            lingvaUrl = p.getProperty("lingvaUrl", "").trim();
            if (ver < VERSION) save();
        } catch (Exception e) {
            System.out.println("[ChatTranslator] config: " + e);
        }
    }

    public static void save() {
        try {
            Properties p = new Properties();
            p.setProperty("version", String.valueOf(VERSION));
            p.setProperty("send", String.valueOf(send));
            p.setProperty("read", String.valueOf(read));
            p.setProperty("outLang", outLang);
            p.setProperty("inLang", inLang);
            p.setProperty("engineOut", engineOut);
            p.setProperty("engineIn", engineIn);
            p.setProperty("disabledEngines", String.join(",", disabledEngines));
            p.setProperty("chatButton", String.valueOf(chatButton));
            p.setProperty("showTag", String.valueOf(showTag));
            p.setProperty("uiLang", uiLang);
            p.setProperty("deeplKey", deeplKey);
            p.setProperty("azureKey", azureKey);
            p.setProperty("azureRegion", azureRegion);
            p.setProperty("libreUrl", libreUrl);
            p.setProperty("libreKey", libreKey);
            p.setProperty("lingvaUrl", lingvaUrl);
            try (Writer w = Files.newBufferedWriter(file(), StandardCharsets.UTF_8)) {
                p.store(w, "ChatTranslator v3. Menu: Right Alt / chat button / /tr\n"
                        + " Optional keys for extra engines: deeplKey (DeepL, free key ends with :fx), azureKey+azureRegion,\n"
                        + " libreUrl(+libreKey) for LibreTranslate, lingvaUrl for your own Lingva instance.");
            }
        } catch (Exception e) {
            System.out.println("[ChatTranslator] config save: " + e);
        }
    }

    private static String lang(String v, String def) {
        String n = Languages.normalize(v);
        return n != null ? n : def;
    }

    private static int parseInt(String s, int d) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return d; }
    }

    static String csv(Set<String> s) { return String.join(",", s); }
    static Set<String> set(String... a) { return new LinkedHashSet<>(Arrays.asList(a)); }
}
