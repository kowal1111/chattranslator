package ru.tr.chattr;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.ArrayList;
import java.util.List;

import static ru.tr.chattr.Config.L;

/** Главное меню переводчика. Язык интерфейса — Config.uiLang (по умолчанию английский). */
public class TranslatorScreen extends Screen {
    private final Screen parent;
    private Button sendBtn, sendLangBtn, readBtn, readLangBtn, tagBtn, outEngBtn, inEngBtn, pingBtn, uiBtn;
    private final List<Button> engineBtns = new ArrayList<>();
    private boolean pinging;

    public TranslatorScreen(Screen parent) {
        super(Component.literal("Chat Translator"));
        this.parent = parent;
    }

    private static Tooltip tip(String en, String ru) { return Tooltip.create(Component.literal(L(en, ru))); }

    @Override
    protected void init() {
        engineBtns.clear();
        int w = 300, cx = width / 2, left = cx - w / 2;
        int total = 14 + 5 * 22 + 12 + 5 * 22 + 26;
        int y = Math.max(22, (height - total) / 2 + 12);

        sendBtn = addRenderableWidget(Button.builder(Component.empty(), b -> { Config.send = !Config.send; changed(); })
                .bounds(left, y, 120, 20).tooltip(tip("Translate what you type into the server language",
                        "Переводить то, что ты пишешь, на язык сервера")).build());
        sendLangBtn = addRenderableWidget(Button.builder(Component.empty(), b -> minecraft.setScreen(
                new LanguagePickerScreen(this, L("My messages are sent in…", "Мои сообщения уходят на языке…"), Config.outLang,
                        c -> { Config.outLang = c; changed(); })))
                .bounds(left + 124, y, w - 124, 20).build());
        y += 22;
        readBtn = addRenderableWidget(Button.builder(Component.empty(), b -> { Config.read = !Config.read; changed(); })
                .bounds(left, y, 120, 20).tooltip(tip("Translate other players' messages for you",
                        "Переводить сообщения других игроков для тебя")).build());
        readLangBtn = addRenderableWidget(Button.builder(Component.empty(), b -> minecraft.setScreen(
                new LanguagePickerScreen(this, L("Translate others' messages into…", "Чужие сообщения переводить на…"), Config.inLang,
                        c -> { Config.inLang = c; changed(); })))
                .bounds(left + 124, y, w - 124, 20).build());
        y += 22;
        addRenderableWidget(Button.builder(Component.literal(L("⇄ Swap languages", "⇄ Поменять языки")), b -> { ClientHandler.swap(); refresh(); })
                .bounds(left, y, 120, 20).build());
        tagBtn = addRenderableWidget(Button.builder(Component.empty(), b -> { Config.showTag = !Config.showTag; changed(); })
                .bounds(left + 124, y, w - 124, 20).tooltip(tip("[EN]/[KO]… tag before a translated message",
                        "Метка [EN]/[KO]… перед переведённым сообщением")).build());
        y += 22;
        outEngBtn = addRenderableWidget(Button.builder(Component.empty(), b -> { Config.engineOut = cycle(Config.engineOut, hasShiftDown()); changed(); })
                .bounds(left, y, w, 20).tooltip(tip(
                        "Which translator handles YOUR messages.\nClick — next, Shift+click — previous.\nIf it is slow, the fastest one backs it up.",
                        "Каким переводчиком переводить ТВОИ сообщения.\nКлик — следующий, Shift+клик — предыдущий.\nЕсли он не ответил быстро — подстрахует самый быстрый.")).build());
        y += 22;
        inEngBtn = addRenderableWidget(Button.builder(Component.empty(), b -> { Config.engineIn = cycle(Config.engineIn, hasShiftDown()); changed(); })
                .bounds(left, y, w, 20).tooltip(tip(
                        "Which translator handles OTHER players' messages.\n\"Auto\" — the fastest one by measured ping (best for busy chat).",
                        "Каким переводчиком переводить ЧУЖИЕ сообщения.\n«Авто» — самый быстрый по замерам (лучше для чата с флудом).")).build());
        y += 22 + 14;

        // список серверов перевода: две колонки, клик — вкл/выкл
        int col = (w - 4) / 2;
        for (int i = 0; i < Engines.ALL.size(); i++) {
            Engines.Engine e = Engines.ALL.get(i);
            int bx = left + (i % 2) * (col + 4), by = y + (i / 2) * 22;
            Button b = Button.builder(Component.empty(), btn -> {
                        if (!e.configured()) return;
                        if (!Config.disabledEngines.remove(e.id)) Config.disabledEngines.add(e.id);
                        changed();
                    }).bounds(bx, by, col, 20)
                    .tooltip(Tooltip.create(Component.literal(e.name + "\n" + L("Quality: ", "Качество: ") + e.quality + "/10"
                            + (e.qualityTested ? L(" (tested)", " (проверено тестами)") : L(" (estimate, can't test without a key)", " (оценка, без ключа не проверить)"))
                            + "\n" + e.note()
                            + (e.needsConfig ? L("\nKey/URL goes in config/chattranslator.properties", "\nКлюч/адрес — в config/chattranslator.properties") : "")))).build();
            engineBtns.add(addRenderableWidget(b));
        }
        y += ((Engines.ALL.size() + 1) / 2) * 22 + 4;

        pingBtn = addRenderableWidget(Button.builder(Component.empty(), b -> {
            pinging = true;
            refresh();
            Engines.resetFailures();
            Engines.pingAll(Config.outLang).whenComplete((v, t) -> minecraft.execute(() -> { pinging = false; refresh(); }));
        }).bounds(left, y, 98, 20).build());
        uiBtn = addRenderableWidget(Button.builder(Component.empty(), b -> {
            Config.uiLang = "ru".equals(Config.uiLang) ? "en" : "ru";
            Config.save();
            rebuildWidgets(); // перерисовать все надписи и подсказки на новом языке
        }).bounds(left + 101, y, 98, 20).tooltip(tip("Language of this menu", "Язык этого меню")).build());
        addRenderableWidget(Button.builder(Component.literal(L("Done", "Готово")), b -> onClose()).bounds(left + 202, y, w - 202, 20).build());
        refresh();
    }

    private static String cycle(String cur, boolean back) {
        List<String> opts = new ArrayList<>();
        opts.add("auto");
        for (Engines.Engine e : Engines.ALL) if (e.enabled()) opts.add(e.id);
        int i = opts.indexOf(cur);
        if (i < 0) i = 0;
        return opts.get(Math.floorMod(i + (back ? -1 : 1), opts.size()));
    }

    private void changed() { Config.save(); refresh(); }

    private static Component onOff(String label, boolean on) {
        return Component.literal(label + ": ").append(on ? Component.literal(L("ON", "ВКЛ")).withStyle(ChatFormatting.GREEN)
                : Component.literal(L("off", "выкл")).withStyle(ChatFormatting.RED));
    }

    private static Component langLabel(String code, boolean active) {
        Languages.Lang l = Languages.get(code);
        return Component.literal("→ ").append(Component.literal(l.name()).withStyle(active ? ChatFormatting.YELLOW : ChatFormatting.GRAY))
                .append(Component.literal(" (" + Languages.shortTag(code) + ")  ▼").withStyle(ChatFormatting.DARK_GRAY));
    }

    private static Component engineLabel(String prefix, String id) {
        MutableComponent c = Component.literal(prefix);
        Engines.Engine e = Engines.byId(id);
        if (e == null || !e.enabled()) return c.append(Component.literal(L("Auto (fastest)", "Авто (самый быстрый)")).withStyle(ChatFormatting.AQUA));
        return c.append(Component.literal(e.name).withStyle(ChatFormatting.AQUA)).append(" ").append(quality(e, true));
    }

    static Component quality(Engines.Engine e, boolean full) {
        ChatFormatting col = e.quality >= 8 ? ChatFormatting.GREEN : e.quality >= 6 ? ChatFormatting.YELLOW : ChatFormatting.RED;
        return Component.literal("★" + e.quality + (full ? "/10" : "") + (e.qualityTested ? "" : "?")).withStyle(col);
    }

    private static Component ping(Engines.Engine e) {
        if (!e.configured()) return Component.literal(L("no key", "нет ключа")).withStyle(ChatFormatting.DARK_GRAY);
        if (e.coolingDown()) return Component.literal(L("paused", "пауза")).withStyle(ChatFormatting.GOLD);
        if (e.lastError() != null && e.lastMs() < 0) return Component.literal("✖").withStyle(ChatFormatting.RED);
        if (e.lastMs() < 0) return Component.literal("—").withStyle(ChatFormatting.DARK_GRAY);
        long ms = e.lastMs();
        ChatFormatting col = ms < 400 ? ChatFormatting.GREEN : ms < 1000 ? ChatFormatting.YELLOW : ChatFormatting.RED;
        return Component.literal(ms + L("ms", "мс")).withStyle(col);
    }

    private void refresh() {
        if (sendBtn == null) return;
        sendBtn.setMessage(onOff(L("Mine", "Мои"), Config.send));
        sendLangBtn.setMessage(langLabel(Config.outLang, Config.send));
        readBtn.setMessage(onOff(L("Others", "Чужие"), Config.read));
        readLangBtn.setMessage(langLabel(Config.inLang, Config.read));
        tagBtn.setMessage(onOff(L("Language tag [EN]", "Метка языка [EN]"), Config.showTag));
        outEngBtn.setMessage(engineLabel(L("Mine via: ", "Мои через: "), Config.engineOut));
        inEngBtn.setMessage(engineLabel(L("Others via: ", "Чужие через: "), Config.engineIn));
        pingBtn.setMessage(Component.literal(pinging ? L("Measuring…", "Замеряю…") : L("Measure ping", "Замерить пинг")));
        pingBtn.active = !pinging;
        uiBtn.setMessage(Component.literal("ru".equals(Config.uiLang) ? "UI: Русский" : "UI: English"));
        for (int i = 0; i < engineBtns.size(); i++) {
            Engines.Engine e = Engines.ALL.get(i);
            boolean on = e.enabled();
            Button b = engineBtns.get(i);
            b.active = e.configured();
            b.setMessage(Component.literal(on ? "✔ " : "✖ ").withStyle(on ? ChatFormatting.GREEN : ChatFormatting.DARK_GRAY)
                    .append(Component.literal(e.name + " ").withStyle(on ? ChatFormatting.WHITE : ChatFormatting.GRAY))
                    .append(quality(e, false)).append(" ").append(ping(e)));
        }
    }

    private int tickCount;

    @Override
    public void tick() {
        if (++tickCount % 10 == 0) refresh(); // пинг/пауза обновляются сами
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float pt) {
        renderBackground(g);
        int top = sendBtn == null ? 20 : sendBtn.getY();
        g.drawCenteredString(font, L("Chat Translator", "Переводчик чата"), width / 2, top - 14, 0xFFFFFF);
        if (!engineBtns.isEmpty()) {
            int ly = engineBtns.get(0).getY() - 11;
            g.drawCenteredString(font, Component.literal(L("Translation servers — click on/off, ★ quality 1–10, ping",
                    "Сервера перевода — клик вкл/выкл, ★ качество 1–10, пинг")).withStyle(ChatFormatting.GRAY), width / 2, ly, 0xFFFFFF);
        }
        super.render(g, mouseX, mouseY, pt);
    }

    @Override
    public void onClose() {
        Config.save();
        minecraft.setScreen(parent);
    }
}
