package dev.dynastudio.superlogin;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import dev.dynastudio.superlogin.core.Core01;
import dev.dynastudio.superlogin.core.Core04;
import dev.dynastudio.superlogin.core.Core07;
import dev.dynastudio.superlogin.core.Core12;
import dev.dynastudio.superlogin.core.Core15;
import dev.dynastudio.superlogin.core.Core16;
import io.papermc.paper.event.player.AsyncChatEvent;
import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.sound.Sound.Emitter;
import net.kyori.adventure.sound.Sound.Source;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import net.kyori.adventure.title.Title.Times;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent.Result;
import org.bukkit.plugin.java.JavaPlugin;

final class Entry10 implements Entry04 {
   private final JavaPlugin plugin;
   private static final String CHANNEL = "superlogin:state";
   private final Set<UUID> authed = ConcurrentHashMap.newKeySet();
   private final Set<UUID> verifiedIds = ConcurrentHashMap.newKeySet();
   private final Set<UUID> badStatus = ConcurrentHashMap.newKeySet();
   private final Set<UUID> statusReceived = ConcurrentHashMap.newKeySet();
   private final Set<UUID> busy = ConcurrentHashMap.newKeySet();
   private Core01 auth;
   private boolean proxyMode;
   private Core15 license;
   private String secret = "";
   private String premiumError = "";
   private Entry02 premium;
   private final Entry09 area;
   private final Entry11 visibility;

   Entry10(JavaPlugin plugin) {
      this.plugin = plugin;
      this.area = new Entry09(plugin);
      this.visibility = new Entry11(plugin, this.authed::contains);
   }

   @Override
   public void onEnable() {
      try {
         this.auth = new Core01(this.plugin.getDataFolder().toPath());
      } catch (IOException var14) {
         this.plugin.getLogger().severe("Cannot load data, shutting down: " + var14);
         Bukkit.shutdown();
         return;
      }

      String mode = this.auth.settings.get("mode").toLowerCase(Locale.ROOT);
      YamlConfiguration paper = YamlConfiguration.loadConfiguration(new File("config/paper-global.yml"));
      boolean velocity = paper.getBoolean("proxies.velocity.enabled", false);
      String env = System.getenv("PAPER_VELOCITY_SECRET");
      this.secret = (env != null && !env.isBlank() ? env : paper.getString("proxies.velocity.secret", "")).trim();
      boolean bungee = YamlConfiguration.loadConfiguration(new File("spigot.yml")).getBoolean("settings.bungeecord", false);
      String shared = this.auth.settings.get("proxy-secret");
      boolean viaBungee = !velocity && !shared.isEmpty() && (bungee || mode.equals("proxy"));
      if (viaBungee) {
         this.secret = shared;
      }

      this.proxyMode = velocity || viaBungee || mode.equals("proxy");
      if (!this.proxyMode) {
         try {
            this.auth.accounts.open();
         } catch (RuntimeException | IOException var13) {
            this.plugin.getLogger().severe("Cannot open the accounts, shutting down: " + var13.getMessage());
            Bukkit.shutdown();
            return;
         }
      }

      if (!this.proxyMode) {
         this.license = new Core15(this.plugin.getDataFolder().toPath(), Bukkit.getPort(), this.plugin.getLogger()::info, this.plugin.getLogger()::severe);
         this.license.start();
      } else {
         new Core15(this.plugin.getDataFolder().toPath(), Bukkit.getPort(), this.plugin.getLogger()::info, this.plugin.getLogger()::severe).releaseSlot();
      }

      this.plugin.getServer().getPluginManager().registerEvents(this, this.plugin);
      this.plugin.getServer().getPluginManager().registerEvents(new Entry06(this.authed::contains), this.plugin);
      if (!this.proxyMode && !Bukkit.getOnlineMode()) {
         try {
            this.premium = new Entry02(this.plugin, this.auth);
            this.plugin.getLogger().info("Premium auto-login: ENABLED");
         } catch (ReflectiveOperationException var12) {
            this.premiumError = var12.toString();
            this.plugin.getLogger().severe("Premium auto-login is unavailable on this server build: " + var12);
         }
      }

      if (this.premium == null) {
         this.plugin.getLogger().warning("Premium check is OFF here (proxyMode=" + this.proxyMode + ", online-mode=" + Bukkit.getOnlineMode() + ").");
      }

      for (String line : new String[]{
         "&8&m----------------------------------------",
         " &b&lSuperLogin &fv" + this.plugin.getPluginMeta().getVersion() + " &7by Dyna Studio",
         " &7Platform: &fPaper" + (this.proxyMode ? " (behind Velocity)" : ""),
         " &7Premium check: " + (this.premium != null ? "&aON" : (this.proxyMode ? "&eon Velocity" : "&cOFF")),
         "&8&m----------------------------------------"
      }) {
         Bukkit.getConsoleSender().sendMessage(LegacyComponentSerializer.legacyAmpersand().deserialize(line));
      }

      if (this.proxyMode) {
         this.plugin.getLogger().warning("Proxy mode: the same SuperLogin jar MUST also be installed on Velocity.");
         if (this.secret.isEmpty()) {
            this.plugin.getLogger().severe("No Velocity secret. Enable proxies.velocity in config/paper-global.yml.");
         }

         this.plugin.getServer().getMessenger().registerOutgoingPluginChannel(this.plugin, "superlogin:state");
         this.plugin.getServer().getMessenger().registerIncomingPluginChannel(this.plugin, "superlogin:state", (channel, player, bytes) -> {
            if (Core12.isSetSpawn(this.secret, player.getUniqueId(), bytes)) {
               this.saveSpawn(player);
            } else {
               Boolean state = Core12.read(this.secret, player.getUniqueId(), bytes);
               if (state == null) {
                  this.badStatus.add(player.getUniqueId());
               } else {
                  this.statusReceived.add(player.getUniqueId());
                  player.sendPluginMessage(this.plugin, "superlogin:state", Core12.ack(this.secret, player.getUniqueId()));
                  if (state) {
                     boolean first = this.authed.add(player.getUniqueId());
                     this.refreshVisibility(player);
                     if (first) {
                        this.enterWorld(player);
                     } else {
                        this.area.restore(player);
                     }
                  } else {
                     this.authed.remove(player.getUniqueId());
                     this.refreshVisibility(player);
                  }
               }
            }
         });
      }
   }

   private void requireProxyPlugin(Player player) {
      int timeout = this.auth.settings.number("login-timeout-seconds") * 20;
      int[] waited = new int[]{0};
      player.getScheduler()
         .runAtFixedRate(
            this.plugin,
            task -> {
               UUID id = player.getUniqueId();
               if (this.statusReceived.contains(id)) {
                  task.cancel();
               } else {
                  waited[0] += 100;
                  if (waited[0] >= timeout) {
                     player.kick(this.text("proxy-required"));
                     task.cancel();
                  } else {
                     if (waited[0] == 100) {
                        this.plugin
                           .getLogger()
                           .severe(
                              this.badStatus.contains(id)
                                 ? "Wrong signature from the proxy: use the same jar version and forwarding secret on Velocity."
                                 : "SuperLogin is NOT installed on Velocity. Players stay locked until you install it."
                           );
                     }

                     this.send(player, "proxy-required");
                     this.title(player, "proxy-required-title", "proxy-required-subtitle");
                  }
               }
            },
            null,
            100L,
            100L
         );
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
      Bukkit.getOnlinePlayers().forEach(this.area::restoreOnLeave);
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

   private String licenseProblem() {
      return null; // license bypassed
   }

   @EventHandler
   public void onPreLogin(AsyncPlayerPreLoginEvent event) {
      if (!this.proxyMode) {
         String problem = this.licenseProblem();
         if (problem != null) {
            event.disallow(Result.KICK_OTHER, LegacyComponentSerializer.legacySection().deserialize("§c" + problem));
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

               Entry02.Verified verified = this.premium == null ? null : this.premium.take(event.getName(), ip);
               if (key == null && !Bukkit.getOnlineMode()) {
                  UUID id = verified != null ? verified.uuid() : this.auth.serverUuid(name);
                  if (verified == null && account != null && account.premium()) {
                     key = "name-taken-premium";
                  } else if (id != null) {
                     PlayerProfile profile = Bukkit.createProfileExact(id, verified != null ? verified.name() : name);
                     if (verified != null && verified.textures() != null) {
                        profile.setProperty(new ProfileProperty("textures", verified.textures(), verified.signature()));
                     }

                     event.setPlayerProfile(profile);
                     if (verified != null) {
                        this.verifiedIds.add(id);
                     }
                  } else if (this.auth.claimant(name) != null && !Core07.is(event.getUniqueId())) {
                     key = "name-reserved";
                  }
               }
            } catch (RuntimeException var10) {
               this.plugin.getLogger().severe("Cannot check " + name + ": " + var10);
               key = "storage-error";
            }

            if (key != null) {
               event.disallow(Result.KICK_OTHER, LegacyComponentSerializer.legacySection().deserialize(this.auth.settings.message(key, Map.of("name", name))));
            }
         }
      }
   }

   @EventHandler(
      priority = EventPriority.LOWEST
   )
   public void onJoin(PlayerJoinEvent event) {
      Player player = event.getPlayer();
      if (this.proxyMode) {
         this.authed.remove(player.getUniqueId());
         this.refreshVisibility(player);
         if (!this.auth.settings.get("proxy-hide").equalsIgnoreCase("true")) {
            this.area.restore(player);
         } else if (!this.area.hide(player)) {
            player.kick(this.text("area-error"));
            return;
         }

         this.requireProxyPlugin(player);
      } else {
         this.authed.remove(player.getUniqueId());
         this.refreshVisibility(player);
         if (Bukkit.getOnlineMode() || this.verifiedIds.remove(player.getUniqueId())) {
            this.authed.add(player.getUniqueId());
            this.refreshVisibility(player);
            this.enterWorld(player);
            player.getScheduler().runDelayed(this.plugin, task -> {
               this.send(player, "premium-logged-in");
               this.premiumTitle(player);
            }, null, 20L);
         } else if (this.auth.settings.bedrockAutoLogin() && Core07.is(player.getUniqueId())) {
            this.authed.add(player.getUniqueId());
            this.refreshVisibility(player);
            this.enterWorld(player);
            player.getScheduler().runDelayed(this.plugin, task -> {
               this.send(player, "bedrock-logged-in");
               this.title(player, "title-bedrock", "subtitle-premium");
            }, null, 20L);
         } else if (this.auth.hasSession(player.getName(), player.getAddress().getAddress().getHostAddress())) {
            this.authed.add(player.getUniqueId());
            this.refreshVisibility(player);
            this.enterWorld(player);
            player.getScheduler().runDelayed(this.plugin, task -> this.send(player, "session"), null, 20L);
         } else if (!this.area.hide(player)) {
            player.kick(this.text("area-error"));
         } else {
            String why = this.premium == null ? "why-off" : this.auth.reason(player.getName(), player.getAddress().getAddress().getHostAddress());
            this.plugin
               .getLogger()
               .info(player.getName() + " is treated as cracked: " + (why == null ? "why-hook" : why) + (this.premium == null ? " " + this.premiumError : ""));
            this.send(player, this.auth.accounts.get(player.getName()) == null ? "register" : "login");
            this.promptUntilLoggedIn(player);
         }
      }
   }

   private void promptUntilLoggedIn(Player player) {
      int total = this.auth.settings.number("login-timeout-seconds");
      int[] ticks = new int[]{0};
      player.getScheduler()
         .runAtFixedRate(
            this.plugin,
            task -> {
               if (this.authed.contains(player.getUniqueId())) {
                  task.cancel();
               } else {
                  int left = total - ticks[0] / 20;
                  if (left <= 0) {
                     player.kick(this.text("timeout"));
                     task.cancel();
                  } else {
                     String kind = this.auth.accounts.get(player.getName()) == null ? "register" : "login";
                     player.showTitle(
                        Title.title(
                           Core16.animated(this.auth.settings.message("title-" + kind), ticks[0] / 2),
                           this.text("subtitle-" + kind),
                           Times.times(Duration.ZERO, Duration.ofSeconds(1L), Duration.ofMillis(300L))
                        )
                     );
                     player.sendActionBar(Core16.countdown(this.auth.settings.message("countdown"), left, total));
                     if (left <= 10 && ticks[0] % 20 == 0) {
                        player.playSound(Sound.sound(Key.key("block.note_block.hat"), Source.MASTER, 1.0F, 1.0F), Emitter.self());
                     }

                     ticks[0] += 2;
                  }
               }
            },
            null,
            1L,
            2L
         );
   }

   @EventHandler
   public void onQuit(PlayerQuitEvent event) {
      this.area.restoreOnLeave(event.getPlayer());
      InetSocketAddress address = event.getPlayer().getAddress();
      if (!this.proxyMode && address != null && this.authed.contains(event.getPlayer().getUniqueId())) {
         this.auth.touchSession(event.getPlayer().getName(), address.getAddress().getHostAddress());
      }

      this.authed.remove(event.getPlayer().getUniqueId());
      this.statusReceived.remove(event.getPlayer().getUniqueId());
      this.badStatus.remove(event.getPlayer().getUniqueId());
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
      if (command != null && !this.proxyMode) {
         event.setCancelled(true);
         String problem = this.licenseProblem();
         if (problem != null) {
            player.sendMessage(LegacyComponentSerializer.legacySection().deserialize("§c" + problem));
         } else {
            String name = player.getName();
            String ip = player.getAddress().getAddress().getHostAddress();
            Core04 account = this.auth.accounts.get(name);
            boolean premiumSession = loggedIn && (Bukkit.getOnlineMode() || account != null && account.premium());
            String refused = this.auth.refusal(command, loggedIn, premiumSession, this.auth.settings.bedrockAutoLogin() && Core07.is(id));
            if (refused != null) {
               this.send(player, refused);
            } else {
               String[] args = Arrays.copyOfRange(parts, 1, parts.length);
               if (this.busy.add(id)) {
                  Bukkit.getAsyncScheduler().runNow(this.plugin, task -> {
                     try {
                        Core01.Result result = this.auth.run(command, name, ip, args);
                        player.getScheduler().run(this.plugin, t -> {
                           if (result.kick()) {
                              player.kick(this.text(result.message()));
                           } else {
                              if (result.success()) {
                                 this.authed.add(id);
                                 this.refreshVisibility(player);
                                 this.enterWorld(player);
                                 player.sendActionBar(Component.empty());
                                 this.title(player, "title-success", "subtitle-success");
                              }

                              this.send(player, result.message());
                           }
                        }, null);
                     } finally {
                        this.busy.remove(id);
                     }
                  });
               }
            }
         }
      } else {
         if (!loggedIn) {
            event.setCancelled(true);
            this.send(player, this.proxyMode && !this.statusReceived.contains(id) ? "proxy-required" : "not-ready");
         }
      }
   }

   public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
      if (!command.getName().equals("superlogin")) {
         return true;
      } else if (!sender.hasPermission("superlogin.admin")) {
         return true;
      } else {
         boolean reload = args.length == 1 && args[0].equalsIgnoreCase("reload");
         if (args.length == 1 && args[0].equalsIgnoreCase("setspawn")) {
            if (sender instanceof Player p) {
               this.saveSpawn(p);
            } else {
               sender.sendMessage("Run this in game.");
            }
         } else if (this.proxyMode && !reload) {
            sender.sendMessage("Run /sl on the Velocity proxy.");
         } else {
            boolean console = !(sender instanceof Player);
            Bukkit.getAsyncScheduler().runNow(this.plugin, task -> {
               Core01.Reply reply = this.auth.admin(args, console, n -> Bukkit.getPlayerExact(n) != null);
               Bukkit.getGlobalRegionScheduler().execute(this.plugin, () -> {
                  Player target = reply.kick() == null ? null : Bukkit.getPlayerExact(reply.kick());
                  if (target != null) {
                     this.kickSafely(target, this.text(reply.kickKey()));
                  }

                  this.send(sender, reply.key(), reply.values());
               });
            });
         }

         return true;
      }
   }

   private void saveSpawn(Player player) {
      try {
         this.area.setSpawn(player.getLocation());
         this.send(player, "spawn-set");
      } catch (IOException var3) {
         player.sendMessage("Could not save: " + var3);
      }
   }

   private void kickSafely(Player player, Component reason) {
      player.getScheduler().run(this.plugin, task -> player.kick(reason), null);
   }

   @EventHandler
   public void onChat(AsyncChatEvent e) {
      if (!this.authed.contains(e.getPlayer().getUniqueId())) {
         e.setCancelled(true);
      }
   }

   private void premiumTitle(Player player) {
      for (int i = 0; i < 27; i++) {
         int step = i * 3;
         player.getScheduler()
            .runDelayed(
               this.plugin,
               task -> player.showTitle(
                     Title.title(
                        Core16.animated(this.auth.settings.message("title-premium-shine"), step),
                        this.text("subtitle-premium"),
                        Times.times(Duration.ZERO, Duration.ofMillis(200L), Duration.ofMillis(300L))
                     )
                  ),
               null,
               1L + (long)i * 2L
            );
      }
   }

   private void title(Player player, String title, String subtitle) {
      player.showTitle(
         Title.title(this.text(title), this.text(subtitle), Times.times(Duration.ofMillis(200L), Duration.ofSeconds(4L), Duration.ofMillis(500L)))
      );
   }

   Component text(String key) {
      return Core16.render(this.auth.settings.message(key));
   }

   private void send(CommandSender target, String key) {
      this.send(target, key, Map.of());
   }

   private void send(CommandSender target, String key, Map<String, String> values) {
      if (target instanceof Player p) {
         String sound = this.auth.settings.sound(key);
         if (sound != null && Key.parseable(sound)) {
            p.playSound(Sound.sound(Key.key(sound), Source.MASTER, 1.0F, 1.0F), Emitter.self());
         }
      }

      target.sendMessage(LegacyComponentSerializer.legacySection().deserialize(this.auth.settings.chat(key, values)));
   }
}
