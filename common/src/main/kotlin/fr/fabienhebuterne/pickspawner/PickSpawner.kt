package fr.fabienhebuterne.pickspawner

import fr.fabienhebuterne.pickspawner.command.CommandsRegistration
import fr.fabienhebuterne.pickspawner.config.*
import fr.fabienhebuterne.pickspawner.module.ItemInitService
import fr.fabienhebuterne.pickspawner.module.breakspawner.*
import fr.fabienhebuterne.pickspawner.module.cancelenchant.EnchantItemEventListener
import fr.fabienhebuterne.pickspawner.module.cancelrepair.PlayerCommandPreprocessListener
import fr.fabienhebuterne.pickspawner.module.cancelrepair.PrepareAnvilEventListener
import fr.fabienhebuterne.pickspawner.module.commodore.CommodoreService
import fr.fabienhebuterne.pickspawner.module.entitydamage.EntityDamageByEntityEventListener
import fr.fabienhebuterne.pickspawner.module.interactspawner.PlayerInteractEventListener
import fr.fabienhebuterne.pickspawner.module.pickaxeMigration.PickaxeMigrationPlayerInteractEventListener
import fr.fabienhebuterne.pickspawner.module.placespawner.BlockPlaceEventListener
import fr.fabienhebuterne.pickspawner.nms.*
import me.lucko.commodore.CommodoreProvider
import net.milkbowl.vault.economy.Economy
import org.bukkit.Bukkit
import org.bukkit.plugin.java.JavaPlugin

class PickSpawner : JavaPlugin() {

    private var economy: Economy? = null
    lateinit var nms: Utils
    lateinit var defaultConfig: DefaultConfig
    lateinit var translationConfig: TranslationConfig
    lateinit var migrationPickaxeConfig: MigrationPickaxeConfig

    private var loaded = false

    /**
     * Max stack size of spawners must be changed here, not in onEnable : an ItemStack keeps the default components its
     * item had when it was created. Spawners read by another plugin enabled before this one (filters, shops...) were
     * never similar to the spawners of players and chests afterwards.
     */
    override fun onLoad() {
        loadNms()
        loadConfigs()
        loaded = true
    }

    override fun onEnable() {
        // onLoad failed (unsupported version, unreadable config) : its error is already logged
        if (!loaded) {
            server.pluginManager.disablePlugin(this)
            return
        }

        setupEconomy()
        val itemInitService = ItemInitService(this)
        loadListeners(itemInitService)
        registerCommands(itemInitService)
    }

    override fun onDisable() {}

    private fun loadNms() {
        val minecraftVersion: String = Bukkit.getServer().bukkitVersion

        // first is spigot and second is paper
        nms = if (minecraftVersion == "26.3-R0.1-SNAPSHOT" || minecraftVersion.startsWith("26.3.build")) {
            Utils_26_3_R1()
        } else if (minecraftVersion == "26.2-R0.1-SNAPSHOT" || minecraftVersion.startsWith("26.2.build")) {
            Utils_26_2_R1()
        } else {
            // checking version in class name has changed since 1.20.6
            when (minecraftVersion) {
                // r0.1 = 1.21.11 on paper, r0.2 = 1.21.11 on spigot
                // todo fhe : add gradle module with interface to add diff between spigot and paper
                "1.21.11-R0.1-SNAPSHOT", "1.21.11-R0.2-SNAPSHOT" -> Utils_1_21_R6()
                else -> {
                    Bukkit.getLogger()
                        .severe("Your server version $minecraftVersion isn't compatible with PickSpawner")
                    throw IllegalStateException("Your server version $minecraftVersion isn't compatible with PickSpawner")
                }
            }
        }
    }

    fun loadConfigs() {
        val defaultConfigService = DefaultConfigService(this)
        defaultConfigService.createAndLoadConfig(true)
        defaultConfig = defaultConfigService.getSerialization()

        if (!defaultConfig.spawnersStackable) {
            nms.setMaxStackSize(1)
        }

        val translationConfigService = TranslationConfigService(this)
        translationConfigService.createAndLoadConfig(true)
        translationConfig = translationConfigService.getSerialization()

        val migrationPickaxeConfigService = MigrationPickaxeConfigService(this)
        migrationPickaxeConfig = migrationPickaxeConfigService.loadAndFindConfigIfExist() ?: MigrationPickaxeConfig()
    }

    private fun loadListeners(itemInitService: ItemInitService) {
        val pluginManager = server.pluginManager
        val spawnerItemStackService = SpawnerItemStackService(this, itemInitService)
        pluginManager.registerEvents(
            BlockBreakEventListener(
                this,
                SilkTouchPickaxeService(this, spawnerItemStackService),
                CustomPickaxeService(this, spawnerItemStackService),
                spawnerItemStackService
            ), this
        )
        pluginManager.registerEvents(PrepareAnvilEventListener(this), this)
        pluginManager.registerEvents(EnchantItemEventListener(this), this)
        pluginManager.registerEvents(PlayerInteractEventListener(this), this)
        pluginManager.registerEvents(EntityDamageByEntityEventListener(this), this)
        pluginManager.registerEvents(PickaxeMigrationPlayerInteractEventListener(this, itemInitService), this)
        pluginManager.registerEvents(PlayerItemDamageListener(this, itemInitService), this)
        pluginManager.registerEvents(PlayerCommandPreprocessListener(this), this)
        pluginManager.registerEvents(BlockPlaceEventListener(this), this)
    }

    private fun registerCommands(itemInitService: ItemInitService) {
        val baseCommand = "pickspawner"
        val commandsRegistration = CommandsRegistration(this, itemInitService, baseCommand)

        // Register base command
        val command = getCommand(baseCommand)
        command?.setExecutor(commandsRegistration)

        // Register commodore
        if (CommodoreProvider.isSupported()) {
            CommodoreService().init(this, commandsRegistration, command)
        }
    }

    private fun setupEconomy(): Boolean {
        val economyProvider = server.servicesManager
            .getRegistration(Economy::class.java)
        if (economyProvider != null) {
            economy = economyProvider.provider
            logger.info("Loaded with economy plugin ${economy?.name}")
        } else {
            logger.warning("Can't found any economy plugin with Vault")
        }
        return economy != null
    }

    fun getEconomy(): Economy {
        return economy ?: throw IllegalStateException("Economy isn't available")
    }

}
