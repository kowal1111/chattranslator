package ru.tr.chattr;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.client.event.ClientChatEvent;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import org.lwjgl.glfw.GLFW;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ClientHandler {
    public static final KeyMapping MENU_KEY = new KeyMapping("key.chattranslator.menu", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_ALT, "key.categories.chattranslator");

    /** Хедж: через столько мс без ответа спрашиваем следующий движок. Своё сообщение — агрессивнее. */
    private static final long HEDGE_OUT = 450, HEDGE_IN = 900;
    /** Сколько входящих переводим одновременно; лишнее просто остаётся оригиналом. */
    private static final int MAX_INCOMING = 4;

    private static final AtomicInteger INFLIGHT = new AtomicInteger();
    /** переведённый текст -> оригинал (для подсказки при наведении на своё сообщение) */
    private static final Map<String, String> SENT = lru(64);
    /** "язык\0текст" -> перевод */
    private static final Map<String, String> CACHE = lru(400);

    private static final Pattern ANGLE = Pattern.compile("^(.*?<([^<>]{1,40})>\\s?)(.*)$", Pattern.DOTALL);
    private static final Pattern COLON = Pattern.compile("^(.{0,80}?\\b([A-Za-z0-9_]{2,24})\\s?[:»>]\\s)(.+)$", Pattern.DOTALL);
    private static final Pattern NOISE = Pattern.compile("^[\\p{N}\\p{P}\\p{S}\\s]*$|^https?://\\S+$");

    private static boolean openMenuNextTick;
    private static Field allMessagesField;
    private static Method refreshMethod;
    private static boolean reflectionBroken;

    private ClientHandler() {}

    private static <K, V> Map<K, V> lru(int max) {
        return Collections.synchronizedMap(new LinkedHashMap<>(max, 0.75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<K, V> e) { return size() > max; }
        });
    }

    static void init() {
        Config.load();
        FMLJavaModLoadingContext.get().getModEventBus().addListener((RegisterKeyMappingsEvent e) -> e.register(MENU_KEY));
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, ClientHandler::onSend);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, ClientHandler::onReceive);
        MinecraftForge.EVENT_BUS.addListener(ClientHandler::onCommands);
        MinecraftForge.EVENT_BUS.addListener(ClientHandler::onTick);
        MinecraftForge.EVENT_BUS.addListener(ClientHandler::onLogin);
        MinecraftForge.EVENT_BUS.addListener(ClientHandler::onScreenInit);
        ModLoadingContext.get().registerExtensionPoint(ConfigScreenHandler.ConfigScreenFactory.class,
                () -> new ConfigScreenHandler.ConfigScreenFactory((mc, parent) -> new TranslatorScreen(parent)));
    }

    static Minecraft mc() { return Minecraft.getInstance(); }

    // ================= исходящие =================

    private static final class Outgoing {
        final String prefix, original;
        volatile String result; // null — ещё переводится
        volatile String error;
        Outgoing(String prefix, String o) { this.prefix = prefix; original = o; }
    }

    /** Очередь отправки: перевод идёт параллельно, но в чат уходит строго в порядке написания. */
    private static final ArrayDeque<Outgoing> QUEUE = new ArrayDeque<>();

    private static void onSend(ClientChatEvent e) {
        String raw = e.getMessage();
        if (raw == null || raw.isBlank() || raw.startsWith("/")) return;
        if (!Config.send) return;

        // «!» в начале — это глобальный чат сервера: не отдаём его переводчику, приклеиваем обратно
        int p = 0;
        while (p < raw.length() && raw.charAt(p) == '!') p++;
        String prefix = raw.substring(0, p), msg = raw.substring(p).strip();
        if (msg.isEmpty()) return;

        String to = Config.outLang;
        // быстрые пути без сети: уже на нужном языке / нечего переводить / есть в кэше
        String instant = (!worthTranslating(msg) || Languages.clearlyIn(msg, to)) ? msg : CACHE.get(to + "\0" + msg);
        if (instant != null && QUEUE.isEmpty() && prefix.length() + instant.length() <= 256) {
            if (!instant.equals(msg)) { SENT.put(instant.trim(), msg); e.setMessage(prefix + instant); }
            return; // уходит мгновенно, без сети
        }

        e.setCanceled(true);
        Outgoing o = new Outgoing(prefix, msg);
        QUEUE.add(o);
        if (instant != null) { o.result = instant; flush(); return; } // ждёт только тех, кто перед ним в очереди
        mc().gui.setOverlayMessage(Component.literal(Config.L("⟳ translating → ", "⟳ перевод → ") + Languages.shortTag(to) + "…").withStyle(ChatFormatting.GRAY), false);
        Engines.translate(msg, to, Config.engineOut, HEDGE_OUT).whenComplete((res, err) -> {
            if (err == null && res != null) {
                // уже на нужном языке — отправляем как написано (не даём переводчику «перефразировать»)
                o.result = Languages.same(res.detected(), to) ? msg : res.text();
                CACHE.put(to + "\0" + msg, o.result);
            } else {
                o.error = Engines.reason(err);
                o.result = msg;
            }
            mc().execute(ClientHandler::flush);
        });
    }

    private static void flush() {
        while (!QUEUE.isEmpty() && QUEUE.peek().result != null) {
            Outgoing o = QUEUE.poll();
            var p = mc().player;
            if (p == null) { QUEUE.clear(); return; }
            if (o.error != null)
                local(tag().append(Component.literal(Config.L("translation failed (", "не перевелось (") + o.error + Config.L(") — sent as is", ") — отправлено как есть")).withStyle(ChatFormatting.RED)));
            for (String part : split(o.result, 256 - o.prefix.length())) {
                SENT.put(part.trim(), o.original);
                p.connection.sendChat(o.prefix + part); // каждый кусок длинного сообщения — тоже в глобальный
            }
        }
    }

    /** Лимит чата 256 символов — режем по словам. */
    private static List<String> split(String s, int max) {
        List<String> out = new ArrayList<>();
        s = s.strip();
        while (s.length() > max) {
            int cut = s.lastIndexOf(' ', max);
            if (cut < max / 2) cut = max;
            out.add(s.substring(0, cut).strip());
            s = s.substring(cut).strip();
        }
        if (!s.isEmpty()) out.add(s);
        return out;
    }

    // ================= входящие =================

    private static void onReceive(ClientChatReceivedEvent e) {
        if (!Config.read || e.isCanceled()) return;
        if (e instanceof ClientChatReceivedEvent.System s && s.isOverlay()) return;
        Component msg = e.getMessage();
        String full = msg.getString();
        if (full == null || full.isBlank()) return;

        int prefixLen; String name; String body;
        Matcher m = ANGLE.matcher(full);
        Matcher c;
        if (m.matches()) { prefixLen = m.end(1); name = m.group(2); body = m.group(3); }
        else if ((c = COLON.matcher(full)).matches()) { prefixLen = c.end(1); name = c.group(2); body = c.group(3); }
        else return; // системные сообщения сервера/модов без ника не трогаем

        if (isMe(e.getSender(), name)) {
            String orig = SENT.get(body.trim());
            if (orig != null && !orig.trim().equals(body.trim())) e.setMessage(msg.copy().withStyle(st -> st.withHoverEvent(
                    new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(Config.L("Original:\n", "Оригинал:\n") + orig)))));
            return;
        }
        String to = Config.inLang;
        if (!worthTranslating(body) || Languages.clearlyIn(body, to)) return;
        if (INFLIGHT.get() >= MAX_INCOMING) return; // флуд в чате — не копим очередь, остаётся оригинал

        // сообщение показывается сразу (без задержки), перевод подменяет его на месте, когда придёт
        String key = to + "\0" + body;
        String cached = CACHE.get(key);
        if (cached != null) {
            if (!cached.equals(body)) e.setMessage(rebuild(msg, prefixLen, cached, null, full));
            return;
        }
        INFLIGHT.incrementAndGet();
        final int pl = prefixLen;
        Engines.translate(body, to, Config.engineIn, HEDGE_IN).whenComplete((res, err) -> {
            INFLIGHT.decrementAndGet();
            if (err != null || res == null) return;
            boolean same = Languages.same(res.detected(), to) || res.text().equalsIgnoreCase(body.trim());
            CACHE.put(key, same ? body : res.text());
            if (same) return;
            mc().execute(() -> {
                Component nc = rebuild(msg, pl, res.text(), res.detected(), full);
                if (!replaceInChat(msg, full, nc)) local(nc);
            });
        });
    }

    /** «[EN] <Ник> перевод» с сохранением цветов ника/префикса; при наведении — оригинал. */
    static Component rebuild(Component original, int prefixLen, String translated, String detected, String full) {
        MutableComponent out = Component.empty();
        if (Config.showTag)
            out.append(Component.literal("[" + (detected == null || detected.isBlank() ? "≈" : Languages.shortTag(detected)) + "] ")
                    .withStyle(ChatFormatting.DARK_AQUA));
        int[] pos = {0};
        Style[] bodyStyle = {null};
        original.visit((style, text) -> {
            int start = pos[0], end = start + text.length();
            if (start < prefixLen) out.append(Component.literal(text.substring(0, Math.min(text.length(), prefixLen - start))).withStyle(style));
            if (end > prefixLen && bodyStyle[0] == null) bodyStyle[0] = style;
            pos[0] = end;
            return Optional.empty();
        }, Style.EMPTY);
        HoverEvent hover = new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(Config.L("Original:\n", "Оригинал:\n") + full));
        Style bs = (bodyStyle[0] == null ? Style.EMPTY : bodyStyle[0]).withHoverEvent(hover);
        out.append(Component.literal(translated).withStyle(bs));
        return out;
    }

    @SuppressWarnings("unchecked")
    private static boolean replaceInChat(Component original, String full, Component replacement) {
        if (reflectionBroken) return false;
        try {
            ChatComponent chat = mc().gui.getChat();
            if (allMessagesField == null) {
                allMessagesField = ObfuscationReflectionHelper.findField(ChatComponent.class, "f_93760_");
                refreshMethod = ObfuscationReflectionHelper.findMethod(ChatComponent.class, "m_241120_");
            }
            List<GuiMessage> all = (List<GuiMessage>) allMessagesField.get(chat);
            int n = Math.min(all.size(), 60);
            for (int i = 0; i < n; i++) {
                GuiMessage g = all.get(i);
                if (g.content() == original || g.content().getString().equals(full)) {
                    all.set(i, new GuiMessage(g.addedTime(), replacement, g.signature(), g.tag()));
                    refreshMethod.invoke(chat);
                    return true;
                }
            }
        } catch (Throwable t) {
            reflectionBroken = true;
            System.out.println("[ChatTranslator] cannot replace chat lines, will add translation as a new line: " + t);
        }
        return false;
    }

    // ================= общее =================

    /** Есть буквы, не одна ссылка/смайл/цифры, и хотя бы 2 буквы. */
    static boolean worthTranslating(String s) {
        if (NOISE.matcher(s).matches() || !Languages.hasLetters(s)) return false;
        return s.codePoints().filter(Character::isLetter).count() >= 2;
    }

    private static boolean isMe(UUID sender, String name) {
        var p = mc().player;
        if (p == null) return false;
        if (sender != null && !sender.equals(new UUID(0, 0)) && sender.equals(p.getUUID())) return true;
        return name != null && name.trim().replaceAll("§.", "").endsWith(p.getGameProfile().getName());
    }

    static MutableComponent tag() {
        return Component.literal(Config.L("[Translator] ", "[Переводчик] ")).withStyle(ChatFormatting.DARK_AQUA);
    }

    static void local(Component c) {
        Minecraft m = mc();
        if (m.gui != null) m.gui.getChat().addMessage(c);
    }

    private static void onLogin(ClientPlayerNetworkEvent.LoggingIn e) {
        Engines.resetFailures();
        Engines.warmUp(Config.outLang); // заранее открыть соединения — первое сообщение не ждёт TLS-рукопожатия
    }

    private static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft m = mc();
        if (openMenuNextTick && m.screen == null) { openMenuNextTick = false; m.setScreen(new TranslatorScreen(null)); }
        while (MENU_KEY.consumeClick()) if (m.screen == null) m.setScreen(new TranslatorScreen(null));
    }

    private static void onScreenInit(ScreenEvent.Init.Post e) {
        if (Config.chatButton && e.getScreen() instanceof ChatScreen chat) e.addListener(new ChatToggleButton(chat));
    }

    // ================= /tr =================

    private static LiteralArgumentBuilder<CommandSourceStack> lit(String s) { return LiteralArgumentBuilder.literal(s); }

    private static RequiredArgumentBuilder<CommandSourceStack, String> langArg() {
        return RequiredArgumentBuilder.<CommandSourceStack, String>argument("lang", StringArgumentType.word())
                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(Languages.all().stream().map(Languages.Lang::code), b));
    }

    private static void onCommands(RegisterClientCommandsEvent e) {
        e.getDispatcher().register(lit("tr")
                .executes(c -> { openMenuNextTick = true; return 1; })
                .then(lit("on").executes(c -> { Config.send = Config.read = true; Config.save(); status(); return 1; }))
                .then(lit("off").executes(c -> { Config.send = Config.read = false; Config.save(); status(); return 1; }))
                .then(lit("send").executes(c -> { Config.send = !Config.send; Config.save(); status(); return 1; }))
                .then(lit("read").executes(c -> { Config.read = !Config.read; Config.save(); status(); return 1; }))
                .then(lit("swap").executes(c -> { swap(); status(); return 1; }))
                .then(lit("status").executes(c -> { status(); return 1; }))
                .then(lit("out").then(langArg().executes(c -> setLang(true, StringArgumentType.getString(c, "lang")))))
                .then(lit("in").then(langArg().executes(c -> setLang(false, StringArgumentType.getString(c, "lang"))))));
    }

    private static int setLang(boolean out, String code) {
        String n = Languages.normalize(code);
        if (n == null) { local(tag().append(Component.literal(Config.L("unknown language \"", "не знаю язык «") + code + Config.L("\"", "»")).withStyle(ChatFormatting.RED))); return 0; }
        if (out) Config.outLang = n; else Config.inLang = n;
        Config.save();
        status();
        return 1;
    }

    static void swap() {
        String t = Config.outLang; Config.outLang = Config.inLang; Config.inLang = t; Config.save();
    }

    private static void status() {
        local(tag().append(Component.literal(Config.L("mine → ", "мои → ") + (Config.send ? Languages.get(Config.outLang).name() : Config.L("off", "выкл"))
                        + Config.L("  |  others → ", "  |  чужие → ") + (Config.read ? Languages.get(Config.inLang).name() : Config.L("off", "выкл"))).withStyle(ChatFormatting.YELLOW))
                .append(Component.literal(Config.L("\nMenu: Right Alt, chat button or /tr.", "\nМеню: правый Alt, кнопка в чате или /tr.")).withStyle(ChatFormatting.GRAY)));
    }
}
