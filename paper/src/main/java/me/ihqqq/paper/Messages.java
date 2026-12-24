package me.ihqqq.paper;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.Arrays;
import java.util.Objects;

public final class Messages {

    private final YamlConfiguration yaml;

    public Messages(YamlConfiguration yaml) {
        this.yaml = yaml;
    }

    /** {@code pairs} là các cặp tên, giá trị. Giá trị không được hiểu như MiniMessage. */
    public void send(Audience audience, String key, String... pairs) {
        audience.sendMessage(component(key, pairs));
    }

    public Component component(String key, String... pairs) {
        TagResolver[] resolvers = new TagResolver[pairs.length / 2];
        Arrays.setAll(resolvers, i -> Placeholder.unparsed(pairs[2 * i], pairs[2 * i + 1]));
        return MiniMessage.miniMessage()
                .deserialize(Objects.requireNonNullElse(yaml.getString(key), key), resolvers);
    }
}
