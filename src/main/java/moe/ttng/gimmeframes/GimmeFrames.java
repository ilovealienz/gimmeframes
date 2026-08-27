package moe.ttng.gimmeframes;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.LiteralMessage;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import io.papermc.paper.command.brigadier.argument.resolvers.selector.PlayerSelectorArgumentResolver;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.BlockCommandSender;
import org.bukkit.command.CommandSender;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class GimmeFrames extends JavaPlugin implements Listener {

    /** 36 slots * 64 — one full inventory. Nothing is ever given beyond this. */
    private static final int MAX_AMOUNT = 2304;

    /** Cap on a single side of a grid — 64x64 would be 4096 frames anyway. */
    private static final int MAX_SIDE = 64;

    /** Per-player rate limit. Stops command-block loops from being useful. */
    private static final long COOLDOWN_MS = 2000L;

    private static final String PERM_USE = "gimmeframes.use";
    private static final String PERM_OTHER = "gimmeframes.other";

    private static final SimpleCommandExceptionType SIDE_TOO_BIG = new SimpleCommandExceptionType(
            new LiteralMessage("Each side of a grid must be between 1 and " + MAX_SIDE));

    /** Main-thread only: commands never run async, so a plain HashMap is fine. */
    private final Map<UUID, Long> lastUse = new HashMap<>();

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);

        this.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            event.registrar().register(
                    Commands.literal("gimmeframes")
                            .requires(source -> source.getSender().hasPermission(PERM_USE))
                            // /gimmeframes
                            .executes(ctx -> give(ctx, 1, false, null))
                            // /gimmeframes glow [target]
                            .then(Commands.literal("glow")
                                    .executes(ctx -> give(ctx, 1, true, null))
                                    .then(targetArg(c -> 1, true)))
                            // /gimmeframes <amount> ...
                            .then(Commands.argument("amount", IntegerArgumentType.integer(1, MAX_AMOUNT))
                                    // /gimmeframes <amount> [glow] [target]
                                    .executes(ctx -> give(ctx, amount(ctx), false, null))
                                    .then(Commands.literal("glow")
                                            .executes(ctx -> give(ctx, amount(ctx), true, null))
                                            .then(targetArg(GimmeFrames::amount, true)))
                                    // /gimmeframes <amount> <height> [glow] [target]
                                    // Sits before the target node so a bare number is
                                    // always read as a height, never as a player name.
                                    .then(Commands.argument("height", IntegerArgumentType.integer(1, MAX_SIDE))
                                            .executes(ctx -> give(ctx, area(ctx), false, null))
                                            .then(Commands.literal("glow")
                                                    .executes(ctx -> give(ctx, area(ctx), true, null))
                                                    .then(targetArg(GimmeFrames::area, true)))
                                            .then(targetArg(GimmeFrames::area, false)))
                                    .then(targetArg(GimmeFrames::amount, false)))
                            .build(),
                    "Give yourself item frames",
                    List.of("gmf")
            );
        });
    }

    @EventHandler
    public void onQuit(final PlayerQuitEvent event) {
        lastUse.remove(event.getPlayer().getUniqueId()); // keeps the map from growing forever
    }

    /** Like ToIntFunction, but allowed to reject the input the way Brigadier does. */
    @FunctionalInterface
    private interface AmountFn {
        int apply(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException;
    }

    /** The trailing [target] node, shared by every branch. */
    private ArgumentBuilder<CommandSourceStack, ?> targetArg(
            final AmountFn amount, final boolean glow) {
        return Commands.argument("target", ArgumentTypes.player())
                .requires(source -> source.getSender().hasPermission(PERM_OTHER))
                .executes(ctx -> {
                    final Player target = ctx.getArgument("target", PlayerSelectorArgumentResolver.class)
                            .resolve(ctx.getSource())
                            .getFirst();
                    return give(ctx, amount.apply(ctx), glow, target);
                });
    }

    private static int amount(final CommandContext<CommandSourceStack> ctx) {
        return IntegerArgumentType.getInteger(ctx, "amount");
    }

    /**
     * amount * height, e.g. /gmf 4 4 -> 16 frames for a 4x4 wall.
     *
     * <p>The first argument is ranged 1-{@value #MAX_AMOUNT} because it doubles as a
     * plain amount, so when it is used as a grid side it has to be re-checked here.
     */
    private static int area(final CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        final int width = amount(ctx);
        if (width > MAX_SIDE) {
            throw SIDE_TOO_BIG.create();
        }
        return width * IntegerArgumentType.getInteger(ctx, "height");
    }

    private int give(final CommandContext<CommandSourceStack> ctx,
                     final int requested,
                     final boolean glow,
                     final Player explicitTarget) throws CommandSyntaxException {
        final CommandSender sender = ctx.getSource().getSender();

        // Command blocks are implicitly op, so permissions do not gate them.
        // A repeating block calling this every tick is the obvious abuse case.
        if (sender instanceof BlockCommandSender) {
            sender.sendMessage(Component.text(
                    "GimmeFrames cannot be run from a command block.", NamedTextColor.RED));
            return 0;
        }

        // 4x4 is fine; 2304x64 is not. The argument ranges cannot catch the product.
        if (requested > MAX_AMOUNT) {
            sender.sendMessage(Component.text(
                    "That is " + requested + " frames — the limit is " + MAX_AMOUNT + ".", NamedTextColor.RED));
            return 0;
        }

        Player target = explicitTarget;
        if (target == null) {
            // getExecutor() is the entity actually running the command, so this still
            // does the right thing under /execute as <player> run gmf ...
            if (ctx.getSource().getExecutor() instanceof Player self) {
                target = self;
            } else {
                sender.sendMessage(Component.text(
                        "Console needs a target: /gimmeframes <amount> [glow] <player>", NamedTextColor.RED));
                return 0;
            }
        }

        if (sender instanceof Player actor && !onCooldown(actor).isEmpty()) {
            actor.sendMessage(Component.text(
                    "Slow down — try again in " + onCooldown(actor) + ".", NamedTextColor.RED));
            return 0;
        }

        final Material material = glow ? Material.GLOW_ITEM_FRAME : Material.ITEM_FRAME;
        final int stackSize = material.getMaxStackSize();

        // Only ever hand over what actually fits. Leftovers are NOT dropped:
        // dropped stacks are entities, and entities are how you lag a chunk out.
        final int free = freeSpaceFor(target, material, requested);
        final int giving = Math.min(requested, free);

        if (giving <= 0) {
            sender.sendMessage(Component.text("No room in that inventory.", NamedTextColor.RED));
            return 0;
        }

        final List<ItemStack> stacks = new ArrayList<>();
        for (int remaining = giving; remaining > 0; remaining -= stackSize) {
            stacks.add(new ItemStack(material, Math.min(remaining, stackSize)));
        }
        target.getInventory().addItem(stacks.toArray(new ItemStack[0]));

        if (sender instanceof Player actor) {
            lastUse.put(actor.getUniqueId(), System.currentTimeMillis());
        }

        final String noun = glow ? " glow item frames" : " item frames";
        Component message = Component.text("Gave ", NamedTextColor.GRAY)
                .append(Component.text(giving, NamedTextColor.AQUA))
                .append(Component.text(noun + ".", NamedTextColor.GRAY));
        if (giving < requested) {
            message = message.append(Component.text(
                    " (" + (requested - giving) + " did not fit)", NamedTextColor.YELLOW));
        }
        target.sendMessage(message);
        target.playSound(target, Sound.ENTITY_ITEM_PICKUP, 0.6f, 1.4f);

        if (!target.equals(sender)) {
            sender.sendMessage(Component.text("Gave ", NamedTextColor.GRAY)
                    .append(Component.text(giving, NamedTextColor.AQUA))
                    .append(Component.text(noun + " to ", NamedTextColor.GRAY))
                    .append(Component.text(target.getName(), NamedTextColor.AQUA)));
        }

        // Paper trail: on a shared server you want to know who conjured 2304 frames.
        getSLF4JLogger().info("{} gave {}{} to {}",
                sender.getName(), giving, noun, target.getName());

        return Command.SINGLE_SUCCESS;
    }

    /** Empty string when off cooldown, otherwise a human-readable remainder. */
    private String onCooldown(final Player player) {
        final Long last = lastUse.get(player.getUniqueId());
        if (last == null) {
            return "";
        }
        final long remaining = COOLDOWN_MS - (System.currentTimeMillis() - last);
        return remaining <= 0 ? "" : String.format("%.1fs", remaining / 1000.0);
    }

    /**
     * How many of {@code material} the player can actually take, counting empty slots
     * and room left on partial stacks. Stops early once we have enough.
     */
    private static int freeSpaceFor(final Player player, final Material material, final int wanted) {
        final int stackSize = material.getMaxStackSize();
        int space = 0;

        for (final ItemStack slot : player.getInventory().getStorageContents()) {
            if (slot == null || slot.getType().isAir()) {
                space += stackSize;
            } else if (slot.getType() == material && slot.getAmount() < stackSize) {
                space += stackSize - slot.getAmount();
            }
            if (space >= wanted) {
                return wanted;
            }
        }
        return space;
    }
}
