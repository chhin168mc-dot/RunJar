package dev.dynastudio.superlogin;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.dynastudio.superlogin.core.Core01;
import dev.dynastudio.superlogin.core.Core20;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.util.AttributeKey;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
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
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

final class Entry08 {
   private static final String ACCEPT = "superlogin-accept";
   private static final String FIRST = "superlogin-first";
   private static final String LOGIN = "superlogin-login";
   private final JavaPlugin plugin;
   private final Core01 auth;
   private final KeyPair keys;
   private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5L)).build();
   private final Map<String, Long> verified = new ConcurrentHashMap<>();
   private final List<Channel> servers = new ArrayList<>();

   Entry08(JavaPlugin plugin, Core01 auth) {
      this.plugin = plugin;
      this.auth = auth;

      try {
         KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
         generator.initialize(1024);
         this.keys = generator.generateKeyPair();
      } catch (GeneralSecurityException var4) {
         throw new IllegalStateException(var4);
      }
   }

   boolean start() {
      try {
         Object craft = Bukkit.getServer();
         Object server = craft.getClass().getMethod("getServer").invoke(craft);
         injectFrom(server);
         // Also scan one level deeper into NMS objects that may hold the connection list
         for (Object part : values(server, Object.class)) {
            if (part != null && part.getClass().getName().startsWith("net.minecraft")) {
               injectFrom(part);
            }
         }
      } catch (RuntimeException | ReflectiveOperationException var12) {
         this.plugin.getLogger().severe("Cannot hook the network: " + var12);
      }

      return !this.servers.isEmpty();
   }

   private void injectFrom(Object root) throws IllegalAccessException {
      if (root == null) return;
      for (Object list : values(root, List.class)) {
         if (list == null) continue;
         for (Object entry : ((List)list).toArray()) {
            if (entry instanceof ChannelFuture) {
               ChannelFuture future = (ChannelFuture)entry;
               Channel ch = future.channel();
               if (ch != null && !this.servers.contains(ch)) {
                  if (ch.pipeline().get("superlogin-accept") == null) {
                     ch.pipeline().addFirst("superlogin-accept", new Entry08.Acceptor());
                  }
                  this.servers.add(ch);
               }
            }
         }
      }
      // Some builds keep ChannelFuture[] arrays
      for (Object arr : values(root, Object[].class)) {
         if (arr == null) continue;
         for (Object entry : (Object[])arr) {
            if (entry instanceof ChannelFuture) {
               ChannelFuture future = (ChannelFuture)entry;
               Channel ch = future.channel();
               if (ch != null && !this.servers.contains(ch)) {
                  if (ch.pipeline().get("superlogin-accept") == null) {
                     ch.pipeline().addFirst("superlogin-accept", new Entry08.Acceptor());
                  }
                  this.servers.add(ch);
               }
            }
         }
      }
   }

   private static List<Object> values(Object target, Class<?> type) throws IllegalAccessException {
      List<Object> found = new ArrayList<>();
      if (target == null) return found;

      for (Class<?> c = target.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
         for (Field field : c.getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers())
               && !field.getType().isPrimitive()
               && type.isAssignableFrom(field.getType())
               && field.trySetAccessible()) {
               Object value = field.get(target);
               if (value != null) {
                  found.add(value);
               }
            }
         }
      }

      return found;
   }

   void close() {
      for (Channel channel : this.servers) {
         if (channel.pipeline().get("superlogin-accept") != null) {
            channel.pipeline().remove("superlogin-accept");
         }
      }

      this.servers.clear();
   }

   boolean take(String name, String ip) {
      Long time = this.verified.remove(name + "|" + ip);
      return time != null && System.currentTimeMillis() - time < 30000L;
   }

   private static ByteBuf apply(Cipher cipher, ByteBuf buffer) {
      byte[] data = new byte[buffer.readableBytes()];
      buffer.readBytes(data);
      buffer.release();
      byte[] result = cipher.update(data);
      return result == null ? Unpooled.EMPTY_BUFFER : Unpooled.wrappedBuffer(result);
   }

   private UUID hasJoined(String name, String serverId) throws IOException, InterruptedException {
      URI uri = URI.create(
         "https://sessionserver.mojang.com/session/minecraft/hasJoined?username=" + URLEncoder.encode(name, StandardCharsets.UTF_8) + "&serverId=" + serverId
      );
      HttpResponse<String> response = this.http.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(8L)).build(), BodyHandlers.ofString());
      if (response.statusCode() == 204) {
         return null;
      } else if (response.statusCode() != 200) {
         throw new IOException("Mojang session server answered HTTP " + response.statusCode());
      } else {
         JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
         return !json.get("name").getAsString().equalsIgnoreCase(name)
            ? null
            : UUID.fromString(json.get("id").getAsString().replaceFirst("(\\w{8})(\\w{4})(\\w{4})(\\w{4})(\\w{12})", "$1-$2-$3-$4-$5"));
      }
   }

   private final class Acceptor extends ChannelInboundHandlerAdapter {
      public void channelRead(ChannelHandlerContext ctx, Object message) throws Exception {
         if (message instanceof Channel child) {
            child.pipeline().addLast("superlogin-first", Entry08.this.new First());
         }

         super.channelRead(ctx, message);
      }
   }

   private static final class Decrypt extends ChannelInboundHandlerAdapter {
      private final Cipher cipher;

      Decrypt(Cipher cipher) {
         this.cipher = cipher;
      }

      public void channelRead(ChannelHandlerContext ctx, Object message) {
         ctx.fireChannelRead(message instanceof ByteBuf in ? Entry08.apply(this.cipher, in) : message);
      }
   }

   private static final class Encrypt extends ChannelOutboundHandlerAdapter {
      private final Cipher cipher;

      Encrypt(Cipher cipher) {
         this.cipher = cipher;
      }

      public void write(ChannelHandlerContext ctx, Object message, ChannelPromise promise) {
         ctx.write(message instanceof ByteBuf out ? Entry08.apply(this.cipher, out) : message, promise);
      }
   }

   private final class First extends ChannelInboundHandlerAdapter {
      public void channelRead(ChannelHandlerContext ctx, Object message) throws Exception {
         if (ctx.pipeline().get("splitter") != null && ctx.pipeline().get("decoder") != null) {
            ctx.pipeline().addBefore("decoder", "superlogin-login", Entry08.this.new Login());
         } else {
            Entry08.this.plugin.getLogger().warning("Unknown network layout: premium check skipped for one connection.");
         }

         ctx.fireChannelRead(message);
         ctx.pipeline().remove(this);
      }
   }

   private final class Login extends ChannelInboundHandlerAdapter {
      private final byte[] token = new byte[4];
      private Core20.Handshake handshake;
      private ByteBuf hello;
      private String name;
      private String ip;
      private boolean awaitingKey;

      public void channelRead(ChannelHandlerContext ctx, Object message) throws Exception {
         if (message instanceof ByteBuf packet) {
            byte[] data = new byte[packet.readableBytes()];
            packet.getBytes(packet.readerIndex(), data);

            try {
               if (this.handshake == null) {
                  this.handshake = Core20.handshake(data);
                  super.channelRead(ctx, packet);
                  if (!this.handshake.login()) {
                     ctx.pipeline().remove(this);
                  }
               } else if (this.hello == null) {
                  this.start(ctx, packet, data);
               } else if (this.awaitingKey) {
                  this.awaitingKey = false;
                  packet.release();
                  this.finish(ctx, Core20.keyResponse(data));
               } else {
                  packet.release();
                  ctx.close();
               }
            } catch (GeneralSecurityException | RuntimeException var6) {
               Entry08.this.plugin.getLogger().warning("Bad login from " + ctx.channel().remoteAddress() + ": " + var6);
               ctx.close();
            }
         } else {
            super.channelRead(ctx, message);
         }
      }

      private void start(ChannelHandlerContext ctx, ByteBuf packet, byte[] data) throws Exception {
         this.name = Core20.loginName(data);
         if (this.name != null
            && ctx.channel().remoteAddress() instanceof InetSocketAddress address
            && ctx.channel().attr(AttributeKey.valueOf("floodgate-player")).get() == null) {
            this.ip = address.getAddress().getHostAddress();
            this.hello = packet;
            Bukkit.getScheduler().runTaskAsynchronously(Entry08.this.plugin, () -> {
               Core01.Mode mode = Entry08.this.auth.isBlocked(this.ip) ? Core01.Mode.CRACKED : Entry08.this.auth.decide(this.name, this.ip);
               Entry08.this.plugin.getLogger().info(this.name + ": premium check decided " + mode);
               ctx.executor().execute(() -> this.decided(ctx, mode));
            });
         } else {
            super.channelRead(ctx, packet);
            ctx.pipeline().remove(this);
         }
      }

      private void decided(ChannelHandlerContext ctx, Core01.Mode mode) {
         if (ctx.channel().isActive()) {
            if (mode == Core01.Mode.PREMIUM) {
               new SecureRandom().nextBytes(this.token);
               this.awaitingKey = true;
               this.send(ctx, Core20.encryptionRequest(Entry08.this.keys.getPublic().getEncoded(), this.token, this.handshake.version()));
            } else if (mode == Core01.Mode.UNAVAILABLE) {
               this.kick(ctx, "mojang-down", "");
            } else if (mode == Core01.Mode.ERROR) {
               this.kick(ctx, "storage-error", "");
            } else if (mode == Core01.Mode.NAME_TAKEN) {
               this.kick(ctx, "premium-name-blocked", "");
            } else {
               this.proceed(ctx);
            }
         }
      }

      private void finish(ChannelHandlerContext ctx, Core20.KeyResponse response) throws GeneralSecurityException {
         Cipher rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding");
         rsa.init(2, Entry08.this.keys.getPrivate());
         if (!MessageDigest.isEqual(this.token, rsa.doFinal(response.token()))) {
            ctx.close();
         } else {
            SecretKey secret = new SecretKeySpec(rsa.doFinal(response.secret()), "AES");
            ctx.pipeline().addBefore("splitter", "superlogin-decrypt", new Entry08.Decrypt(Core20.cipher(2, secret)));
            ctx.pipeline().addBefore("prepender", "superlogin-encrypt", new Entry08.Encrypt(Core20.cipher(1, secret)));
            String serverId = Core20.serverId(secret, Entry08.this.keys.getPublic().getEncoded());
            Bukkit.getScheduler().runTaskAsynchronously(Entry08.this.plugin, () -> {
               try {
                  UUID mojang = Entry08.this.hasJoined(this.name, serverId);
                  if (mojang != null) {
                     Entry08.this.auth.premiumVerified(this.name, this.ip, mojang);
                  }

                  ctx.executor().execute(() -> {
                     if (ctx.channel().isActive()) {
                        if (mojang == null) {
                           Entry08.this.auth.premiumRefused(this.name, this.ip);
                           this.kick(ctx, Entry08.this.auth.blocksPremiumNames() ? "premium-name-blocked" : "kick-not-confirmed", "");
                        } else {
                           Entry08.this.plugin.getLogger().info(this.name + ": verified PREMIUM");
                           Entry08.this.verified.put(this.name + "|" + this.ip, System.currentTimeMillis());
                           this.proceed(ctx);
                        }
                     }
                  });
               } catch (Exception var4x) {
                  Entry08.this.plugin.getLogger().warning("Premium verification failed for " + this.name + ": " + var4x);
                  ctx.executor().execute(() -> this.kick(ctx, "kick-check-error", String.valueOf(var4x)));
               }
            });
         }
      }

      private void proceed(ChannelHandlerContext ctx) {
         ByteBuf packet = this.hello.retain();
         ctx.fireChannelRead(packet);
         ctx.pipeline().remove(this);
      }

      public void handlerRemoved(ChannelHandlerContext ctx) {
         if (this.hello != null && this.hello.refCnt() > 0) {
            this.hello.release();
         }
      }

      public void channelInactive(ChannelHandlerContext ctx) throws Exception {
         if (this.awaitingKey) {
            this.awaitingKey = false;
            Entry08.this.auth.premiumRefused(this.name, this.ip);
            Entry08.this.plugin.getLogger().warning(this.name + " left during the premium check: no valid Microsoft session.");
         }

         if (this.hello != null && this.hello.refCnt() > 0) {
            this.hello.release();
         }

         this.hello = null;
         super.channelInactive(ctx);
      }

      private ChannelFuture send(ChannelHandlerContext ctx, byte[] packet) {
         ChannelHandlerContext encoder = ctx.pipeline().context("encoder");
         if (encoder == null) {
            encoder = ctx.pipeline().context("outbound_config");
         }

         return encoder == null ? ctx.close() : encoder.writeAndFlush(Unpooled.wrappedBuffer(packet));
      }

      private void kick(ChannelHandlerContext ctx, String key, String detail) {
         String text = Entry08.this.auth.settings.message(key).replace("{detail}", detail).replace("{name}", this.name);
         this.send(ctx, Core20.disconnect(text)).addListener(ChannelFutureListener.CLOSE);
      }
   }
}
