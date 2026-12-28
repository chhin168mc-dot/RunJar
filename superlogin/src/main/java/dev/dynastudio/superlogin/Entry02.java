package dev.dynastudio.superlogin;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.dynastudio.superlogin.core.Core01;
import dev.dynastudio.superlogin.core.Core06;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.util.AttributeKey;
import io.netty.util.ReferenceCountUtil;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.SecretKey;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

final class Entry02 {
   private static final Key KEY = Key.key("superlogin", "premium");
   private static final String PACKETS = "net.minecraft.network.protocol.login.";
   private final JavaPlugin plugin;
   private final Core01 auth;
   private final KeyPair keys;
   private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5L)).build();
   private final Map<String, Entry02.Verified> verified = new ConcurrentHashMap<>();
   private final Class<?> holder;
   private final Class<?> helloIn;
   private final Class<?> keyIn;
   private final Class<?> helloOut;
   private final Method encryption;
   String sessionUrl = "https://sessionserver.mojang.com";

   Entry02(JavaPlugin plugin, Core01 auth) throws ReflectiveOperationException {
      this.plugin = plugin;
      this.auth = auth;

      try {
         KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
         generator.initialize(1024);
         this.keys = generator.generateKeyPair();
      } catch (GeneralSecurityException var6) {
         throw new IllegalStateException(var6);
      }

      ClassLoader cl = serverClassLoader();
      this.helloIn = load(cl, "net.minecraft.network.protocol.login.ServerboundHelloPacket");
      this.keyIn = load(cl, "net.minecraft.network.protocol.login.ServerboundKeyPacket");
      this.helloOut = load(cl, "net.minecraft.network.protocol.login.ClientboundHelloPacket");
      // Verify expected methods exist (names may differ slightly across builds)
      requireMethod(this.helloIn, "name");
      requireMethod(this.keyIn, "getSecretKey", PrivateKey.class);
      requireMethod(this.keyIn, "isChallengeValid", byte[].class, PrivateKey.class);
      requireHelloOutConstructor(this.helloOut);
      Class<?> connection = load(cl, "net.minecraft.network.Connection");
      this.encryption = Core06.find(connection);
      this.holder = load(cl, "io.papermc.paper.network.ChannelInitializeListenerHolder");
      Class<?> listener = load(cl, "io.papermc.paper.network.ChannelInitializeListener");
      Object proxy = Proxy.newProxyInstance(listener.getClassLoader(), new Class[]{listener}, (self, method, args) -> {
         if (method.getDeclaringClass() == Object.class) {
            return switch (method.getName()) {
               case "equals" -> self == args[0];
               case "hashCode" -> System.identityHashCode(self);
               default -> "SuperLogin";
            };
         }
         Channel channel = (Channel)args[0];
         if (channel.pipeline().get("packet_handler") != null) {
            channel.pipeline().addBefore("packet_handler", "superlogin", (ChannelHandler)new Handler());
         } else {
            this.plugin.getLogger().severe("No packet_handler in the network pipeline: premium check cannot run.");
         }
         return null;
      });
      this.holder.getMethod("addListener", Key.class, listener).invoke(null, KEY, proxy);
   }

   void close() {
      try {
         this.holder.getMethod("removeListener", Key.class).invoke(null, KEY);
      } catch (ReflectiveOperationException var2) {
         this.plugin.getLogger().warning("Could not remove channel listener: " + var2);
      }
   }

   Entry02.Verified take(String name, String ip) {
      Entry02.Verified v = this.verified.remove(name + "|" + ip);
      return v != null && System.currentTimeMillis() - v.time() < 30000L ? v : null;
   }

   private Entry02.Verified hasJoined(String name, String serverId) throws IOException, InterruptedException {
      URI uri = URI.create(
         this.sessionUrl + "/session/minecraft/hasJoined?username=" + URLEncoder.encode(name, StandardCharsets.UTF_8) + "&serverId=" + serverId
      );
      HttpResponse<String> response = this.http.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(8L)).build(), BodyHandlers.ofString());
      if (response.statusCode() == 204) {
         return null;
      } else if (response.statusCode() != 200) {
         throw new IOException("Mojang session server answered HTTP " + response.statusCode());
      } else {
         JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
         String id = json.get("id").getAsString();
         UUID uuid = UUID.fromString(id.replaceFirst("(\\w{8})(\\w{4})(\\w{4})(\\w{4})(\\w{12})", "$1-$2-$3-$4-$5"));
         String textures = null;
         String signature = null;

         for (JsonElement element : json.getAsJsonArray("properties")) {
            JsonObject property = element.getAsJsonObject();
            if (property.get("name").getAsString().equals("textures")) {
               textures = property.get("value").getAsString();
               signature = property.has("signature") ? property.get("signature").getAsString() : null;
            }
         }

         return new Entry02.Verified(uuid, json.get("name").getAsString(), textures, signature, System.currentTimeMillis());
      }
   }


   private static ClassLoader serverClassLoader() {
      ClassLoader cl = Bukkit.getServer().getClass().getClassLoader();
      if (cl == null) {
         cl = Thread.currentThread().getContextClassLoader();
      }
      if (cl == null) {
         cl = Entry02.class.getClassLoader();
      }
      return cl;
   }

   private static Class<?> load(ClassLoader cl, String name) throws ClassNotFoundException {
      try {
         return Class.forName(name, true, cl);
      } catch (ClassNotFoundException first) {
         try {
            return Class.forName(name, true, Thread.currentThread().getContextClassLoader());
         } catch (ClassNotFoundException second) {
            return Class.forName(name);
         }
      }
   }

   private static Method requireMethod(Class<?> type, String name, Class<?>... params) throws NoSuchMethodException {
      try {
         return type.getMethod(name, params);
      } catch (NoSuchMethodException e) {
         // Fall back: find any public method with matching parameter types (Mojang names can change)
         for (Method m : type.getMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if (params.length == 0 && p.length == 0) {
               if (m.getName().equals(name) || m.getReturnType() == String.class) return m;
               continue;
            }
            if (params.length > 0 && p.length == params.length) {
               boolean ok = true;
               for (int i = 0; i < params.length; i++) {
                  if (!p[i].isAssignableFrom(params[i]) && !params[i].isAssignableFrom(p[i])) {
                     ok = false;
                     break;
                  }
               }
               if (ok) return m;
            }
         }
         // Also search declared methods
         for (Method m : type.getDeclaredMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if (params.length > 0 && p.length == params.length) {
               boolean ok = true;
               for (int i = 0; i < params.length; i++) {
                  if (!p[i].isAssignableFrom(params[i]) && !params[i].isAssignableFrom(p[i])) {
                     ok = false;
                     break;
                  }
               }
               if (ok) {
                  m.setAccessible(true);
                  return m;
               }
            }
         }
         throw e;
      }
   }

   private static void requireHelloOutConstructor(Class<?> helloOut) throws NoSuchMethodException {
      try {
         helloOut.getConstructor(String.class, byte[].class, byte[].class, boolean.class);
         return;
      } catch (NoSuchMethodException ignored) {
      }
      try {
         helloOut.getConstructor(String.class, byte[].class, byte[].class);
         return;
      } catch (NoSuchMethodException ignored) {
      }
      for (var c : helloOut.getConstructors()) {
         if (c.getParameterTypes().length >= 3) return;
      }
      throw new NoSuchMethodException("No suitable ClientboundHelloPacket constructor on " + helloOut.getName());
   }

   private static Object newHelloOut(Class<?> helloOut, byte[] publicKey, byte[] challenge) throws ReflectiveOperationException {
      try {
         return helloOut.getConstructor(String.class, byte[].class, byte[].class, boolean.class)
            .newInstance("", publicKey, challenge, true);
      } catch (NoSuchMethodException e) {
         return helloOut.getConstructor(String.class, byte[].class, byte[].class)
            .newInstance("", publicKey, challenge);
      }
   }

   private final class Handler extends ChannelInboundHandlerAdapter {
      private final byte[] challenge = new byte[4];
      private Object hello;
      private String name;
      private String ip;
      private boolean awaitingKey;

      public void channelRead(ChannelHandlerContext ctx, Object packet) throws Exception {
         if (Entry02.this.helloIn.isInstance(packet) && ctx.channel().attr(AttributeKey.valueOf("floodgate-player")).get() != null) {
            super.channelRead(ctx, packet);
         } else if (Entry02.this.helloIn.isInstance(packet)) {
            if (this.hello != null || !(ctx.channel().remoteAddress() instanceof InetSocketAddress address)) {
               ctx.close();
               return;
            }

            this.hello = packet;
            this.name = (String)Entry02.this.helloIn.getMethod("name").invoke(packet);
            this.ip = address.getAddress().getHostAddress();
            Bukkit.getAsyncScheduler().runNow(Entry02.this.plugin, task -> {
               Core01.Mode mode = Entry02.this.auth.isBlocked(this.ip) ? Core01.Mode.CRACKED : Entry02.this.auth.decide(this.name, this.ip);
               Entry02.this.plugin.getLogger().info(this.name + ": premium check decided " + mode);
               ctx.executor().execute(() -> this.start(ctx, mode));
            });
         } else if (this.awaitingKey && Entry02.this.keyIn.isInstance(packet)) {
            this.awaitingKey = false;
            this.finishEncryption(ctx, packet);
            ReferenceCountUtil.release(packet);
         } else {
            super.channelRead(ctx, packet);
         }
      }

      public void channelInactive(ChannelHandlerContext ctx) throws Exception {
         if (this.awaitingKey) {
            this.awaitingKey = false;
            Entry02.this.auth.premiumRefused(this.name, this.ip);
            Entry02.this.plugin
               .getLogger()
               .warning(this.name + " left during the premium check: the launcher has no valid Microsoft session (offline profile, or sign in again).");
         }

         super.channelInactive(ctx);
      }

      private void start(ChannelHandlerContext ctx, Core01.Mode mode) {
         if (ctx.channel().isActive()) {
            try {
               if (mode == Core01.Mode.PREMIUM) {
                  new SecureRandom().nextBytes(this.challenge);
                  Object request = newHelloOut(Entry02.this.helloOut, Entry02.this.keys.getPublic().getEncoded(), this.challenge);
                  this.awaitingKey = true;
                  ctx.writeAndFlush(request).addListener((ChannelFutureListener)sent -> {
                     if (!sent.isSuccess()) {
                        this.awaitingKey = false;
                        this.fail(ctx, sent.cause());
                     }
                  });
               } else if (mode == Core01.Mode.UNAVAILABLE) {
                  this.kick(ctx, "mojang-down", "");
               } else if (mode == Core01.Mode.ERROR) {
                  this.kick(ctx, "storage-error", "");
               } else if (mode == Core01.Mode.NAME_TAKEN) {
                  this.kick(ctx, "premium-name-blocked", "");
               } else {
                  ctx.fireChannelRead(this.hello);
               }
            } catch (ReflectiveOperationException var4) {
               this.fail(ctx, var4);
            }
         }
      }

      private void finishEncryption(ChannelHandlerContext ctx, Object packet) {
         try {
            PrivateKey key = Entry02.this.keys.getPrivate();
            boolean valid = (Boolean)Entry02.this.keyIn.getMethod("isChallengeValid", byte[].class, PrivateKey.class).invoke(packet, this.challenge, key);
            if (!valid) {
               ctx.close();
               return;
            }

            SecretKey secret = (SecretKey)Entry02.this.keyIn.getMethod("getSecretKey", PrivateKey.class).invoke(packet, key);
            Object connection = ctx.pipeline().get("packet_handler");
            Core06.enable(Entry02.this.encryption, connection, secret);
            MessageDigest sha = MessageDigest.getInstance("SHA-1");
            sha.update(secret.getEncoded());
            sha.update(Entry02.this.keys.getPublic().getEncoded());
            String serverId = new BigInteger(sha.digest()).toString(16);
            Bukkit.getAsyncScheduler().runNow(Entry02.this.plugin, task -> {
               Entry02.Verified result;
               try {
                  result = Entry02.this.hasJoined(this.name, serverId);
                  if (result != null && result.name().equalsIgnoreCase(this.name)) {
                     UUID data = Entry02.this.auth.premiumVerified(this.name, this.ip, result.uuid());
                     result = new Entry02.Verified(data, result.name(), result.textures(), result.signature(), result.time());
                  }
               } catch (Exception var6x) {
                  ctx.executor().execute(() -> this.fail(ctx, var6x));
                  return;
               }

               Entry02.Verified confirmed = result;
               ctx.executor().execute(() -> {
                  if (ctx.channel().isActive()) {
                     if (confirmed != null && confirmed.name().equalsIgnoreCase(this.name)) {
                        Entry02.this.plugin.getLogger().info(this.name + ": verified PREMIUM");
                        Entry02.this.verified.put(this.name + "|" + this.ip, confirmed);
                        ctx.fireChannelRead(this.hello);
                     } else {
                        Entry02.this.auth.premiumRefused(this.name, this.ip);
                        Entry02.this.plugin.getLogger().warning(this.name + ": Mojang did not confirm this session.");
                        this.kick(ctx, Entry02.this.auth.blocksPremiumNames() ? "premium-name-blocked" : "kick-not-confirmed", "");
                     }
                  }
               });
            });
         } catch (Exception var9) {
            this.fail(ctx, var9);
         }
      }

      private void fail(ChannelHandlerContext ctx, Throwable e) {
         Throwable cause = e instanceof InvocationTargetException && e.getCause() != null ? e.getCause() : e;
         Entry02.this.plugin.getLogger().warning("Premium verification failed for " + this.name + ": " + cause);
         this.kick(ctx, "kick-check-error", String.valueOf(cause));
      }

      private void kick(ChannelHandlerContext ctx, String key, String detail) {
         try {
            String text = Entry02.this.auth.settings.message(key).replace("{detail}", detail).replace("{name}", String.valueOf(this.name));
            Component component = LegacyComponentSerializer.legacySection().deserialize(text);
            ClassLoader cl = serverClassLoader();
            Object vanilla = load(cl, "io.papermc.paper.adventure.PaperAdventure").getMethod("asVanilla", Component.class).invoke(null, component);
            Object packet = load(cl, "net.minecraft.network.protocol.login.ClientboundLoginDisconnectPacket")
               .getConstructor(load(cl, "net.minecraft.network.chat.Component"))
               .newInstance(vanilla);
            ctx.writeAndFlush(packet).addListener(ChannelFutureListener.CLOSE);
         } catch (ReflectiveOperationException var8) {
            Entry02.this.plugin.getLogger().warning("Could not send the disconnect reason: " + var8);
            ctx.close();
         }
      }
   }

   static record Verified(UUID uuid, String name, String textures, String signature, long time) {
   }
}
