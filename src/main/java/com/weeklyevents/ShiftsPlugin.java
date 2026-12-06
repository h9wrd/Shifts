package com.weeklyevents;

import com.weeklyevents.combat.CombatRestrictionListener;
import com.weeklyevents.command.EventsCommand;
import com.weeklyevents.config.ConfigManager;
import com.weeklyevents.data.DataManager;
import com.weeklyevents.events.EventManager;
import com.weeklyevents.events.handlers.BonusShiftsHandler;
import com.weeklyevents.events.handlers.DoubleDropHandler;
import com.weeklyevents.events.handlers.LifestealHandler;
import com.weeklyevents.events.handlers.VillagerEventHandler;
import com.weeklyevents.grace.GracePeriodManager;
import com.weeklyevents.gui.McMmoGuiManager;
import com.weeklyevents.gui.MenuGuiManager;
import com.weeklyevents.gui.PhoneGuiManager;
import com.weeklyevents.hooks.DiscordWebhookService;
import com.weeklyevents.hooks.McMmoPartyChangeListener;
import com.weeklyevents.hooks.PlaceholderApiHook;
import com.weeklyevents.hooks.PlaceholderResolver;
import com.weeklyevents.hooks.TabApiHook;
import com.weeklyevents.i18n.JoinAnnouncementListener;
import com.weeklyevents.i18n.MessageManager;
import com.weeklyevents.items.DeathTokenManager;
import com.weeklyevents.items.StarterGuideBookManager;
import com.weeklyevents.party.PartyStyleManager;
import com.weeklyevents.phone.PhoneManager;
import com.weeklyevents.protection.NewbieProtectionManager;
import com.weeklyevents.security.DiscordAgeGateListener;
import com.weeklyevents.security.SecurityCameraManager;
import com.weeklyevents.skills.SkillMasteryManager;
import com.weeklyevents.world.EndUnlockManager;
import com.weeklyevents.world.PartyLocatorManager;
import com.weeklyevents.world.WorldRuleEnforcer;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

public final class ShiftsPlugin extends JavaPlugin {
    private ConfigManager configManager;
    private DataManager dataManager;
    private MessageManager messageManager;
    private GracePeriodManager gracePeriodManager;
    private EndUnlockManager endUnlockManager;
    private LifestealHandler lifestealHandler;
    private VillagerEventHandler villagerEventHandler;
    private DoubleDropHandler doubleDropHandler;
    private BonusShiftsHandler bonusShiftsHandler;
    private EventManager eventManager;
    private DeathTokenManager deathTokenManager;
    private StarterGuideBookManager starterGuideBookManager;
    private DiscordWebhookService discordWebhookService;
    private PartyStyleManager partyStyleManager;
    private SecurityCameraManager securityCameraManager;
    private NewbieProtectionManager newbieProtectionManager;
    private MenuGuiManager menuGuiManager;
    private McMmoGuiManager mcMmoGuiManager;
    private PhoneManager phoneManager;
    private PhoneGuiManager phoneGuiManager;
    private WorldRuleEnforcer worldRuleEnforcer;
    private PartyLocatorManager partyLocatorManager;
    private SkillMasteryManager skillMasteryManager;
    private DiscordAgeGateListener discordAgeGateListener;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        this.configManager = new ConfigManager(this);
        this.dataManager = new DataManager(this);
        this.messageManager = new MessageManager(this);
        this.discordWebhookService = new DiscordWebhookService(this);
        this.partyStyleManager = new PartyStyleManager(this);

        this.gracePeriodManager = new GracePeriodManager(this);
        this.endUnlockManager = new EndUnlockManager(this);
        this.lifestealHandler = new LifestealHandler(this);
        this.villagerEventHandler = new VillagerEventHandler(this);
        this.doubleDropHandler = new DoubleDropHandler(this);
        this.bonusShiftsHandler = new BonusShiftsHandler(this);
        this.eventManager = new EventManager(this);
        this.deathTokenManager = new DeathTokenManager(this);
        this.starterGuideBookManager = new StarterGuideBookManager(this);
        this.securityCameraManager = new SecurityCameraManager(this);
        this.newbieProtectionManager = new NewbieProtectionManager(this);
        this.menuGuiManager = new MenuGuiManager(this);
        this.mcMmoGuiManager = new McMmoGuiManager(this);
        this.phoneManager = new PhoneManager(this);
        this.phoneGuiManager = new PhoneGuiManager(this);
        this.worldRuleEnforcer = new WorldRuleEnforcer(this);
        this.partyLocatorManager = new PartyLocatorManager(this);
        this.skillMasteryManager = new SkillMasteryManager(this);
        this.discordAgeGateListener = new DiscordAgeGateListener(this);

        this.worldRuleEnforcer.applyAllLoadedWorlds();
        Bukkit.getScheduler().runTask(this, () -> this.worldRuleEnforcer.applyAllLoadedWorlds());

        this.doubleDropHandler.initialize();
        this.gracePeriodManager.initialize();
        this.endUnlockManager.initialize();
        this.eventManager.initialize();
        this.bonusShiftsHandler.initialize();
        this.deathTokenManager.registerRecipe();
        this.securityCameraManager.initialize();
        this.newbieProtectionManager.initialize();
        this.phoneManager.initialize();
        this.partyLocatorManager.initialize();
        this.skillMasteryManager.initialize();
        this.partyStyleManager.refreshTablistForAll();

        EventsCommand eventsCommand = new EventsCommand(this);
        for (String cmdName : new String[]{"e", "call", "text"}) {
            PluginCommand cmd = getCommand(cmdName);
            if (cmd != null) {
                cmd.setExecutor(eventsCommand);
                cmd.setTabCompleter(eventsCommand);
            }
        }

        PluginManager pm = Bukkit.getPluginManager();
        pm.registerEvents(gracePeriodManager, this);
        pm.registerEvents(endUnlockManager, this);
        pm.registerEvents(lifestealHandler, this);
        pm.registerEvents(villagerEventHandler, this);
        pm.registerEvents(doubleDropHandler, this);
        pm.registerEvents(bonusShiftsHandler, this);
        pm.registerEvents(eventManager.getRouletteAnimation(), this);
        pm.registerEvents(deathTokenManager, this);
        pm.registerEvents(securityCameraManager, this);
        if (pm.isPluginEnabled("mcMMO")) {
            pm.registerEvents(new McMmoPartyChangeListener(this), this);
        }
        pm.registerEvents(newbieProtectionManager, this);
        pm.registerEvents(menuGuiManager, this);
        pm.registerEvents(mcMmoGuiManager, this);
        pm.registerEvents(phoneManager, this);
        pm.registerEvents(phoneGuiManager, this);
        pm.registerEvents(new CombatRestrictionListener(this), this);
        pm.registerEvents(new JoinAnnouncementListener(this), this);
        pm.registerEvents(worldRuleEnforcer, this);
        pm.registerEvents(partyLocatorManager, this);
        pm.registerEvents(skillMasteryManager, this);
        pm.registerEvents(discordAgeGateListener, this);
        pm.registerEvents(eventsCommand, this);

        registerPlaceholderHooks();

        getLogger().info("Shifts v" + getPluginMeta().getVersion() + " enabled.");
    }

    @Override
    public void onDisable() {
        if (gracePeriodManager != null) {
            gracePeriodManager.shutdown();
        }
        if (endUnlockManager != null) {
            endUnlockManager.shutdown();
        }
        if (eventManager != null) {
            eventManager.shutdown();
        }
        if (villagerEventHandler != null) {
            villagerEventHandler.shutdown();
        }
        if (doubleDropHandler != null) {
            doubleDropHandler.shutdown();
        }
        if (bonusShiftsHandler != null) {
            bonusShiftsHandler.shutdown();
        }
        if (securityCameraManager != null) {
            securityCameraManager.shutdown();
        }
        if (newbieProtectionManager != null) {
            newbieProtectionManager.shutdown();
        }
        if (phoneManager != null) {
            phoneManager.shutdown();
        }
        if (partyLocatorManager != null) {
            partyLocatorManager.shutdown();
        }
        if (skillMasteryManager != null) {
            skillMasteryManager.shutdown();
        }
        if (dataManager != null) {
            dataManager.save();
        }
        getLogger().info("Shifts disabled cleanly.");
    }

    private void registerPlaceholderHooks() {
        PlaceholderResolver resolver = new PlaceholderResolver(this);
        PluginManager pm = Bukkit.getPluginManager();

        if (pm.isPluginEnabled("PlaceholderAPI")) {
            new PlaceholderApiHook(this, resolver, "shifts").register();
            getLogger().info("Registered PlaceholderAPI expansion: %shifts_*%");
        }
        if (pm.isPluginEnabled("TAB")) {
            new TabApiHook(this, resolver).register();
        }
    }

    public ConfigManager getConfigManager() {
        return configManager;
    }

    public DataManager getDataManager() {
        return dataManager;
    }

    public MessageManager getMessageManager() {
        return messageManager;
    }

    public GracePeriodManager getGracePeriodManager() {
        return gracePeriodManager;
    }

    public EndUnlockManager getEndUnlockManager() {
        return endUnlockManager;
    }

    public LifestealHandler getLifestealHandler() {
        return lifestealHandler;
    }

    public VillagerEventHandler getVillagerEventHandler() {
        return villagerEventHandler;
    }

    public DoubleDropHandler getDoubleDropHandler() {
        return doubleDropHandler;
    }

    public BonusShiftsHandler getBonusShiftsHandler() {
        return bonusShiftsHandler;
    }

    public EventManager getEventManager() {
        return eventManager;
    }

    public DeathTokenManager getDeathTokenManager() {
        return deathTokenManager;
    }

    public StarterGuideBookManager getStarterGuideBookManager() {
        return starterGuideBookManager;
    }

    public DiscordWebhookService getDiscordWebhookService() {
        return discordWebhookService;
    }

    public PartyStyleManager getPartyStyleManager() {
        return partyStyleManager;
    }

    public SecurityCameraManager getSecurityCameraManager() {
        return securityCameraManager;
    }

    public NewbieProtectionManager getNewbieProtectionManager() {
        return newbieProtectionManager;
    }

    public MenuGuiManager getMenuGuiManager() {
        return menuGuiManager;
    }

    public McMmoGuiManager getMcMmoGuiManager() {
        return mcMmoGuiManager;
    }

    public PhoneManager getPhoneManager() {
        return phoneManager;
    }

    public PhoneGuiManager getPhoneGuiManager() {
        return phoneGuiManager;
    }

    public WorldRuleEnforcer getWorldRuleEnforcer() {
        return worldRuleEnforcer;
    }

    public PartyLocatorManager getPartyLocatorManager() {
        return partyLocatorManager;
    }

    public SkillMasteryManager getSkillMasteryManager() {
        return skillMasteryManager;
    }

    public DiscordAgeGateListener getDiscordAgeGateListener() {
        return discordAgeGateListener;
    }
}
