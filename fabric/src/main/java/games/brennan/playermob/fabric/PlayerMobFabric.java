package games.brennan.playermob.fabric;

import games.brennan.playermob.PlayerMob;
import games.brennan.playermob.PlayerMobRegistry;
import games.brennan.playermob.entity.Archetype;
import games.brennan.playermob.entity.PlayerMobEntity;
import games.brennan.playermob.menu.PlayerMobMenu;
import games.brennan.playermob.player.ReincarnateCommand;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
//? if >=26 {
/*import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
*///?} else {
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
//?}
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import games.brennan.playermob.compat.RegistryCompat;
//? if >=26 {
/*import net.fabricmc.fabric.api.menu.v1.ExtendedMenuType;
*///?} else {
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerType;
//?}
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
//? if >=1.21.11 {
/*import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
*///?}
//? if >=1.21.1 {
import net.minecraft.network.codec.ByteBufCodecs;
//?}
//? if <1.21.11 {
import net.minecraft.resources.ResourceLocation;
//?}
import net.minecraft.server.packs.PackType;
import net.minecraft.world.entity.EntityType;
//? if >=26 {
/*import net.minecraft.world.item.CreativeModeTab;
*///?}
import net.minecraft.world.item.CreativeModeTabs;

/**
 * Fabric loader entrypoint. Registers the entity type, the random spawn egg
 * plus the five player-facing personality archetype eggs, default attributes,
 * and creative-tab placement using Fabric-native APIs, then defers to
 * {@link PlayerMob#init} for shared post-registration logic.
 *
 * <p>Egg colours, the {@code entity_data} payload, and the {@code SpawnEggItem}
 * construction all live in {@link PlayerMobRegistry} so the three loaders share
 * one source of truth — see {@link PlayerMobRegistry#createArchetypeSpawnEgg}.</p>
 */
public final class PlayerMobFabric implements ModInitializer {

    @Override
    public void onInitialize() {
        // Entity type — common builder, fabric registration.
        //? if >=1.21.11 {
        /*// 1.21.2+: EntityType.Builder.build takes a ResourceKey<EntityType<?>> rather than the
        // legacy String id, so wrap the entity Identifier in the registry's ResourceKey.
        // (Calling the String overload on 1.21.11 is the NoSuchMethodError crash in #269.)
        EntityType<PlayerMobEntity> entityType =
            PlayerMobRegistry.entityTypeBuilder()
                .build(ResourceKey.create(Registries.ENTITY_TYPE, PlayerMobRegistry.PLAYER_MOB_ID));
        *///?} else {
        EntityType<PlayerMobEntity> entityType =
            PlayerMobRegistry.entityTypeBuilder()
                .build(PlayerMobRegistry.PLAYER_MOB_ID.toString());
        //?}
        PlayerMobRegistry.PLAYER_MOB = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            PlayerMobRegistry.PLAYER_MOB_ID,
            entityType);

        // Default attribute supplier — must be registered before the first
        // entity of this type is constructed.
        FabricDefaultAttributeRegistry.register(
            PlayerMobRegistry.PLAYER_MOB,
            PlayerMobEntity.createAttributes());

        // Random (default) spawn egg — rolls every category at spawn.
        PlayerMobRegistry.PLAYER_MOB_SPAWN_EGG = Registry.register(
            BuiltInRegistries.ITEM,
            PlayerMobRegistry.PLAYER_MOB_SPAWN_EGG_ID,
            PlayerMobRegistry.createRandomSpawnEgg(entityType));

        // Player-facing archetype eggs — one per preset.
        for (Archetype archetype : Archetype.values()) {
            Registry.register(
                BuiltInRegistries.ITEM,
                PlayerMobRegistry.archetypeSpawnEggId(archetype),
                PlayerMobRegistry.createArchetypeSpawnEgg(entityType, archetype));
        }

        // Drop every egg into the Spawn Eggs creative tab.
        //? if >=26 {
        /*// 26.x reworked the item-group event into CreativeModeTabEvents.modifyOutputEvent,
        // keyed by a ResourceKey<CreativeModeTab> (CreativeModeTabs.SPAWN_EGGS is now private,
        // so build the vanilla "spawn_eggs" key directly). The output sink accepts ItemStacks
        // (via getDefaultInstance) with a TabVisibility, and BuiltInRegistries.ITEM.get now
        // returns an Optional<Holder> — getValue is the direct-value lookup.
        ResourceKey<CreativeModeTab> spawnEggsTab =
            ResourceKey.create(Registries.CREATIVE_MODE_TAB, Identifier.withDefaultNamespace("spawn_eggs"));
        CreativeModeTabEvents.modifyOutputEvent(spawnEggsTab).register(output -> {
            output.accept(PlayerMobRegistry.PLAYER_MOB_SPAWN_EGG.getDefaultInstance(),
                CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
            for (Archetype archetype : Archetype.values()) {
                output.accept(BuiltInRegistries.ITEM.getValue(
                        PlayerMobRegistry.archetypeSpawnEggId(archetype)).getDefaultInstance(),
                    CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
            }
        });
        *///?} else {
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.SPAWN_EGGS).register(entries -> {
            // Add via getDefaultInstance() so the archetype eggs carry their entity_data /
            // EntityTag (on 1.20.1 a bare item built by new ItemStack would drop it).
            entries.accept(PlayerMobRegistry.PLAYER_MOB_SPAWN_EGG.getDefaultInstance());
            for (Archetype archetype : Archetype.values()) {
                //? if >=1.21.11 {
                /*// 1.21.2+ ITEM.get returns Optional<Holder>; getValue is the direct lookup.
                entries.accept(BuiltInRegistries.ITEM.getValue(
                    PlayerMobRegistry.archetypeSpawnEggId(archetype)).getDefaultInstance());
                *///?} else {
                entries.accept(BuiltInRegistries.ITEM.get(
                    PlayerMobRegistry.archetypeSpawnEggId(archetype)).getDefaultInstance());
                //?}
            }
        });
        //?}

        // Inventory menu — the extended type carries the target mob's entity id
        // to the client via the VarInt StreamCodec.
        PlayerMobRegistry.PLAYER_MOB_MENU = Registry.register(
            BuiltInRegistries.MENU,
            PlayerMobRegistry.PLAYER_MOB_MENU_ID,
            //? if >=26 {
            /*// 26.x renamed the extended-screen-handler API to the menu API. ExtendedMenuType
            // keeps the same (factory, StreamCodec) shape and still extends MenuType, so the
            // VarInt-synced entity-id factory is wired identically.
            new ExtendedMenuType<>(
                (syncId, inv, entityId) -> PlayerMobMenu.fromEntityId(syncId, inv, entityId),
                ByteBufCodecs.VAR_INT));
            *///?} else if >=1.21.1 {
            new ExtendedScreenHandlerType<>(
                (syncId, inv, entityId) -> PlayerMobMenu.fromEntityId(syncId, inv, entityId),
                ByteBufCodecs.VAR_INT));
            //?} else {
            /*// 1.20.1 ExtendedScreenHandlerType has no codec — the factory reads the
            // entity id straight off the opening-data buffer.
            new ExtendedScreenHandlerType<>(
                (syncId, inv, buf) -> PlayerMobMenu.fromEntityId(syncId, inv, buf.readVarInt())));*/
            //?}

        // Opener — Fabric serialises getScreenOpeningData() through the type's
        // StreamCodec, so a plain openMenu(provider) is enough.
        PlayerMobRegistry.MENU_OPENER = (serverPlayer, mob) ->
            serverPlayer.openMenu(new PlayerMobMenuProvider(mob));

        // Datapack-extensible skin pack — loads data/<ns>/playermob_skins/*.json
        // into PlayerMobSkinRegistry. Fabric's ResourceManagerHelper is the loader-
        // native equivalent of vanilla's addReloadListener on the server data type.
        //? if >=1.21.11 {
        /*Identifier skinListenerId =
            RegistryCompat.id(PlayerMob.MOD_ID, "skins");
        *///?} else {
        ResourceLocation skinListenerId =
            RegistryCompat.id(PlayerMob.MOD_ID, "skins");
        //?}
        ResourceManagerHelper.get(PackType.SERVER_DATA)
            .registerReloadListener(
                new games.brennan.playermob.fabric.SkinReloadListenerWrapper(skinListenerId));

        // The /playermob command — reincarnation egg retrieval + live trait readout.
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
            ReincarnateCommand.register(dispatcher, registryAccess));

        PlayerMob.init(FabricLoader.getInstance().getConfigDir());
    }
}
