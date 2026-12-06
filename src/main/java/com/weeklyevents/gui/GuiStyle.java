package com.weeklyevents.gui;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Shared visual styling, Unicode Small Caps helpers, and verified Mojang CDN 3D player heads.
 */
public final class GuiStyle {

    public static final String DIVIDER = "<#334155><strikethrough>                         </strikethrough></#334155>";

    // Verified 200 OK textures.minecraft.net custom 3D player head values
    public static final String HEAD_TROPHY = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvZTM0YTU5MmE3OTM5N2E4ZGYzOTk3YzQzMDkxNjk0ZmMyZmI3NmM4ODNhNzZjY2U4OWYwMjI3ZTVjOWYxZGZlIn19fQ==";
    public static final String HEAD_CROWN = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNWE0ZThmNmI5YWYxMTVlNmM2ODljY2I4ODEzNjcyZWQ0MTNlNzc1NzE1YWE1NTcxY2FjNDZmMjVlYTE0YzY0YSJ9fX0=";
    public static final String HEAD_GLOBE = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvYjFkZDRmZTRhNDI5YWJkNjY1ZGZkYjNlMjEzMjFkNmVmYTZhNmI1ZTdiOTU2ZGI5YzVkNTljOWVmYWIyNSJ9fX0=";
    public static final String HEAD_ENVELOPE = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvYzcwNWU2OTI5M2UzMmFmMWQ2ODZlMzcwMTIxNTBiOTc5NDFhZjE4ZWEwNGQwYWJhYzdlNjIxYWUyMjdiMTI4NSJ9fX0=";
    public static final String HEAD_CHAT = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvY2QwMDA3MzExZjY1ODk0NTg2Nzg4NDk0NTcyMmE0MzBjNTI3ZjMyMjNiOTA5NjEyZTQ1ZDAzMjA4OTZlYWU5YSJ9fX0=";
    public static final String HEAD_LOCK = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvZmJmNDZiZjM5ZGZjNzE4ZTdlYTMxZGI0MzQ3N2ZjNmI3ZGNhNTg4ZmUwYTc4OTFkNDgxYzVkZGE5ZTE2ZjUyMCJ9fX0=";
    public static final String HEAD_PLUS = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNWZmMzE0MzFkNjQ1ODdmZjZlZjk4YzA2NzU4MTA2ODFmOGMxM2JmOTZmNTFkOWNiMDdlZDc4NTJiMmZmZDEifX19";
    public static final String HEAD_CAMERA = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNmE2ZTU5NzIzN2YyMjA5MjY4Y2RiOWRiZTM2ZTZmNjMzNjA2NjJjNTk1ZTZiYWUwYzJhNjRkZTBkYzI0NDMzOSJ9fX0=";
    public static final String HEAD_CHEST_GOLD = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvOWM5NmJlNzg4NmViN2RmNzU1MjVhMzYzZTVmNTQ5NjI2YzIxMzg4ZjBmZGE5ODhhNmU4YmY0ODdhNTMifX19";

    private static final String SMALL_CAPS_MAP = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡxʏᴢ";

    private GuiStyle() {
    }

    /**
     * Creates a 3D custom textured Player Head using Paper's PlayerProfile API (works on both online & offline servers).
     */
    public static ItemStack createTexturedHead(String base64Texture) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        if (meta != null && base64Texture != null && !base64Texture.isBlank()) {
            try {
                UUID deterministicId = UUID.nameUUIDFromBytes(("s3head:" + base64Texture).getBytes(StandardCharsets.UTF_8));
                PlayerProfile profile = Bukkit.createProfile(deterministicId);
                profile.setProperty(new ProfileProperty("textures", base64Texture));
                meta.setPlayerProfile(profile);
                head.setItemMeta(meta);
            } catch (Throwable ignored) {
            }
        }
        return head;
    }

    /**
     * Converts ASCII letters (A-Z / a-z) to crisp Unicode Small Caps while preserving
     * digits, CJK characters, punctuation, and MiniMessage tags (<...>).
     */
    public static String sc(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(input.length());
        boolean inTag = false;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '<') {
                inTag = true;
                out.append(c);
                continue;
            }
            if (c == '>') {
                inTag = false;
                out.append(c);
                continue;
            }
            if (inTag) {
                out.append(c);
                continue;
            }
            if (c >= 'a' && c <= 'z') {
                out.append(SMALL_CAPS_MAP.charAt(c - 'a'));
            } else if (c >= 'A' && c <= 'Z') {
                out.append(SMALL_CAPS_MAP.charAt(c - 'A'));
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    public static String title(String raw, boolean zh) {
        return "<#1e293b>" + (zh ? raw : sc(raw)) + "</#1e293b>";
    }

    public static String label(String en, String zhText, boolean zh) {
        return "<#94a3b8>" + (zh ? zhText : sc(en)) + "</#94a3b8>";
    }

    public static String section(String en, String zhText, boolean zh) {
        return "<#64748b>" + (zh ? zhText : sc(en)) + "</#64748b>";
    }

    public static String action(String en, String zhText, boolean zh) {
        return "<#fde68a>▸ " + (zh ? zhText : sc(en)) + "</#fde68a>";
    }

    public static String subAction(String en, String zhText, boolean zh) {
        return "<#64748b>▸ " + (zh ? zhText : sc(en)) + "</#64748b>";
    }

    public static String lockRow(boolean unlocked, String prefix, String text) {
        if (unlocked) {
            return "<#4ade80>✔ " + sc(prefix) + " <white>" + text + "</white></#4ade80>";
        }
        return "<#64748b>🔒 " + sc(prefix) + " <strikethrough>" + text + "</strikethrough></#64748b>";
    }
}
