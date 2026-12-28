package dev.dynastudio.superlogin;

import java.util.UUID;
import java.util.function.Predicate;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

final class Entry11 {
   private static final boolean FOLIA = isFolia();
   private final JavaPlugin plugin;
   private final Predicate<UUID> authed;

   Entry11(JavaPlugin plugin, Predicate<UUID> authed) {
      this.plugin = plugin;
      this.authed = authed;
   }

   void update(Player player) {
      for (Player other : Bukkit.getOnlinePlayers()) {
         if (!other.equals(player)) {
            boolean visible = this.authed.test(player.getUniqueId()) && this.authed.test(other.getUniqueId());
            this.set(player, other, visible);
            this.set(other, player, visible);
         }
      }
   }

   private void set(Player viewer, Player target, boolean visible) {
      Runnable change = () -> {
         if (visible) {
            viewer.showPlayer(this.plugin, target);
         } else {
            viewer.hidePlayer(this.plugin, target);
         }
      };
      if (FOLIA) {
         viewer.getScheduler().run(this.plugin, task -> change.run(), null);
      } else {
         change.run();
      }
   }

   private static boolean isFolia() {
      try {
         Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
         return true;
      } catch (ClassNotFoundException var1) {
         return false;
      }
   }
}
