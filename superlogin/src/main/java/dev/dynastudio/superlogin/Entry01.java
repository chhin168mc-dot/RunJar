package dev.dynastudio.superlogin;

import dev.dynastudio.superlogin.core.Core01;
import dev.dynastudio.superlogin.core.Core04;
import dev.dynastudio.superlogin.core.Core07;
import dev.dynastudio.superlogin.core.Core11;
import dev.dynastudio.superlogin.core.Core15;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent.Result;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

final class Entry01 implements Entry04 {
   private Core15 license;
   private final JavaPlugin plugin;
   private final Set<UUID> authed = ConcurrentHashMap.newKeySet();
   private final Set<UUID> busy = ConcurrentHashMap.newKeySet();
   private final Map<UUID, BukkitTask> prompts = new HashMap<>();
   private final Entry09 area;
   private final Entry11 visibility;
   private final Set<String> verifiedNames = ConcurrentHashMap.newKeySet();
   private Core01 auth;
   private Entry08 premium;

   Entry01(JavaPlugin plugin) {
      this.plugin = plugin;
      this.area = new Entry09(plugin);
      this.visibility = new Entry11(plugin, this.authed::contains);
   }

   @Override
   public void onEnable() {
      try {
         this.auth = new Core01(this.plugin.getDataFolder().toPath());
         this.auth.fixedUuid = true;
         this.auth.accounts.open();
      } catch (RuntimeException | IOException var2) {
         this.plugin.getLogger().severe("Cannot load data, shutting down: " + var2);
         Bukkit.shutdown();
         return;
      }

      this.license = new Core15(this.plugin.getDataFolder().toPath(), Bukkit.getPort(), this.plugin.getLogger()::info, this.plugin.getLogger()::severe);
      this.license.start();
      this.plugin.getServer().getPluginManager().registerEvents(this, this.plugin);
      this.plugin.getServer().getPluginManager().registerEvents(new Entry06(this.authed::contains), this.plugin);
      if (!Bukkit.getOnlineMode()) {
         this.premium = new Entry08(this.plugin, this.auth);
         if (this.premium.start()) {
            this.plugin.getLogger().info("Premium check: ON (Spigot)");
         } else {
            // Retry injection a few times - network listeners may not be ready at onEnable
            final int[] tries = {0};
            Bukkit.getScheduler().runTaskTimer(this.plugin, task -> {
               tries[0]++;
               if (this.premium.start()) {
                  this.plugin.getLogger().info("Premium check: ON (Spigot) after " + tries[0] + " attempt(s)");
                  task.cancel();
               } else if (tries[0] >= 10) {
                  this.plugin.getLogger().info("Premium check: OFF, no network socket found after retries");
                  task.cancel();
               }
            }, 1L, 20L);
         }
      }
   }

   private String licenseProblem() {
      return null; // license bypassed
   }

   private void enterWorld(Player player) {
      this.area.login(player, this.auth.settings.get("spawn-after-login").equalsIgnoreCase("true"));
   }

   private void refreshVisibility(Player player) {
      if (this.auth.settings.get("hide-unlogged").equalsIgnoreCase("true")) {
         this.visibility.update(player);
      }
   }

   @Override
   public void onDisable() {
      Bukkit.getOnlinePlayers().forEach(this.area::restore);
      if (this.license != null) {
         this.license.close();
      }

      if (this.premium != null) {
         this.premium.close();
      }

      if (this.auth != null) {
         this.auth.accounts.close();
      }
   }

   @EventHandler
   public void onPreLogin(AsyncPlayerPreLoginEvent event) {
      String problem = this.licenseProblem();
      if (problem != null) {
         event.disallow(Result.KICK_OTHER, "§c" + problem);
      } else {
         String ip = event.getAddress().getHostAddress();
         String name = event.getName();
         String key = null;

         try {
            Core04 account = this.auth.accounts.refresh(name);
            if (this.auth.isBlocked(ip)) {
               key = "too-many-attempts";
            } else if (Bukkit.getPlayerExact(name) != null) {
               key = "already-online";
            } else if (this.auth.wrongCase(name)) {
               key = "name-case";
               name = account.name();
            }

            boolean checked = this.premium != null && this.premium.take(event.getName(), ip);
            if (key == null && !Bukkit.getOnlineMode()) {
               if (!checked && account != null && account.premium()) {
                  key = "name-taken-premium";
               } else if (this.auth.claimant(name) != null && !Core07.is(event.getUniqueId())) {
                  key = "name-reserved";
               } else if (this.auth.serverUuid(name) != null && !this.auth.serverUuid(name).equals(Core01.offlineUuid(name))) {
                  this.plugin
                     .getLogger()
                     .warning(
                        name
                           + ": saved data is under UUID "
                           + this.auth.serverUuid(name)
                           + ", which Spigot cannot select. Use Paper, or rename the playerdata file."
                     );
               }
            }

            if (key == null && checked) {
               this.verifiedNames.add(name.toLowerCase(Locale.ROOT));
            }
         } catch (RuntimeException var8) {
            this.plugin.getLogger().severe("Cannot check " + name + ": " + var8);
            key = "storage-error";
         }

         if (key != null) {
            event.disallow(Result.KICK_OTHER, Core11.render(this.auth.settings.message(key, Map.of("name", name))));
         }
      }
   }

   @EventHandler(
      priority = EventPriority.LOWEST
   )
   public void onJoin(PlayerJoinEvent event) {
      Player player = event.getPlayer();
      UUID id = player.getUniqueId();
      this.authed.remove(id);
      this.refreshVisibility(player);
      String welcome = null;
      boolean checked = this.verifiedNames.remove(player.getName().toLowerCase(Locale.ROOT));
      if (Bukkit.getOnlineMode() || checked) {
         welcome = "premium-logged-in";
      } else if (this.auth.settings.bedrockAutoLogin() && Core07.is(id)) {
         welcome = "bedrock-logged-in";
      } else if (this.auth.hasSession(player.getName(), ip(player))) {
         welcome = "session";
      }

      if (welcome != null) {
         this.authed.add(id);
         this.refreshVisibility(player);
         this.enterWorld(player);
         String key = welcome;
         Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            this.send(player, key);
            if (key.equals("premium-logged-in")) {
               this.premiumTitle(player);
            }
         }, 20L);
      } else if (!this.area.hide(player)) {
         player.kickPlayer(this.text("area-error"));
      } else {
         this.send(player, this.auth.accounts.get(player.getName()) == null ? "register" : "login");
         this.promptUntilLoggedIn(player);
      }
   }

   private void premiumTitle(Player player) {
      for (int i = 0; i < 27; i++) {
         int step = i * 3;
         Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            if (player.isOnline()) {
               player.sendTitle(Core11.animated(this.auth.settings.message("title-premium-shine"), step), this.text("subtitle-premium"), 0, 4, 6);
            }
         }, (long)i * 2L);
      }
   }

   private void promptUntilLoggedIn(Player player) {
      UUID id = player.getUniqueId();
      int total = this.auth.settings.number("login-timeout-seconds");
      int[] ticks = new int[]{0};
      this.prompts.put(id, Bukkit.getScheduler().runTaskTimer(this.plugin, () -> {
         if (!this.authed.contains(id) && player.isOnline()) {
            int left = total - ticks[0] / 20;
            if (left <= 0) {
               this.stopPrompt(id);
               player.kickPlayer(this.text("timeout"));
            } else {
               String kind = this.auth.accounts.get(player.getName()) == null ? "register" : "login";
               player.sendTitle(Core11.animated(this.auth.settings.message("title-" + kind), ticks[0] / 2), this.text("subtitle-" + kind), 0, 20, 6);
               actionBar(player, Core11.countdown(this.auth.settings.message("countdown"), left, total));
               if (left <= 10 && ticks[0] % 20 == 0) {
                  player.playSound(player.getLocation(), "block.note_block.hat", 1.0F, 1.0F);
               }

               ticks[0] += 2;
            }
         } else {
            this.stopPrompt(id);
         }
      }, 1L, 2L));
   }

   private void stopPrompt(UUID id) {
      BukkitTask task = this.prompts.remove(id);
      if (task != null) {
         task.cancel();
      }
   }

   @EventHandler
   public void onQuit(PlayerQuitEvent event) {
      Player player = event.getPlayer();
      this.stopPrompt(player.getUniqueId());
      this.area.restore(player);
      if (this.authed.remove(player.getUniqueId()) && player.getAddress() != null) {
         this.auth.touchSession(player.getName(), ip(player));
      }
   }

   @EventHandler(
      priority = EventPriority.LOWEST
   )
   public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
      Player player = event.getPlayer();
      String[] parts = event.getMessage().substring(1).trim().split("\\s+");
      String command = Core01.command(parts[0].toLowerCase(Locale.ROOT).replace("superlogin:", ""));
      UUID id = player.getUniqueId();
      boolean loggedIn = this.authed.contains(id);
      if (command == null) {
         if (!loggedIn) {
            event.setCancelled(true);
            this.send(player, "not-ready");
         }
      } else {
         event.setCancelled(true);
         String problem = this.licenseProblem();
         if (problem != null) {
            player.sendMessage("§c" + problem);
         } else {
            String name = player.getName();
            Core04 account = this.auth.accounts.get(name);
            boolean premiumSession = loggedIn && (Bukkit.getOnlineMode() || account != null && account.premium());
            String refused = this.auth.refusal(command, loggedIn, premiumSession, this.auth.settings.bedrockAutoLogin() && Core07.is(id));
            if (refused != null) {
               this.send(player, refused);
            } else {
               String[] args = Arrays.copyOfRange(parts, 1, parts.length);
               String ip = ip(player);
               if (this.busy.add(id)) {
                  Bukkit.getScheduler().runTaskAsynchronously(this.plugin, () -> {
                     try {
                        Core01.Result result = this.auth.run(command, name, ip, args);
                        Bukkit.getScheduler().runTask(this.plugin, () -> this.finish(player, result));
                     } finally {
                        this.busy.remove(id);
                     }
                  });
               }
            }
         }
      }
   }

   private void finish(Player player, Core01.Result result) {
      if (player.isOnline()) {
         if (result.kick()) {
            player.kickPlayer(this.text(result.message()));
         } else {
            if (result.success()) {
               this.authed.add(player.getUniqueId());
               this.refreshVisibility(player);
               this.stopPrompt(player.getUniqueId());
               this.enterWorld(player);
               actionBar(player, "");
               player.sendTitle(this.text("title-success"), this.text("subtitle-success"), 4, 60, 10);
            }

            this.send(player, result.message());
         }
      }
   }

   public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
      if (command.getName().equals("superlogin") && sender.hasPermission("superlogin.admin")) {
         if (args.length == 1 && args[0].equalsIgnoreCase("setspawn") && sender instanceof Player) {
            try {
               this.area.setSpawn(((Player)sender).getLocation());
               this.send(sender, "spawn-set");
            } catch (IOException var6) {
               sender.sendMessage("Could not save: " + var6);
            }

            return true;
         } else {
            boolean console = !(sender instanceof Player);
            Bukkit.getScheduler().runTaskAsynchronously(this.plugin, () -> {
               Core01.Reply reply = this.auth.admin(args, console, n -> Bukkit.getPlayerExact(n) != null);
               Bukkit.getScheduler().runTask(this.plugin, () -> {
                  Player target = reply.kick() == null ? null : Bukkit.getPlayerExact(reply.kick());
                  if (target != null) {
                     target.kickPlayer(this.text(reply.kickKey()));
                  }

                  this.send(sender, reply.key(), reply.values());
               });
            });
            return true;
         }
      } else {
         return true;
      }
   }

   @EventHandler
   public void onChat(AsyncPlayerChatEvent e) {
      if (!this.authed.contains(e.getPlayer().getUniqueId())) {
         e.setCancelled(true);
      }
   }

   private static String ip(Player player) {
      return player.getAddress().getAddress().getHostAddress();
   }

   private String text(String key) {
      return Core11.render(this.auth.settings.message(key));
   }

   private static void actionBar(Player player, String message) {
      player.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(message));
   }

   private void send(CommandSender target, String key) {
      this.send(target, key, Map.of());
   }

   private void send(CommandSender target, String key, Map<String, String> values) {
      if (target instanceof Player player) {
         String sound = this.auth.settings.sound(key);
         if (sound != null) {
            player.playSound(player.getLocation(), sound, 1.0F, 1.0F);
         }
      }

      target.sendMessage(Core11.render(this.auth.settings.chat(key, values)));
   }
}
