package dev.dynastudio.superlogin.core;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

public final class Core01 {
   public final Core09 settings;
   public final Core14 accounts;
   private final Path dir;
   public volatile boolean fixedUuid;
   private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5L)).build();
   private final Map<String, Long> premiumTries = new ConcurrentHashMap<>();
   private final Map<String, Long> premiumRequests = new ConcurrentHashMap<>();
   private final Map<String, Core01.Failures> failures = new ConcurrentHashMap<>();
   private final Map<String, Long> sessions = new ConcurrentHashMap<>();
   private final Map<String, String> reasons = new ConcurrentHashMap<>();
   private volatile long nextPrune;
   public String[] lookupUrls = new String[]{
      "https://api.mojang.com/users/profiles/minecraft/", "https://api.minecraftservices.com/minecraft/profile/lookup/name/"
   };
   private static final Set<String> COMMON = Set.of(
      "123456",
      "1234567",
      "12345678",
      "123456789",
      "1234567890",
      "password",
      "password1",
      "qwerty",
      "qwerty123",
      "abc123",
      "abcdef",
      "iloveyou",
      "minecraft",
      "123123",
      "654321",
      "000000",
      "111111",
      "112233"
   );

   void prune(long now) {
      if (now >= this.nextPrune) {
         this.nextPrune = now + 60000L;
         long window = (long)this.settings.number("retry-window-seconds") * 1000L;
         long block = (long)this.settings.number("block-minutes") * 60000L;
         this.premiumTries.values().removeIf(time -> now - time > window);
         this.premiumRequests.values().removeIf(until -> until < now);
         this.failures.values().removeIf(f -> {
            synchronized (f) {
               return f.blockedUntil < now && now - f.last > block;
            }
         });
         if (this.reasons.size() > 10000) {
            this.reasons.clear();
         }
      }
   }

   int trackedFailures() {
      return this.failures.size();
   }

   public String reason(String name, String ip) {
      return this.reasons.get(name.toLowerCase(Locale.ROOT) + "|" + ip);
   }

   public Core01(Path dir) throws IOException {
      Core17.adopt(dir);
      this.settings = new Core09(dir);
      this.accounts = new Core14(dir, this.settings);
      this.dir = dir;
   }

   public boolean blocksPremiumNames() {
      return this.settings.get("block-premium-names").equalsIgnoreCase("true");
   }

   public Core01.Mode decide(String name, String ip) {
      try {
         return this.choose(name, ip);
      } catch (RuntimeException var4) {
         System.err.println("[SuperLogin] Cannot check " + name + ": " + var4);
         return Core01.Mode.ERROR;
      }
   }

   private Core01.Mode choose(String name, String ip) {
      String key = name.toLowerCase(Locale.ROOT) + "|" + ip;
      Long requested = this.premiumRequests.get(key);
      if (requested != null && requested > System.currentTimeMillis()) {
         return Core01.Mode.PREMIUM;
      } else {
         Core04 account = this.accounts.refresh(name);
         if (account != null) {
            if (account.premium()) {
               return Core01.Mode.PREMIUM;
            } else {
               this.reasons.put(key, "why-registered");
               return this.wrongCase(name) ? Core01.Mode.WRONG_CASE : Core01.Mode.CRACKED;
            }
         } else {
            boolean reserved = this.claimant(name) != null;
            long now = System.currentTimeMillis();
            long window = (long)this.settings.number("retry-window-seconds") * 1000L;
            this.prune(now);
            Long tried = this.premiumTries.get(key);
            if (tried == null || now - tried > window) {
               Boolean exists = this.mojangHasName(name);
               if (exists == null) {
                  return Core01.Mode.UNAVAILABLE;
               } else if (!exists) {
                  if (reserved) {
                     return Core01.Mode.NAME_RESERVED;
                  } else {
                     this.reasons.put(key, "why-not-premium");
                     return Core01.Mode.CRACKED;
                  }
               } else {
                  return Core01.Mode.PREMIUM;
               }
            } else if (!this.blocksPremiumNames() && !reserved) {
               this.reasons.put(key, "why-retry");
               return Core01.Mode.CRACKED;
            } else {
               this.premiumTries.remove(key);
               return Core01.Mode.NAME_TAKEN;
            }
         }
      }
   }

   public void premiumRefused(String name, String ip) {
      this.premiumRequests.remove(name.toLowerCase(Locale.ROOT) + "|" + ip);
      if (this.accounts.get(name) == null) {
         this.premiumTries.put(name.toLowerCase(Locale.ROOT) + "|" + ip, System.currentTimeMillis());
      }
   }

   public synchronized UUID premiumVerified(String name, String ip, UUID mojang) {
      String attempt = sessionKey(name, ip);
      this.premiumRequests.remove(attempt);
      this.premiumTries.remove(attempt);
      this.reasons.remove(attempt);
      String id = mojang.toString();
      Core04 here = this.accounts.refresh(name);
      Entry<String, Core04> owned = this.accounts
         .find(Core02.Field.MOJANG, id)
         .entrySet()
         .stream()
         .filter(e -> e.getValue().premium())
         .findFirst()
         .orElse(null);
      String oldKey = null;
      Core04 account;
      if (owned != null) {
         account = owned.getValue();
         if (!owned.getKey().equals(Core14.key(name))) {
            if (here != null) {
               this.park(here);
            }

            oldKey = owned.getKey();
         }
      } else if (here != null && here.premium() && !here.mojang().isEmpty()) {
         this.park(here);
         account = null;
      } else {
         account = here;
      }

      String uuid;
      if (account != null) {
         uuid = account.uuid().isEmpty() ? this.defaultUuid(account.name(), id) : account.uuid();
      } else {
         uuid = this.claimant(name) != null ? id : this.defaultUuid(name, id);
      }

      String address = account == null ? ip : account.ip();
      this.accounts.save(new Core04(true, name, "", address, id, uuid, false));
      if (oldKey != null) {
         this.accounts.delete(oldKey);
      }

      return UUID.fromString(uuid);
   }

   private void park(Core04 account) {
      String uuid = account.uuid().isEmpty() ? this.defaultUuid(account.name(), account.mojang()) : account.uuid();
      this.accounts.put("#" + uuid, account.withUuid(uuid));
      this.accounts.delete(account.name());
   }

   private String defaultUuid(String name, String mojang) {
      return !this.keepsOfflineData() && !mojang.isEmpty() ? mojang : offlineUuid(name).toString();
   }

   public static UUID offlineUuid(String name) {
      return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
   }

   public boolean keepsOfflineData() {
      return !this.settings.get("premium-uuid").equalsIgnoreCase("mojang");
   }

   public Core04 claimant(String name) {
      return this.accounts
         .find(Core02.Field.UUID, offlineUuid(name).toString())
         .entrySet()
         .stream()
         .filter(e -> !e.getKey().equals(Core14.key(name)))
         .map(Entry::getValue)
         .findFirst()
         .orElse(null);
   }

   public UUID serverUuid(String name) {
      Core04 account = this.accounts.get(name);
      return account != null && !account.uuid().isEmpty() ? UUID.fromString(account.uuid()) : null;
   }

   public boolean wrongCase(String name) {
      Core04 a = this.accounts.get(name);
      return a != null && !a.premium() && !a.anyCase() && !a.name().equals(name);
   }

   private Boolean mojangHasName(String name) {
      if (!name.matches("[A-Za-z0-9_]{3,16}")) {
         return false;
      } else {
         for (String url : this.lookupUrls) {
            try {
               HttpRequest request = HttpRequest.newBuilder(URI.create(url + name)).timeout(Duration.ofSeconds(5L)).build();
               int status = this.http.send(request, BodyHandlers.discarding()).statusCode();
               if (status == 200) {
                  return true;
               }

               if (status == 204 || status == 404) {
                  return false;
               }
            } catch (IOException var8) {
            } catch (InterruptedException var9) {
               Thread.currentThread().interrupt();
               return null;
            }
         }

         return null;
      }
   }

   public boolean isBlocked(String ip) {
      Core01.Failures f = this.failures.get(ip);
      return f != null && f.blockedUntil > System.currentTimeMillis();
   }

   public Core01.Result register(String name, String ip, String[] args) {
      if (args.length != 2) {
         return new Core01.Result(false, false, "register");
      } else if (!args[0].equals(args[1])) {
         return new Core01.Result(false, false, "password-mismatch");
      } else {
         String problem = this.passwordProblem(name, args[0]);
         if (problem != null) {
            return new Core01.Result(false, false, problem);
         } else {
            String hash = Core19.hash(args[0]);
            synchronized (this.accounts) {
               Core04 a = this.accounts.refresh(name);
               if (a == null && this.claimant(name) != null) {
                  return new Core01.Result(false, true, "name-reserved");
               }

               if (a != null) {
                  return a.premium() ? new Core01.Result(false, true, "name-taken-premium") : new Core01.Result(false, false, "already-registered-login");
               }

               int limit = this.settings.number("max-accounts-per-ip");
               if (limit > 0 && this.accounts.registeredFrom(ip) >= (long)limit) {
                  return new Core01.Result(false, false, "too-many-accounts");
               }

               if (!this.accounts.create(Core04.cracked(name, hash, ip))) {
                  return new Core01.Result(false, false, "already-registered-login");
               }
            }

            this.startSession(name, ip);
            return new Core01.Result(true, false, "registered");
         }
      }
   }

   public Core01.Result login(String name, String ip, String[] args) {
      Core04 account = this.accounts.refresh(name);
      if (account == null) {
         return new Core01.Result(false, false, "register");
      } else if (account.premium()) {
         return new Core01.Result(false, true, "name-taken-premium");
      } else if (args.length != 1) {
         return new Core01.Result(false, false, "login");
      } else {
         Core01.Result refused = this.checkPassword(account, ip, args[0]);
         if (refused != null) {
            return refused;
         } else {
            if (Core19.isLegacy(account.hash()) || account.anyCase()) {
               String hash = Core19.isLegacy(account.hash()) ? Core19.hash(args[0]) : account.hash();
               this.accounts.save(account.withHash(hash).withName(name));
            }

            this.startSession(name, ip);
            return new Core01.Result(true, false, "logged-in");
         }
      }
   }

   public Core01.Result changePassword(String name, String ip, String[] args) {
      Core04 account = this.accounts.refresh(name);
      if (account != null && !account.premium() && args.length == 2) {
         Core01.Result refused = this.checkPassword(account, ip, args[0]);
         if (refused != null) {
            return refused;
         } else {
            String problem = this.passwordProblem(name, args[1]);
            if (problem != null) {
               return new Core01.Result(false, false, problem);
            } else {
               this.accounts.save(account.withHash(Core19.hash(args[1])));
               this.endSessions(name);
               this.startSession(name, ip);
               return new Core01.Result(true, false, "password-changed");
            }
         }
      } else {
         return new Core01.Result(false, false, "usage-changepassword");
      }
   }

   public String resetPassword(String name, String password) {
      Core04 account = this.accounts.refresh(name);
      if (account != null && !account.premium()) {
         String problem = this.passwordProblem(name, password);
         if (problem != null) {
            return problem;
         } else {
            this.accounts.save(account.withHash(Core19.hash(password)));
            this.endSessions(name);
            this.failures.remove("name:" + name.toLowerCase(Locale.ROOT));
            return "password-reset";
         }
      } else {
         return "not-found";
      }
   }

   private static String sessionKey(String name, String ip) {
      return name.toLowerCase(Locale.ROOT) + "|" + ip;
   }

   private long sessionEnd() {
      return System.currentTimeMillis() + (long)this.settings.number("session-minutes") * 60000L;
   }

   public void startSession(String name, String ip) {
      if (this.settings.number("session-minutes") > 0) {
         this.sessions.put(sessionKey(name, ip), this.sessionEnd());
      }
   }

   public void touchSession(String name, String ip) {
      this.sessions.computeIfPresent(sessionKey(name, ip), (k, v) -> this.sessionEnd());
   }

   public boolean hasSession(String name, String ip) {
      Core04 account = this.accounts.get(name);
      return account != null
         && !account.premium()
         && account.name().equals(name)
         && !this.isBlocked(ip)
         && this.sessions.getOrDefault(sessionKey(name, ip), 0L) > System.currentTimeMillis();
   }

   public void endSessions(String name) {
      String prefix = name.toLowerCase(Locale.ROOT) + "|";
      this.sessions.keySet().removeIf(k -> k.startsWith(prefix));
   }

   public Core01.Result requestPremium(String name, String ip, String[] args) {
      Core04 account = this.accounts.refresh(name);
      if (account != null && !account.premium() && args.length == 1) {
         Core01.Result refused = this.checkPassword(account, ip, args[0]);
         if (refused != null) {
            return refused;
         } else {
            Boolean exists = this.mojangHasName(name);
            if (exists == null) {
               return new Core01.Result(false, false, "mojang-down");
            } else if (!exists) {
               return new Core01.Result(false, false, "premium-not-found");
            } else {
               this.premiumRequests.put(name.toLowerCase(Locale.ROOT) + "|" + ip, System.currentTimeMillis() + 120000L);
               return new Core01.Result(false, true, "premium-rejoin");
            }
         }
      } else {
         return new Core01.Result(false, false, "usage-premium");
      }
   }

   private Core01.Result checkPassword(Core04 account, String ip, String password) {
      String byName = "name:" + account.name().toLowerCase(Locale.ROOT);
      if (!this.isBlocked(ip) && !this.isBlocked(byName)) {
         if (password.length() <= 64 && Core19.verify(password, account.hash())) {
            this.failures.remove(byName);
            return null;
         } else {
            int max = this.settings.number("max-attempts");
            boolean ipBlocked = this.fail(ip, max);
            boolean nameBlocked = this.fail(byName, max * 4);
            return !ipBlocked && !nameBlocked ? new Core01.Result(false, false, "wrong-password") : new Core01.Result(false, true, "too-many-attempts");
         }
      } else {
         return new Core01.Result(false, true, "too-many-attempts");
      }
   }

   private boolean fail(String key, int max) {
      this.prune(System.currentTimeMillis());
      Core01.Failures f = this.failures.computeIfAbsent(key, k -> new Core01.Failures());
      synchronized (f) {
         long now = System.currentTimeMillis();
         long block = (long)this.settings.number("block-minutes") * 60000L;
         if (now - f.last > block) {
            f.count = 0;
         }

         f.last = now;
         if (++f.count < max) {
            return false;
         } else {
            f.count = 0;
            f.blockedUntil = now + block;
            return true;
         }
      }
   }

   public Core01.Result unregister(String name, String ip, String[] args) {
      Core04 account = this.accounts.refresh(name);
      if (account != null && !account.premium() && args.length == 1) {
         Core01.Result refused = this.checkPassword(account, ip, args[0]);
         if (refused != null) {
            return refused;
         } else {
            this.accounts.delete(name);
            this.endSessions(name);
            return new Core01.Result(false, true, "unregistered-self");
         }
      } else {
         return new Core01.Result(false, false, "usage-unregister");
      }
   }

   public Core01.Result toCracked(String name, String ip, String[] args) {
      Core04 account = this.accounts.refresh(name);
      if (account == null || !account.premium() || args.length != 2) {
         return new Core01.Result(false, false, "usage-cracked");
      } else if (!args[0].equals(args[1])) {
         return new Core01.Result(false, false, "password-mismatch");
      } else {
         String problem = this.passwordProblem(name, args[0]);
         if (problem != null) {
            return new Core01.Result(false, false, problem);
         } else {
            String uuid = account.uuid().isEmpty() ? this.defaultUuid(account.name(), account.mojang()) : account.uuid();
            if (this.fixedUuid && !uuid.equals(offlineUuid(name).toString())) {
               return new Core01.Result(false, false, "cracked-data");
            } else {
               this.accounts.save(new Core04(false, name, Core19.hash(args[0]), ip, "", uuid, false));
               this.endSessions(name);
               return new Core01.Result(false, true, "cracked-done");
            }
         }
      }
   }

   public static String command(String label) {
      return switch (label) {
         case "register", "reg" -> "register";
         case "login", "l" -> "login";
         case "changepassword", "changepass" -> "changepassword";
         case "logout", "signout" -> "logout";
         case "premium", "premiumlogin" -> "premium";
         case "unregister", "cracked" -> label;
         default -> null;
      };
   }

   public String refusal(String command, boolean loggedIn, boolean premium, boolean bedrock) {
      boolean entering = command.equals("register") || command.equals("login");
      if (command.equals("cracked")) {
         return !loggedIn ? "not-ready" : (premium ? null : "cracked-not-premium");
      } else if (loggedIn && premium) {
         return "premium-already";
      } else if (entering && loggedIn) {
         return command.equals("register") ? "already-registered" : "already-logged-in";
      } else if (!entering && !loggedIn) {
         return "not-ready";
      } else {
         return loggedIn && bedrock && !command.equals("logout") ? "bedrock-already" : null;
      }
   }

   public Core01.Result run(String command, String name, String ip, String[] args) {
      try {
         return switch (command) {
            case "register" -> this.register(name, ip, args);
            case "login" -> this.login(name, ip, args);
            case "changepassword" -> this.changePassword(name, ip, args);
            case "premium" -> this.requestPremium(name, ip, args);
            case "unregister" -> this.unregister(name, ip, args);
            case "cracked" -> this.toCracked(name, ip, args);
            case "logout" -> {
               this.endSessions(name);
               yield new Core01.Result(false, true, "logged-out");
            }
            default -> throw new IllegalArgumentException(command);
         };
      } catch (RuntimeException var7) {
         System.err.println("[SuperLogin] " + command + " failed: " + var7);
         return new Core01.Result(false, false, "storage-error");
      }
   }

   public static List<String> suggest(String[] args, boolean console, Collection<String> online) {
      List<String> options = new ArrayList<>();
      if (args.length <= 1) {
         options.addAll(List.of("setspawn", "info", "unregister", "reload"));
         if (console) {
            options.addAll(List.of("setpassword", "import", "backup"));
         }
      } else if (args.length == 2) {
         String action = args[0].toLowerCase(Locale.ROOT);
         if (!action.equals("info") && !action.equals("unregister") && (!console || !action.equals("setpassword"))) {
            if (console && action.equals("import")) {
               options.addAll(List.of("authme", "nlogin", "file"));
            }
         } else {
            options.addAll(online);
         }
      }

      String typed = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
      options.removeIf(o -> !o.toLowerCase(Locale.ROOT).startsWith(typed));
      return options;
   }

   public Core01.Reply admin(String[] args, boolean console, Predicate<String> online) {
      String action = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);

      try {
         if (args.length == 1 && action.equals("reload")) {
            try {
               this.settings.reload();
               return Core01.Reply.of("reloaded");
            } catch (IllegalArgumentException | IOException var9) {
               return Core01.Reply.of("reload-failed", "name", String.valueOf(var9.getMessage()));
            }
         } else if (args.length != 1 || !action.equals("backup")) {
            if (args.length == 2 && action.equals("info")) {
               return this.info(args[1], online);
            } else if (args.length == 2 && action.equals("unregister")) {
               String name = args[1];
               boolean done = this.accounts.delete(name);
               if (!done) {
                  for (Entry<String, Core04> e : this.accounts.find(Core02.Field.UUID, offlineUuid(name).toString()).entrySet()) {
                     if (e.getKey().startsWith("#")) {
                        done |= this.accounts.delete(e.getKey());
                     }
                  }
               }

               this.endSessions(name);
               return done ? Core01.Reply.of("unregistered", "name", name).kicking(name, "account-reset-kick") : Core01.Reply.of("not-found");
            } else if (args.length != 3 || !action.equals("setpassword")) {
               if (args.length != 3 || !action.equals("import")) {
                  return Core01.Reply.of("admin-help");
               } else if (!console) {
                  return Core01.Reply.of("console-only");
               } else {
                  String source = args[1].toLowerCase(Locale.ROOT);
                  if (!Set.of("authme", "nlogin", "file").contains(source)) {
                     return Core01.Reply.of("admin-help");
                  } else {
                     Core05.Count count = new Core05(this.accounts, this.settings).run(source, args[2], this.dir);
                     return Core01.Reply.of(
                        "import-done", "added", count.added() + "", "skipped", count.skipped() + "", "unsupported", count.unsupported() + ""
                     );
                  }
               }
            } else if (!console) {
               return Core01.Reply.of("console-only");
            } else {
               String result = this.resetPassword(args[1], args[2]);
               Core01.Reply reply = Core01.Reply.of(result, "name", args[1]);
               return result.equals("password-reset") ? reply.kicking(args[1], "password-reset-kick") : reply;
            }
         } else {
            return !console ? Core01.Reply.of("console-only") : Core01.Reply.of("backup-done", "name", this.accounts.backup().getFileName().toString());
         }
      } catch (SQLException | RuntimeException | IOException var10) {
         System.err.println("[SuperLogin] /sl " + action + " failed: " + var10);
         return Core01.Reply.of("admin-failed", "name", String.valueOf(var10.getMessage()));
      }
   }

   private Core01.Reply info(String name, Predicate<String> online) {
      Core04 a = this.accounts.refresh(name);
      if (a == null) {
         Core04 owner = this.claimant(name);
         return owner == null ? Core01.Reply.of("not-found") : Core01.Reply.of("name-held", "name", name, "owner", owner.name());
      } else {
         String uuid = a.uuid().isEmpty() ? offlineUuid(a.name()).toString() : a.uuid();
         String password = a.premium() ? "-" : (Core19.isLegacy(a.hash()) ? "imported" : "PBKDF2");
         return Core01.Reply.of(
            "info",
            "name",
            a.name(),
            "type",
            a.premium() ? "PREMIUM" : "CRACKED",
            "uuid",
            uuid,
            "mojang",
            a.mojang().isEmpty() ? "-" : a.mojang(),
            "ip",
            a.ip().isEmpty() ? "-" : a.ip(),
            "password",
            password,
            "online",
            online.test(a.name()) ? "yes" : "no"
         );
      }
   }

   private String passwordProblem(String name, String password) {
      if (password.length() >= this.settings.number("min-password-length") && password.length() <= 64) {
         String lower = password.toLowerCase(Locale.ROOT);
         return !COMMON.contains(lower) && !lower.equals(name.toLowerCase(Locale.ROOT)) && lower.chars().distinct().count() >= 2L ? null : "password-weak";
      } else {
         return "password-length";
      }
   }

   private static final class Failures {
      int count;
      long last;
      long blockedUntil;
   }

   public static enum Mode {
      PREMIUM,
      CRACKED,
      WRONG_CASE,
      UNAVAILABLE,
      NAME_TAKEN,
      NAME_RESERVED,
      ERROR;
   }

   public static record Reply(String key, Map<String, String> values, String kick, String kickKey) {
      static Core01.Reply of(String key, String... pairs) {
         Map<String, String> values = new HashMap<>();

         for (int i = 0; i < pairs.length; i += 2) {
            values.put(pairs[i], pairs[i + 1]);
         }

         return new Core01.Reply(key, values, null, null);
      }

      Core01.Reply kicking(String player, String reason) {
         return new Core01.Reply(this.key, this.values, player, reason);
      }
   }

   public static record Result(boolean success, boolean kick, String message) {
   }
}
