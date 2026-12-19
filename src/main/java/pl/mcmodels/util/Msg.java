package pl.mcmodels.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

public final class Msg {
    private static final MiniMessage MM = MiniMessage.miniMessage();

    private Msg() {}

    /** Parsuje MiniMessage i usuwa domyslne podkreslenie/pochylenie z tekstu. */
    public static Component mm(String text) {
        return MM.deserialize(text).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    public static String plain(Component c) {
        return PlainTextComponentSerializer.plainText().serialize(c);
    }

    /** Usuwa znaczniki MiniMessage z tekstu gracza. */
    public static String escape(String text) {
        return MM.escapeTags(text);
    }

    /** Zamienia dowolny tekst gracza na bezpieczny fragment MiniMessage. */
    public static String safe(String text) {
        return MM.escapeTags(text == null ? "" : text);
    }
}
