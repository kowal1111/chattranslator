package ru.tr.chattr;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.function.Consumer;

/** Выбор языка: поиск (по-русски, на самом языке или по коду) + список всех языков Google. */
public class LanguagePickerScreen extends Screen {
    private final Screen parent;
    private final String current;
    private final Consumer<String> onPick;
    private EditBox search;
    private LangList list;

    public LanguagePickerScreen(Screen parent, String title, String current, Consumer<String> onPick) {
        super(Component.literal(title));
        this.parent = parent;
        this.current = Languages.normalize(current);
        this.onPick = onPick;
    }

    @Override
    protected void init() {
        String q = search == null ? "" : search.getValue();
        search = new EditBox(font, width / 2 - 130, 26, 260, 18, Component.literal(Config.L("Search", "Поиск")));
        search.setHint(Component.literal(Config.L("Search: English, русский, 한국어, ko…", "Поиск: русский, English, 한국어, ko…")).withStyle(s -> s.withColor(0x808080)));
        search.setValue(q);
        search.setResponder(s -> list.fill(s));
        list = new LangList(minecraft, width, height, 50, height - 32, 14);
        addWidget(list);
        addRenderableWidget(search);
        addRenderableWidget(Button.builder(Component.literal(Config.L("Cancel", "Отмена")), b -> onClose()).bounds(width / 2 - 75, height - 26, 150, 20).build());
        list.fill(q);
        setInitialFocus(search);
    }

    void pick(String code) {
        onPick.accept(code);
        minecraft.setScreen(parent);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            LangList.Entry e = list.getSelected() != null ? list.getSelected() : list.children().isEmpty() ? null : list.children().get(0);
            if (e != null) { pick(e.lang.code()); return true; }
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g);
        list.render(g, mx, my, pt);
        g.drawCenteredString(font, title, width / 2, 10, 0xFFFFFF);
        super.render(g, mx, my, pt);
    }

    @Override
    public void onClose() { minecraft.setScreen(parent); }

    class LangList extends ObjectSelectionList<LangList.Entry> {
        LangList(Minecraft mc, int w, int h, int top, int bottom, int itemH) {
            super(mc, w, h, top, bottom, itemH);
        }

        void fill(String q) {
            clearEntries();
            Entry sel = null;
            for (Languages.Lang l : Languages.all()) {
                if (!l.matches(q)) continue;
                Entry e = new Entry(l);
                addEntry(e);
                if (l.code().equals(current)) sel = e;
            }
            setSelected(sel);
            if (sel != null && q.isBlank()) centerScrollOn(sel);
            else setScrollAmount(0);
        }

        @Override public int getRowWidth() { return 280; }
        @Override protected int getScrollbarPosition() { return width / 2 + 150; }

        class Entry extends ObjectSelectionList.Entry<Entry> {
            final Languages.Lang lang;
            Entry(Languages.Lang l) { lang = l; }

            @Override
            public void render(GuiGraphics g, int idx, int top, int left, int w, int h, int mx, int my, boolean hover, float pt) {
                boolean cur = lang.code().equals(current);
                int color = cur ? 0xFFFF55 : hover ? 0xFFFFFF : 0xDDDDDD;
                g.drawString(font, lang.name(), left + 4, top + 2, color);
                String right = lang.nativeName() + "  " + lang.code();
                g.drawString(font, right, left + w - 6 - font.width(right), top + 2, cur ? 0xFFFF55 : 0x909090);
            }

            @Override
            public boolean mouseClicked(double mx, double my, int button) {
                if (button == 0) { pick(lang.code()); return true; }
                return false;
            }

            @Override public Component getNarration() { return Component.literal(lang.label()); }
        }
    }
}
