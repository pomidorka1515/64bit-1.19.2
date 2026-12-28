package net.minecraft.client.resources.language;

import net.minecraft.locale.Language;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.IllegalFormatException;

@OnlyIn(Dist.CLIENT)
public class I18n {
    private static volatile Language language = Language.getInstance();

    private I18n() {}

    static void setLanguage(Language pLanguage) {
        language = pLanguage;
    }

    public static String get(String pTranslateKey, Object... pParameters) {
        String s = language.getOrDefault(pTranslateKey);

        try {
            return String.format(s, pParameters);
        } catch (IllegalFormatException illegalformatexception) {
            return "Format error: " + s;
        }
    }

    public static boolean exists(String pKey) {
        return language.has(pKey);
    }
}
