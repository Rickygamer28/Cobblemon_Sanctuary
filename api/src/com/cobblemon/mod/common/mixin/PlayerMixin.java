package com.cobblemon.mod.common.mixin;

import com.cobblemon.mod.common.Cobblemon;
import com.cobblemon.mod.common.CobblemonItems;
import com.cobblemon.mod.common.OrientationControllable;
import com.cobblemon.mod.common.api.events.CobblemonEvents;
import com.cobblemon.mod.common.api.events.item.LeftoversCreatedEvent;
import com.cobblemon.mod.common.api.orientation.OrientationController;
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.api.riding.RidingStyle;
import com.cobblemon.mod.common.api.riding.behaviour.ActiveRidingContext;
import com.cobblemon.mod.common.api.riding.behaviour.RidingController;
import com.cobblemon.mod.common.api.riding.behaviour.types.air.HoverBehaviour;
import com.cobblemon.mod.common.api.storage.party.PlayerPartyStore;
import com.cobblemon.mod.common.api.tags.CobblemonItemTags;
import com.cobblemon.mod.common.battles.BattleRegistry;
import com.cobblemon.mod.common.duck.PlayerDuck;
import com.cobblemon.mod.common.duck.RidePassenger;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.cobblemon.mod.common.pokedex.scanner.PokedexEntityData;
import com.cobblemon.mod.common.pokedex.scanner.ScannableEntity;
import com.cobblemon.mod.common.pokemon.FormData;
import com.cobblemon.mod.common.pokemon.Gender;
import com.cobblemon.mod.common.pokemon.Pokemon;
import com.cobblemon.mod.common.pokemon.Species;
import com.cobblemon.mod.common.util.CompoundTagExtensionsKt;
import com.cobblemon.mod.common.util.CompoundTagUtilities;
import com.cobblemon.mod.common.world.gamerules.CobblemonGameRules;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.At.Shift;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({Player.class})
public abstract class PlayerMixin extends LivingEntity implements ScannableEntity, OrientationControllable, PlayerDuck, RidePassenger {
   @Unique
   private Vector3f cobblemon$driverInput;
   @Unique
   private Vector3f cobblemon$lastSentDriverInput;
   @Shadow
   @Final
   private static Map<Pose, EntityDimensions> POSES;
   @Shadow
   @Final
   public static EntityDimensions STANDING_DIMENSIONS;
   @Shadow
   protected int jumpTriggerTime;
   @Unique
   private final OrientationController cobblemon$orientationController = new OrientationController(this);
   @Unique
   private float cobblemon$rideXRot = 0.0F;
   @Unique
   private float cobblemon$rideYRot = 0.0F;
   @Unique
   private Vec3 cobblemon$rideEyePos = Vec3.ZERO;

   @Shadow
   public abstract CompoundTag getShoulderEntityLeft();

   @Shadow
   public abstract CompoundTag getShoulderEntityRight();

   @Shadow
   public abstract void respawnEntityOnShoulder(CompoundTag var1);

   @Shadow
   public abstract void setShoulderEntityRight(CompoundTag var1);

   @Shadow
   public abstract void setShoulderEntityLeft(CompoundTag var1);

   @Shadow
   public abstract boolean isSpectator();

   @Shadow
   public abstract boolean addItem(ItemStack var1);

   @Shadow
   public abstract void displayClientMessage(Component var1, boolean var2);

   protected PlayerMixin(EntityType<? extends LivingEntity> p_20966_, Level p_20967_) {
      super(p_20966_, p_20967_);
   }

   @Inject(
      method = {"respawnEntityOnShoulder(Lnet/minecraft/nbt/CompoundTag;)V"},
      at = {@At(
         value = "INVOKE",
         target = "Lnet/minecraft/world/entity/EntityType;create(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/world/level/Level;)Ljava/util/Optional;"
      )},
      cancellable = true
   )
   private void cobblemon$removePokemon(CompoundTag nbt, CallbackInfo ci) {
      if (CompoundTagExtensionsKt.isPokemonEntity(nbt)) {
         UUID uuid = CompoundTagUtilities.getPokemonID(nbt);
         if (CompoundTagUtilities.isShoulderPokemon(this.getShoulderEntityRight())) {
            UUID uuidRight = CompoundTagUtilities.getPokemonID(this.getShoulderEntityRight());
            if (uuid.equals(uuidRight)) {
               this.recallPokemon(uuidRight);
               this.setShoulderEntityRight(new CompoundTag());
            }
         }

         if (CompoundTagUtilities.isShoulderPokemon(this.getShoulderEntityLeft())) {
            UUID uuidLeft = CompoundTagUtilities.getPokemonID(this.getShoulderEntityLeft());
            if (uuid.equals(uuidLeft)) {
               this.recallPokemon(uuidLeft);
               this.setShoulderEntityLeft(new CompoundTag());
            }
         }

         ci.cancel();
      }
   }

   public EntityDimensions getDefaultDimensions(Pose pose) {
      return this.getVehicle() instanceof PokemonEntity ? STANDING_DIMENSIONS : POSES.getOrDefault(pose, STANDING_DIMENSIONS);
   }

   @Inject(
      method = {"removeEntitiesOnShoulder()V"},
      at = {@At(
         value = "JUMP",
         opcode = 156,
         ordinal = 0,
         shift = Shift.AFTER
      )},
      cancellable = true
   )
   private void cobblemon$preventPokemonDropping(CallbackInfo ci) {
      if (!this.isSpectator() && !this.isDeadOrDying()) {
         if (!CompoundTagUtilities.isShoulderPokemon(this.getShoulderEntityLeft())) {
            this.respawnEntityOnShoulder(this.getShoulderEntityLeft());
            this.setShoulderEntityLeft(new CompoundTag());
         }

         if (!CompoundTagUtilities.isShoulderPokemon(this.getShoulderEntityRight())) {
            this.respawnEntityOnShoulder(this.getShoulderEntityRight());
            this.setShoulderEntityRight(new CompoundTag());
         }

         ci.cancel();
      }
   }

   private void recallPokemon(UUID uuid) {
      for (Pokemon pokemon : Cobblemon.INSTANCE.getStorage().getParty(this.getUUID(), this.registryAccess())) {
         if (pokemon.getUuid().equals(uuid)) {
            pokemon.recall();
         }
      }
   }

   @Redirect(
      method = {"getDestroySpeed(Lnet/minecraft/world/level/block/state/BlockState;)F"},
      at = @At(
         value = "INVOKE",
         target = "Lnet/minecraft/world/entity/player/Player;onGround()Z"
      )
   )
   private boolean cobblemon$considerHoverOnGround(Player player) {
      if (player.getVehicle() instanceof PokemonEntity vehicle) {
         RidingController ridingController = vehicle.getRidingController();
         if (ridingController == null) {
            player.onGround();
         }

         ActiveRidingContext activeContext = ridingController.getContext();
         if (activeContext == null) {
            player.onGround();
         }

         if (activeContext.getStyle() == RidingStyle.AIR && activeContext.getBehaviour().equals(HoverBehaviour.Companion.getKEY())) {
            return true;
         }
      }

      return player.onGround();
   }

   @Inject(
      method = {"eat(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/food/FoodProperties;)Lnet/minecraft/world/item/ItemStack;"},
      at = {@At(
         value = "INVOKE",
         target = "Lnet/minecraft/world/entity/player/Player;getFoodData()Lnet/minecraft/world/food/FoodData;",
         shift = Shift.AFTER
      )}
   )
   public void onEatFood(Level world, ItemStack stack, FoodProperties foodComponent, CallbackInfoReturnable<ItemStack> cir) {
      if (!this.level().isClientSide
         && stack.is(CobblemonItemTags.LEAVES_LEFTOVERS)
         && this.level().random.nextDouble() < Cobblemon.config.getAppleLeftoversChance()) {
         ItemStack leftovers = new ItemStack(CobblemonItems.LEFTOVERS);
         ServerPlayer player = Objects.requireNonNull(this.getServer()).getPlayerList().getPlayer(this.uuid);

         assert player != null;

         CobblemonEvents.LEFTOVERS_CREATED.postThen(new LeftoversCreatedEvent(player, leftovers), leftoversCreatedEvent -> null, leftoversCreatedEvent -> {
            if (!player.addItem(leftoversCreatedEvent.getLeftovers())) {
               Vec3 itemPos = player.getLookAngle().scale(0.5).add(this.position());
               this.level().addFreshEntity(new ItemEntity(this.level(), itemPos.x(), itemPos.y(), itemPos.z(), leftoversCreatedEvent.getLeftovers()));
            }

            return null;
         });
      }
   }

   @Inject(
      method = {"isInvulnerableTo(Lnet/minecraft/world/damagesource/DamageSource;)Z"},
      at = {@At("HEAD")},
      cancellable = true
   )
   public void isInvulnerableTo(DamageSource source, CallbackInfoReturnable<Boolean> ci) {
      if (!this.level().isClientSide && this instanceof ServerPlayer player) {
         boolean invulnerableInBattle = this.level().getGameRules().getBoolean(CobblemonGameRules.BATTLE_INVULNERABILITY);
         Cobblemon.INSTANCE.getBattleRegistry();
         boolean inBattle = BattleRegistry.getBattleByParticipatingPlayer(player) != null;
         if (invulnerableInBattle && inBattle) {
            ci.setReturnValue(true);
         }
      }
   }

   @Nullable
   public PokedexEntityData resolvePokemonScan() {
      if (CompoundTagUtilities.isShoulderPokemon(this.getShoulderEntityRight())) {
         return this.getDataFromShoulderPokemon(this.getShoulderEntityRight());
      } else {
         return CompoundTagUtilities.isShoulderPokemon(this.getShoulderEntityLeft()) ? this.getDataFromShoulderPokemon(this.getShoulderEntityLeft()) : null;
      }
   }

   @Unique
   @Nullable
   private PokedexEntityData getDataFromShoulderPokemon(CompoundTag shoulderTag) {
      Pokemon pokemon;
      if (this.level().isClientSide) {
         CompoundTag pokemonTag = shoulderTag.getCompound("Pokemon");
         if (pokemonTag.isEmpty()) {
            return null;
         }

         Species species = PokemonSpecies.getByIdentifier(ResourceLocation.parse(pokemonTag.getString("Species")));
         if (species == null) {
            return null;
         }

         String formId = pokemonTag.getString("FormId");
         FormData form = species.getStandardForm();
         List<FormData> formList = species.getForms().stream().filter(it -> it.formOnlyShowdownId().equals(formId)).toList();
         if (!formList.isEmpty()) {
            form = formList.getFirst();
         }

         if (form == null) {
            return null;
         }

         String genderString = pokemonTag.getString("Gender");
         if (genderString.isEmpty()) {
            return null;
         }

         Gender gender = Gender.valueOf(genderString);
         boolean shiny = pokemonTag.getBoolean("Shiny");
         int level = pokemonTag.getInt("Level");
         Set<String> aspects = shoulderTag.getList("shoulder_aspects", 8).stream().<String>map(Tag::getAsString).collect(Collectors.toSet());
         pokemon = new Pokemon();
         pokemon.setSpecies(species);
         pokemon.setForm(form);
         pokemon.setGender(gender);
         pokemon.setShiny(shiny);
         pokemon.setLevel(level);
         pokemon.setForcedAspects(aspects);
      } else {
         PlayerPartyStore party = Cobblemon.INSTANCE.getStorage().getParty(this.getUUID(), this.registryAccess());
         pokemon = party.get(shoulderTag.getUUID("shoulder_uuid"));
      }

      return pokemon == null ? null : new PokedexEntityData(pokemon, null);
   }

   public LivingEntity resolveEntityScan() {
      return this;
   }

   public void absMoveTo(double x, double y, double z, float yaw, float pitch) {
      if (this.cobblemon$orientationController.getActive()) {
         this.absMoveTo(x, y, z);
         this.setYRot(yaw % 360.0F);
         this.setXRot(pitch % 360.0F);
         this.yRotO = this.getYRot();
         this.xRotO = this.getXRot();
      } else {
         this.absMoveTo(x, y, z);
         this.absRotateTo(yaw, pitch);
      }
   }

   @WrapOperation(
      method = {"rideTick()V"},
      at = {@At(
         value = "INVOKE",
         target = "Lnet/minecraft/world/entity/player/Player;wantsToStopRiding()Z"
      )}
   )
   public boolean delegateDismountToController(Player instance, Operation<Boolean> original) {
      return this.getVehicle() instanceof PokemonEntity pokemonEntity
         ? pokemonEntity.ifRidingAvailableSupply(
            false, (behaviour, settings, state) -> behaviour.dismountOnShift(settings, state, pokemonEntity) && (Boolean)original.call(new Object[]{instance})
         )
         : (Boolean)original.call(new Object[]{instance});
   }

   public OrientationController getOrientationController() {
      return this.cobblemon$orientationController;
   }

   public void setDriverInput(Vector3f driverInput) {
      this.cobblemon$driverInput = driverInput;
   }

   public Vector3f getDriverInput() {
      return this.cobblemon$driverInput;
   }

   public void setLastSentDriverInput(Vector3f lastSentDriverInput) {
      this.cobblemon$lastSentDriverInput = lastSentDriverInput;
   }

   public Vector3f getLastSentDriverInput() {
      return this.cobblemon$lastSentDriverInput;
   }

   public float cobblemon$getRideXRot() {
      return this.cobblemon$rideXRot;
   }

   public void cobblemon$setRideXRot(float rideXRot) {
      this.cobblemon$rideXRot = Mth.wrapDegrees(rideXRot);
   }

   public float cobblemon$getRideYRot() {
      return this.cobblemon$rideYRot;
   }

   public void cobblemon$setRideYRot(float rideYRot) {
      this.cobblemon$rideYRot = Mth.wrapDegrees(rideYRot);
   }

   public Vec3 cobblemon$getRideEyePos() {
      return this.cobblemon$rideEyePos;
   }

   public void cobblemon$setRideEyePos(Vec3 rideEyePos) {
      this.cobblemon$rideEyePos = rideEyePos;
   }

   @WrapOperation(
      method = {"attack(Lnet/minecraft/world/entity/Entity;)V"},
      at = {@At(
         value = "INVOKE",
         target = "Lnet/minecraft/world/item/enchantment/EnchantmentHelper;doPostAttackEffects(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/damagesource/DamageSource;)V"
      )}
   )
   private void cobblemon$skipPostAttackEffectsOnImmunePokemon(ServerLevel level, Entity target, DamageSource source, Operation<Void> original) {
      if (target instanceof PokemonEntity pokemonEntity && pokemonEntity.isInvulnerableTo(source)) {
         return;
      }

      original.call(new Object[]{level, target, source});
   }

   @WrapOperation(
      method = {"attack(Lnet/minecraft/world/entity/Entity;)V"},
      at = {@At(
         value = "INVOKE",
         target = "Lnet/minecraft/world/entity/LivingEntity;knockback(DDD)V"
      )}
   )
   private void cobblemon$skipKnockbackOnImmunePokemon(
      LivingEntity target, double strength, double x, double z, Operation<Void> original, @Local DamageSource source
   ) {
      if (target instanceof PokemonEntity pokemonEntity && pokemonEntity.isInvulnerableTo(source)) {
         return;
      }

      original.call(new Object[]{target, strength, x, z});
   }
}
