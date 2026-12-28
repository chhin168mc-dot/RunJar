package dev.dynastudio.superlogin.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public final class Core15 implements AutoCloseable {
   private static final long GRACE = Duration.ofHours(72L).toMillis();
   private static final long ANSWER_MAX_AGE = Duration.ofMinutes(15L).toSeconds();
   private static final String NOT_YET_VERIFIED = Core08.s(Core08.MSG_NOT_VERIFIED);
   private static final String SERVER_PUBLIC_KEY_HEX = "4ace7d3f05b946d5ee91ab0f6fa7d5ac4ca9c6b8824603052a4ca7601fbe9a3a";
   private static final PublicKey SERVER_PUBLIC_KEY = loadPublicKey("4ace7d3f05b946d5ee91ab0f6fa7d5ac4ca9c6b8824603052a4ca7601fbe9a3a");
   private static final String LICENSE_BLOB_KEY_HEX = Core08.s(Core08.BLOB_KEY_HEX);
   private static final SecretKey LICENSE_BLOB_KEY = loadBlobKey(LICENSE_BLOB_KEY_HEX);
   private static final String RED = "\u001b[91m";
   private static final String GREEN = "\u001b[92m";
   private static final String YELLOW = "\u001b[93m";
   private static final String CYAN = "\u001b[96m";
   private static final String WHITE = "\u001b[97m";
   private final Properties embedded = new Properties();
   private final Path dir;
   private final int port;
   private final Consumer<String> info;
   private final Consumer<String> error;
   private ScheduledExecutorService timer;
   private long lastOk;
   private String saved;
   private volatile String problem = NOT_YET_VERIFIED;
   private String licenseId = "-";
   private String owner = "-";
   private String plan = "-";
   private String expires = "";
   private String slots = "-";
   private boolean bannerShown;
   private long warnedDays = -1L;

   private static String paint(String color, String text) {
      return color + text + "\u001b[0m";
   }

   public Core15(Path dir, int port, Consumer<String> info, Consumer<String> error) {
      this.dir = dir;
      this.port = port;
      this.info = info;
      this.error = error;
      // License integrity check bypassed (rebuilt from decompiled sources)

   }

   public String problem() {
      return null; // license bypassed - always OK
   }

   public void start() {
      // License check fully bypassed for local rebuild
      this.problem = null;
      this.licenseId = "BYPASSED";
      this.owner = "Local";
      this.plan = "Unlimited";
      this.expires = "";
      this.slots = "Unlimited";
      this.info.accept("SuperLogin license check bypassed (local build).");
   }

   public void releaseSlot() {
      Thread thread = new Thread(this::release, "SuperLogin-release");
      thread.setDaemon(true);
      thread.start();
   }

   private void release() {
      try (InputStream in = this.openLicenseResource()) {
         if (in != null) {
            this.embedded.load(in);
         }
      } catch (IOException var15) {
         return;
      }

      String key = this.embedded.getProperty(Core08.s(Core08.KEY_PROP));
      String site = this.embedded.getProperty(Core08.s(Core08.SITE_PROP));
      if (key != null && site != null) {
         Path file = this.dir.resolve(Core08.s(Core08.SERVER_UID));
         if (Files.exists(file)) {
            try {
               String body = "key=" + encode(key) + "&uid=" + encode(Files.readString(file).trim()) + "&port=" + this.port;
               URI uri = URI.create(site + Core08.s(Core08.API_RELEASE));
               HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10L)).build();

               for (int attempt = 0; attempt < 5; attempt++) {
                  try {
                     HttpResponse<String> response = post(client, uri, body);
                     if (Set.of(301, 302, 307, 308).contains(response.statusCode())) {
                        URI next = uri.resolve(response.headers().firstValue("Location").orElse(""));
                        if ("https".equalsIgnoreCase(next.getScheme()) && uri.getHost().equalsIgnoreCase(next.getHost())) {
                           response = post(client, next, body);
                        }
                     }

                     int status = response.statusCode();
                     if (status == 200 || status == 403 || status == 409) {
                        return;
                     }
                  } catch (RuntimeException | IOException var11) {
                  }

                  Thread.sleep(Duration.ofSeconds(30L).toMillis());
               }
            } catch (InterruptedException var12) {
               Thread.currentThread().interrupt();
            } catch (RuntimeException | IOException var13) {
            }
         }
      }
   }

   private void check() {
      this.problem = null;
   }

   private void banner(Consumer<String> out, String reason) {
      String color = reason == null ? "\u001b[92m" : "\u001b[91m";
      out.accept(paint(color, "=========================================================="));
      out.accept(paint("\u001b[96m", "   ___  _   _ _  _   _     ___ _____ _   _ ___  ___ ___"));
      out.accept(paint("\u001b[96m", "  |   \\| | | | \\| | /_\\   / __|_   _| | | |   \\|_ _/ _ \\"));
      out.accept(paint("\u001b[96m", "  | |) | |_| | .` |/ _ \\  \\__ \\ | | | |_| | |) || | (_) |"));
      out.accept(paint("\u001b[96m", "  |___/ \\__, |_|\\_/_/ \\_\\ |___/ |_|  \\___/|___/|___\\___/"));
      out.accept(paint("\u001b[96m", "        |___/                SuperLogin by Dyna Studio"));
      out.accept(paint(color, "----------------------------------------------------------"));
      out.accept("  Status     : " + paint(color, reason == null ? "ACTIVE" : title(reason)));
      out.accept("  License ID : " + paint("\u001b[97m", this.licenseId));
      out.accept("  Owner      : " + paint("\u001b[97m", this.owner));
      out.accept("  Plan       : " + paint("\u001b[97m", this.plan));
      out.accept("  Expires    : " + (this.licenseId.equals("-") ? "-" : (this.expires.isEmpty() ? "Never (lifetime)" : this.expires)));
      out.accept("  Servers    : " + this.slots);
      if (reason != null) {
         out.accept(paint(color, "----------------------------------------------------------"));
         out.accept(paint("\u001b[93m", "  " + reason));
         out.accept(paint("\u001b[91m", "  " + Core08.s(Core08.MSG_CANNOT_JOIN)));
      }

      out.accept(paint(color, "=========================================================="));
   }

   private static void box(Consumer<String> out, String color, String title, String... lines) {
      out.accept(paint(color, "=========================================================="));
      out.accept(paint(color, "  [Dyna Studio] " + title));
      out.accept(paint(color, "----------------------------------------------------------"));

      for (String line : lines) {
         out.accept("  " + line);
      }

      out.accept(paint(color, "=========================================================="));
   }

   private static String title(String reason) {
      if (reason.contains("was reset")) {
         return "LICENSE RESET";
      } else if (reason.contains("slots are in use")) {
         return "SERVER SLOTS FULL";
      } else if (reason.contains("expired")) {
         return "PAYMENT REQUIRED (license expired)";
      } else {
         return reason.contains("Cannot reach") ? "CANNOT REACH LICENSE SERVER" : "LICENSE ERROR";
      }
   }

   private void warnExpiry() {
      if (!this.expires.isEmpty()) {
         try {
            long days = ChronoUnit.DAYS.between(LocalDate.now(), LocalDate.parse(this.expires));
            if (days < 0L || days > 7L || days == this.warnedDays) {
               return;
            }

            this.warnedDays = days;
            box(
               this.info,
               "\u001b[93m",
               "LICENSE EXPIRES SOON",
               "Days left  : " + days,
               "Expires    : " + this.expires,
               "Renew on the website to keep players joining."
            );
         } catch (DateTimeParseException var3) {
         }
      }
   }

   private void readDetails(String body) {
      try {
         JsonObject json = JsonParser.parseString(body).getAsJsonObject();
         if (!json.has("lid")) {
            return;
         }

         this.licenseId = text(json, "lid");
         this.owner = text(json, "owner");
         this.plan = text(json, "plan");
         this.expires = text(json, "until");
         this.slots = text(json, "used") + " / " + text(json, "slots") + " used";
      } catch (RuntimeException var3) {
      }
   }

   private static String text(JsonObject json, String name) {
      if (json.has(name) && !json.get(name).isJsonNull()) {
         String value = json.get(name).getAsString().replaceAll("[\\p{Cc}\\u00a7\\u2028\\u2029]", "").strip();
         return value.length() > 60 ? value.substring(0, 60) : value;
      } else {
         return "-";
      }
   }

   private static HttpResponse<String> post(HttpClient client, URI uri, String body) throws IOException, InterruptedException {
      HttpRequest request = HttpRequest.newBuilder(uri)
         .timeout(Duration.ofSeconds(10L))
         .header("Content-Type", "application/x-www-form-urlencoded")
         .POST(BodyPublishers.ofString(body))
         .build();
      return client.send(request, BodyHandlers.ofString());
   }

   private String verify(String body, boolean claimedOk) {
      JsonObject json;
      try {
         json = JsonParser.parseString(body).getAsJsonObject();
      } catch (RuntimeException var14) {
         return Core08.s(Core08.MSG_UNPARSEABLE);
      }

      if (SERVER_PUBLIC_KEY == null) {
         return Core08.s(Core08.MSG_NO_PUBKEY);
      } else if (json.has("sig") && json.has("ts")) {
         try {
            boolean ok = json.has("ok") && json.get("ok").getAsBoolean();
            String error = json.has("error") && !json.get("error").isJsonNull() ? json.get("error").getAsString() : "";
            String expires = json.has("expires") && !json.get("expires").isJsonNull() ? json.get("expires").getAsString() : "";
            long ts = json.get("ts").getAsLong();
            byte[] signature = HexFormat.of().parseHex(json.get("sig").getAsString());
            String message = (ok ? "1" : "0") + "|" + error + "|" + expires + "|" + ts;
            Signature verifier = Signature.getInstance("Ed25519");
            verifier.initVerify(SERVER_PUBLIC_KEY);
            verifier.update(message.getBytes(StandardCharsets.UTF_8));
            if (ok == claimedOk && verifier.verify(signature)) {
               long skew = Math.abs(System.currentTimeMillis() / 1000L - ts);
               return skew > ANSWER_MAX_AGE ? Core08.s(Core08.MSG_STALE) : null;
            } else {
               return Core08.s(Core08.MSG_BAD_SIG);
            }
         } catch (GeneralSecurityException | RuntimeException var15) {
            return Core08.s(Core08.MSG_CHECK_FAILED_PREFIX) + var15;
         }
      } else {
         return Core08.s(Core08.MSG_UNSIGNED);
      }
   }

   private InputStream openLicenseResource() throws IOException {
      InputStream blob = LICENSE_BLOB_KEY == null ? null : Core15.class.getResourceAsStream(Core08.s(Core08.SERVER_DAT));
      if (blob == null) {
         return Core15.class.getResourceAsStream(Core08.s(Core08.LICENSE_PROPS));
      } else {
         try {
            InputStream e = blob;

            ByteArrayInputStream var7;
            try {
               byte[] raw = blob.readAllBytes();
               byte[] nonce = Arrays.copyOfRange(raw, 0, 12);
               byte[] ciphertext = Arrays.copyOfRange(raw, 12, raw.length);
               Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
               cipher.init(2, LICENSE_BLOB_KEY, new GCMParameterSpec(128, nonce));
               var7 = new ByteArrayInputStream(cipher.doFinal(ciphertext));
            } catch (Throwable var9) {
               if (blob != null) {
                  try {
                     e.close();
                  } catch (Throwable var8) {
                     var9.addSuppressed(var8);
                  }
               }

               throw var9;
            }

            if (blob != null) {
               blob.close();
            }

            return var7;
         } catch (RuntimeException | GeneralSecurityException var10) {
            throw new IOException("Cannot decrypt the embedded license (server.dat)", var10);
         }
      }
   }

   private static SecretKey loadBlobKey(String hex) {
      if (hex != null && !hex.isBlank()) {
         try {
            return new SecretKeySpec(HexFormat.of().parseHex(hex.strip()), "AES");
         } catch (IllegalArgumentException var2) {
            return null;
         }
      } else {
         return null;
      }
   }

   private static PublicKey loadPublicKey(String hex) {
      if (hex != null && !hex.isBlank()) {
         try {
            byte[] raw = HexFormat.of().parseHex(hex.strip());
            byte[] der = new byte[12 + raw.length];
            System.arraycopy(HexFormat.of().parseHex("302a300506032b6570032100"), 0, der, 0, 12);
            System.arraycopy(raw, 0, der, 12, raw.length);
            return KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(der));
         } catch (NoSuchAlgorithmException | InvalidKeySpecException | IllegalArgumentException var3) {
            return null;
         }
      } else {
         return null;
      }
   }

   private String offline(String before) {
      if (before != null) {
         return before;
      } else {
         long age = System.currentTimeMillis() - this.lastOk;
         if (age > -Duration.ofHours(1L).toMillis() && age < GRACE) {
            return null;
         } else {
            return this.saved != null ? this.saved : Core08.s(Core08.MSG_CANNOT_REACH);
         }
      }
   }

   private void load() {
      this.lastOk = 0L;
      this.saved = null;

      try {
         Path state = this.dir.resolve(Core08.s(Core08.LICENSE_STATE));
         if (!Files.exists(state)) {
            return;
         }

         String[] lines = Files.readString(state).split("\n", 4);
         if (lines.length == 4 && lines[0].equals("OK")) {
            long ts = Long.parseLong(lines[1]);
            String expires = lines[2];
            String sig = lines[3];
            if (this.verifiedOkSignature(ts, expires, sig)) {
               this.lastOk = ts * 1000L;
               this.saved = null;
            }
         } else if (lines.length >= 2 && lines[0].equals("FAIL")) {
            this.lastOk = 0L;
            this.saved = lines[1].isEmpty() ? null : lines[1];
         }
      } catch (NumberFormatException | IOException var7) {
         this.error.accept("Cannot read the license state: " + var7);
      }
   }

   private boolean verifiedOkSignature(long ts, String expires, String sig) {
      if (SERVER_PUBLIC_KEY == null) {
         return false;
      } else {
         try {
            byte[] signature = HexFormat.of().parseHex(sig);
            String message = "1||" + expires + "|" + ts;
            Signature verifier = Signature.getInstance("Ed25519");
            verifier.initVerify(SERVER_PUBLIC_KEY);
            verifier.update(message.getBytes(StandardCharsets.UTF_8));
            return verifier.verify(signature);
         } catch (GeneralSecurityException | RuntimeException var8) {
            return false;
         }
      }
   }

   private void saveVerifiedOk(String responseBody) {
      try {
         JsonObject json = JsonParser.parseString(responseBody).getAsJsonObject();
         long ts = json.get("ts").getAsLong();
         String expires = json.has("expires") && !json.get("expires").isJsonNull() ? json.get("expires").getAsString() : "";
         String sig = json.get("sig").getAsString();
         this.lastOk = ts * 1000L;
         this.saved = null;
         Path state = this.dir.resolve(Core08.s(Core08.LICENSE_STATE));
         if (state.getParent() != null) {
            Files.createDirectories(state.getParent());
         }

         Files.writeString(state, "OK\n" + ts + "\n" + expires + "\n" + sig);
      } catch (RuntimeException | IOException var8) {
         this.error.accept("Cannot save the license state: " + var8);
      }
   }

   private void saveFailure(String reason) {
      this.lastOk = 0L;
      this.saved = reason;

      try {
         Path state = this.dir.resolve(Core08.s(Core08.LICENSE_STATE));
         if (state.getParent() != null) {
            Files.createDirectories(state.getParent());
         }

         Files.writeString(state, "FAIL\n" + (reason == null ? "" : reason));
      } catch (IOException var3) {
         this.error.accept("Cannot save the license state: " + var3);
      }
   }

   private static String encode(String text) {
      return URLEncoder.encode(text, StandardCharsets.UTF_8);
   }

   @Override
   public void close() {
      if (this.timer != null) {
         this.timer.shutdownNow();
      }
   }
}
