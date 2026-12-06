package com.weeklyevents.command;

import com.weeklyevents.ShiftsPlugin;
import com.weeklyevents.hooks.McMmoGuiBridge;
import com.weeklyevents.hooks.McMmoPartyHelper;
import com.weeklyevents.i18n.MessageManager;
import com.weeklyevents.model.EventType;
import com.weeklyevents.security.SecurityCameraManager.CameraRecord;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;

public class EventsCommand implements CommandExecutor, TabCompleter, Listener {
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z");

    private final ShiftsPlugin plugin;

    public EventsCommand(ShiftsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        String cmdName = command.getName().toLowerCase(Locale.ROOT);
        if (cmdName.equals("call")) {
            handlePhoneCall(sender, args, 0);
            return true;
        }
        if (cmdName.equals("text")) {
            handlePhoneText(sender, args, 0);
            return true;
        }

        if (args.length == 0 || args[0].equalsIgnoreCase("menu") || args[0].equalsIgnoreCase("gui")
                || args[0].equalsIgnoreCase("sphone") || args[0].equalsIgnoreCase("phone")) {
            if (sender instanceof Player player) {
                plugin.getMenuGuiManager().openMainMenu(player);
            } else {
                sendHelp(sender);
            }
            return true;
        }
        if (args[0].equalsIgnoreCase("help")) {
            sendHelp(sender);
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "call", "dial" -> handlePhoneCall(sender, args, 1);
            case "text", "sms", "mail", "msg" -> handlePhoneText(sender, args, 1);
            case "notes", "note", "waypoints", "waypoint", "wp" -> handlePhoneNotes(sender, args, 1);
            case "deaths", "death", "lastdeath" -> {
                if (sender instanceof Player player) {
                    plugin.getPhoneGuiManager().openDeathsApp(player);
                } else {
                    sendHelp(sender);
                }
            }
            case "dnd" -> handlePhoneDnd(sender);
            case "locator", "radar" -> handlePartyLocatorToggle(sender);
            case "voicereminder", "voicenotify", "micreminder" -> handleVoiceReminderToggle(sender);
            case "settings" -> {
                if (sender instanceof Player player) {
                    plugin.getPhoneGuiManager().openSettingsApp(player);
                } else {
                    sendHelp(sender);
                }
            }
            case "guide", "book", "starter" -> handleGuide(sender);
            case "event", "events", "status" -> handleEventStatus(sender);
            case "grace" -> handleGraceStatus(sender);
            case "end", "theend" -> handleEndStatus(sender);
            case "newbie", "protect", "protection" -> handleNewbie(sender, args);
            case "recipe" -> handleRecipe(sender);
            case "cam", "camera" -> handleCamera(sender, args);
            case "skills", "skill", "stats" -> handleSkillsDirect(sender, args);
            case "party", "team" -> handlePartyDirect(sender, args);
            case "parties", "partytop", "ptop", "partydir", "partylist" -> handlePartyDirectoryDirect(sender, args);
            case "top", "leaderboard", "rank", "ranks" -> handleTopDirect(sender, args);
            case "profile" -> {
                if (sender instanceof Player player) {
                    plugin.getMenuGuiManager().openMainMenu(player);
                } else {
                    sendHelp(sender);
                }
            }
            case "mcmmo", "mc" -> handleMcMmo(sender, args);
            case "lang" -> handleLang(sender, args);
            case "admin" -> handleAdmin(sender, args);
            default -> {
                if (sender instanceof Player player) {
                    plugin.getMenuGuiManager().openMainMenu(player);
                } else {
                    sendHelp(sender);
                }
            }
        }
        return true;
    }

    private boolean hasAdminPerm(CommandSender sender) {
        return sender.hasPermission("shifts.admin");
    }

    private void sendHelp(CommandSender sender) {
        MessageManager msg = plugin.getMessageManager();
        msg.send(sender, "commands.help-header");
        for (Component line : msg.getList(sender, "commands.help-player")) {
            sender.sendMessage(line);
        }
        if (hasAdminPerm(sender)) {
            for (Component line : msg.getList(sender, "commands.help-admin")) {
                sender.sendMessage(line);
            }
        }
    }

    private void handlePhoneCall(CommandSender sender, String[] args, int offset) {
        MessageManager msg = plugin.getMessageManager();
        if (!(sender instanceof Player player)) {
            msg.send(sender, "common.player-only");
            return;
        }
        if (args.length <= offset) {
            plugin.getPhoneGuiManager().openCallsApp(player);
            return;
        }
        String arg = args[offset];
        switch (arg.toLowerCase(Locale.ROOT)) {
            case "accept", "answer", "yes", "join" -> plugin.getPhoneManager().acceptCall(player);
            case "decline", "reject", "no" -> plugin.getPhoneManager().declineCall(player);
            case "end", "hangup", "cancel", "leave", "stop" -> plugin.getPhoneManager().endCall(player);
            case "party", "team" -> plugin.getPhoneManager().startPartyCall(player);
            case "group", "conf", "conference" -> {
                if (args.length <= offset + 1) {
                    plugin.getPhoneGuiManager().openGroupCallPicker(player, new LinkedHashSet<>());
                    return;
                }
                List<Player> targets = resolveOnlineCallTargets(player, args, offset + 1);
                if (targets.isEmpty()) {
                    return;
                }
                plugin.getPhoneManager().startGroupCall(player, targets, null);
            }
            case "add", "invite" -> {
                if (args.length <= offset + 1) {
                    plugin.getPhoneGuiManager().openGroupCallPicker(player, new LinkedHashSet<>());
                    return;
                }
                List<Player> targets = resolveOnlineCallTargets(player, args, offset + 1);
                if (targets.isEmpty()) {
                    return;
                }
                if (targets.size() == 1) {
                    plugin.getPhoneManager().inviteToActiveCall(player, targets.get(0));
                } else {
                    plugin.getPhoneManager().inviteManyToActiveCall(player, targets);
                }
            }
            default -> {
                if (args.length > offset + 1) {
                    // Multiple player names: /call Alice Bob Charlie -> Group Call!
                    List<Player> targets = resolveOnlineCallTargets(player, args, offset);
                    if (!targets.isEmpty()) {
                        plugin.getPhoneManager().startGroupCall(player, targets, null);
                    }
                    return;
                }
                Player target = Bukkit.getPlayerExact(arg);
                if (target == null) {
                    target = Bukkit.getPlayer(arg);
                }
                if (target == null || !target.isOnline() || !player.canSee(target)) {
                    msg.send(player, "common.player-not-found", "{player}", msg.escapeTags(arg));
                    return;
                }
                plugin.getPhoneManager().startCall(player, target);
            }
        }
    }

    private List<Player> resolveOnlineCallTargets(Player caller, String[] args, int startIdx) {
        MessageManager msg = plugin.getMessageManager();
        List<Player> targets = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        for (int i = startIdx; i < args.length; i++) {
            String raw = args[i];
            if (raw == null || raw.isBlank()) continue;
            Player target = Bukkit.getPlayerExact(raw);
            if (target == null) {
                target = Bukkit.getPlayer(raw);
            }
            if (target == null || !target.isOnline() || !caller.canSee(target)) {
                msg.send(caller, "common.player-not-found", "{player}", msg.escapeTags(raw));
                continue;
            }
            if (seen.add(target.getUniqueId())) {
                targets.add(target);
            }
        }
        return targets;
    }

    private void handlePhoneText(CommandSender sender, String[] args, int offset) {
        MessageManager msg = plugin.getMessageManager();
        if (!(sender instanceof Player player)) {
            msg.send(sender, "common.player-only");
            return;
        }
        if (args.length <= offset) {
            plugin.getPhoneGuiManager().openMessagesApp(player, 0);
            return;
        }
        String first = args[offset];
        if (first.equalsIgnoreCase("reply") && args.length > offset + 1) {
            String targetArg = args[offset + 1];
            UUID targetUuid = plugin.getPhoneManager().resolveKnownPlayerUuid(targetArg);
            if (targetUuid == null) {
                msg.send(player, "common.player-not-found", "{player}", msg.escapeTags(targetArg));
                return;
            }
            if (args.length > offset + 2) {
                String body = String.join(" ", Arrays.copyOfRange(args, offset + 2, args.length));
                plugin.getPhoneManager().sendText(player, targetUuid, plugin.getPhoneManager().getKnownName(targetUuid), body);
            } else {
                plugin.getPhoneManager().beginTextPrompt(player, targetUuid, plugin.getPhoneManager().getKnownName(targetUuid));
            }
            return;
        }
        UUID targetUuid = plugin.getPhoneManager().resolveKnownPlayerUuid(first);
        if (targetUuid == null) {
            msg.send(player, "common.player-not-found", "{player}", msg.escapeTags(first));
            return;
        }
        String targetName = plugin.getPhoneManager().getKnownName(targetUuid);
        if (args.length <= offset + 1) {
            plugin.getPhoneManager().beginTextPrompt(player, targetUuid, targetName);
            return;
        }
        String body = String.join(" ", Arrays.copyOfRange(args, offset + 1, args.length));
        plugin.getPhoneManager().sendText(player, targetUuid, targetName, body);
    }

    private void handlePhoneNotes(CommandSender sender, String[] args, int offset) {
        MessageManager msg = plugin.getMessageManager();
        if (!(sender instanceof Player player)) {
            msg.send(sender, "common.player-only");
            return;
        }
        if (args.length <= offset) {
            plugin.getPhoneGuiManager().openWaypointsApp(player, null);
            return;
        }
        String action = args[offset].toLowerCase(Locale.ROOT);
        if (action.equals("add") || action.equals("save") || action.equals("set")) {
            if (args.length <= offset + 1) {
                plugin.getPhoneManager().beginWaypointPrompt(player);
                return;
            }
            String name = String.join(" ", Arrays.copyOfRange(args, offset + 1, args.length));
            plugin.getPhoneManager().addWaypoint(player, name);
            return;
        }
        plugin.getPhoneGuiManager().openWaypointsApp(player, null);
    }

    private void handlePhoneDnd(CommandSender sender) {
        MessageManager msg = plugin.getMessageManager();
        if (!(sender instanceof Player player)) {
            msg.send(sender, "common.player-only");
            return;
        }
        boolean dnd = plugin.getPhoneManager().toggleDnd(player);
        msg.send(player, dnd ? "phone.dnd-on" : "phone.dnd-off");
    }

    private void handlePartyLocatorToggle(CommandSender sender) {
        MessageManager msg = plugin.getMessageManager();
        if (!(sender instanceof Player player)) {
            msg.send(sender, "common.player-only");
            return;
        }
        boolean on = plugin.getPhoneManager().togglePartyLocator(player);
        msg.send(player, on ? "phone.locator-on" : "phone.locator-off");
    }

    private void handleVoiceReminderToggle(CommandSender sender) {
        MessageManager msg = plugin.getMessageManager();
        if (!(sender instanceof Player player)) {
            msg.send(sender, "common.player-only");
            return;
        }
        boolean on = plugin.getPhoneManager().toggleVoiceReminders(player);
        msg.send(player, on ? "phone.voice-reminders-on" : "phone.voice-reminders-off");
    }

    private void handleGuide(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            plugin.getMessageManager().send(sender, "common.player-only");
            return;
        }
        plugin.getStarterGuideBookManager().handleGuideCommand(player);
    }

    private void handleEventStatus(CommandSender sender) {
        if (sender instanceof Player player) {
            plugin.getMenuGuiManager().openEventsMenu(player);
            return;
        }
        MessageManager msg = plugin.getMessageManager();
        String lang = msg.resolveLanguage(sender);

        msg.send(sender, "events.status-title");

        if (plugin.getEventManager().hasActiveEvents()) {
            String activeNames = plugin.getEventManager().formatActiveEvents(lang);
            String remaining = msg.formatDuration(lang, plugin.getEventManager().getRemainingMillis());
            msg.send(sender, "events.status-active-line", "{events}", activeNames, "{time}", remaining);
        } else {
            msg.send(sender, "events.status-none-line");
        }

        String graceSummary = plugin.getGracePeriodManager().isActive()
                ? msg.getRaw(lang, "grace.status-active")
                        .replace("{time}", msg.formatDuration(lang, plugin.getGracePeriodManager().getRemainingMillis()))
                : msg.getRaw(lang, "grace.status-inactive");
        msg.send(sender, "events.status-grace-line", "{grace}", graceSummary);

        Collection<EventType> toDisplay = plugin.getEventManager().hasActiveEvents()
                ? plugin.getEventManager().getActiveEvents()
                : Arrays.asList(EventType.values());

        for (EventType type : toDisplay) {
            String name = msg.getPlainForLang(lang, type.getNameKey());
            String desc = msg.getPlainForLang(lang, type.getDescriptionKey());
            msg.send(sender, "events.rule-header", "{name}", name);
            msg.send(sender, "events.rule-desc", "{desc}", desc);
        }
    }

    private void handleGraceStatus(CommandSender sender) {
        MessageManager msg = plugin.getMessageManager();
        String lang = msg.resolveLanguage(sender);

        msg.send(sender, "grace.status-title");
        if (plugin.getGracePeriodManager().isActive()) {
            String remaining = msg.formatDuration(lang, plugin.getGracePeriodManager().getRemainingMillis());
            msg.send(sender, "grace.status-active", "{time}", remaining);
        } else {
            msg.send(sender, "grace.status-inactive");
        }
        for (Component line : msg.getList(sender, "grace.rules")) {
            sender.sendMessage(line);
        }
    }

    private void handleEndStatus(CommandSender sender) {
        MessageManager msg = plugin.getMessageManager();
        String lang = msg.resolveLanguage(sender);
        var endMgr = plugin.getEndUnlockManager();

        msg.send(sender, "end.status-title");
        if (!endMgr.isEndLocked()) {
            msg.send(sender, "end.status-unlocked-chat");
            return;
        }
        long rem = endMgr.getRemainingMillis();
        if (rem > 0L) {
            msg.send(sender, "end.status-locked-chat",
                    "{date}", endMgr.formatUnlockDate(lang),
                    "{time}", msg.formatDuration(lang, rem));
        } else {
            msg.send(sender, "end.status-locked-manual-chat");
        }
    }

    private void handleNewbie(CommandSender sender, String[] args) {
        MessageManager msg = plugin.getMessageManager();
        if (!(sender instanceof Player player)) {
            msg.send(sender, "common.player-only");
            return;
        }
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "status";
        switch (action) {
            case "off", "disable", "stop" -> {
                if (plugin.getNewbieProtectionManager().disableForPlayer(player)) {
                    msg.send(player, "newbie.disabled");
                } else {
                    msg.send(player, "newbie.not-active");
                }
            }
            case "status", "check" -> {
                if (plugin.getNewbieProtectionManager().isProtected(player.getUniqueId())) {
                    String lang = msg.resolveLanguage(player);
                    String remaining = msg.formatDuration(lang,
                            plugin.getNewbieProtectionManager().getRemainingMs(player.getUniqueId()));
                    msg.send(player, "newbie.status-active", "{time}", remaining);
                } else {
                    msg.send(player, "newbie.not-active");
                }
            }
            default -> msg.send(player, "newbie.usage");
        }
    }

    private void handleRecipe(CommandSender sender) {
        MessageManager msg = plugin.getMessageManager();
        if (!(sender instanceof Player player)) {
            msg.send(sender, "token.recipe-chat-header");
            for (Component row : msg.getList(sender, "token.recipe-chat-rows")) {
                sender.sendMessage(row);
            }
            return;
        }
        plugin.getMenuGuiManager().openTokenRecipeMenu(player);
    }

    private void handleMcMmo(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.getMessageManager().send(sender, "common.player-only");
            return;
        }
        if (args.length < 2) {
            plugin.getMcMmoGuiManager().openSkillsMenu(player);
            return;
        }
        String sub = args[1].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "skills", "skill", "stats" -> plugin.getMcMmoGuiManager().openSkillsMenu(player);
            case "party", "team", "group" -> plugin.getMcMmoGuiManager().openPartyMenu(player);
            case "parties", "partytop", "ptop", "partydir", "partylist" ->
                    plugin.getMcMmoGuiManager().openPartyDirectory(player, McMmoGuiBridge.PartySortMode.TOTAL_POWER, 0, false,
                            () -> plugin.getMenuGuiManager().openMainMenu(player));
            case "top", "leaderboard", "rank" -> {
                if (args.length >= 3 && (args[2].equalsIgnoreCase("party") || args[2].equalsIgnoreCase("parties"))) {
                    plugin.getMcMmoGuiManager().openPartyDirectory(player, McMmoGuiBridge.PartySortMode.TOTAL_POWER, 0, false,
                            () -> plugin.getMenuGuiManager().openMainMenu(player));
                    return;
                }
                String skillId = args.length >= 3 ? McMmoGuiBridge.normalizeSkillId(args[2]) : null;
                plugin.getMcMmoGuiManager().openLeaderboard(player, skillId, false);
            }
            default -> plugin.getMcMmoGuiManager().openSkillsMenu(player);
        }
    }

    private void handleSkillsDirect(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.getMessageManager().send(sender, "common.player-only");
            return;
        }
        if (args.length >= 2) {
            String skillId = McMmoGuiBridge.normalizeSkillId(args[1]);
            if (skillId != null) {
                plugin.getMcMmoGuiManager().openSkillAbilitiesMenu(player, skillId);
                return;
            }
        }
        plugin.getMcMmoGuiManager().openSkillsMenu(player);
    }

    private void handlePartyDirect(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.getMessageManager().send(sender, "common.player-only");
            return;
        }
        if (args.length >= 2) {
            String sub = args[1].toLowerCase(Locale.ROOT);
            if (sub.equals("color") || sub.equals("colour") || sub.equals("tag")) {
                if (args.length >= 3) {
                    plugin.getPartyStyleManager().trySetPartyColor(player, args[2]);
                } else {
                    plugin.getMcMmoGuiManager().openPartyColorPicker(player);
                }
                return;
            }
            if (sub.equals("perks") || sub.equals("benefits") || sub.equals("level") || sub.equals("levels")) {
                plugin.getMcMmoGuiManager().openPartyPerksMenu(player);
                return;
            }
            if (sub.equals("top") || sub.equals("leaderboard") || sub.equals("rank") || sub.equals("ranks")
                    || sub.equals("list") || sub.equals("dir") || sub.equals("directory") || sub.equals("all")) {
                plugin.getMcMmoGuiManager().openPartyDirectory(player, McMmoGuiBridge.PartySortMode.TOTAL_POWER, 0, false,
                        () -> plugin.getMcMmoGuiManager().openPartyMenu(player));
                return;
            }
            if (sub.equals("info") || sub.equals("view") || sub.equals("inspect")) {
                if (args.length >= 3) {
                    plugin.getMcMmoGuiManager().openPartyInspect(player, args[2],
                            () -> plugin.getMcMmoGuiManager().openPartyDirectory(player));
                } else {
                    plugin.getMcMmoGuiManager().openPartyDirectory(player);
                }
                return;
            }
        }
        plugin.getMcMmoGuiManager().openPartyMenu(player);
    }

    private void handlePartyDirectoryDirect(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.getMessageManager().send(sender, "common.player-only");
            return;
        }
        if (args.length >= 2) {
            String arg = args[1].trim();
            if (McMmoPartyHelper.getPartyByName(arg) != null) {
                plugin.getMcMmoGuiManager().openPartyInspect(player, arg,
                        () -> plugin.getMcMmoGuiManager().openPartyDirectory(player,
                                McMmoGuiBridge.PartySortMode.TOTAL_POWER, 0, false,
                                () -> plugin.getMenuGuiManager().openMainMenu(player)));
                return;
            }
        }
        plugin.getMcMmoGuiManager().openPartyDirectory(player, McMmoGuiBridge.PartySortMode.TOTAL_POWER, 0, false,
                () -> plugin.getMenuGuiManager().openMainMenu(player));
    }

    private void handleTopDirect(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.getMessageManager().send(sender, "common.player-only");
            return;
        }
        if (args.length >= 2 && (args[1].equalsIgnoreCase("party") || args[1].equalsIgnoreCase("parties"))) {
            plugin.getMcMmoGuiManager().openPartyDirectory(player, McMmoGuiBridge.PartySortMode.TOTAL_POWER, 0, false,
                    () -> plugin.getMenuGuiManager().openMainMenu(player));
            return;
        }
        String skillId = args.length >= 2 ? McMmoGuiBridge.normalizeSkillId(args[1]) : null;
        plugin.getMcMmoGuiManager().openLeaderboard(player, skillId, true);
    }

    private void handleCamera(CommandSender sender, String[] args) {
        MessageManager msg = plugin.getMessageManager();
        if (!(sender instanceof Player player)) {
            msg.send(sender, "common.player-only");
            return;
        }
        if (args.length < 2) {
            plugin.getMenuGuiManager().openCamerasHub(player);
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        switch (action) {
            case "recipe" -> plugin.getMenuGuiManager().openCameraRecipeMenu(player);
            case "list" -> {
                String partyName = McMmoPartyHelper.getPartyName(player);
                if (partyName == null || partyName.isBlank()) {
                    msg.send(player, "camera.need-party");
                    return;
                }
                List<CameraRecord> groupCams = plugin.getSecurityCameraManager().getCamerasForParty(partyName);
                List<CameraRecord> playerCams = plugin.getSecurityCameraManager().getCamerasPlacedBy(player.getUniqueId());
                if (groupCams.isEmpty()) {
                    msg.send(player, "camera.list-empty");
                    return;
                }
                msg.send(player, "camera.list-header",
                        "{group}", partyName,
                        "{count}", String.valueOf(playerCams.size()),
                        "{max}", String.valueOf(plugin.getPartyStyleManager().getMaxCamerasPerPlayer(partyName)),
                        "{group_count}", String.valueOf(groupCams.size()),
                        "{group_max}", String.valueOf(plugin.getPartyStyleManager().getMaxCamerasPerGroup(partyName)));
                for (CameraRecord cam : groupCams) {
                    msg.send(player, "camera.list-entry",
                            "{id}", cam.getId(),
                            "{camera}", plugin.getSecurityCameraManager().formatSafeDisplayLabel(cam),
                            "{tier}", String.valueOf(cam.getTier()),
                            "{owner}", cam.getOwnerName(),
                            "{world}", cam.getWorld(),
                            "{x}", String.valueOf(cam.getX()),
                            "{y}", String.valueOf(cam.getY()),
                            "{z}", String.valueOf(cam.getZ()),
                            "{cx}", String.valueOf(cam.getChunkX()),
                            "{cz}", String.valueOf(cam.getChunkZ()));
                }
            }
            case "upgrade" -> {
                CameraRecord cam = plugin.getSecurityCameraManager().getCameraForChunk(player.getLocation());
                if (cam == null) {
                    msg.send(player, "camera.upgrade-no-camera");
                    return;
                }
                plugin.getSecurityCameraManager().tryUpgradeCamera(player, cam);
            }
            case "rename", "name" -> handleCameraRename(player, args);
            case "gui", "menu" -> {
                CameraRecord cam = plugin.getSecurityCameraManager().getCameraForChunk(player.getLocation());
                if (cam == null) {
                    msg.send(player, "camera.gui-no-camera");
                    return;
                }
                plugin.getSecurityCameraManager().openCameraGui(player, cam);
            }
            case "logs", "log" -> {
                CameraRecord cam = plugin.getSecurityCameraManager().getCameraForChunk(player.getLocation());
                if (cam == null) {
                    msg.send(player, "camera.gui-no-camera");
                    return;
                }
                plugin.getSecurityCameraManager().openCameraLogsGui(player, cam);
            }
            case "remove", "delete" -> {
                if (args.length < 3) {
                    msg.send(player, "camera.usage");
                    return;
                }
                String id = args[2];
                CameraRecord target = plugin.getSecurityCameraManager().getCameraById(id);
                String label = target != null
                        ? plugin.getSecurityCameraManager().formatSafeDisplayLabel(target)
                        : "#" + id;
                if (plugin.getSecurityCameraManager().removeCameraById(player, id)) {
                    msg.send(player, "camera.removed", "{id}", id, "{camera}", label);
                } else {
                    msg.send(player, "camera.not-found", "{id}", id);
                }
            }
            case "webhook", "settings" -> handleCameraWebhook(player, args);
            case "allies" -> handleCameraAllies(player, args.length >= 3 ? args[2] : null);
            default -> msg.send(player, "camera.usage");
        }
    }

    private void handleCameraRename(Player player, String[] args) {
        MessageManager msg = plugin.getMessageManager();
        var camMgr = plugin.getSecurityCameraManager();
        if (args.length < 3) {
            msg.send(player, "camera.rename-usage");
            return;
        }

        CameraRecord cam;
        String rawName;
        CameraRecord byId = camMgr.getCameraById(args[2]);
        if (args.length >= 4 && byId != null) {
            cam = byId;
            rawName = String.join(" ", Arrays.copyOfRange(args, 3, args.length));
        } else {
            cam = camMgr.getCameraForChunk(player.getLocation());
            if (cam == null) {
                if (byId != null) {
                    msg.send(player, "camera.rename-usage");
                } else {
                    msg.send(player, "camera.rename-no-camera");
                }
                return;
            }
            rawName = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
        }

        camMgr.renameCamera(player, cam, rawName);
    }

    private void handleCameraAllies(Player player, String modeArg) {
        MessageManager msg = plugin.getMessageManager();
        String partyName = McMmoPartyHelper.getPartyName(player);
        if (partyName == null || partyName.isBlank()) {
            msg.send(player, "camera.need-party");
            return;
        }
        if (!McMmoPartyHelper.isPartyLeader(player.getUniqueId(), partyName)) {
            msg.send(player, "camera.leader-only", "{group}", partyName);
            return;
        }
        if (modeArg == null) {
            msg.send(player, "camera.allies-usage");
            return;
        }
        String lower = modeArg.toLowerCase(Locale.ROOT);
        boolean ignoreAllies;
        if (lower.equals("ignore") || lower.equals("exclude") || lower.equals("off")) {
            ignoreAllies = true;
        } else if (lower.equals("notify") || lower.equals("all") || lower.equals("on")) {
            ignoreAllies = false;
        } else {
            msg.send(player, "camera.allies-usage");
            return;
        }
        plugin.getDataManager().setGroupCameraIgnoreAllies(partyName, ignoreAllies);
        plugin.getDataManager().save();
        msg.send(player, ignoreAllies ? "camera.allies-set-ignore" : "camera.allies-set-notify", "{group}", partyName);
    }

    private void handleCameraWebhook(Player player, String[] args) {
        MessageManager msg = plugin.getMessageManager();
        String partyName = McMmoPartyHelper.getPartyName(player);
        if (partyName == null || partyName.isBlank()) {
            msg.send(player, "camera.need-party");
            return;
        }
        String sub = args.length >= 3 ? args[2].toLowerCase(Locale.ROOT) : "status";
        UUID uuid = player.getUniqueId();

        if (!sub.equals("status") && !McMmoPartyHelper.isPartyLeader(uuid, partyName)) {
            msg.send(player, "camera.leader-only", "{group}", partyName);
            return;
        }

        switch (sub) {
            case "set" -> {
                if (args.length < 4) {
                    msg.send(player, "camera.webhook-usage");
                    return;
                }
                String url = args[3].trim();
                if (!isValidDiscordWebhookUrl(url)) {
                    msg.send(player, "camera.webhook-invalid");
                    return;
                }
                plugin.getDataManager().setGroupCameraWebhookUrl(partyName, url);
                plugin.getDataManager().save();
                String mode = plugin.getDataManager().getGroupCameraNotifyMode(partyName);
                msg.send(player, "camera.webhook-set", "{group}", partyName, "{mode}", mode);
            }
            case "clear", "remove", "off" -> {
                plugin.getDataManager().setGroupCameraWebhookUrl(partyName, null);
                plugin.getDataManager().save();
                msg.send(player, "camera.webhook-cleared", "{group}", partyName);
            }
            case "mode" -> {
                if (args.length < 4) {
                    msg.send(player, "camera.webhook-mode-usage");
                    return;
                }
                String mode = args[3].toLowerCase(Locale.ROOT);
                if (!mode.equals("dm") && !mode.equals("webhook") && !mode.equals("both")) {
                    msg.send(player, "camera.webhook-mode-usage");
                    return;
                }
                plugin.getDataManager().setGroupCameraNotifyMode(partyName, mode);
                plugin.getDataManager().save();
                msg.send(player, "camera.webhook-mode-set", "{group}", partyName, "{mode}", mode);
            }
            case "allies" -> handleCameraAllies(player, args.length >= 4 ? args[3] : null);
            case "test" -> {
                plugin.getSecurityCameraManager().sendInGameTestNotification(partyName, player.getName());
                Set<UUID> members = McMmoPartyHelper.getPartyMemberUuids(partyName);
                if (!plugin.getSecurityCameraManager().getDiscordNotifier().isAnyGroupAlertChannelConfigured(partyName, members)) {
                    msg.send(player, "camera.webhook-none-configured");
                    return;
                }
                plugin.getSecurityCameraManager().getDiscordNotifier().sendGroupTestAlert(partyName, members, player.getName());
                msg.send(player, "camera.webhook-tested",
                        "{group}", partyName,
                        "{mode}", plugin.getDataManager().getGroupCameraNotifyMode(partyName));
            }
            case "status" -> {
                String url = plugin.getDataManager().getGroupCameraWebhookUrl(partyName);
                boolean hasHook = url != null && !url.isBlank();
                String mode = plugin.getDataManager().getGroupCameraNotifyMode(partyName);
                boolean ignoreAllies = plugin.getDataManager().isGroupCameraIgnoreAllies(
                        partyName, plugin.getConfigManager().isSecurityCameraIgnoreMcmmoAllies());
                boolean linked = plugin.getSecurityCameraManager().getDiscordNotifier().isLinked(uuid);
                String lang = msg.resolveLanguage(player);
                String allyText = msg.getPlainForLang(lang, ignoreAllies ? "camera.allies-state-ignore" : "camera.allies-state-notify");
                msg.send(player, "camera.webhook-status",
                        "{group}", partyName,
                        "{webhook}", hasHook ? maskWebhookUrl(url) : msg.getPlain(player, "common.none"),
                        "{mode}", mode,
                        "{allies}", allyText,
                        "{linked}", linked ? msg.getPlain(player, "common.active") : msg.getPlain(player, "common.inactive"));
            }
            default -> msg.send(player, "camera.webhook-usage");
        }
    }

    private boolean isValidDiscordWebhookUrl(String url) {
        if (url == null) {
            return false;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        return lower.startsWith("https://discord.com/api/webhooks/")
                || lower.startsWith("https://discordapp.com/api/webhooks/")
                || lower.startsWith("https://canary.discord.com/api/webhooks/")
                || lower.startsWith("https://ptb.discord.com/api/webhooks/");
    }

    private String maskWebhookUrl(String url) {
        int lastSlash = url.lastIndexOf('/');
        if (lastSlash <= 0 || lastSlash + 6 >= url.length()) {
            return "Configured";
        }
        return ".../" + url.substring(lastSlash + 1, lastSlash + 7) + "••••";
    }

    private void openCameraRecipeGui(Player player) {
        MessageManager msg = plugin.getMessageManager();
        String lang = msg.resolveLanguage(player);
        Component title = msg.getForLang(lang, "camera.recipe-title");
        Inventory gui = Bukkit.createInventory(new RecipeGuiHolder(), 45, title);

        ItemStack filler = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta fillerMeta = filler.getItemMeta();
        fillerMeta.displayName(Component.empty());
        filler.setItemMeta(fillerMeta);
        for (int i = 0; i < gui.getSize(); i++) {
            gui.setItem(i, filler);
        }

        gui.setItem(10, new ItemStack(Material.IRON_INGOT));
        gui.setItem(11, new ItemStack(Material.REDSTONE));
        gui.setItem(12, new ItemStack(Material.IRON_INGOT));

        gui.setItem(19, new ItemStack(Material.GLASS_PANE));
        gui.setItem(20, new ItemStack(Material.AMETHYST_SHARD));
        gui.setItem(21, new ItemStack(Material.GLASS_PANE));

        gui.setItem(28, new ItemStack(Material.IRON_INGOT));
        gui.setItem(29, new ItemStack(Material.COPPER_INGOT));
        gui.setItem(30, new ItemStack(Material.IRON_INGOT));

        ItemStack arrow = new ItemStack(Material.CRAFTING_TABLE);
        ItemMeta arrowMeta = arrow.getItemMeta();
        arrowMeta.displayName(msg.getForLang(lang, "camera.recipe-title"));
        arrow.setItemMeta(arrowMeta);
        gui.setItem(23, arrow);

        gui.setItem(25, plugin.getSecurityCameraManager().createCameraItem(lang));
        player.openInventory(gui);
    }

    private void handleLang(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.getMessageManager().send(sender, "common.player-only");
            return;
        }
        MessageManager msg = plugin.getMessageManager();
        if (args.length < 2) {
            plugin.getMenuGuiManager().openLanguageMenu(player);
            return;
        }
        String choice = args[1].toLowerCase(Locale.ROOT);
        switch (choice) {
            case "en" -> {
                plugin.getDataManager().setPlayerLanguage(player.getUniqueId(), "en");
                plugin.getDataManager().save();
                msg.send(player, "lang.set-en");
                plugin.getEventManager().getRouletteAnimation().refreshLanguage(player);
                plugin.getSecurityCameraManager().refreshHologramVisibilityForPlayer(player);
                plugin.getStarterGuideBookManager().refreshBookInInventory(player);
            }
            case "zh" -> {
                plugin.getDataManager().setPlayerLanguage(player.getUniqueId(), "zh");
                plugin.getDataManager().save();
                msg.send(player, "lang.set-zh");
                plugin.getEventManager().getRouletteAnimation().refreshLanguage(player);
                plugin.getSecurityCameraManager().refreshHologramVisibilityForPlayer(player);
                plugin.getStarterGuideBookManager().refreshBookInInventory(player);
            }
            case "auto" -> {
                plugin.getDataManager().setPlayerLanguage(player.getUniqueId(), null);
                plugin.getDataManager().save();
                String detected = msg.detectClientLanguage(player).equals("zh") ? "中文" : "English";
                msg.send(player, "lang.set-auto", "{detected}", detected);
                plugin.getEventManager().getRouletteAnimation().refreshLanguage(player);
                plugin.getSecurityCameraManager().refreshHologramVisibilityForPlayer(player);
                plugin.getStarterGuideBookManager().refreshBookInInventory(player);
            }
            default -> msg.send(player, "lang.usage");
        }
    }

    private void handleAdmin(CommandSender sender, String[] args) {
        MessageManager msg = plugin.getMessageManager();
        if (!hasAdminPerm(sender)) {
            msg.send(sender, "common.no-permission");
            return;
        }
        if (args.length < 2) {
            if (sender instanceof Player player) {
                plugin.getMenuGuiManager().openAdminMenu(player);
            } else {
                sendHelp(sender);
            }
            return;
        }

        String action = args[1].toLowerCase(Locale.ROOT);
        switch (action) {
            case "spin" -> {
                if (plugin.getEventManager().getRouletteAnimation().isRunning()) {
                    msg.send(sender, "admin.spin-already-running");
                    return;
                }
                plugin.getEventManager().triggerManualRouletteSpin();
                msg.send(sender, "admin.spin-started");
            }
            case "start" -> handleAdminStart(sender, args);
            case "stop" -> {
                if (!plugin.getEventManager().hasActiveEvents()) {
                    msg.send(sender, "admin.no-active-event");
                    return;
                }
                plugin.getEventManager().stopActiveEvents(true);
                msg.send(sender, "admin.event-stopped");
            }
            case "grace" -> handleAdminGrace(sender, args);
            case "end", "theend" -> handleAdminEnd(sender, args);
            case "newbie" -> handleAdminNewbie(sender, args);
            case "token" -> handleAdminToken(sender, args);
            case "lifesteal" -> handleAdminLifesteal(sender, args);
            case "reload" -> {
                plugin.getConfigManager().reload();
                plugin.getMessageManager().reload();
                plugin.getEndUnlockManager().reload();
                plugin.getPartyStyleManager().reload();
                plugin.getEventManager().reloadScheduler();
                plugin.getBonusShiftsHandler().syncAllOnlinePlayers();
                plugin.getSecurityCameraManager().registerRecipe();
                plugin.getSecurityCameraManager().refreshAllHolograms();
                plugin.getWorldRuleEnforcer().applyAllLoadedWorlds();
                if (plugin.getDiscordAgeGateListener() != null) {
                    plugin.getDiscordAgeGateListener().reloadConfig();
                }
                msg.send(sender, "admin.reloaded");
            }
            case "debug" -> handleAdminDebug(sender, args);
            case "schedule" -> handleAdminSchedule(sender, args, 2);
            case "banannounce" -> handleAdminBanAnnounce(sender, args);
            case "staffalert", "clientalert" -> handleAdminStaffAlert(sender, args);
            case "cosmetics", "mastery" -> handleAdminMastery(sender, args);
            case "discordage", "agegate" -> handleAdminDiscordAge(sender, args);
            default -> sendHelp(sender);
        }
    }

    private void handleAdminMastery(CommandSender sender, String[] args) {
        var mastery = plugin.getSkillMasteryManager();
        if (mastery == null) {
            sender.sendMessage("Finishers manager unavailable.");
            return;
        }
        if (args.length < 3) {
            sender.sendMessage("Usage:");
            sender.sendMessage("  /e admin cosmetics unlockall <player>   - Toggle all PvP Kill Finishers for testing");
            sender.sendMessage("  /e admin cosmetics finisher <player> <lightning|sakura|void|meteor|ascension|off>");
            sender.sendMessage("  /e admin cosmetics demo <levelup|finisherunlock|ability|lightning|sakura|void|meteor|ascension> <player>");
            return;
        }
        String mode = args[2].toLowerCase(Locale.ROOT);
        switch (mode) {
            case "unlockall" -> {
                Player target = args.length >= 4 ? Bukkit.getPlayerExact(args[3])
                        : (sender instanceof Player p ? p : null);
                if (target == null) {
                    sender.sendMessage("Player not found or offline.");
                    return;
                }
                boolean on = mastery.toggleTestUnlockAll(target.getUniqueId());
                sender.sendMessage("PvP Finishers TEST-ALL mode for " + target.getName() + ": " + (on ? "ENABLED" : "DISABLED"));
                target.sendMessage(plugin.getMessageManager().parse(on
                        ? "<#fde047>⚡ PvP Finishers Test Mode ENABLED — open sPhone → Skills → 💀 PvP Kill Finishers!</#fde047>"
                        : "<#94a3b8>⚡ PvP Finishers Test Mode disabled.</#94a3b8>"));
            }
            case "finisher" -> {
                if (args.length < 5) {
                    sender.sendMessage("Usage: /e admin cosmetics finisher <player> <lightning|sakura|void|meteor|ascension|off>");
                    return;
                }
                Player target = Bukkit.getPlayerExact(args[3]);
                if (target == null) {
                    sender.sendMessage("Player not found or offline: " + args[3]);
                    return;
                }
                String fArg = args[4].toLowerCase(Locale.ROOT);
                if (fArg.equals("off") || fArg.equals("none") || fArg.equals("clear")) {
                    mastery.setSelectedFinisher(target.getUniqueId(), null);
                    sender.sendMessage("Cleared finisher for " + target.getName() + ".");
                    return;
                }
                var fin = com.weeklyevents.skills.SkillMasteryManager.KillFinisher.fromId(fArg);
                if (fin == null) {
                    sender.sendMessage("Unknown finisher: " + fArg + ". Options: lightning, sakura, void, meteor, ascension, off");
                    return;
                }
                if (!mastery.isFinisherUnlocked(target, fin)) {
                    sender.sendMessage(target.getName() + " is Power Lv." + mastery.getPowerLevel(target)
                            + " (needs Lv." + fin.requiredPower() + "). Run '/e admin cosmetics unlockall "
                            + target.getName() + "' first for test mode — playing private live preview instead!");
                    mastery.previewFinisher(target, fin);
                    return;
                }
                mastery.setSelectedFinisher(target.getUniqueId(), fin);
                sender.sendMessage("Equipped PvP kill finisher " + fin.id() + " on " + target.getName() + ".");
            }
            case "demo" -> {
                if (args.length < 4) {
                    sender.sendMessage("Usage: /e admin cosmetics demo <levelup|finisherunlock|ability|lightning|sakura|void|meteor|ascension> [player]");
                    return;
                }
                String effect = args[3].toLowerCase(Locale.ROOT);
                Player target = args.length >= 5 ? Bukkit.getPlayerExact(args[4])
                        : (sender instanceof Player p ? p : null);
                if (target == null) {
                    sender.sendMessage("Player not found or offline.");
                    return;
                }
                Location front = target.getLocation().add(target.getLocation().getDirection().setY(0).normalize().multiply(4.0));
                front.setY(target.getLocation().getY());
                switch (effect) {
                    case "levelup" -> mastery.playStandardLevelSparkle(target, "MINING");
                    case "finisherunlock" -> mastery.notifyFinisherUnlock(
                            target, com.weeklyevents.skills.SkillMasteryManager.KillFinisher.SOUL_ASCENSION);
                    case "ability" -> mastery.playAbilityActivationBurst(target, "MINING");
                    case "lightning" -> mastery.playKillFinisher(com.weeklyevents.skills.SkillMasteryManager.KillFinisher.LIGHTNING_SMITE, front);
                    case "sakura" -> mastery.playKillFinisher(com.weeklyevents.skills.SkillMasteryManager.KillFinisher.SAKURA_TORNADO, front);
                    case "void" -> mastery.playKillFinisher(com.weeklyevents.skills.SkillMasteryManager.KillFinisher.VOID_IMPLOSION, front);
                    case "meteor" -> mastery.playKillFinisher(com.weeklyevents.skills.SkillMasteryManager.KillFinisher.METEOR_STRIKE, front);
                    case "ascension" -> mastery.playKillFinisher(com.weeklyevents.skills.SkillMasteryManager.KillFinisher.SOUL_ASCENSION, front);
                    default -> {
                        sender.sendMessage("Unknown demo: " + effect);
                        return;
                    }
                }
                sender.sendMessage("Triggered finisher demo '" + effect + "' on " + target.getName() + ".");
            }
            default -> sender.sendMessage("Unknown cosmetics subcommand. Use: unlockall | finisher | demo");
        }
    }

    private void handleAdminBanAnnounce(CommandSender sender, String[] args) {
        if (args.length < 3) {
            sender.sendMessage("Usage: /e admin banannounce <player> [reason...]");
            return;
        }
        String target = args[2];
        String reason = args.length >= 4
                ? String.join(" ", Arrays.copyOfRange(args, 3, args.length))
                : "Cheating";
        plugin.getDiscordWebhookService().sendBanAnnouncement(target, reason);
        plugin.getLogger().info("[ShiftGuard] Sent Discord ban announcement for " + target + " (" + reason + ").");
    }

    private void handleAdminStaffAlert(CommandSender sender, String[] args) {
        if (args.length < 3) {
            sender.sendMessage("Usage: /e admin staffalert <player> [detection...]");
            return;
        }
        String target = args[2];
        String detection = args.length >= 4
                ? String.join(" ", Arrays.copyOfRange(args, 3, args.length))
                : "Disallowed Client/Mod";
        plugin.getDiscordWebhookService().sendAdminClientAlert(target, detection);
        plugin.getLogger().info("[ShiftGuard] Sent silent admin Discord alert for " + target + " (" + detection + ").");
    }

    private void handleAdminDiscordAge(CommandSender sender, String[] args) {
        var cfg = plugin.getConfigManager();
        var gate = plugin.getDiscordAgeGateListener();
        if (gate == null) {
            sender.sendMessage("Discord age gate is unavailable.");
            return;
        }
        String sub = args.length >= 3 ? args[2].toLowerCase(Locale.ROOT) : "status";
        switch (sub) {
            case "status" -> {
                List<String> bypass = cfg.getDiscordAgeGateBypassPlayers();
                sender.sendMessage("§6[ShiftGuard · Discord Age Gate]");
                sender.sendMessage("§7  Enabled: " + (cfg.isDiscordAgeGateEnabled() ? "§aYES" : "§cNO")
                        + " §7| Min Age: §e" + cfg.getDiscordAgeGateMinDays() + " days");
                sender.sendMessage("§7  Whitelist Bypass: " + (cfg.isDiscordAgeGateWhitelistedBypass() ? "§aYES" : "§cNO")
                        + " §7| Webhook Alert: " + (cfg.isDiscordAgeGateAlertWebhook() ? "§aYES" : "§cNO"));
                sender.sendMessage("§7  Bypass List (" + bypass.size() + "): §f" + (bypass.isEmpty() ? "(none)" : String.join(", ", bypass)));
                sender.sendMessage("§7  Commands: §f/e admin discordage <status|check <player>|bypass <add|remove|list> [player]>");
            }
            case "check" -> {
                if (args.length < 4) {
                    sender.sendMessage("§eUsage: /e admin discordage check <player>");
                    return;
                }
                OfflinePlayer target = Bukkit.getOfflinePlayer(args[3]);
                String name = target.getName() != null ? target.getName() : args[3];
                String discordId = gate.resolveLinkedDiscordId(target.getUniqueId());
                if (discordId == null || discordId.isBlank()) {
                    sender.sendMessage("§7[AgeGate] §f" + name + " §7is not linked to Discord.");
                    return;
                }
                long createdMs = com.weeklyevents.security.DiscordAgeGateListener.parseSnowflakeCreatedMs(discordId);
                if (createdMs <= 0L) {
                    sender.sendMessage("§c[AgeGate] Invalid Discord ID '" + discordId + "' for " + name + ".");
                    return;
                }
                long ageMs = Math.max(0L, System.currentTimeMillis() - createdMs);
                int minDays = cfg.getDiscordAgeGateMinDays();
                boolean passes = ageMs >= (minDays * 86_400_000L);
                String createdStr = Instant.ofEpochMilli(createdMs).atZone(cfg.getTimezone()).format(TIME_FMT);
                sender.sendMessage("§6[AgeGate] §f" + name + " §7→ Discord ID §b" + discordId
                        + " §7| Created: §f" + createdStr
                        + " §7| Age: " + (passes ? "§a" : "§c")
                        + com.weeklyevents.security.DiscordAgeGateListener.formatAgeEn(ageMs)
                        + " §7(" + (passes ? "§aPASS" : "§cBLOCKED, min " + minDays + "d") + "§7)");
            }
            case "bypass" -> {
                String action = args.length >= 4 ? args[3].toLowerCase(Locale.ROOT) : "list";
                switch (action) {
                    case "list" -> {
                        List<String> bypass = cfg.getDiscordAgeGateBypassPlayers();
                        sender.sendMessage("§6[AgeGate] §7Bypass list (" + bypass.size() + "): §f"
                                + (bypass.isEmpty() ? "(none)" : String.join(", ", bypass)));
                    }
                    case "add" -> {
                        if (args.length < 5) {
                            sender.sendMessage("§eUsage: /e admin discordage bypass add <player|uuid>");
                            return;
                        }
                        String entry = args[4].trim();
                        if (cfg.addDiscordAgeGateBypass(entry)) {
                            gate.reloadConfig();
                            sender.sendMessage("§a[AgeGate] Added §f" + entry + " §ato Discord age-gate bypass list.");
                        } else {
                            sender.sendMessage("§e[AgeGate] §f" + entry + " §eis already in the bypass list.");
                        }
                    }
                    case "remove", "del", "delete" -> {
                        if (args.length < 5) {
                            sender.sendMessage("§eUsage: /e admin discordage bypass remove <player|uuid>");
                            return;
                        }
                        String entry = args[4].trim();
                        if (cfg.removeDiscordAgeGateBypass(entry)) {
                            gate.reloadConfig();
                            sender.sendMessage("§a[AgeGate] Removed §f" + entry + " §afrom Discord age-gate bypass list.");
                        } else {
                            sender.sendMessage("§e[AgeGate] §f" + entry + " §ewas not in the bypass list.");
                        }
                    }
                    default -> sender.sendMessage("§eUsage: /e admin discordage bypass <add|remove|list> [player|uuid]");
                }
            }
            default -> sender.sendMessage("§eUsage: /e admin discordage <status|check <player>|bypass <add|remove|list> [player]>");
        }
    }

    private void handleAdminStart(CommandSender sender, String[] args) {
        MessageManager msg = plugin.getMessageManager();
        if (args.length < 3) {
            msg.send(sender, "admin.invalid-event");
            return;
        }
        Optional<EventType> first = EventType.fromId(args[2]);
        if (first.isEmpty()) {
            msg.send(sender, "admin.invalid-event");
            return;
        }
        List<EventType> toStart = new ArrayList<>();
        toStart.add(first.get());

        if (args.length >= 4) {
            Optional<EventType> second = EventType.fromId(args[3]);
            if (second.isEmpty()) {
                msg.send(sender, "admin.invalid-event");
                return;
            }
            if (toStart.contains(second.get())) {
                msg.send(sender, "admin.duplicate-event");
                return;
            }
            toStart.add(second.get());
        }

        if (args.length >= 5) {
            Optional<EventType> third = EventType.fromId(args[4]);
            if (third.isEmpty()) {
                msg.send(sender, "admin.invalid-event");
                return;
            }
            if (toStart.contains(third.get())) {
                msg.send(sender, "admin.duplicate-event");
                return;
            }
            toStart.add(third.get());
        }

        int hours = plugin.getConfigManager().getEventDurationHours();
        plugin.getEventManager().forceActivateEvents(toStart, hours);

        String lang = msg.resolveLanguage(sender);
        msg.send(sender, "admin.event-started",
                "{events}", plugin.getEventManager().formatEventList(lang, toStart),
                "{hours}", String.valueOf(hours));
    }

    private void handleAdminNewbie(CommandSender sender, String[] args) {
        MessageManager msg = plugin.getMessageManager();
        if (args.length < 4) {
            sender.sendMessage(msg.parse("<yellow>/e admin newbie <give|off> <player> [minutes]</yellow>"));
            return;
        }
        String action = args[2].toLowerCase(Locale.ROOT);
        OfflinePlayer target = Bukkit.getOfflinePlayer(args[3]);
        String name = target.getName() != null ? target.getName() : args[3];

        switch (action) {
            case "give", "start" -> {
                int minutes = plugin.getConfigManager().getNewbieProtectionDurationMinutes();
                if (args.length >= 5) {
                    try {
                        minutes = Integer.parseInt(args[4]);
                        if (minutes <= 0) {
                            msg.send(sender, "common.invalid-number", "{value}", args[4]);
                            return;
                        }
                    } catch (NumberFormatException e) {
                        msg.send(sender, "common.invalid-number", "{value}", args[4]);
                        return;
                    }
                }
                plugin.getNewbieProtectionManager().grantProtection(target.getUniqueId(), minutes * 60_000L);
                msg.send(sender, "admin.newbie-given", "{player}", name, "{minutes}", String.valueOf(minutes));
            }
            case "off", "clear", "stop" -> {
                plugin.getNewbieProtectionManager().clearProtection(target.getUniqueId());
                msg.send(sender, "admin.newbie-cleared", "{player}", name);
            }
            default -> sender.sendMessage(msg.parse("<yellow>/e admin newbie <give|off> <player> [minutes]</yellow>"));
        }
    }

    private void handleAdminGrace(CommandSender sender, String[] args) {
        MessageManager msg = plugin.getMessageManager();
        if (args.length < 3) {
            handleGraceStatus(sender);
            return;
        }
        String sub = args[2].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "start" -> {
                int hours = plugin.getConfigManager().getGracePeriodDurationHours();
                if (args.length >= 4) {
                    try {
                        hours = Math.max(1, Integer.parseInt(args[3]));
                    } catch (NumberFormatException e) {
                        msg.send(sender, "common.invalid-number", "{value}", args[3]);
                        return;
                    }
                }
                plugin.getGracePeriodManager().startGracePeriod(hours);
                msg.send(sender, "admin.grace-started", "{hours}", String.valueOf(hours));
            }
            case "stop" -> {
                plugin.getGracePeriodManager().endGracePeriod(true);
                msg.send(sender, "admin.grace-stopped");
            }
            case "set" -> {
                if (args.length < 4) {
                    msg.send(sender, "common.invalid-number", "{value}", "");
                    return;
                }
                try {
                    int hours = Math.max(1, Integer.parseInt(args[3]));
                    plugin.getGracePeriodManager().setDurationHours(hours);
                    msg.send(sender, "admin.grace-set", "{hours}", String.valueOf(hours));
                } catch (NumberFormatException e) {
                    msg.send(sender, "common.invalid-number", "{value}", args[3]);
                }
            }
            case "status" -> handleGraceStatus(sender);
            default -> handleGraceStatus(sender);
        }
    }

    private void handleAdminEnd(CommandSender sender, String[] args) {
        MessageManager msg = plugin.getMessageManager();
        if (args.length < 3) {
            handleEndStatus(sender);
            return;
        }
        String sub = args[2].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "unlock", "open", "enable" -> {
                plugin.getEndUnlockManager().forceUnlock(true);
                msg.send(sender, "admin.end-unlocked");
            }
            case "lock", "close", "disable" -> {
                plugin.getEndUnlockManager().forceLock();
                msg.send(sender, "admin.end-locked");
            }
            case "reset", "schedule" -> {
                plugin.getEndUnlockManager().resetSchedule();
                String lang = msg.resolveLanguage(sender);
                msg.send(sender, "admin.end-reset",
                        "{date}", plugin.getEndUnlockManager().formatUnlockDate(lang));
            }
            default -> handleEndStatus(sender);
        }
    }

    private void handleAdminToken(CommandSender sender, String[] args) {
        MessageManager msg = plugin.getMessageManager();
        if (args.length < 3) {
            sender.sendMessage(msg.parse("<yellow>/e admin token <player> [amount]</yellow>"));
            return;
        }
        Player target = Bukkit.getPlayerExact(args[2]);
        if (target == null) {
            msg.send(sender, "common.player-not-found", "{player}", args[2]);
            return;
        }
        int amount = 1;
        if (args.length >= 4) {
            try {
                amount = Math.max(1, Math.min(64, Integer.parseInt(args[3])));
            } catch (NumberFormatException e) {
                msg.send(sender, "common.invalid-number", "{value}", args[3]);
                return;
            }
        }
        String targetLang = msg.resolveLanguage(target);
        for (int i = 0; i < amount; i++) {
            ItemStack token = plugin.getDeathTokenManager().createToken(targetLang);
            Map<Integer, ItemStack> overflow = target.getInventory().addItem(token);
            for (ItemStack leftover : overflow.values()) {
                target.getWorld().dropItemNaturally(target.getLocation(), leftover);
            }
        }
        msg.send(sender, "admin.token-given",
                "{amount}", String.valueOf(amount),
                "{player}", target.getName());
    }

    private void handleAdminLifesteal(CommandSender sender, String[] args) {
        MessageManager msg = plugin.getMessageManager();
        if (args.length < 4) {
            sender.sendMessage(msg.parse("<yellow>/e admin lifesteal <get|set|reset> <player> [hearts]</yellow>"));
            return;
        }
        String mode = args[2].toLowerCase(Locale.ROOT);
        OfflinePlayer target = Bukkit.getOfflinePlayer(args[3]);
        if (!target.hasPlayedBefore() && !target.isOnline()) {
            msg.send(sender, "common.player-not-found", "{player}", args[3]);
            return;
        }
        UUID uuid = target.getUniqueId();
        String name = target.getName() != null ? target.getName() : args[3];

        switch (mode) {
            case "get" -> {
                double health = plugin.getLifestealHandler().getTargetMaxHealth(uuid);
                double mod = plugin.getLifestealHandler().getModifier(uuid);
                msg.send(sender, "admin.lifesteal-get",
                        "{player}", name,
                        "{hearts}", String.format("%.1f", health / 2.0),
                        "{health}", String.format("%.1f", health),
                        "{mod}", String.format("%+.1f", mod));
            }
            case "set" -> {
                if (args.length < 5) {
                    msg.send(sender, "common.invalid-number", "{value}", "");
                    return;
                }
                try {
                    double hearts = Double.parseDouble(args[4]);
                    plugin.getLifestealHandler().setTargetMaxHealth(uuid, hearts * 2.0);
                    double actual = plugin.getLifestealHandler().getTargetMaxHealth(uuid);
                    msg.send(sender, "admin.lifesteal-set",
                            "{player}", name,
                            "{hearts}", String.format("%.1f", actual / 2.0),
                            "{health}", String.format("%.1f", actual));
                } catch (NumberFormatException e) {
                    msg.send(sender, "common.invalid-number", "{value}", args[4]);
                }
            }
            case "reset" -> {
                plugin.getLifestealHandler().reset(uuid);
                msg.send(sender, "admin.lifesteal-reset", "{player}", name);
            }
            case "recover" -> handleLifestealRecover(sender, target, name, args.length >= 5 ? args[4] : null);
            default -> sender.sendMessage(msg.parse("<yellow>/e admin lifesteal <get|set|reset|recover> <player> [hearts]</yellow>"));
        }
    }

    private void handleLifestealRecover(CommandSender sender, OfflinePlayer target, String name, String heartsArg) {
        MessageManager msg = plugin.getMessageManager();
        double heartsToRecover = 1.0;
        if (heartsArg != null) {
            try {
                heartsToRecover = Double.parseDouble(heartsArg);
                if (heartsToRecover <= 0) {
                    msg.send(sender, "common.invalid-number", "{value}", heartsArg);
                    return;
                }
            } catch (NumberFormatException e) {
                msg.send(sender, "common.invalid-number", "{value}", heartsArg);
                return;
            }
        }
        double actual = plugin.getLifestealHandler().recoverHearts(target.getUniqueId(), heartsToRecover);
        msg.send(sender, "admin.lifesteal-recovered",
                "{player}", name,
                "{added}", String.format("%.1f", heartsToRecover),
                "{hearts}", String.format("%.1f", actual / 2.0),
                "{health}", String.format("%.1f", actual));
    }

    private void handleAdminDebug(CommandSender sender, String[] args) {
        MessageManager msg = plugin.getMessageManager();
        if (args.length >= 3 && args[2].equalsIgnoreCase("chestdrop")) {
            boolean nextState;
            if (args.length >= 4) {
                String mode = args[3].toLowerCase(Locale.ROOT);
                switch (mode) {
                    case "on", "100", "true", "force" -> nextState = true;
                    case "off", "normal", "reset", "false" -> nextState = false;
                    default -> {
                        sender.sendMessage(msg.parse("<yellow>/e admin debug chestdrop <on|off></yellow>"));
                        return;
                    }
                }
            } else {
                nextState = !plugin.getDeathTokenManager().isDebugForceChestDrop();
            }
            plugin.getDeathTokenManager().setDebugForceChestDrop(nextState);
            if (nextState) {
                sender.sendMessage(msg.parse("<#86efac>✦ Debug Chest Drop override <white>ON (100%)</white> — structure chests will always drop a Death Safe Token until turned off or restarted.</#86efac>"));
            } else {
                double pct = plugin.getConfigManager().getDeathTokenChestDropChance() * 100.0;
                sender.sendMessage(msg.parse("<#fde68a>✦ Debug Chest Drop override <white>OFF</white> — restored normal rate (<white>"
                        + String.format(Locale.ROOT, "%.2f%%", pct) + "</white>).</#fde68a>"));
            }
            return;
        }
        if (args.length >= 3 && args[2].equalsIgnoreCase("schedule")) {
            handleAdminSchedule(sender, args, 3);
            return;
        }
        if (args.length >= 3 && args[2].equalsIgnoreCase("recover")) {
            if (args.length < 4) {
                sender.sendMessage(msg.parse("<yellow>/e admin debug recover <player> [hearts]</yellow>"));
                return;
            }
            OfflinePlayer target = Bukkit.getOfflinePlayer(args[3]);
            if (!target.hasPlayedBefore() && !target.isOnline()) {
                msg.send(sender, "common.player-not-found", "{player}", args[3]);
                return;
            }
            String name = target.getName() != null ? target.getName() : args[3];
            handleLifestealRecover(sender, target, name, args.length >= 5 ? args[4] : null);
            return;
        }
        String nextDaily = plugin.getEventManager().getNextScheduledTrigger().format(TIME_FMT);
        String graceState;
        if (plugin.getGracePeriodManager().isActive()) {
            graceState = "ACTIVE (" + msg.formatDuration("en", plugin.getGracePeriodManager().getRemainingMillis()) + " uptime left)";
        } else if (plugin.getGracePeriodManager().isPendingFirstJoin()) {
            graceState = "ARMED (waiting for first player join)";
        } else {
            graceState = "INACTIVE";
        }
        String activeEvents = plugin.getEventManager().hasActiveEvents()
                ? plugin.getEventManager().formatActiveEvents("en") + " (" +
                        msg.formatDuration("en", plugin.getEventManager().getRemainingMillis()) + " left)"
                : "NONE";
        var dbgSched = plugin.getEventManager().getDebugSchedule();
        String dbgSchedState = dbgSched != null
                ? "ON (interval " + (dbgSched.getIntervalMs() / 1000L) + "s, dur " + (dbgSched.getDurationMs() / 1000L) + "s)"
                : "OFF (Production Daily 00:00)";

        sender.sendMessage(msg.parse("<gradient:#fbbf24:#f59e0b><bold>✦ Shifts Debug</bold></gradient>"));
        sender.sendMessage(msg.parse("  <#475569>▸</#475569> <#94a3b8>Timezone:</#94a3b8> <white>" + plugin.getConfigManager().getTimezone() + "</white>"));
        sender.sendMessage(msg.parse("  <#475569>▸</#475569> <#94a3b8>Next Trigger:</#94a3b8> <white>" + nextDaily + "</white>"));
        sender.sendMessage(msg.parse("  <#475569>▸</#475569> <#94a3b8>Schedule Mode:</#94a3b8> <white>" + dbgSchedState + "</white>"));
        sender.sendMessage(msg.parse("  <#475569>▸</#475569> <#94a3b8>Grace Period:</#94a3b8> <white>" + graceState + "</white>"));
        String endState = plugin.getEndUnlockManager().isEndLocked()
                ? "LOCKED (" + plugin.getEndUnlockManager().formatRemainingOrState("en") + " • " + plugin.getEndUnlockManager().formatUnlockDate("en") + ")"
                : "UNLOCKED";
        sender.sendMessage(msg.parse("  <#475569>▸</#475569> <#94a3b8>The End:</#94a3b8> <white>" + endState + "</white>"));
        sender.sendMessage(msg.parse("  <#475569>▸</#475569> <#94a3b8>Current Daily Event:</#94a3b8> <white>" + activeEvents + "</white>"));
        sender.sendMessage(msg.parse("  <#475569>▸</#475569> <#94a3b8>Previous Events:</#94a3b8> <white>" + plugin.getDataManager().getPreviousEventIds() + "</white>"));
        sender.sendMessage(msg.parse("  <#475569>▸</#475569> <#94a3b8>Tracked Placed Ores:</#94a3b8> <white>" + plugin.getDoubleDropHandler().getTrackedPlacedOreCount() + "</white>"));
        sender.sendMessage(msg.parse("  <#475569>▸</#475569> <#94a3b8>Security Cameras:</#94a3b8> <white>" + plugin.getSecurityCameraManager().getTotalCameraCount() + "</white>"));
        sender.sendMessage(msg.parse("  <#475569>▸</#475569> <#94a3b8>Newbie Protected Online:</#94a3b8> <white>" + plugin.getNewbieProtectionManager().getActiveCount() + "</white>"));
        String chestDropInfo = plugin.getDeathTokenManager().isDebugForceChestDrop()
                ? "100.00% (DEBUG OVERRIDE)"
                : String.format(Locale.ROOT, "%.2f%%", plugin.getConfigManager().getDeathTokenChestDropChance() * 100.0);
        sender.sendMessage(msg.parse("  <#475569>▸</#475569> <#94a3b8>Token Chest Drop:</#94a3b8> <white>" + chestDropInfo + "</white>"));
    }

    private int getServerPauseWhenEmptySeconds() {
        try {
            var method = Bukkit.getServer().getClass().getMethod("getPauseWhenEmptyTime");
            Object val = method.invoke(Bukkit.getServer());
            if (val instanceof Number num) {
                return num.intValue();
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    private boolean looksLikeTimeArg(String s) {
        if (s == null || s.isBlank()) {
            return false;
        }
        String lower = s.trim().toLowerCase(Locale.ROOT);
        return lower.equals("now") || lower.startsWith("+") || lower.contains(":");
    }

    private void handleAdminSchedule(CommandSender sender, String[] args, int subIdx) {
        MessageManager msg = plugin.getMessageManager();
        ZoneId zone = plugin.getConfigManager().getTimezone();
        DateTimeFormatter clockFmt = DateTimeFormatter.ofPattern("HH:mm:ss z");
        int pauseEmpty = getServerPauseWhenEmptySeconds();

        if (args.length <= subIdx || args[subIdx].equalsIgnoreCase("status")) {
            ZonedDateTime nowZ = ZonedDateTime.now(zone);
            var dbg = plugin.getEventManager().getDebugSchedule();
            sender.sendMessage(msg.parse("<gradient:#fbbf24:#f59e0b><bold>✦ Schedule Debug Tool</bold></gradient>"));
            sender.sendMessage(msg.parse("  <#475569>▸</#475569> <#94a3b8>Server Clock:</#94a3b8> <white>" + nowZ.format(clockFmt)
                    + "</white> <#64748b>(" + zone.getId() + ")</#64748b>"));
            if (dbg == null) {
                sender.sendMessage(msg.parse("  <#475569>▸</#475569> <#94a3b8>Mode:</#94a3b8> <#86efac>PRODUCTION</#86efac> <#64748b>(Daily 00:00 -> 24h)</#64748b>"));
                sender.sendMessage(msg.parse("  <#475569>▸</#475569> <#94a3b8>Next Trigger:</#94a3b8> <white>"
                        + plugin.getEventManager().getNextScheduledTrigger().format(TIME_FMT) + "</white>"));
                sender.sendMessage(msg.parse("  <#475569>▸</#475569> <#fde68a>/e admin debug schedule start <HH:mm|HH:mm:ss|now|+Ns|+Nm> [intervalSec=60] [durationSec=35]</#fde68a>"));
            } else {
                long nowMs = System.currentTimeMillis();
                long nextMs = dbg.getNextTriggerEpochMs(nowMs);
                String anchorStr = Instant.ofEpochMilli(dbg.getAnchorEpochMs()).atZone(zone).format(clockFmt);
                String nextStr = Instant.ofEpochMilli(nextMs).atZone(zone).format(clockFmt);
                String inStr = msg.formatDuration("en", Math.max(0L, nextMs - nowMs));
                sender.sendMessage(msg.parse("  <#475569>▸</#475569> <#94a3b8>Mode:</#94a3b8> <#fde68a>DEBUG TEST SCHEDULE ACTIVE</#fde68a> <#64748b>(Discord muted, auto-resets on reboot)</#64748b>"));
                sender.sendMessage(msg.parse("  <#475569>▸</#475569> <#94a3b8>Anchor:</#94a3b8> <white>" + anchorStr
                        + "</white> <#475569>•</#475569> <#94a3b8>Interval:</#94a3b8> <white>" + (dbg.getIntervalMs() / 1000L) + "s"
                        + "</white> <#475569>•</#475569> <#94a3b8>Duration:</#94a3b8> <white>" + (dbg.getDurationMs() / 1000L) + "s</white>"));
                sender.sendMessage(msg.parse("  <#475569>▸</#475569> <#94a3b8>Cycles Triggered:</#94a3b8> <white>" + dbg.getTriggerCount() + "</white>"
                        + (dbg.getLastTriggeredEpochMs() > 0L
                        ? " <#64748b>(last: " + Instant.ofEpochMilli(dbg.getLastTriggeredEpochMs()).atZone(zone).format(clockFmt) + ")</#64748b>"
                        : "")));
                sender.sendMessage(msg.parse("  <#475569>▸</#475569> <#94a3b8>Next Trigger:</#94a3b8> <#7dd3fc>" + nextStr + "</#7dd3fc> <#94a3b8>(in " + inStr + ")</#94a3b8>"));
                if (plugin.getEventManager().getRouletteAnimation().isRunning()) {
                    sender.sendMessage(msg.parse("  <#475569>▸</#475569> <#94a3b8>Roulette:</#94a3b8> <#fde68a>SPINNING NOW</#fde68a>"));
                }
                if (plugin.getEventManager().hasActiveEvents()) {
                    sender.sendMessage(msg.parse("  <#475569>▸</#475569> <#94a3b8>Active Shift:</#94a3b8> <#86efac>"
                            + plugin.getEventManager().formatActiveEvents("en") + "</#86efac> <#94a3b8>("
                            + msg.formatDuration("en", plugin.getEventManager().getRemainingMillis()) + " left)</#94a3b8>"));
                }
                sender.sendMessage(msg.parse("  <#475569>▸</#475569> <#94a3b8>Stop with:</#94a3b8> <white>/e admin debug schedule stop</white>"));
            }
            if (pauseEmpty > 0) {
                sender.sendMessage(msg.parse("  <#fca5a5>⚠ server.properties has pause-when-empty-seconds=" + pauseEmpty
                        + " — Paper pauses ticks when 0 players are online! Set to -1 for empty-server scheduling.</#fca5a5>"));
            }
            return;
        }

        String rawSub = args[subIdx].toLowerCase(Locale.ROOT);
        int timeIdx;
        String action;
        if (looksLikeTimeArg(rawSub)) {
            // Shorthand: /e admin debug schedule 20:25 [intervalSec] [durationSec]
            action = "start";
            timeIdx = subIdx;
        } else {
            action = rawSub;
            timeIdx = subIdx + 1;
        }

        switch (action) {
            case "stop", "off", "reset", "clear" -> {
                plugin.getEventManager().stopDebugSchedule();
                sender.sendMessage(msg.parse("<#86efac>✦ Debug schedule stopped — restored normal production schedule (Daily 00:00 -> 24h).</#86efac>"));
            }
            case "start", "set" -> {
                if (args.length <= timeIdx) {
                    sender.sendMessage(msg.parse("<#fde68a>Usage: /e admin debug schedule start <HH:mm|HH:mm:ss|now|+Ns|+Nm> [intervalSec=60] [durationSec=35]</#fde68a>"));
                    return;
                }
                String timeArg = args[timeIdx].trim().toLowerCase(Locale.ROOT);
                long intervalSec = 60L;
                long durationSec = 35L;
                if (args.length > timeIdx + 1) {
                    try {
                        intervalSec = Long.parseLong(args[timeIdx + 1]);
                    } catch (NumberFormatException e) {
                        msg.send(sender, "common.invalid-number", "{value}", args[timeIdx + 1]);
                        return;
                    }
                }
                if (args.length > timeIdx + 2) {
                    try {
                        durationSec = Long.parseLong(args[timeIdx + 2]);
                    } catch (NumberFormatException e) {
                        msg.send(sender, "common.invalid-number", "{value}", args[timeIdx + 2]);
                        return;
                    }
                }
                if (intervalSec < 20L || durationSec < 10L) {
                    sender.sendMessage(msg.parse("<#fca5a5>✦ Minimum interval is 20s and minimum duration is 10s.</#fca5a5>"));
                    return;
                }
                if (durationSec > intervalSec) {
                    durationSec = intervalSec;
                }

                long anchorMs;
                long nowMs = System.currentTimeMillis();
                ZonedDateTime nowZ = Instant.ofEpochMilli(nowMs).atZone(zone);
                if (timeArg.equals("now")) {
                    anchorMs = nowMs + 5_000L;
                } else if (timeArg.startsWith("+") && timeArg.length() >= 3) {
                    char unit = timeArg.charAt(timeArg.length() - 1);
                    try {
                        long amt = Long.parseLong(timeArg.substring(1, timeArg.length() - 1));
                        long offsetMs = switch (unit) {
                            case 's' -> amt * 1000L;
                            case 'm' -> amt * 60_000L;
                            case 'h' -> amt * 3_600_000L;
                            default -> -1L;
                        };
                        if (offsetMs < 0L) {
                            sender.sendMessage(msg.parse("<#fca5a5>✦ Invalid offset. Use e.g. +10s, +1m, now, or HH:mm (e.g. 20:15).</#fca5a5>"));
                            return;
                        }
                        anchorMs = nowMs + offsetMs;
                    } catch (NumberFormatException e) {
                        sender.sendMessage(msg.parse("<#fca5a5>✦ Invalid offset. Use e.g. +10s, +1m, now, or HH:mm (e.g. 20:15).</#fca5a5>"));
                        return;
                    }
                } else {
                    try {
                        LocalTime targetTime = timeArg.length() <= 5
                                ? LocalTime.parse(timeArg, DateTimeFormatter.ofPattern("H:mm"))
                                : LocalTime.parse(timeArg, DateTimeFormatter.ofPattern("H:mm:ss"));
                        ZonedDateTime target = nowZ.toLocalDate().atTime(targetTime).atZone(zone);
                        long targetMs = target.toInstant().toEpochMilli();
                        // If target is >12h in the past (e.g. specifying 00:01 at 23:59), schedule for tomorrow
                        if (nowMs - targetMs > 12L * 3_600_000L) {
                            target = target.plusDays(1);
                            targetMs = target.toInstant().toEpochMilli();
                        } else if (targetMs + durationSec * 1000L <= nowMs) {
                            // Past today beyond current window: advance by intervalSec to next upcoming cycle
                            long missedCycles = ((nowMs - targetMs) / (intervalSec * 1000L)) + 1L;
                            targetMs += missedCycles * intervalSec * 1000L;
                        }
                        anchorMs = targetMs;
                    } catch (DateTimeParseException e) {
                        sender.sendMessage(msg.parse("<#fca5a5>✦ Invalid time '<white>" + timeArg + "</white>'. Use <white>HH:mm</white>, <white>HH:mm:ss</white>, <white>now</white>, or <white>+15s</white>.</#fca5a5>"));
                        return;
                    }
                }

                String clearedEvent = plugin.getEventManager().startDebugSchedule(anchorMs, intervalSec, durationSec);
                String nowStr = nowZ.format(clockFmt);
                String firstTriggerStr = Instant.ofEpochMilli(anchorMs).atZone(zone).format(clockFmt);
                String waitStr = msg.formatDuration("en", Math.max(0L, anchorMs - System.currentTimeMillis()));
                sender.sendMessage(msg.parse("<#86efac>✦ Debug schedule started!</#86efac> <#cbd5e1>First trigger at <white>"
                        + firstTriggerStr + "</white> (in " + waitStr + "), repeating every <white>"
                        + intervalSec + "s</white> with <white>" + durationSec
                        + "s</white> uptime duration (Discord muted).</#cbd5e1>"));
                sender.sendMessage(msg.parse("  <#64748b>Server clock now: " + nowStr + " (" + zone.getId() + ") • Stop: /e admin debug schedule stop</#64748b>"));
                if (clearedEvent != null) {
                    sender.sendMessage(msg.parse("  <#fde68a>▸ Stopped previously active event (<white>" + clearedEvent
                            + "</white>) so the debug schedule can trigger cleanly.</#fde68a>"));
                }
                if (pauseEmpty > 0) {
                    sender.sendMessage(msg.parse("  <#fca5a5>⚠ Note: pause-when-empty-seconds=" + pauseEmpty
                            + " on this server — stay online or set it to -1 in server.properties to test empty-server triggers.</#fca5a5>"));
                }
            }
            default -> sender.sendMessage(msg.parse("<#fde68a>Usage: /e admin debug schedule <start <HH:mm|now|+15s> [intervalSec] [durationSec]|status|stop></#fde68a>"));
        }
    }

    @EventHandler
    public void onRecipeGuiClick(InventoryClickEvent event) {
        if (event.getInventory().getHolder() instanceof RecipeGuiHolder) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onRecipeGuiDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof RecipeGuiHolder) {
            event.setCancelled(true);
        }
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                                @NotNull String alias, @NotNull String[] args) {
        String cmdName = command.getName().toLowerCase(Locale.ROOT);
        if (cmdName.equals("call")) {
            if (args.length == 1) {
                List<String> opts = new ArrayList<>(List.of("group", "party", "add", "accept", "decline", "end"));
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (!(sender instanceof Player self) || !p.getUniqueId().equals(self.getUniqueId())) {
                        opts.add(p.getName());
                    }
                }
                return filterPrefix(opts, args[0]);
            }
            if (args.length >= 2) {
                String first = args[0].toLowerCase(Locale.ROOT);
                if (!first.equals("accept") && !first.equals("decline") && !first.equals("end") && !first.equals("party")) {
                    Set<String> already = new HashSet<>();
                    for (int i = 0; i < args.length - 1; i++) {
                        already.add(args[i].toLowerCase(Locale.ROOT));
                    }
                    List<String> opts = new ArrayList<>();
                    for (Player p : Bukkit.getOnlinePlayers()) {
                        if ((!(sender instanceof Player self) || !p.getUniqueId().equals(self.getUniqueId()))
                                && !already.contains(p.getName().toLowerCase(Locale.ROOT))) {
                            opts.add(p.getName());
                        }
                    }
                    return filterPrefix(opts, args[args.length - 1]);
                }
            }
            return List.of();
        }
        if (cmdName.equals("text")) {
            if (args.length == 1) {
                return filterPrefix(plugin.getPhoneManager().getKnownPlayerNames(), args[0]);
            }
            return List.of();
        }

        boolean isAdmin = hasAdminPerm(sender);

        if (args.length == 1) {
            List<String> root = new ArrayList<>(List.of("sphone", "call", "text", "notes", "deaths", "dnd", "locator", "voicereminder", "settings", "skills", "party", "parties", "top", "cam", "event", "recipe", "guide", "grace", "end", "newbie", "lang", "help"));
            if (isAdmin) {
                root.add("admin");
            }
            return filterPrefix(root, args[0]);
        }

        if (args.length >= 2 && (args[0].equalsIgnoreCase("call") || args[0].equalsIgnoreCase("dial"))) {
            if (args.length == 2) {
                List<String> opts = new ArrayList<>(List.of("group", "party", "add", "accept", "decline", "end"));
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (!(sender instanceof Player self) || !p.getUniqueId().equals(self.getUniqueId())) {
                        opts.add(p.getName());
                    }
                }
                return filterPrefix(opts, args[1]);
            }
            String sub = args[1].toLowerCase(Locale.ROOT);
            if (!sub.equals("accept") && !sub.equals("decline") && !sub.equals("end") && !sub.equals("party")) {
                Set<String> already = new HashSet<>();
                for (int i = 1; i < args.length - 1; i++) {
                    already.add(args[i].toLowerCase(Locale.ROOT));
                }
                List<String> opts = new ArrayList<>();
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if ((!(sender instanceof Player self) || !p.getUniqueId().equals(self.getUniqueId()))
                            && !already.contains(p.getName().toLowerCase(Locale.ROOT))) {
                        opts.add(p.getName());
                    }
                }
                return filterPrefix(opts, args[args.length - 1]);
            }
            return List.of();
        }

        if (args.length == 2 && (args[0].equalsIgnoreCase("text") || args[0].equalsIgnoreCase("sms") || args[0].equalsIgnoreCase("mail"))) {
            return filterPrefix(plugin.getPhoneManager().getKnownPlayerNames(), args[1]);
        }

        if (args.length == 2 && (args[0].equalsIgnoreCase("notes") || args[0].equalsIgnoreCase("waypoints") || args[0].equalsIgnoreCase("wp"))) {
            return filterPrefix(List.of("add"), args[1]);
        }

        if (args.length == 2 && (args[0].equalsIgnoreCase("skills") || args[0].equalsIgnoreCase("skill"))) {
            return filterPrefix(McMmoGuiBridge.getSkillCommandNames(), args[1]);
        }

        if (args.length == 2 && (args[0].equalsIgnoreCase("top") || args[0].equalsIgnoreCase("leaderboard") || args[0].equalsIgnoreCase("rank") || args[0].equalsIgnoreCase("ranks"))) {
            List<String> opts = new ArrayList<>();
            opts.add("party");
            opts.addAll(McMmoGuiBridge.getSkillCommandNames());
            return filterPrefix(opts, args[1]);
        }

        if (args.length == 2 && (args[0].equalsIgnoreCase("parties") || args[0].equalsIgnoreCase("partytop") || args[0].equalsIgnoreCase("ptop") || args[0].equalsIgnoreCase("partydir") || args[0].equalsIgnoreCase("partylist"))) {
            return filterPrefix(McMmoPartyHelper.getAllPartyNames(), args[1]);
        }

        if (args[0].equalsIgnoreCase("party") || args[0].equalsIgnoreCase("team")) {
            if (args.length == 2) {
                return filterPrefix(List.of("top", "list", "info", "color", "perks"), args[1]);
            }
            if (args.length == 3 && (args[1].equalsIgnoreCase("info") || args[1].equalsIgnoreCase("view") || args[1].equalsIgnoreCase("inspect"))) {
                return filterPrefix(McMmoPartyHelper.getAllPartyNames(), args[2]);
            }
            if (args.length == 3 && (args[1].equalsIgnoreCase("color") || args[1].equalsIgnoreCase("colour") || args[1].equalsIgnoreCase("tag"))) {
                List<String> colors = new ArrayList<>();
                colors.add("reset");
                for (var p : plugin.getPartyStyleManager().getAllPresets()) {
                    colors.add(p.id());
                }
                return filterPrefix(colors, args[2]);
            }
            return List.of();
        }

        if (args[0].equalsIgnoreCase("mcmmo") || args[0].equalsIgnoreCase("mc")) {
            if (args.length == 2) {
                return filterPrefix(List.of("skills", "party", "parties", "top"), args[1]);
            }
            if (args.length == 3 && (args[1].equalsIgnoreCase("top") || args[1].equalsIgnoreCase("leaderboard") || args[1].equalsIgnoreCase("rank"))) {
                List<String> opts = new ArrayList<>();
                opts.add("party");
                opts.addAll(McMmoGuiBridge.getSkillCommandNames());
                return filterPrefix(opts, args[2]);
            }
            return List.of();
        }

        if (args.length == 2 && (args[0].equalsIgnoreCase("newbie") || args[0].equalsIgnoreCase("protect") || args[0].equalsIgnoreCase("protection"))) {
            return filterPrefix(List.of("status", "off"), args[1]);
        }

        if (args.length == 2 && (args[0].equalsIgnoreCase("cam") || args[0].equalsIgnoreCase("camera"))) {
            return filterPrefix(List.of("recipe", "list", "gui", "logs", "rename", "upgrade", "remove", "webhook", "allies"), args[1]);
        }

        if ((args[0].equalsIgnoreCase("cam") || args[0].equalsIgnoreCase("camera"))
                && (args[1].equalsIgnoreCase("rename") || args[1].equalsIgnoreCase("name"))
                && sender instanceof Player player) {
            if (args.length == 3) {
                List<String> suggestions = new ArrayList<>();
                suggestions.add("reset");
                String partyName = McMmoPartyHelper.getPartyName(player);
                if (partyName != null && !partyName.isBlank()) {
                    for (CameraRecord cam : plugin.getSecurityCameraManager().getCamerasForParty(partyName)) {
                        suggestions.add(cam.getId());
                    }
                }
                return filterPrefix(suggestions, args[2]);
            }
            if (args.length == 4 && plugin.getSecurityCameraManager().getCameraById(args[2]) != null) {
                return filterPrefix(List.of("reset"), args[3]);
            }
            return List.of();
        }

        if ((args[0].equalsIgnoreCase("cam") || args[0].equalsIgnoreCase("camera"))
                && args[1].equalsIgnoreCase("allies")) {
            if (args.length == 3) {
                return filterPrefix(List.of("ignore", "notify"), args[2]);
            }
            return List.of();
        }

        if ((args[0].equalsIgnoreCase("cam") || args[0].equalsIgnoreCase("camera"))
                && (args[1].equalsIgnoreCase("webhook") || args[1].equalsIgnoreCase("settings"))) {
            if (args.length == 3) {
                return filterPrefix(List.of("status", "set", "clear", "mode", "allies", "test"), args[2]);
            }
            if (args.length == 4 && args[2].equalsIgnoreCase("mode")) {
                return filterPrefix(List.of("dm", "webhook", "both"), args[3]);
            }
            if (args.length == 4 && args[2].equalsIgnoreCase("allies")) {
                return filterPrefix(List.of("ignore", "notify"), args[3]);
            }
            return List.of();
        }

        if (args.length == 3 && (args[0].equalsIgnoreCase("cam") || args[0].equalsIgnoreCase("camera"))
                && (args[1].equalsIgnoreCase("remove") || args[1].equalsIgnoreCase("delete"))
                && sender instanceof Player player) {
            String partyName = McMmoPartyHelper.getPartyName(player);
            List<CameraRecord> removable = (partyName != null && McMmoPartyHelper.isPartyLeader(player.getUniqueId(), partyName))
                    ? plugin.getSecurityCameraManager().getCamerasForParty(partyName)
                    : plugin.getSecurityCameraManager().getCamerasPlacedBy(player.getUniqueId());
            List<String> ids = removable.stream().map(CameraRecord::getId).toList();
            return filterPrefix(ids, args[2]);
        }

        if (args.length == 2 && args[0].equalsIgnoreCase("lang")) {
            return filterPrefix(List.of("en", "zh", "auto"), args[1]);
        }

        if (args[0].equalsIgnoreCase("admin") && isAdmin) {
            if (args.length == 2) {
                return filterPrefix(List.of("spin", "start", "stop", "grace", "end", "newbie", "token", "lifesteal", "schedule", "banannounce", "staffalert", "cosmetics", "discordage", "reload", "debug"), args[1]);
            }
            String adminSub = args[1].toLowerCase(Locale.ROOT);
            if (args.length == 3) {
                return switch (adminSub) {
                    case "start" -> filterPrefix(Arrays.stream(EventType.values()).map(EventType::getId).toList(), args[2]);
                    case "grace" -> filterPrefix(List.of("start", "stop", "set", "status"), args[2]);
                    case "end" -> filterPrefix(List.of("status", "unlock", "lock", "reset"), args[2]);
                    case "newbie" -> filterPrefix(List.of("give", "off"), args[2]);
                    case "token", "banannounce", "staffalert", "clientalert" -> null; // Bukkit online player completion
                    case "cosmetics", "mastery" -> filterPrefix(List.of("unlockall", "finisher", "demo"), args[2]);
                    case "discordage", "agegate" -> filterPrefix(List.of("status", "check", "bypass"), args[2]);
                    case "lifesteal" -> filterPrefix(List.of("get", "set", "reset", "recover"), args[2]);
                    case "schedule" -> filterPrefix(List.of("start", "status", "stop"), args[2]);
                    case "debug" -> filterPrefix(List.of("schedule", "recover", "chestdrop"), args[2]);
                    default -> List.of();
                };
            }
            if (args.length == 4) {
                if (adminSub.equals("discordage") || adminSub.equals("agegate")) {
                    if (args[2].equalsIgnoreCase("bypass")) {
                        return filterPrefix(List.of("add", "remove", "list"), args[3]);
                    }
                    if (args[2].equalsIgnoreCase("check")) {
                        return null;
                    }
                }
                if (adminSub.equals("start")) {
                    return filterPrefix(Arrays.stream(EventType.values()).map(EventType::getId).toList(), args[3]);
                }
                if (adminSub.equals("debug") && args[2].equalsIgnoreCase("schedule")) {
                    return filterPrefix(List.of("start", "status", "stop"), args[3]);
                }
                if (adminSub.equals("schedule") && args[2].equalsIgnoreCase("start")) {
                    String nextMin = ZonedDateTime.now(plugin.getConfigManager().getTimezone()).plusMinutes(1)
                            .format(DateTimeFormatter.ofPattern("HH:mm"));
                    return filterPrefix(List.of("now", "+10s", "+30s", nextMin), args[3]);
                }
                if (adminSub.equals("debug") && args[2].equalsIgnoreCase("chestdrop")) {
                    return filterPrefix(List.of("on", "off"), args[3]);
                }
                if (adminSub.equals("lifesteal") || adminSub.equals("newbie") || (adminSub.equals("debug") && args[2].equalsIgnoreCase("recover"))) {
                    return null; // player names
                }
            }
            if (args.length == 5) {
                if (adminSub.equals("start")) {
                    return filterPrefix(Arrays.stream(EventType.values()).map(EventType::getId).toList(), args[4]);
                }
                if (adminSub.equals("debug") && args[2].equalsIgnoreCase("schedule") && args[3].equalsIgnoreCase("start")) {
                    String nextMin = ZonedDateTime.now(plugin.getConfigManager().getTimezone()).plusMinutes(1)
                            .format(DateTimeFormatter.ofPattern("HH:mm"));
                    return filterPrefix(List.of("now", "+10s", "+30s", nextMin), args[4]);
                }
                if (adminSub.equals("schedule") && args[2].equalsIgnoreCase("start")) {
                    return filterPrefix(List.of("60", "90", "120"), args[4]);
                }
            }
            if (args.length == 6) {
                if (adminSub.equals("debug") && args[2].equalsIgnoreCase("schedule") && args[3].equalsIgnoreCase("start")) {
                    return filterPrefix(List.of("60", "90", "120"), args[5]);
                }
                if (adminSub.equals("schedule") && args[2].equalsIgnoreCase("start")) {
                    return filterPrefix(List.of("30", "35", "45"), args[5]);
                }
            }
            if (args.length == 7 && adminSub.equals("debug") && args[2].equalsIgnoreCase("schedule") && args[3].equalsIgnoreCase("start")) {
                return filterPrefix(List.of("30", "35", "45"), args[6]);
            }
        }
        return List.of();
    }

    private List<String> filterPrefix(List<String> options, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        List<String> matches = new ArrayList<>();
        for (String opt : options) {
            if (opt.toLowerCase(Locale.ROOT).startsWith(lower)) {
                matches.add(opt);
            }
        }
        return matches;
    }

    private static final class RecipeGuiHolder implements InventoryHolder {
        @Override
        public @NotNull Inventory getInventory() {
            return Bukkit.createInventory(this, 9);
        }
    }
}
