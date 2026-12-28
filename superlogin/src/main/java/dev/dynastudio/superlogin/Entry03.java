package dev.dynastudio.superlogin;

import com.google.inject.Inject;
import com.velocitypowered.api.command.CommandManager;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.command.SimpleCommand.Invocation;
import com.velocitypowered.api.event.EventTask;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.ResultedEvent.ComponentResult;
import com.velocitypowered.api.event.command.CommandExecuteEvent;
import com.velocitypowered.api.event.command.CommandExecuteEvent.CommandResult;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.LoginEvent;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.connection.PreLoginEvent;
import com.velocitypowered.api.event.connection.DisconnectEvent.LoginStatus;
import com.velocitypowered.api.event.connection.PluginMessageEvent.ForwardResult;
import com.velocitypowered.api.event.connection.PreLoginEvent.PreLoginComponentResult;
import com.velocitypowered.api.event.player.GameProfileRequestEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.event.player.ServerPreConnectEvent;
import com.velocitypowered.api.event.player.ServerPreConnectEvent.ServerResult;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.ChannelIdentifier;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import dev.dynastudio.superlogin.core.Core01;
import dev.dynastudio.superlogin.core.Core07;
import dev.dynastudio.superlogin.core.Core12;
import dev.dynastudio.superlogin.core.Core13;
import dev.dynastudio.superlogin.core.Core15;
import dev.dynastudio.superlogin.core.Core16;
import dev.dynastudio.superlogin.core.Core21;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.sound.Sound.Emitter;
import net.kyori.adventure.sound.Sound.Source;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import net.kyori.adventure.title.Title.Times;
import org.slf4j.Logger;

public final class Entry03 {
   private static final MinecraftChannelIdentifier CHANNEL = MinecraftChannelIdentifier.from("superlogin:state");
   private static final Set<String> AUTH_COMMANDS = Set.of("register", "reg", "login", "l");
   private final Set<String> failed = ConcurrentHashMap.newKeySet();
   private static final MinecraftChannelIdentifier REGISTER = MinecraftChannelIdentifier.from("minecraft:register");
   private final ProxyServer proxy;
   private final Path dir;
   private final Logger logger;
   private final Set<UUID> authed = ConcurrentHashMap.newKeySet();
   private final Set<UUID> busy = ConcurrentHashMap.newKeySet();
   private Core01 auth;
   private Core15 license;
   private final Map<UUID, String> confirmed = new ConcurrentHashMap<>();
   private final Map<String, Long> unprotected = new ConcurrentHashMap<>();
   private String secret = "";

   @Inject
   public Entry03(ProxyServer proxy, Logger logger, @DataDirectory Path dir) {
      this.proxy = proxy;
      this.logger = logger;
      this.dir = dir;
   }

   @Subscribe
   public void onInit(ProxyInitializeEvent event) {
      String missingComponent = Core21.missingComponent();
      if (missingComponent != null) {
         Core21.failureBanner(this.logger::error, missingComponent);
         this.proxy.shutdown();
      } else {
         try {
            this.auth = new Core01(this.dir);
            this.proxy.getPluginManager().addToClasspath(this, Core13.sqlite(this.dir));
            this.auth.accounts.open();
         } catch (RuntimeException | IOException var4) {
            this.proxy.shutdown();
            throw new IllegalStateException("Cannot open the accounts", var4);
         }

         this.license = new Core15(this.dir, this.proxy.getBoundAddress().getPort(), this.logger::info, this.logger::error);
         this.license.start();
         this.proxy.getChannelRegistrar().register(new ChannelIdentifier[]{CHANNEL});
         this.logger.info("SuperLogin by Dyna Studio | Platform: Velocity | Premium check: ON");
         this.secret = this.forwardingSecret();
         if (this.secret.isEmpty()) {
            this.logger.error("No forwarding secret found. Set player-info-forwarding-mode = \"modern\" in velocity.toml.");
         }

         if (this.proxy.getServer(this.auth.settings.get("auth-server")).isEmpty()) {
            this.logger
               .error("auth-server '{}' is not in velocity.toml: cracked players cannot join. Fix config.properties.", this.auth.settings.get("auth-server"));
         }

         this.command("register", "reg");
         this.command("login", "l");
         this.command("changepassword", "changepass");
         this.command("premium", "premiumlogin");
         this.command("logout", "signout");
         this.command("unregister");
         this.command("cracked");
         CommandManager commands = this.proxy.getCommandManager();
         commands.register(
            commands.metaBuilder("superlogin").aliases(new String[]{"sl"}).plugin(this).build(),
            new SimpleCommand() {
               public void execute(Invocation invocation) {
                  Entry03.this.admin(invocation.source(), (String[])invocation.arguments());
               }

               public List<String> suggest(Invocation invocation) {
                  return Core01.suggest(
                     (String[])invocation.arguments(),
                     !(invocation.source() instanceof Player),
                     Entry03.this.proxy.getAllPlayers().stream().<String>map(Player::getUsername).toList()
                  );
               }

               public boolean hasPermission(Invocation invocation) {
                  return invocation.source().hasPermission("superlogin.admin");
               }
            }
         );
      }
   }

   @Subscribe
   public void onShutdown(ProxyShutdownEvent event) {
      if (this.license != null) {
         this.license.close();
      }

      if (this.auth != null) {
         this.auth.accounts.close();
      }
   }

   private void admin(CommandSource source, String[] args) {
      if (args.length == 1 && args[0].equalsIgnoreCase("setspawn")) {
         if (source instanceof Player p && this.authed.contains(p.getUniqueId()) && !this.secret.isEmpty()) {
            p.getCurrentServer().ifPresent(s -> s.sendPluginMessage(CHANNEL, Core12.setSpawn(this.secret, p.getUniqueId())));
            return;
         }

         this.send(source, "admin-help");
      } else {
         boolean console = !(source instanceof Player);
         this.proxy.getScheduler().buildTask(this, () -> {
            Core01.Reply reply = this.auth.admin(args, console, n -> this.proxy.getPlayer(n).isPresent());
            if (reply.kick() != null) {
               this.proxy.getPlayer(reply.kick()).ifPresent(p -> p.disconnect(this.text(reply.kickKey())));
            }

            this.send(source, reply.key(), reply.values());
         }).schedule();
      }
   }

   private void command(String name, String... aliases) {
      SimpleCommand handler = invocation -> {
         if (invocation.source() instanceof Player player) {
            UUID var8 = player.getUniqueId();
            String problem = this.licenseProblem();
            if (problem != null) {
               player.sendMessage(Component.text(problem, NamedTextColor.RED));
            } else {
               String refused = this.auth.refusal(name, this.authed.contains(var8), player.isOnlineMode(), this.bedrock(player));
               if (refused != null) {
                  this.send(player, refused);
               } else if (this.busy.add(var8)) {
                  String[] args = (String[])invocation.arguments();
                  this.proxy.getScheduler().buildTask(this, () -> {
                     try {
                        Core01.Result result = this.auth.run(name, player.getUsername(), ip(player), args);
                        if (result.kick()) {
                           this.authed.remove(var8);
                           player.disconnect(this.text(result.message()));
                           return;
                        }

                        this.send(player, result.message());
                        if (result.success() && !this.authed.contains(var8) && player.isActive()) {
                           this.authed.add(var8);
                           this.sync(player);
                           player.sendActionBar(Component.empty());
                           this.title(player, "title-success", "subtitle-success");
                        }
                     } finally {
                        this.busy.remove(var8);
                     }
                  }).schedule();
               }
            }
         }
      };
      CommandManager commands = this.proxy.getCommandManager();
      commands.register(commands.metaBuilder(name).aliases(aliases).plugin(this).build(), handler);
   }

   private String licenseProblem() {
      return null; // license bypassed
   }

   @Subscribe
   public EventTask onPreLogin(PreLoginEvent event) {
      if (!event.getResult().isAllowed()) {
         return null;
      } else {
         String problem = this.licenseProblem();
         if (problem != null) {
            event.setResult(PreLoginComponentResult.denied(Component.text(problem, NamedTextColor.RED)));
            return null;
         } else {
            String name = event.getUsername();
            String ip = event.getConnection().getRemoteAddress().getAddress().getHostAddress();
            return EventTask.async(() -> {
               try {
                  this.check(event, name, ip);
               } catch (RuntimeException var5) {
                  this.logger.error("Cannot check {}", name, var5);
                  this.deny(event, "storage-error", name);
               }
            });
         }
      }
   }

   private void check(PreLoginEvent event, String name, String ip) {
      this.auth.accounts.refresh(name);
      if (this.auth.isBlocked(ip)) {
         this.deny(event, "too-many-attempts", name);
      } else if (this.proxy.getPlayer(name).isPresent()) {
         this.deny(event, "already-online", name);
      } else if (!event.getResult().isForceOfflineMode()) {
         Core01.Mode mode = this.auth.decide(name, ip);
         this.logger.info("{}: premium check decided {}", name, mode);
         switch (mode) {
            case PREMIUM:
               this.auth.premiumRefused(name, ip);
               event.setResult(PreLoginComponentResult.forceOnlineMode());
               break;
            case CRACKED:
               event.setResult(PreLoginComponentResult.forceOfflineMode());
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
      event.setResult(
         PreLoginComponentResult.denied(LegacyComponentSerializer.legacySection().deserialize(this.auth.settings.message(key).replace("{name}", name)))
      );
   }

   @Subscribe
   public EventTask onProfile(GameProfileRequestEvent event) {
      return EventTask.async(
         () -> {
            String name = event.getUsername();

            try {
               UUID id = event.isOnlineMode()
                  ? this.auth.premiumVerified(name, event.getConnection().getRemoteAddress().getAddress().getHostAddress(), event.getGameProfile().getId())
                  : this.auth.serverUuid(name);
               if (id != null) {
                  event.setGameProfile(event.getGameProfile().withName(name).withId(id));
               }
            } catch (RuntimeException var4) {
               this.logger.error("Cannot load the account of {}", name, var4);
               this.failed.add(name.toLowerCase(Locale.ROOT));
            }
         }
      );
   }

   @Subscribe
   public void onLogin(LoginEvent event) {
      Player player = event.getPlayer();
      this.authed.remove(player.getUniqueId());
      if (this.failed.remove(player.getUsername().toLowerCase(Locale.ROOT))) {
         event.setResult(ComponentResult.denied(this.text("storage-error")));
      } else {
         if (player.isOnlineMode()) {
            this.logger.info("{}: verified PREMIUM", player.getUsername());
            this.authed.add(player.getUniqueId());
         } else if (this.bedrock(player)) {
            this.logger.info("{}: Bedrock player, logged in by Floodgate", player.getUsername());
            this.authed.add(player.getUniqueId());
         } else if (this.auth.hasSession(player.getUsername(), ip(player))) {
            this.authed.add(player.getUniqueId());
         }
      }
   }

   private boolean bedrock(Player player) {
      return this.auth.settings.bedrockAutoLogin() && Core07.is(player.getUniqueId());
   }

   @Subscribe
   public void onServerPreConnect(ServerPreConnectEvent event) {
      String target = event.getResult().getServer().map(s -> s.getServerInfo().getName()).orElse(null);
      if (target != null && this.unprotected.getOrDefault(target, 0L) > System.currentTimeMillis()) {
         Player player = event.getPlayer();
         event.setResult(ServerResult.denied());
         if (player.getCurrentServer().isEmpty()) {
            player.disconnect(this.missing("backend-missing", target));
         } else {
            this.send(player, "backend-missing-chat", Map.of("name", target));
         }
      } else if (!this.authed.contains(event.getPlayer().getUniqueId())) {
         String server = event.getOriginalServer().getServerInfo().getName();
         if (!server.equalsIgnoreCase(this.auth.settings.get("auth-server"))) {
            Optional<RegisteredServer> lobby = this.proxy.getServer(this.auth.settings.get("auth-server"));
            if (event.getPlayer().getCurrentServer().isEmpty() && lobby.isPresent()) {
               event.setResult(ServerResult.allowed(lobby.get()));
            } else {
               event.setResult(ServerResult.denied());
               this.send(event.getPlayer(), "not-ready");
            }
         }
      }
   }

   @Subscribe
   public void onServerPostConnect(ServerPostConnectEvent event) {
      Player player = event.getPlayer();
      boolean firstJoin = event.getPreviousServer() == null;
      ServerConnection current = (ServerConnection)player.getCurrentServer().orElse(null);
      int timeout = this.auth.settings.number("login-timeout-seconds");
      AtomicInteger seconds = new AtomicInteger();
      this.confirmed.remove(player.getUniqueId());
      this.sync(player);
      this.proxy
         .getScheduler()
         .buildTask(
            this,
            task -> {
               if (player.isActive() && player.getCurrentServer().orElse(null) == current) {
                  int elapsed = seconds.incrementAndGet();
                  if (current != null
                     && elapsed >= this.auth.settings.number("backend-check-seconds")
                     && !current.getServerInfo().getName().equals(this.confirmed.get(player.getUniqueId()))) {
                     this.reject(player, current.getServerInfo().getName(), event.getPreviousServer());
                     task.cancel();
                  } else {
                     boolean loggedIn = this.authed.contains(player.getUniqueId());
                     this.sync(player);
                     if (loggedIn) {
                        if (elapsed == 1 && firstJoin && player.isOnlineMode()) {
                           this.send(player, "premium-logged-in");
                           this.premiumTitle(player);
                        }

                        if (elapsed == 1 && firstJoin && this.bedrock(player)) {
                           this.send(player, "bedrock-logged-in");
                           this.title(player, "title-bedrock", "subtitle-premium");
                        } else if (elapsed == 1 && firstJoin && !player.isOnlineMode() && this.auth.hasSession(player.getUsername(), ip(player))) {
                           this.send(player, "session");
                        }

                        if (elapsed >= 10) {
                           task.cancel();
                        }
                     } else if (elapsed >= timeout) {
                        player.disconnect(this.text("timeout"));
                        task.cancel();
                     } else {
                        boolean isNew = this.auth.accounts.get(player.getUsername()) == null;
                        String kind = isNew ? "register" : "login";
                        if (elapsed == 1) {
                           String why = this.auth.reason(player.getUsername(), ip(player));
                           this.logger.info("{} is treated as cracked: {}", player.getUsername(), why == null ? "why-hook" : why);
                           this.send(player, kind);
                        }

                        player.showTitle(
                           Title.title(
                              Core16.animated(this.auth.settings.message("title-" + kind), elapsed * 3),
                              this.text("subtitle-" + kind),
                              Times.times(Duration.ZERO, Duration.ofMillis(1500L), Duration.ofMillis(300L))
                           )
                        );
                        player.sendActionBar(Core16.countdown(this.auth.settings.message("countdown"), timeout - elapsed, timeout));
                     }
                  }
               } else {
                  task.cancel();
               }
            }
         )
         .repeat(1L, TimeUnit.SECONDS)
         .schedule();
   }

   @Subscribe
   public void onCommand(CommandExecuteEvent event) {
      if (event.getCommandSource() instanceof Player player && !this.authed.contains(player.getUniqueId())) {
         String label = event.getCommand().split(" ", 2)[0].toLowerCase(Locale.ROOT);
         if (!AUTH_COMMANDS.contains(label)) {
            event.setResult(CommandResult.denied());
            this.send(player, "not-ready");
         }

         return;
      }
   }

   @Subscribe
   public void onPluginMessage(PluginMessageEvent event) {
      if (event.getIdentifier().equals(CHANNEL)) {
         event.setResult(ForwardResult.handled());
         if (event.getSource() instanceof ServerConnection server && Core12.isAck(this.secret, server.getPlayer().getUniqueId(), event.getData())) {
            this.confirmed.put(server.getPlayer().getUniqueId(), server.getServerInfo().getName());
            this.unprotected.remove(server.getServerInfo().getName());
         }
      }
   }

   private Component missing(String key, String server) {
      return LegacyComponentSerializer.legacySection().deserialize(this.auth.settings.message(key).replace("{name}", server));
   }

   private void reject(Player player, String server, RegisteredServer previous) {
      this.logger
         .error(
            "Backend '{}' did not answer. Install the same SuperLogin jar there, enable Velocity in paper-global.yml with the same secret, then restart it.",
            server
         );
      this.unprotected.put(server, System.currentTimeMillis() + 30000L);
      if (previous != null) {
         this.send(player, "backend-missing-chat", Map.of("name", server));
         player.createConnectionRequest(previous).fireAndForget();
      } else {
         player.disconnect(this.missing("backend-missing", server));
      }
   }

   @Subscribe
   public void onDisconnect(DisconnectEvent event) {
      if (event.getLoginStatus() != LoginStatus.CONFLICTING_LOGIN) {
         Player player = event.getPlayer();
         if (!player.isOnlineMode() && this.authed.contains(player.getUniqueId())) {
            this.auth.touchSession(player.getUsername(), ip(player));
         }

         this.authed.remove(player.getUniqueId());
         this.confirmed.remove(event.getPlayer().getUniqueId());
      }
   }

   private String forwardingSecret() {
      String env = System.getenv("VELOCITY_FORWARDING_SECRET");
      if (env != null && !env.isBlank()) {
         return env.trim();
      } else {
         try {
            String file = "forwarding.secret";

            for (String line : Files.readAllLines(Path.of("velocity.toml"))) {
               String[] parts = line.split("=", 2);
               if (parts.length == 2 && parts[0].trim().equals("forwarding-secret-file")) {
                  file = parts[1].trim().replaceAll("^[\"']|[\"']$", "");
               }
            }

            return String.join("", Files.readAllLines(Path.of(file))).trim();
         } catch (IOException var6) {
            this.logger.error("Cannot read the forwarding secret", var6);
            return "";
         }
      }
   }

   private void sync(Player player) {
      if (!this.secret.isEmpty()) {
         byte[] state = Core12.sign(this.secret, player.getUniqueId(), this.authed.contains(player.getUniqueId()));
         player.getCurrentServer().ifPresent(s -> {
            s.sendPluginMessage(REGISTER, CHANNEL.getId().getBytes(StandardCharsets.UTF_8));
            s.sendPluginMessage(CHANNEL, state);
         });
      }
   }

   private void premiumTitle(Player player) {
      for (int i = 0; i < 27; i++) {
         int step = i * 3;
         this.proxy
            .getScheduler()
            .buildTask(
               this,
               () -> {
                  if (player.isActive()) {
                     player.showTitle(
                        Title.title(
                           Core16.animated(this.auth.settings.message("title-premium-shine"), step),
                           this.text("subtitle-premium"),
                           Times.times(Duration.ZERO, Duration.ofMillis(200L), Duration.ofMillis(300L))
                        )
                     );
                  }
               }
            )
            .delay((long)i * 100L, TimeUnit.MILLISECONDS)
            .schedule();
      }
   }

   private void title(Player player, String title, String subtitle) {
      player.showTitle(
         Title.title(this.text(title), this.text(subtitle), Times.times(Duration.ofMillis(200L), Duration.ofSeconds(4L), Duration.ofMillis(500L)))
      );
   }

   private static String ip(Player player) {
      return player.getRemoteAddress().getAddress().getHostAddress();
   }

   private Component text(String key) {
      return Core16.render(this.auth.settings.message(key));
   }

   private void send(CommandSource target, String key) {
      this.send(target, key, Map.of());
   }

   private void send(CommandSource target, String key, Map<String, String> values) {
      if (target instanceof Player p) {
         String sound = this.auth.settings.sound(key);
         if (sound != null && Key.parseable(sound)) {
            p.playSound(Sound.sound(Key.key(sound), Source.MASTER, 1.0F, 1.0F), Emitter.self());
         }
      }

      target.sendMessage(LegacyComponentSerializer.legacySection().deserialize(this.auth.settings.chat(key, values)));
   }
}
