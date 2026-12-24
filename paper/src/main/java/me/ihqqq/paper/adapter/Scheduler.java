package me.ihqqq.paper.adapter;

import org.bukkit.plugin.Plugin;

/** Mọi lịch chạy đi qua đây để sau này hỗ trợ Folia. */
public final class Scheduler {

    private final Plugin plugin;

    public Scheduler(Plugin plugin) {
        this.plugin = plugin;
    }

    public void async(Runnable task) {
        plugin.getServer().getAsyncScheduler().runNow(plugin, t -> task.run());
    }

    public void repeating(Runnable task) {
        plugin.getServer().getGlobalRegionScheduler().runAtFixedRate(plugin, t -> task.run(), 1, 1);
    }

    public void global(Runnable task) {
        if (plugin.isEnabled()) {
            plugin.getServer().getGlobalRegionScheduler().execute(plugin, task);
        }
    }
}
