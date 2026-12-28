package dev.dynastudio.superlogin;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

final class Entry09 {
   private static final boolean FOLIA = isFolia();
   private final JavaPlugin plugin;
   private final Set<UUID> restoring = ConcurrentHashMap.newKeySet();
   private final Set<UUID> hidden = ConcurrentHashMap.newKeySet();

   Entry09(JavaPlugin plugin) {
      this.plugin = plugin;
   }

   private static boolean isFolia() {
      try {
         Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
         return true;
      } catch (ClassNotFoundException var1) {
         return false;
      }
   }

   private File spawnFile() {
      return new File(this.plugin.getDataFolder(), "login-spawn.yml");
   }

   private File backup(Player player) {
      return new File(this.plugin.getDataFolder(), "waiting/" + player.getUniqueId() + ".yml");
   }

   void setSpawn(Location location) throws IOException {
      YamlConfiguration yaml = new YamlConfiguration();
      write(yaml, "spawn", location);
      yaml.save(this.spawnFile());
   }

   private Location spawn() {
      YamlConfiguration yaml = this.load(this.spawnFile());
      Location spawn = read(yaml, "spawn");
      if (spawn == null && yaml != null && yaml.contains("spawn.world")) {
         this.plugin.getLogger().warning("The login spawn world '" + yaml.getString("spawn.world") + "' is not loaded. Run /sl setspawn again.");
      }

      return spawn;
   }

   private void teleport(Player player, Location to) {
      player.leaveVehicle();
      if (FOLIA) {
         player.getScheduler().run(this.plugin, task -> player.teleportAsync(to), null);
      } else {
         player.teleport(to);
      }
   }

   private static boolean away(Player player, Location spot) {
      Location now = player.getLocation();
      return !now.getWorld().equals(spot.getWorld()) || now.distanceSquared(spot) > 16.0;
   }

   void login(Player player, boolean toSpawn) {
      Location spawn = toSpawn ? this.spawn() : null;
      if (spawn == null) {
         this.restore(player);
      } else {
         if (this.backup(player).exists()) {
            this.restore(player, spawn);
         } else {
            this.teleport(player, spawn);
         }

         Runnable again = () -> {
            if (player.isOnline() && away(player, spawn)) {
               this.teleport(player, spawn);
            }
         };
         if (FOLIA) {
            player.getScheduler().runDelayed(this.plugin, task -> again.run(), null, 10L);
         } else {
            Bukkit.getScheduler().runTaskLater(this.plugin, again, 10L);
         }
      }
   }

   boolean hide(Player player) {
      File file = this.backup(player);
      if (!file.exists()) {
         YamlConfiguration yaml = new YamlConfiguration();
         write(yaml, "back", player.getLocation());
         ItemStack[] items = player.getInventory().getContents();

         for (int i = 0; i < items.length; i++) {
            if (items[i] != null && !items[i].getType().isAir()) {
               yaml.set("items." + i, items[i]);
            }
         }

         try {
            save(yaml, file);
         } catch (IOException var6) {
            this.plugin.getLogger().severe("Cannot back up " + player.getName() + ": " + var6);
            return false;
         }
      }

      player.getInventory().clear();
      this.hidden.add(player.getUniqueId());
      this.watch(player);
      Location spawn = this.spawn();
      if (spawn != null) {
         this.teleport(player, spawn);
      }

      return true;
   }

   private static void save(YamlConfiguration yaml, File file) throws IOException {
      Files.createDirectories(file.getParentFile().toPath());
      File tmp = new File(file.getPath() + ".tmp");
      yaml.save(tmp);
      Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE);
   }

   private void watch(Player player) {
      UUID id = player.getUniqueId();
      Location spawn = this.spawn();
      if (FOLIA) {
         player.getScheduler().runAtFixedRate(this.plugin, task -> {
            if (player.isOnline() && this.hidden.contains(id)) {
               this.hold(player, spawn);
            } else {
               task.cancel();
            }
         }, null, 1L, 1L);
      } else {
         Bukkit.getScheduler().runTaskTimer(this.plugin, task -> {
            if (player.isOnline() && this.hidden.contains(id)) {
               this.hold(player, spawn);
            } else {
               task.cancel();
            }
         }, 1L, 1L);
      }
   }

   private void hold(Player player, Location spawn) {
      this.sweep(player);
      if (spawn != null && !this.restoring.contains(player.getUniqueId()) && away(player, spawn)) {
         this.teleport(player, spawn);
      }
   }

   private void sweep(Player player) {
      ItemStack[] now = player.getInventory().getContents();
      List<Integer> used = new ArrayList<>();

      for (int i = 0; i < now.length; i++) {
         if (now[i] != null && !now[i].getType().isAir()) {
            used.add(i);
         }
      }

      if (!used.isEmpty()) {
         File file = this.backup(player);
         YamlConfiguration yaml = file.exists() ? this.load(file) : null;
         if (yaml != null) {
            List<ItemStack> kept = new ArrayList<>();

            while (yaml.getItemStack("extra." + kept.size() + ".item") != null) {
               kept.add(yaml.getItemStack("extra." + kept.size() + ".item"));
            }

            List<ItemStack> seen = new ArrayList<>();
            boolean changed = false;

            for (int slot : used) {
               ItemStack item = now[slot];
               seen.add(item);
               if (Collections.frequency(seen, item) > Collections.frequency(kept, item)) {
                  yaml.set("extra." + kept.size() + ".slot", slot);
                  yaml.set("extra." + kept.size() + ".item", item.clone());
                  kept.add(item.clone());
                  changed = true;
               }
            }

            if (changed) {
               try {
                  save(yaml, file);
               } catch (IOException var12) {
                  this.plugin.getLogger().severe("Cannot keep the new items of " + player.getName() + ": " + var12);
                  return;
               }
            }

            player.getInventory().clear();
         }
      }
   }

   void restoreOnLeave(Player player) {
      if (!FOLIA) {
         this.restore(player);
      } else {
         this.hidden.remove(player.getUniqueId());
      }
   }

   void restore(Player player) {
      this.restore(player, null);
   }

   private void restore(Player player, Location instead) {
      File file = this.backup(player);
      if (file.exists()) {
         YamlConfiguration yaml = this.load(file);
         if (yaml != null) {
            Location back = instead != null ? instead : read(yaml, "back");
            if (!FOLIA) {
               this.finish(player, file, yaml, back != null && player.teleport(back));
            } else if (back == null) {
               this.finish(player, file, yaml, false);
            } else if (this.restoring.add(player.getUniqueId())) {
               player.teleportAsync(back).whenComplete((moved, error) -> {
                  ScheduledTask scheduled = player.getScheduler().run(this.plugin, task -> {
                     this.restoring.remove(player.getUniqueId());
                     if (file.exists()) {
                        this.finish(player, file, yaml, Boolean.TRUE.equals(moved));
                     }
                  }, () -> this.restoring.remove(player.getUniqueId()));
                  if (scheduled == null) {
                     this.restoring.remove(player.getUniqueId());
                  }
               });
            }
         }
      }
   }

   private void finish(Player player, File file, YamlConfiguration yaml, boolean moved) {
      if (this.hidden.contains(player.getUniqueId())) {
         this.sweep(player);
         YamlConfiguration latest = this.load(file);
         if (latest != null) {
            yaml = latest;
         }

         this.hidden.remove(player.getUniqueId());
      }

      ItemStack[] items = new ItemStack[player.getInventory().getContents().length];

      for (int i = 0; i < items.length; i++) {
         items[i] = yaml.getItemStack("items." + i);
      }

      List<ItemStack> have = new ArrayList<>();

      for (ItemStack item : items) {
         if (item != null) {
            have.add(item);
         }
      }

      List<ItemStack> kept = new ArrayList<>();
      List<ItemStack> noRoom = new ArrayList<>();

      for (int n = 0; yaml.getItemStack("extra." + n + ".item") != null; n++) {
         ItemStack itemx = yaml.getItemStack("extra." + n + ".item");
         kept.add(itemx);
         if (Collections.frequency(have, itemx) < Collections.frequency(kept, itemx)) {
            have.add(itemx);
            int slot = yaml.getInt("extra." + n + ".slot", -1);
            if (slot >= 0 && slot < items.length && items[slot] == null) {
               items[slot] = itemx.clone();
            } else {
               noRoom.add(itemx.clone());
            }
         }
      }

      player.getInventory().setContents(items);

      for (ItemStack itemx : noRoom) {
         for (ItemStack left : player.getInventory().addItem(new ItemStack[]{itemx}).values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), left);
         }
      }

      if (!moved) {
         this.plugin
            .getLogger()
            .warning(
               "Could not send "
                  + player.getName()
                  + " back to "
                  + yaml.get("back.x")
                  + " "
                  + yaml.get("back.y")
                  + " "
                  + yaml.get("back.z")
                  + " in "
                  + yaml.get("back.world")
            );
      }

      player.saveData();
      if (!file.delete()) {
         this.plugin.getLogger().severe("Delete this file by hand: " + file);
      }
   }

   private YamlConfiguration load(File file) {
      YamlConfiguration yaml = new YamlConfiguration();
      if (!file.exists()) {
         return yaml;
      } else {
         try {
            yaml.load(file);
            return yaml;
         } catch (InvalidConfigurationException | IOException var4) {
            this.plugin.getLogger().severe("Cannot read " + file + ": " + var4);
            return null;
         }
      }
   }

   private static void write(YamlConfiguration yaml, String path, Location l) {
      yaml.set(path + ".world", l.getWorld().getName());
      yaml.set(path + ".x", l.getX());
      yaml.set(path + ".y", l.getY());
      yaml.set(path + ".z", l.getZ());
      yaml.set(path + ".yaw", l.getYaw());
      yaml.set(path + ".pitch", l.getPitch());
   }

   private static Location read(YamlConfiguration yaml, String path) {
      if (yaml == null) {
         return null;
      } else {
         String name = yaml.getString(path + ".world");
         World world = name == null ? null : Bukkit.getWorld(name);
         return world == null
            ? null
            : new Location(
               world,
               yaml.getDouble(path + ".x"),
               yaml.getDouble(path + ".y"),
               yaml.getDouble(path + ".z"),
               (float)yaml.getDouble(path + ".yaw"),
               (float)yaml.getDouble(path + ".pitch")
            );
      }
   }
}
