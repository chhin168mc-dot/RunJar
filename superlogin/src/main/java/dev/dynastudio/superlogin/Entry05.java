package dev.dynastudio.superlogin;

import dev.dynastudio.superlogin.core.Core01;
import dev.dynastudio.superlogin.core.Core21;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class Entry05 extends JavaPlugin {
   private Entry04 platform;

   public void onEnable() {
      String missing = Core21.missingComponent();
      if (missing != null) {
         Core21.failureBanner(this.getLogger()::severe, missing);
         Bukkit.getPluginManager().disablePlugin(this);
      } else {
         this.platform = (Entry04)(isPaper() ? new Entry10(this) : new Entry01(this));
         this.platform.onEnable();
      }
   }

   public void onDisable() {
      if (this.platform != null) {
         this.platform.onDisable();
      }
   }

   public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
      return this.platform == null || this.platform.onCommand(sender, command, label, args);
   }

   public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
      return command.getName().equals("superlogin") && sender.hasPermission("superlogin.admin")
         ? Core01.suggest(args, !(sender instanceof Player), Bukkit.getOnlinePlayers().stream().<String>map(Player::getName).toList())
         : List.of();
   }

   private static boolean isPaper() {
      try {
         Class.forName("io.papermc.paper.event.player.AsyncChatEvent");
         return true;
      } catch (ClassNotFoundException var1) {
         return false;
      }
   }
}
