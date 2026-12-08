package ru.tr.chattr;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;

/**
 * Движки перевода. Никогда не блокирует игровой поток: всё на своих фоновых потоках,
 * короткие таймауты, «хеджирование» (если быстрый движок затупил — параллельно спрашиваем следующий
 * и берём первый ответ), кулдаун для упавших, переиспользование HTTPS-соединений (keep-alive).
 */
public final class Engines {
    public record Result(String text, String detected, String engine, long ms) {}

    /** Язык не поддерживается этим движком — не ошибка, просто пропускаем. */
    static final class Unsupported extends RuntimeException {
        Unsupported(String m) { super(m, null, false, false); }
    }

    /** Лимит исчерпан — пауза движку на час, перевод уходит на другие. */
    static final class Quota extends RuntimeException {
        Quota(String m) { super(m, null, false, false); }
    }

    public static final class Engine {
        public final String id, name;
        private final String noteEn, noteRu;
        public String note() { return Config.L(noteEn, noteRu); }
        /** Качество перевода 1–10 (по тестам на игровом чате, см. README). */
        public final int quality;
        /** true — оценка проверена тестами, false — по опыту (нужен ключ, проверить нечем). */
        public final boolean qualityTested;
        final BiFunction<String, String, CompletableFuture<Result>> impl;
        final boolean needsConfig;
        volatile double ewma;          // средняя задержка, мс (0 — ещё не мерили)
        volatile long lastMs = -1;
        volatile String lastError;
        volatile int fails;
        volatile long cooldownUntil;

        Engine(String id, String name, int quality, boolean tested, String noteEn, String noteRu, boolean needsConfig,
               BiFunction<String, String, CompletableFuture<Result>> impl) {
            this.id = id; this.name = name; this.quality = quality; this.qualityTested = tested; this.noteEn = noteEn; this.noteRu = noteRu;
            this.needsConfig = needsConfig; this.impl = impl;
        }

        public boolean configured() {
            return switch (id) {
                case "deepl" -> !Config.deeplKey.isBlank();
                case "libre" -> !Config.libreUrl.isBlank();
                case "lingva" -> !Config.lingvaUrl.isBlank();
                case "azure" -> !Config.azureKey.isBlank();
                default -> true;
            };
        }
        public boolean enabled() { return configured() && !Config.disabledEngines.contains(id); }
        public boolean coolingDown() { return System.currentTimeMillis() < cooldownUntil; }
        public long lastMs() { return lastMs; }
        public String lastError() { return lastError; }
        public double avgMs() { return ewma; }

        void ok(long ms) {
            lastMs = ms; lastError = null; fails = 0; cooldownUntil = 0;
            ewma = ewma == 0 ? ms : ewma * 0.7 + ms * 0.3;
        }
        void fail(Throwable t) {
            lastError = reason(t);
            fails++;
            if (unwrap(t) instanceof Quota) { cooldownUntil = System.currentTimeMillis() + 3_600_000L; lastError = Config.L("quota, paused 1h", "лимит, пауза 1ч"); return; }
            if (fails >= 2) cooldownUntil = System.currentTimeMillis() + 60_000L * Math.min(fails - 1, 5);
            ewma = ewma == 0 ? 5000 : ewma * 0.5 + 5000 * 0.5; // «тупящий» движок уезжает в конец очереди
        }
    }

    // ---------------- потоки и HTTP ----------------

    private static ExecutorService pool(String name, int n) {
        AtomicInteger c = new AtomicInteger();
        return Executors.newFixedThreadPool(n, r -> {
            Thread t = new Thread(r, name + "-" + c.incrementAndGet());
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY + 1); // не отнимаем CPU у игры
            return t;
        });
    }

    private static final ExecutorService IO = pool("ChatTr-io", 3);
    private static final ScheduledExecutorService TIMER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "ChatTr-timer");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .executor(IO)
            .connectTimeout(Duration.ofMillis(2000))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .version(HttpClient.Version.HTTP_2)
            .build();
    private static final Duration REQ_TIMEOUT = Duration.ofMillis(3500);
    /** Сколько максимум ждём перевод целиком (со всеми запасными движками). */
    static final long DEADLINE_MS = 5000;
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    // ---------------- список движков ----------------

    public static final List<Engine> ALL = new ArrayList<>();
    private static final Map<String, Engine> BY_ID = new LinkedHashMap<>();

    private static void reg(Engine e) { ALL.add(e); BY_ID.put(e.id, e); }

    static {
        // Оценки — по тестам на 26 фразах игрового чата (9+ языков, сленг): Google путает «chests»→«грудь»,
        // «плачу золотом»→«weine in Gold», Nether→«Пустота»; MyMemory всё это переводит верно.
        reg(new Engine("mymemory", "MyMemory", 8, true, "best with gaming slang; ~5000 chars/day limit, ~0.6–1 s", "лучше всех понимает игровой сленг; лимит ~5000 символов/день, ~0.6–1 с", false, Engines::mymemory));
        reg(new Engine("google_dict", "Google Dict", 6, true, "fastest (~0.2 s), no limit; confuses gaming words", "самый быстрый (~0.2 с), без лимита; путает игровые слова", false, Engines::googleDict));
        reg(new Engine("google", "Google API", 6, true, "same Google model, another server", "та же модель Google, другой сервер", false,
                (t, to) -> google("https://translate.googleapis.com/translate_a/single?client=gtx&dt=t&sl=auto&tl=%s&q=%s", "google", t, to)));
        reg(new Engine("google_web", "Google Web", 6, true, "same Google model, translate.google.com", "та же модель Google, сервер translate.google.com", false,
                (t, to) -> google("https://translate.google.com/translate_a/single?client=gtx&dt=t&sl=auto&tl=%s&q=%s", "google_web", t, to)));
        reg(new Engine("google_c5", "Google C5", 6, true, "same Google model, backup server", "та же модель Google, запасной сервер", false,
                (t, to) -> google("https://clients5.google.com/translate_a/single?client=gtx&dt=t&sl=auto&tl=%s&q=%s", "google_c5", t, to)));
        reg(new Engine("deepl", "DeepL", 9, false, "needs deeplKey (free at deepl.com, 500k chars/month)", "нужен ключ deeplKey (бесплатный на deepl.com, 500k симв/мес)", true, Engines::deepl));
        reg(new Engine("azure", "Azure", 8, false, "needs azureKey and azureRegion (free 2M chars/month)", "нужны azureKey и azureRegion (бесплатно 2M симв/мес)", true, Engines::azure));
        reg(new Engine("lingva", "Lingva", 6, false, "Google proxy, needs lingvaUrl (your own instance)", "прокси Google, нужен lingvaUrl (свой инстанс)", true, Engines::lingva));
        reg(new Engine("libre", "Libre", 4, false, "offline models, weaker; needs libreUrl (+ libreKey)", "офлайн-модели, слабее; нужен libreUrl (+ libreKey)", true, Engines::libre));
    }

    private Engines() {}

    public static Engine byId(String id) { return BY_ID.get(id); }

    public static void resetFailures() {
        for (Engine e : ALL) { e.fails = 0; e.cooldownUntil = 0; e.lastError = null; }
    }

    /** Порядок опроса: выбранный вручную — первым, дальше по средней задержке. */
    static List<Engine> order(String preferred) {
        List<Engine> ok = new ArrayList<>(), cooling = new ArrayList<>();
        for (Engine e : ALL) if (e.enabled()) (e.coolingDown() ? cooling : ok).add(e);
        Comparator<Engine> bySpeed = Comparator.comparingDouble(e -> e.ewma == 0 ? 900 : e.ewma);
        ok.sort(bySpeed);
        cooling.sort(bySpeed);
        Engine pref = BY_ID.get(preferred);
        if (pref != null && ok.remove(pref)) ok.add(0, pref); // выбранный — первым (если не на паузе)
        ok.addAll(cooling); // если все на кулдауне — всё равно попробуем
        return ok;
    }

    // ---------------- перевод с хеджированием ----------------

    /**
     * @param preferred id движка или "auto" (самый быстрый)
     * @param hedgeMs   через сколько мс без ответа запускать следующий движок параллельно
     */
    public static CompletableFuture<Result> translate(String text, String to, String preferred, long hedgeMs) {
        List<Engine> order = order(preferred);
        CompletableFuture<Result> out = new CompletableFuture<>();
        if (order.isEmpty()) { out.completeExceptionally(new IllegalStateException(Config.L("all engines disabled", "все движки выключены"))); return out; }
        new Race(text, to, order, byId(preferred) != null && order.get(0) == byId(preferred), hedgeMs, out).launch();
        TIMER.schedule(() -> out.completeExceptionally(new RuntimeException(Config.L("timeout", "таймаут"))), DEADLINE_MS, TimeUnit.MILLISECONDS);
        return out;
    }

    private static final class Race {
        final String text, to; final List<Engine> order; final long hedgeMs; final CompletableFuture<Result> out;
        final AtomicInteger next = new AtomicInteger(), running = new AtomicInteger();
        volatile Throwable lastErr;

        final boolean explicitFirst;
        Race(String text, String to, List<Engine> order, boolean explicitFirst, long hedgeMs, CompletableFuture<Result> out) {
            this.text = text; this.to = to; this.order = order; this.explicitFirst = explicitFirst; this.hedgeMs = hedgeMs; this.out = out;
        }

        void launch() {
            if (out.isDone()) return;
            int i = next.getAndIncrement();
            if (i >= order.size()) {
                if (running.get() == 0) out.completeExceptionally(lastErr != null ? lastErr : new RuntimeException(Config.L("no engines", "нет движков")));
                return;
            }
            Engine e = order.get(i);
            running.incrementAndGet();
            long t0 = System.nanoTime();
            CompletableFuture<Result> f;
            try { f = e.impl.apply(text, to); } catch (Throwable th) { f = CompletableFuture.failedFuture(th); }
            f.whenComplete((r, err) -> {
                running.decrementAndGet();
                long ms = (System.nanoTime() - t0) / 1_000_000;
                Throwable cause = unwrap(err);
                if (cause == null && r != null && !r.text.isBlank()) {
                    e.ok(ms);
                    out.complete(new Result(r.text.trim(), r.detected, e.id, ms));
                } else {
                    if (!(cause instanceof Unsupported)) e.fail(cause != null ? cause : new RuntimeException(Config.L("empty reply", "пустой ответ")));
                    lastErr = cause;
                    launch(); // упал — сразу следующий
                }
            });
            // хедж: если этот движок тупит, не ждём его — запускаем следующий параллельно (максимум 3 одновременно)
            if (i + 1 < order.size())
                TIMER.schedule(() -> { if (!out.isDone() && next.get() == i + 1 && running.get() < 3) launch(); },
                        hedgeFor(e, i), TimeUnit.MILLISECONDS);
        }

        long hedgeFor(Engine e, int i) {
            if (i == 0 && explicitFirst) // движок выбран вручную ради качества — даём ему время, Google лишь страховка
                return e.ewma == 0 ? 1300 : Math.max(900, Math.min((long) (e.ewma * 1.8), 2500));
            if (e.ewma == 0) return hedgeMs;
            return Math.max(hedgeMs, Math.min((long) (e.ewma * 1.6), hedgeMs * 3));
        }
    }

    /** Замер пинга всех включённых движков (параллельно). */
    public static CompletableFuture<Void> pingAll(String to) {
        List<CompletableFuture<?>> all = new ArrayList<>();
        for (Engine e : ALL) {
            if (!e.configured()) continue;
            long t0 = System.nanoTime();
            CompletableFuture<Result> f;
            try { f = e.impl.apply("Hello, do you have iron?", to); } catch (Throwable th) { f = CompletableFuture.failedFuture(th); }
            CompletableFuture<Result> timed = f.orTimeout(DEADLINE_MS, TimeUnit.MILLISECONDS);
            all.add(timed.handle((r, err) -> {
                long ms = (System.nanoTime() - t0) / 1_000_000;
                Throwable c = unwrap(err);
                if (c == null && r != null && !r.text.isBlank()) e.ok(ms);
                else if (!(c instanceof Unsupported)) { e.fail(c != null ? c : new RuntimeException(Config.L("empty reply", "пустой ответ"))); e.lastMs = -1; }
                return null;
            }));
        }
        return CompletableFuture.allOf(all.toArray(new CompletableFuture[0]));
    }

    /** Прогрев: открыть HTTPS-соединения заранее, чтобы первое сообщение не ждало рукопожатия. */
    public static void warmUp(String to) { pingAll(to); }

    // ---------------- реализации ----------------

    private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20"); }

    private static CompletableFuture<String> get(String url, String... headers) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url)).timeout(REQ_TIMEOUT).header("User-Agent", UA).GET();
        for (int i = 0; i + 1 < headers.length; i += 2) b.header(headers[i], headers[i + 1]);
        return send(b.build());
    }

    private static CompletableFuture<String> post(String url, String body, String... headers) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url)).timeout(REQ_TIMEOUT).header("User-Agent", UA)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        for (int i = 0; i + 1 < headers.length; i += 2) b.header(headers[i], headers[i + 1]);
        return send(b.build());
    }

    private static CompletableFuture<String> send(HttpRequest req) {
        return HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)).thenApply(r -> {
            if (r.statusCode() / 100 != 2) throw new RuntimeException("HTTP " + r.statusCode());
            return r.body();
        });
    }

    private static CompletableFuture<Result> google(String fmt, String id, String text, String to) {
        return get(String.format(fmt, enc(to), enc(text))).thenApply(body -> {
            JsonArray root = JsonParser.parseString(body).getAsJsonArray();
            StringBuilder sb = new StringBuilder();
            if (root.get(0).isJsonArray())
                for (JsonElement seg : root.get(0).getAsJsonArray()) {
                    JsonArray a = seg.getAsJsonArray();
                    if (a.size() > 0 && !a.get(0).isJsonNull()) sb.append(a.get(0).getAsString());
                }
            String det = root.size() > 2 && root.get(2).isJsonPrimitive() ? root.get(2).getAsString() : "";
            return new Result(sb.toString(), det, id, 0);
        });
    }

    private static CompletableFuture<Result> googleDict(String text, String to) {
        return get("https://translate.googleapis.com/translate_a/t?client=dict-chrome-ex&sl=auto&tl=" + enc(to) + "&q=" + enc(text))
                .thenApply(body -> {
                    JsonElement root = JsonParser.parseString(body);
                    JsonElement first = root.isJsonArray() ? root.getAsJsonArray().get(0) : root;
                    if (first.isJsonArray()) {
                        JsonArray a = first.getAsJsonArray();
                        return new Result(a.get(0).getAsString(), a.size() > 1 ? a.get(1).getAsString() : "", "google_dict", 0);
                    }
                    return new Result(first.getAsString(), "", "google_dict", 0);
                });
    }

    private static CompletableFuture<Result> mymemory(String text, String to) {
        if (text.length() > 480) throw new Unsupported("MyMemory: too long");
        String tl = switch (Languages.normalize(to) == null ? to : Languages.normalize(to)) {
            case "iw" -> "he"; case "jw" -> "jv"; case "mni-Mtei" -> "mni"; default -> to; };
        return get("https://api.mymemory.translated.net/get?langpair=autodetect%7C" + enc(tl) + "&q=" + enc(text)).thenApply(body -> {
            JsonObject o = JsonParser.parseString(body).getAsJsonObject();
            JsonObject d = o.getAsJsonObject("responseData");
            String t = d.get("translatedText").getAsString();
            if (t.contains("TWO DISTINCT LANGUAGES")) return new Result(text, to, "mymemory", 0); // уже на этом языке
            boolean quota = (o.has("quotaFinished") && o.get("quotaFinished").isJsonPrimitive() && o.get("quotaFinished").getAsBoolean())
                    || t.startsWith("MYMEMORY WARNING");
            if (quota) throw new Quota("MyMemory: daily limit");
            int st = o.has("responseStatus") && o.get("responseStatus").isJsonPrimitive() ? o.get("responseStatus").getAsInt() : 200;
            if (st == 429) throw new Quota("MyMemory: 429");
            if (st != 200) throw new RuntimeException("MyMemory: " + st);
            String det = d.has("detectedLanguage") && d.get("detectedLanguage").isJsonPrimitive() ? d.get("detectedLanguage").getAsString() : "";
            // MyMemory любит ставить точку в конце — в чате это лишнее, если её не было в оригинале
            if (t.endsWith(".") && !t.endsWith("..") && !text.strip().endsWith(".")) t = t.substring(0, t.length() - 1);
            return new Result(t, det, "mymemory", 0);
        });
    }

    private static String msLang(String to) {
        String n = Languages.normalize(to);
        if (n == null) return to;
        return switch (n) {
            case "zh-CN" -> "zh-Hans"; case "zh-TW" -> "zh-Hant"; case "iw" -> "he"; case "tl" -> "fil";
            case "no" -> "nb"; case "jw" -> "jv"; case "mni-Mtei" -> "mni"; default -> n; };
    }

    private static Result parseMs(String body, String id) {
        JsonObject o = JsonParser.parseString(body).getAsJsonArray().get(0).getAsJsonObject();
        String t = o.getAsJsonArray("translations").get(0).getAsJsonObject().get("text").getAsString();
        String det = o.has("detectedLanguage") ? o.getAsJsonObject("detectedLanguage").get("language").getAsString() : "";
        return new Result(t, det, id, 0);
    }


    private static CompletableFuture<Result> azure(String text, String to) {
        JsonArray arr = new JsonArray(); JsonObject one = new JsonObject(); one.addProperty("Text", text); arr.add(one);
        List<String> h = new ArrayList<>(List.of("Ocp-Apim-Subscription-Key", Config.azureKey, "Content-Type", "application/json; charset=UTF-8"));
        if (!Config.azureRegion.isBlank()) { h.add("Ocp-Apim-Subscription-Region"); h.add(Config.azureRegion); }
        return post("https://api.cognitive.microsofttranslator.com/translate?api-version=3.0&to=" + enc(msLang(to)), arr.toString(),
                h.toArray(new String[0])).thenApply(b -> parseMs(b, "azure"));
    }

    private static final java.util.Set<String> DEEPL = java.util.Set.of("ar", "bg", "cs", "da", "de", "el", "en", "es", "et", "fi", "fr",
            "hu", "id", "it", "ja", "ko", "lt", "lv", "nb", "nl", "pl", "pt", "ro", "ru", "sk", "sl", "sv", "tr", "uk", "zh-hans", "zh-hant");

    private static CompletableFuture<Result> deepl(String text, String to) {
        String n = Languages.normalize(to);
        String tl = n == null ? to : switch (n) { case "zh-CN" -> "zh-hans"; case "zh-TW" -> "zh-hant"; case "no" -> "nb"; default -> n; };
        if (!DEEPL.contains(tl.toLowerCase(Locale.ROOT))) throw new Unsupported("DeepL: no " + to);
        String target = switch (tl) { case "en" -> "EN-US"; case "pt" -> "PT-BR"; default -> tl.toUpperCase(Locale.ROOT); };
        String host = Config.deeplKey.endsWith(":fx") ? "https://api-free.deepl.com" : "https://api.deepl.com";
        JsonObject o = new JsonObject(); JsonArray ta = new JsonArray(); ta.add(text);
        o.add("text", ta); o.addProperty("target_lang", target);
        return post(host + "/v2/translate", o.toString(), "Authorization", "DeepL-Auth-Key " + Config.deeplKey,
                "Content-Type", "application/json").thenApply(b -> {
            JsonObject t = JsonParser.parseString(b).getAsJsonObject().getAsJsonArray("translations").get(0).getAsJsonObject();
            return new Result(t.get("text").getAsString(),
                    t.has("detected_source_language") ? t.get("detected_source_language").getAsString().toLowerCase(Locale.ROOT) : "", "deepl", 0);
        });
    }

    private static String libreLang(String to) {
        String n = Languages.normalize(to);
        if (n == null) return to;
        return switch (n) { case "zh-CN" -> "zh"; case "zh-TW" -> "zt"; case "iw" -> "he"; case "no" -> "nb"; case "tl" -> "tl"; default -> n; };
    }

    private static String base(String u) { return u.endsWith("/") ? u.substring(0, u.length() - 1) : u; }

    private static CompletableFuture<Result> libre(String text, String to) {
        JsonObject o = new JsonObject();
        o.addProperty("q", text); o.addProperty("source", "auto"); o.addProperty("target", libreLang(to)); o.addProperty("format", "text");
        if (!Config.libreKey.isBlank()) o.addProperty("api_key", Config.libreKey);
        return post(base(Config.libreUrl) + "/translate", o.toString(), "Content-Type", "application/json").thenApply(b -> {
            JsonObject r = JsonParser.parseString(b).getAsJsonObject();
            String det = r.has("detectedLanguage") && r.get("detectedLanguage").isJsonObject()
                    ? r.getAsJsonObject("detectedLanguage").get("language").getAsString() : "";
            return new Result(r.get("translatedText").getAsString(), det, "libre", 0);
        });
    }

    private static CompletableFuture<Result> lingva(String text, String to) {
        String n = Languages.normalize(to);
        String tl = n == null ? to : switch (n) { case "zh-CN" -> "zh"; case "zh-TW" -> "zh_HANT"; case "iw" -> "he"; default -> n; };
        return get(base(Config.lingvaUrl) + "/api/v1/auto/" + enc(tl) + "/" + enc(text)).thenApply(b -> {
            JsonObject r = JsonParser.parseString(b).getAsJsonObject();
            String det = r.has("info") && r.getAsJsonObject("info").has("detectedSource")
                    ? r.getAsJsonObject("info").get("detectedSource").getAsString() : "";
            return new Result(r.get("translation").getAsString(), det, "lingva", 0);
        });
    }

    // ---------------- утилиты ----------------

    static Throwable unwrap(Throwable t) {
        while (t instanceof CompletionException && t.getCause() != null) t = t.getCause();
        return t;
    }

    public static String reason(Throwable t) {
        t = unwrap(t);
        if (t == null) return Config.L("error", "ошибка");
        if (t instanceof java.net.http.HttpTimeoutException || t instanceof java.util.concurrent.TimeoutException) return Config.L("timeout", "таймаут");
        if (t instanceof java.net.ConnectException) return Config.L("no connection", "нет соединения");
        if (t instanceof java.nio.channels.UnresolvedAddressException) return "DNS";
        String m = t.getMessage();
        if (m == null || m.isBlank()) m = t.getClass().getSimpleName();
        return m.length() > 40 ? m.substring(0, 40) : m;
    }
}
