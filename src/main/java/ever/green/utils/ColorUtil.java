package ever.green.utils;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.jetbrains.annotations.NotNull;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ColorUtil {

    private static final Pattern HEX_PATTERN = Pattern.compile("&#([A-Fa-f0-9]{6})");
    private static final Pattern LEGACY_CODE_PATTERN = Pattern.compile("&([0-9a-fA-Fk-oK-OrR])");
    private static final String RESET_DECORATIONS = "<!bold><!italic><!underlined><!strikethrough><!obfuscated>";

    public static Component parse(@NotNull String text) {
        if (text.isEmpty()) return Component.empty();
        String converted = convertLegacyToMiniMessage(text);
        return MiniMessage.miniMessage().deserialize(converted);
    }

    public static String convertLegacyToMiniMessage(String text) {
        Matcher matcher = HEX_PATTERN.matcher(text);
        StringBuilder buffer = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(buffer, RESET_DECORATIONS + "<#" + matcher.group(1) + ">");
        }
        matcher.appendTail(buffer);
        text = buffer.toString();

        Matcher legacyMatcher = LEGACY_CODE_PATTERN.matcher(text);
        StringBuilder legacyBuffer = new StringBuilder();
        while (legacyMatcher.find()) {
            char code = Character.toLowerCase(legacyMatcher.group(1).charAt(0));
            String replacement = switch (code) {
                case '0' -> RESET_DECORATIONS + "<black>";
                case '1' -> RESET_DECORATIONS + "<dark_blue>";
                case '2' -> RESET_DECORATIONS + "<dark_green>";
                case '3' -> RESET_DECORATIONS + "<dark_aqua>";
                case '4' -> RESET_DECORATIONS + "<dark_red>";
                case '5' -> RESET_DECORATIONS + "<dark_purple>";
                case '6' -> RESET_DECORATIONS + "<gold>";
                case '7' -> RESET_DECORATIONS + "<gray>";
                case '8' -> RESET_DECORATIONS + "<dark_gray>";
                case '9' -> RESET_DECORATIONS + "<blue>";
                case 'a' -> RESET_DECORATIONS + "<green>";
                case 'b' -> RESET_DECORATIONS + "<aqua>";
                case 'c' -> RESET_DECORATIONS + "<red>";
                case 'd' -> RESET_DECORATIONS + "<light_purple>";
                case 'e' -> RESET_DECORATIONS + "<yellow>";
                case 'f' -> RESET_DECORATIONS + "<white>";
                case 'k' -> "<obfuscated>";
                case 'l' -> "<bold>";
                case 'm' -> "<strikethrough>";
                case 'n' -> "<underlined>";
                case 'o' -> "<italic>";
                case 'r' -> "<reset>";
                default -> legacyMatcher.group(0);
            };
            legacyMatcher.appendReplacement(legacyBuffer, Matcher.quoteReplacement(replacement));
        }
        legacyMatcher.appendTail(legacyBuffer);
        return legacyBuffer.toString();
    }
}