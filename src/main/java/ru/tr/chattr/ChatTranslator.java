package ru.tr.chattr;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;

/** Клиентский автопереводчик чата (Forge 1.20.1). Вся логика — в {@link ClientHandler}. */
@Mod(ChatTranslator.MODID)
public class ChatTranslator {
    public static final String MODID = "chattranslator";

    public ChatTranslator() {
        if (FMLEnvironment.dist == Dist.CLIENT) ClientHandler.init();
    }
}
