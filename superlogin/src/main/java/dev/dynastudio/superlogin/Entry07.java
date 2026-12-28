package dev.dynastudio.superlogin;

import dev.dynastudio.superlogin.core.Core01;
import dev.dynastudio.superlogin.core.Core07;
import dev.dynastudio.superlogin.core.Core11;
import dev.dynastudio.superlogin.core.Core12;
import dev.dynastudio.superlogin.core.Core15;
import dev.dynastudio.superlogin.core.Core21;
import java.io.IOException;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.config.ListenerInfo;
import net.md_5.bungee.api.config.ServerInfo;
import net.md_5.bungee.api.connection.PendingConnection;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.connection.Server;
import net.md_5.bungee.api.event.ChatEvent;
import net.md_5.bungee.api.event.LoginEvent;
import net.md_5.bungee.api.event.PlayerDisconnectEvent;
import net.md_5.bungee.api.event.PluginMessageEvent;
import net.md_5.bungee.api.event.PostLoginEvent;
import net.md_5.bungee.api.event.PreLoginEvent;
import net.md_5.bungee.api.event.ServerConnectEvent;
import net.md_5.bungee.api.event.ServerSwitchEvent;
import net.md_5.bungee.api.plugin.Command;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.api.scheduler.ScheduledTask;
import net.md_5.bungee.event.EventHandler;

public final class Entry07 extends Plugin implements Listener {
   private static final String CHANNEL = "superlogin:state";
   private final Set<UUID> authed = ConcurrentHashMap.newKeySet();
   private final Set<UUID> busy = ConcurrentHashMap.newKeySet();
   private final Map<UUID, String> confirmed = new ConcurrentHashMap<>();
   private final Map<String, Long> unprotected = new ConcurrentHashMap<>();
   private final Map<UUID, ScheduledTask> watchers = new ConcurrentHashMap<>();
   private Core01 auth;
   private Core15 license;
   private String secret = "";

   public void onEnable() {
      String missingComponent = Core21.missingComponent();
      if (missingComponent != null) {
         Core21.failureBanner(this.getLogger()::severe, missingComponent);
         this.getProxy().stop();
      } else {
         try {
            this.auth = new Core01(this.getDataFolder().toPath());
            this.secret = this.auth.settings.get("proxy-secret");
            if (this.secret.length() < 16) {
               throw new IOException("Set proxy-secret (16+ random characters) in config.properties here and on every backend");
            }

            this.auth.accounts.open();
         } catch (RuntimeException | IOException var6) {
            this.getLogger().severe("Cannot start, stopping the proxy: " + var6.getMessage());
            this.getProxy().stop();
            return;
         }

         ListenerInfo listener = (ListenerInfo)this.getProxy().getConfig().getListeners().iterator().next();
         int port = listener.getSocketAddress() instanceof InetSocketAddress a ? a.getPort() : 25577;
         this.license = new Core15(this.getDataFolder().toPath(), port, this.getLogger()::info, this.getLogger()::severe);
         this.license.start();
         this.getProxy().registerChannel("superlogin:state");
         this.getProxy().getPluginManager().registerListener(this, this);
         this.getProxy().getPluginManager().registerCommand(this, new Command("superlogin", "superlogin.admin", "sl") {
            public void execute(CommandSender sender, String[] args) {
               Entry07.this.admin(sender, args);
            }
         });
         if (this.getProxy().getServerInfo(this.auth.settings.get("auth-server")) == null) {
            this.getLogger().severe("auth-server '" + this.auth.settings.get("auth-server") + "' is not in config.yml");
         }

         this.getLogger().info("SuperLogin by Dyna Studio | Platform: BungeeCord");
      }
   }

   public void onDisable() {
      if (this.license != null) {
         this.license.close();
      }

      if (this.auth != null) {
         this.auth.accounts.close();
      }
   }

   private void admin(CommandSender sender, String[] args) {
      if (args.length == 1 && args[0].equalsIgnoreCase("setspawn")) {
         if (sender instanceof ProxiedPlayer p && this.authed.contains(p.getUniqueId()) && p.getServer() != null) {
            p.getServer().sendData("superlogin:state", Core12.setSpawn(this.secret, p.getUniqueId()));
            return;
         }

         this.send(sender, "admin-help", Map.of());
      } else {
         boolean console = !(sender instanceof ProxiedPlayer);
         this.getProxy().getScheduler().runAsync(this, () -> {
            Core01.Reply reply = this.auth.admin(args, console, n -> this.getProxy().getPlayer(n) != null);
            if (reply.kick() != null) {
               ProxiedPlayer target = this.getProxy().getPlayer(reply.kick());
               if (target != null) {
                  target.disconnect(this.text(reply.kickKey()));
               }
            }

            this.send(sender, reply.key(), reply.values());
         });
      }
   }

   private String licenseProblem() {
      try {
         return this.license == null ? "SuperLogin's license check is missing. Players cannot join until this is fixed." : this.license.problem();
      } catch (Error | RuntimeException var2) {
         return "SuperLogin's license check failed unexpectedly (" + var2 + "). Players cannot join until this is fixed.";
      }
   }

   @EventHandler(
      priority = 32
   )
   public void onPreLogin(PreLoginEvent event) {
      if (!event.isCancelled()) {
         String problem = this.licenseProblem();
         if (problem != null) {
            event.setCancelReason(TextComponent.fromLegacyText("§c" + problem));
            event.setCancelled(true);
         } else {
            PendingConnection connection = event.getConnection();
            String name = connection.getName();
            String ip = ip(connection.getSocketAddress());
            event.registerIntent(this);
            this.getProxy().getScheduler().runAsync(this, () -> {
               try {
                  this.check(event, connection, name, ip);
               } catch (RuntimeException var9) {
                  this.getLogger().severe("Cannot check " + name + ": " + var9);
                  this.deny(event, "storage-error", name);
               } finally {
                  event.completeIntent(this);
               }
            });
         }
      }
   }

   private void check(PreLoginEvent event, PendingConnection connection, String name, String ip) {
      this.auth.accounts.refresh(name);
      if (this.auth.isBlocked(ip)) {
         this.deny(event, "too-many-attempts", name);
      } else if (this.getProxy().getPlayer(name) != null) {
         this.deny(event, "already-online", name);
      } else {
         Core01.Mode mode = this.auth.decide(name, ip);
         this.getLogger().info(name + ": premium check decided " + mode);
         switch (mode) {
            case PREMIUM:
               this.auth.premiumRefused(name, ip);
               connection.setOnlineMode(true);
               break;
            case CRACKED:
               connection.setOnlineMode(false);
               break;
            case WRONG_CASE:
               this.deny(event, "name-case", this.auth.accounts.get(name).name());
               break;
            case UNAVAILABLE:
               this.deny(event, "mojang-down", name);
               break;
            case NAME_TAKEN:
               this.deny(event, "premium-name-blocked", name);
               break;
            case NAME_RESERVED:
               this.deny(event, "name-reserved", name);
               break;
            case ERROR:
               this.deny(event, "storage-error", name);
         }
      }
   }

   private void deny(PreLoginEvent event, String key, String name) {
      event.setCancelReason(TextComponent.fromLegacyText(this.auth.settings.message(key).replace("{name}", name)));
      event.setCancelled(true);
   }

   @EventHandler(
      priority = -32
   )
   public void onLogin(LoginEvent event) {
      if (!event.isCancelled()) {
         PendingConnection connection = event.getConnection();
         String name = connection.getName();
         event.registerIntent(this);
         this.getProxy()
            .getScheduler()
            .runAsync(
               this,
               () -> {
                  try {
                     UUID id = connection.isOnlineMode()
                        ? this.auth.premiumVerified(name, ip(connection.getSocketAddress()), connection.getUniqueId())
                        : this.auth.serverUuid(name);
                     if (id != null && !id.equals(connection.getUniqueId())) {
                        setUuid(connection, id);
                     }
                  } catch (RuntimeException | ReflectiveOperationException var8) {
                     this.getLogger().severe("Cannot load the account of " + name + ": " + var8);
                     event.setCancelReason(this.text("storage-error"));
                     event.setCancelled(true);
                  } finally {
                     event.completeIntent(this);
                  }
               }
            );
      }
   }

   private static void setUuid(PendingConnection connection, UUID id) throws ReflectiveOperationException {
      Field field = connection.getClass().getDeclaredField("uniqueId");
      field.setAccessible(true);
      field.set(connection, id);
   }

   @EventHandler(
      priority = -64
   )
   public void onPostLogin(PostLoginEvent event) {
      ProxiedPlayer player = event.getPlayer();
      this.authed.remove(player.getUniqueId());
      if (online(player) || this.bedrock(player) || this.auth.hasSession(player.getName(), ip(player.getSocketAddress()))) {
         this.authed.add(player.getUniqueId());
      }
   }

   private static boolean online(ProxiedPlayer player) {
      return player.getPendingConnection().isOnlineMode();
   }

   private boolean bedrock(ProxiedPlayer player) {
      return this.auth.settings.bedrockAutoLogin() && Core07.is(player.getUniqueId());
   }

   @EventHandler(
      priority = 64
   )
   public void onServerConnect(ServerConnectEvent event) {
      ProxiedPlayer player = event.getPlayer();
      String target = event.getTarget().getName();
      if (this.unprotected.getOrDefault(target, 0L) > System.currentTimeMillis()) {
         event.setCancelled(true);
         if (player.getServer() == null) {
            player.disconnect(this.missing("backend-missing", target));
         } else {
            this.send(player, "backend-missing-chat", Map.of("name", target));
         }
      } else if (!this.authed.contains(player.getUniqueId())) {
         String lobbyName = this.auth.settings.get("auth-server");
         if (!target.equalsIgnoreCase(lobbyName)) {
            ServerInfo lobby = this.getProxy().getServerInfo(lobbyName);
            if (player.getServer() == null && lobby != null) {
               event.setTarget(lobby);
            } else {
               event.setCancelled(true);
               if (player.getServer() == null) {
                  player.disconnect(this.text("not-ready"));
               } else {
                  this.send(player, "not-ready", Map.of());
               }
            }
         }
      }
   }

   @EventHandler
   public void onServerSwitch(ServerSwitchEvent event) {
      ProxiedPlayer player = event.getPlayer();
      UUID id = player.getUniqueId();
      Server current = player.getServer();
      if (current != null) {
         ServerInfo previous = event.getFrom();
         boolean firstJoin = previous == null;
         int[] elapsed = new int[]{0};
         this.confirmed.remove(id);
         this.stopWatching(id);
         this.sync(player);
         this.watchers
            .put(
               id,
               this.getProxy()
                  .getScheduler()
                  .schedule(
                     this,
                     () -> {
                        if (player.isConnected() && player.getServer() == current) {
                           int seconds = ++elapsed[0];
                           String server = current.getInfo().getName();
                           if (seconds >= this.auth.settings.number("backend-check-seconds") && !server.equals(this.confirmed.get(id))) {
                              this.stopWatching(id);
                              this.reject(player, server, previous);
                           } else {
                              this.sync(player);
                              if (!this.authed.contains(id)) {
                                 int timeout = this.auth.settings.number("login-timeout-seconds");
                                 if (seconds >= timeout) {
                                    this.stopWatching(id);
                                    player.disconnect(this.text("timeout"));
                                 } else {
                                    String kind = this.auth.accounts.get(player.getName()) == null ? "register" : "login";
                                    if (seconds == 1) {
                                       this.send(player, kind, Map.of());
                                    }

                                    this.title(
                                       player,
                                       Core11.animated(this.auth.settings.message("title-" + kind), seconds * 3),
                                       Core11.render(this.auth.settings.message("subtitle-" + kind)),
                                       0,
                                       30,
                                       6
                                    );
                                    player.sendMessage(
                                       ChatMessageType.ACTION_BAR,
                                       TextComponent.fromLegacyText(Core11.countdown(this.auth.settings.message("countdown"), timeout - seconds, timeout))
                                    );
                                 }
                              } else {
                                 if (seconds == 1 && firstJoin && online(player)) {
                                    this.send(player, "premium-logged-in", Map.of());
                                    this.premiumTitle(player);
                                 } else if (seconds == 1 && firstJoin && this.bedrock(player)) {
                                    this.welcome(player, "bedrock-logged-in", "title-bedrock");
                                 } else if (seconds == 1 && firstJoin) {
                                    this.send(player, "session", Map.of());
                                 }

                                 if (seconds >= 10) {
                                    this.stopWatching(id);
                                 }
                              }
                           }
                        }
                     },
                     1L,
                     1L,
                     TimeUnit.SECONDS
                  )
            );
      }
   }

   private void stopWatching(UUID id) {
      ScheduledTask task = this.watchers.remove(id);
      if (task != null) {
         task.cancel();
      }
   }

   private void welcome(ProxiedPlayer player, String message, String title) {
      this.send(player, message, Map.of());
      this.title(player, Core11.render(this.auth.settings.message(title)), Core11.render(this.auth.settings.message("subtitle-premium")), 4, 80, 10);
   }

   private void premiumTitle(ProxiedPlayer player) {
      for (int i = 0; i < 27; i++) {
         int step = i * 3;
         this.getProxy()
            .getScheduler()
            .schedule(
               this,
               () -> {
                  if (player.isConnected()) {
                     this.title(
                        player,
                        Core11.animated(this.auth.settings.message("title-premium-shine"), step),
                        Core11.render(this.auth.settings.message("subtitle-premium")),
                        0,
                        4,
                        6
                     );
                  }
               },
               (long)i * 100L,
               TimeUnit.MILLISECONDS
            );
      }
   }

   private void title(ProxiedPlayer player, String title, String subtitle, int in, int stay, int out) {
      this.getProxy()
         .createTitle()
         .title(TextComponent.fromLegacyText(title))
         .subTitle(TextComponent.fromLegacyText(subtitle))
         .fadeIn(in)
         .stay(stay)
         .fadeOut(out)
         .send(player);
   }

   @EventHandler(
      priority = -64
   )
   public void onChat(ChatEvent event) {
      if (event.getSender() instanceof ProxiedPlayer player) {
         UUID var11 = player.getUniqueId();
         boolean loggedIn = this.authed.contains(var11);
         String command = null;
         String[] parts = new String[0];
         if (event.getMessage().startsWith("/")) {
            parts = event.getMessage().substring(1).trim().split("\\s+");
            command = Core01.command(parts[0].toLowerCase(Locale.ROOT).replace("superlogin:", ""));
         }

         if (command == null) {
            if (!loggedIn) {
               event.setCancelled(true);
               this.send(player, "not-ready", Map.of());
            }
         } else {
            event.setCancelled(true);
            String problem = this.licenseProblem();
            if (problem != null) {
               player.sendMessage(TextComponent.fromLegacyText("§c" + problem));
            } else {
               String refused = this.auth.refusal(command, loggedIn, online(player), this.bedrock(player));
               if (refused != null) {
                  this.send(player, refused, Map.of());
               } else if (this.busy.add(var11)) {
                  String name = command;
                  String[] args = Arrays.copyOfRange(parts, 1, parts.length);
                  this.getProxy()
                     .getScheduler()
                     .runAsync(
                        this,
                        () -> {
                           try {
                              Core01.Result result = this.auth.run(name, player.getName(), ip(player.getSocketAddress()), args);
                              if (result.kick()) {
                                 this.authed.remove(var11);
                                 player.disconnect(this.text(result.message()));
                                 return;
                              }

                              this.send(player, result.message(), Map.of());
                              if (result.success() && !this.authed.contains(var11) && player.isConnected()) {
                                 this.authed.add(var11);
                                 this.sync(player);
                                 this.title(
                                    player,
                                    Core11.render(this.auth.settings.message("title-success")),
                                    Core11.render(this.auth.settings.message("subtitle-success")),
                                    4,
                                    60,
                                    10
                                 );
                              }
                           } finally {
                              this.busy.remove(var11);
                           }
                        }
                     );
               }
            }
         }
      }
   }

   @EventHandler
   public void onPluginMessage(PluginMessageEvent event) {
      if (event.getTag().equals("superlogin:state")) {
         event.setCancelled(true);
         if (event.getSender() instanceof Server server
            && event.getReceiver() instanceof ProxiedPlayer player
            && Core12.isAck(this.secret, player.getUniqueId(), event.getData())) {
            this.confirmed.put(player.getUniqueId(), server.getInfo().getName());
            this.unprotected.remove(server.getInfo().getName());
         }
      }
   }

   private void sync(ProxiedPlayer player) {
      Server server = player.getServer();
      if (server != null) {
         server.sendData("minecraft:register", "superlogin:state".getBytes(StandardCharsets.UTF_8));
         server.sendData("superlogin:state", Core12.sign(this.secret, player.getUniqueId(), this.authed.contains(player.getUniqueId())));
      }
   }

   private void reject(ProxiedPlayer player, String server, ServerInfo previous) {
      this.getLogger()
         .severe(
            "Backend '"
               + server
               + "' did not answer. Install the same jar there, set bungeecord: true in spigot.yml and the same proxy-secret, then restart it."
         );
      this.unprotected.put(server, System.currentTimeMillis() + 30000L);
      if (previous != null) {
         this.send(player, "backend-missing-chat", Map.of("name", server));
         player.connect(previous);
      } else {
         player.disconnect(this.missing("backend-missing", server));
      }
   }

   @EventHandler
   public void onDisconnect(PlayerDisconnectEvent event) {
      ProxiedPlayer player = event.getPlayer();
      UUID id = player.getUniqueId();
      this.stopWatching(id);
      if (!online(player) && this.authed.contains(id)) {
         this.auth.touchSession(player.getName(), ip(player.getSocketAddress()));
      }

      this.authed.remove(id);
      this.confirmed.remove(id);
   }

   private static String ip(SocketAddress address) {
      return ((InetSocketAddress)address).getAddress().getHostAddress();
   }

   private BaseComponent[] text(String key) {
      return TextComponent.fromLegacyText(Core11.render(this.auth.settings.message(key)));
   }

   private BaseComponent[] missing(String key, String server) {
      return TextComponent.fromLegacyText(this.auth.settings.message(key).replace("{name}", server));
   }

   private void send(CommandSender target, String key, Map<String, String> values) {
      target.sendMessage(TextComponent.fromLegacyText(Core11.render(this.auth.settings.chat(key, values))));
   }
}
