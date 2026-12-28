package dev.dynastudio.superlogin;

import java.util.UUID;
import java.util.function.Predicate;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerEditBookEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTakeLecternBookEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;

final class Entry06 implements Listener {
   private final Predicate<UUID> authed;

   Entry06(Predicate<UUID> authed) {
      this.authed = authed;
   }

   private void block(Entity entity, Cancellable event) {
      if (entity instanceof Player && !this.authed.test(entity.getUniqueId())) {
         event.setCancelled(true);
      }
   }

   @EventHandler
   public void onMove(PlayerMoveEvent e) {
      this.block(e.getPlayer(), e);
   }

   @EventHandler
   public void onBreak(BlockBreakEvent e) {
      this.block(e.getPlayer(), e);
   }

   @EventHandler
   public void onPlace(BlockPlaceEvent e) {
      this.block(e.getPlayer(), e);
   }

   @EventHandler
   public void onSign(SignChangeEvent e) {
      this.block(e.getPlayer(), e);
   }

   @EventHandler
   public void onInteract(PlayerInteractEvent e) {
      this.block(e.getPlayer(), e);
   }

   @EventHandler
   public void onInteractEntity(PlayerInteractEntityEvent e) {
      this.block(e.getPlayer(), e);
   }

   @EventHandler
   public void onInteractAt(PlayerInteractAtEntityEvent e) {
      this.block(e.getPlayer(), e);
   }

   @EventHandler
   public void onArmorStand(PlayerArmorStandManipulateEvent e) {
      this.block(e.getPlayer(), e);
   }

   @EventHandler
   public void onDrop(PlayerDropItemEvent e) {
      this.block(e.getPlayer(), e);
   }

   @EventHandler
   public void onSwap(PlayerSwapHandItemsEvent e) {
      this.block(e.getPlayer(), e);
   }

   @EventHandler
   public void onConsume(PlayerItemConsumeEvent e) {
      this.block(e.getPlayer(), e);
   }

   @EventHandler
   public void onBook(PlayerEditBookEvent e) {
      this.block(e.getPlayer(), e);
   }

   @EventHandler
   public void onLectern(PlayerTakeLecternBookEvent e) {
      this.block(e.getPlayer(), e);
   }

   @EventHandler
   public void onFish(PlayerFishEvent e) {
      this.block(e.getPlayer(), e);
   }

   @EventHandler
   public void onLeash(PlayerLeashEntityEvent e) {
      this.block(e.getPlayer(), e);
   }

   @EventHandler
   public void onPickup(EntityPickupItemEvent e) {
      this.block(e.getEntity(), e);
   }

   @EventHandler
   public void onDamage(EntityDamageEvent e) {
      this.block(e.getEntity(), e);
   }

   @EventHandler
   public void onAttack(EntityDamageByEntityEvent e) {
      this.block(e.getDamager(), e);
   }

   @EventHandler
   public void onHanging(HangingBreakByEntityEvent e) {
      this.block(e.getRemover(), e);
   }

   @EventHandler
   public void onVehicleEnter(VehicleEnterEvent e) {
      this.block(e.getEntered(), e);
   }

   @EventHandler
   public void onVehicleDamage(VehicleDamageEvent e) {
      this.block(e.getAttacker(), e);
   }

   @EventHandler
   public void onVehicleDestroy(VehicleDestroyEvent e) {
      this.block(e.getAttacker(), e);
   }

   @EventHandler
   public void onTarget(EntityTargetLivingEntityEvent e) {
      this.block(e.getTarget(), e);
   }

   @EventHandler
   public void onClick(InventoryClickEvent e) {
      this.block(e.getWhoClicked(), e);
   }

   @EventHandler
   public void onDrag(InventoryDragEvent e) {
      this.block(e.getWhoClicked(), e);
   }

   @EventHandler
   public void onOpen(InventoryOpenEvent e) {
      this.block(e.getPlayer(), e);
   }
}
