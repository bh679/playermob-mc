package games.brennan.playermob.player;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import games.brennan.playermob.entity.PlayerMobEntity;
import games.brennan.playermob.menu.PlayerMobMenu;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * {@code /playermob edit name [text]} and {@code /playermob edit skin <player>}: the two edits of
 * the Creative player mob screen that carry text. The screen's other controls ride the vanilla
 * container-button channel, which only carries a number, and the mod has no packets of its own
 * (three loaders), so the screen sends these as commands instead.
 *
 * <p>Both act on the mob whose screen the sender has open, and only in Creative, the same rule
 * the buttons follow ({@code PlayerMobMenu.clickMenuButton}). Typed by hand with no screen open
 * they do nothing but say so.</p>
 */
public final class PlayerMobEditCommand {

    /** Longest name the screen's box accepts; the command clips to it as well. */
    public static final int MAX_NAME_LENGTH = 48;

    private PlayerMobEditCommand() {
    }

    static LiteralArgumentBuilder<CommandSourceStack> tree() {
        return Commands.literal("edit")
            .then(Commands.literal("name")
                .executes(ctx -> name(ctx, ""))
                .then(Commands.argument("text", StringArgumentType.greedyString())
                    .executes(ctx -> name(ctx, StringArgumentType.getString(ctx, "text")))))
            .then(Commands.literal("skin")
                .then(Commands.argument("player", StringArgumentType.word())
                    .executes(ctx -> skin(ctx, StringArgumentType.getString(ctx, "player")))));
    }

    private static int name(CommandContext<CommandSourceStack> ctx, String text) {
        PlayerMobEntity mob = openMob(ctx);
        if (mob == null) {
            return 0;
        }
        mob.setEditorName(clip(text));
        return 1;
    }

    private static int skin(CommandContext<CommandSourceStack> ctx, String player) {
        PlayerMobEntity mob = openMob(ctx);
        if (mob == null) {
            return 0;
        }
        CommandSourceStack source = ctx.getSource();
        mob.applyEditorSkinName(player, found -> {
            if (!found) {
                source.sendFailure(Component.literal("No skin found for " + player));
            }
        });
        return 1;
    }

    /** The mob whose screen the sender has open in Creative, or {@code null} after saying why not. */
    private static PlayerMobEntity openMob(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player != null && player.isCreative()
                && player.containerMenu instanceof PlayerMobMenu menu && menu.getMob() != null) {
            return menu.getMob();
        }
        ctx.getSource().sendFailure(Component.literal("Open a player mob's screen in Creative first"));
        return null;
    }

    static String clip(String text) {
        String trimmed = text == null ? "" : text.trim();
        return trimmed.length() <= MAX_NAME_LENGTH ? trimmed : trimmed.substring(0, MAX_NAME_LENGTH);
    }
}
