package me.ihqqq.paper.adapter;

import me.ihqqq.core.model.Box;
import org.bukkit.World;
import org.bukkit.entity.Player;

public interface AreaCheck {
    boolean allows(Player player, World world, Box box);
}
