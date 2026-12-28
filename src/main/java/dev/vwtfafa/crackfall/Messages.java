package dev.vwtfafa.crackfall;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

/**
 * Loads user-facing text from messages.yml. Values use MiniMessage formatting and
 * {@code <name>} placeholders supplied by the caller.
 */
public final class Messages {
    private final MiniMessage miniMessage = MiniMessage.miniMessage();
    private final YamlConfiguration config;

    public Messages(Plugin plugin) {
        File file = new File(plugin.getDataFolder(), "messages.yml");
        if (!file.exists()) {
            plugin.saveResource("messages.yml", false);
        }
        config = YamlConfiguration.loadConfiguration(file);
        try (var stream = plugin.getResource("messages.yml")) {
            if (stream != null) {
                config.setDefaults(
                        YamlConfiguration.loadConfiguration(new InputStreamReader(stream, StandardCharsets.UTF_8)));
            }
        } catch (java.io.IOException exception) {
            plugin.getLogger().warning("Could not load default messages.yml: " + exception.getMessage());
        }
    }

    public Component get(String key, String... placeholders) {
        TagResolver[] resolvers = new TagResolver[placeholders.length / 2];
        for (int i = 0; i + 1 < placeholders.length; i += 2) {
            resolvers[i / 2] = Placeholder.unparsed(placeholders[i], placeholders[i + 1]);
        }
        return miniMessage.deserialize(raw(key), resolvers);
    }

    public Component chat(String key, String... placeholders) {
        return Component.textOfChildren(get("prefix"), get(key, placeholders));
    }

    public Component getWithComponent(String key, String placeholder, Component value) {
        return miniMessage.deserialize(raw(key), Placeholder.component(placeholder, value));
    }

    public Component chatWithComponent(String key, String placeholder, Component value) {
        return Component.textOfChildren(get("prefix"), getWithComponent(key, placeholder, value));
    }

    public String plain(String key, String... placeholders) {
        return PlainTextComponentSerializer.plainText().serialize(get(key, placeholders));
    }

    public void send(CommandSender sender, String key, String... placeholders) {
        sender.sendMessage(chat(key, placeholders));
    }

    private String raw(String key) {
        String value = config.getString(key);
        if (value == null) {
            return "<red>[missing message: " + key + "]</red>";
        }
        return value;
    }
}
