package ru.tr.chattr;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;

/** Маленькая кнопка «→ RU» над строкой чата: ЛКМ — меню переводчика (набранный текст сохраняется). */
public class ChatToggleButton extends Button {
    public ChatToggleButton(ChatScreen chat) {
        super(chat.width - 74, chat.height - 28, 72, 12, label(), b -> open(chat), DEFAULT_NARRATION);
        setTooltip(Tooltip.create(Component.literal(Config.L("Chat Translator: click for menu", "Переводчик чата: клик — меню"))));
    }

    static Component label() {
        if (!Config.send) return Component.literal(Config.L("translate: off", "перевод: выкл")).withStyle(ChatFormatting.GRAY);
        return Component.literal("→ " + Languages.shortTag(Config.outLang) + " ").withStyle(ChatFormatting.GREEN)
                .append(Component.literal("⚙").withStyle(ChatFormatting.GRAY));
    }

    private static void open(ChatScreen chat) {
        String typed = "";
        for (GuiEventListener l : chat.children())
            if (l instanceof EditBox box) { typed = box.getValue(); break; }
        Minecraft.getInstance().setScreen(new TranslatorScreen(new ChatScreen(typed)));
    }
}
