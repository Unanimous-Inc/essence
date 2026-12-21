package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.IUser;
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import com.google.common.collect.ImmutableList;
import org.bukkit.GameMode;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class Commandgamemode extends EssenceLoopCommand {

    /** Set by a change this sender may not make, so the run throws no charge once the loop is done. */
    private boolean refusedChange;

    private final List<String> STANDARD_OPTIONS = ImmutableList.of("creative", "survival", "adventure", "spectator", "toggle");

    public Commandgamemode() {
        super("gamemode");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length == 0) {
            throw new NotEnoughArgumentsException();
        } else if (args.length == 1) {
            this.loopGameModeChange(server, sender, args[0], commandLabel);
        } else if (args.length == 2) {
            this.loopGameModeChange(server, sender, args[1], args[0]);
        } else {
            // Beyond <mode> <player> there is no shape, and this branch used to return without a word.
            throw new NotEnoughArgumentsException();
        }
    }

    @Override
    protected void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        GameMode gameMode;
        if (args.length == 0) {
            gameMode = matchGameMode(commandLabel);
        } else if (args.length > 1 && args[1].trim().length() > 2) {
            if (!user.isAuthorized("essence.gamemode.others")) {
                // Falling through applied the mode to the sender: /gamemode creative Somebody made the player who
                // typed it creative and left the player they named untouched.
                throw new TranslatableException("noPerm", "essence.gamemode.others");
            }
            this.loopGameModeChange(server, user.getSource(), args[1], args[0].toLowerCase(Locale.ENGLISH));
            return;
        } else {
            try {
                gameMode = matchGameMode(args[0].toLowerCase(Locale.ENGLISH));
            } catch (final NotEnoughArgumentsException e) {
                if (user.isAuthorized("essence.gamemode.others")) {
                    this.loopGameModeChange(server, user.getSource(), args[0], commandLabel);
                    return;
                }
                throw new NotEnoughArgumentsException();
            }
        }

        if (gameMode == null) {
            gameMode = user.getBase().getGameMode() == GameMode.SURVIVAL ? GameMode.CREATIVE : user.getBase().getGameMode() == GameMode.CREATIVE ? GameMode.ADVENTURE : GameMode.SURVIVAL;
        }

        if (isProhibitedChange(user, gameMode)) {
            user.sendTl("cantGamemode", user.playerTl(gameMode.toString().toLowerCase(Locale.ENGLISH)));
            throw new NoChargeException();
        }

        user.getBase().setGameMode(gameMode);
        user.sendTl("gameMode", user.playerTl(user.getBase().getGameMode().toString().toLowerCase(Locale.ENGLISH)), user.getDisplayName());
    }

    private void loopGameModeChange(final Server server, final CommandSource sender, final String searchTerm, final String modeString) throws NotEnoughArgumentsException, TranslatableException, NoChargeException {
        this.refusedChange = false;
        loopOnlinePlayersConsumer(server, sender, false, true, searchTerm, player -> setUserGamemode(sender, matchGameMode(modeString), player));
        if (this.refusedChange) {
            throw new NoChargeException();
        }
    }

    private void setUserGamemode(final CommandSource sender, final GameMode gameMode, final User user) throws NotEnoughArgumentsException {
        if (gameMode == null) {
            throw new NotEnoughArgumentsException(sender.tl("gameModeInvalid"));
        }

        if (sender.isPlayer() && isProhibitedChange(sender.getUser(), gameMode)) {
            sender.sendTl("cantGamemode", gameMode.name());
            this.refusedChange = true;
            return;
        }

        user.getBase().setGameMode(gameMode);
        sender.sendTl("gameMode", sender.tl(gameMode.toString().toLowerCase(Locale.ENGLISH)), user.getDisplayName());
    }

    // essence.gamemode will let them change to any but essence.gamemode.survival would only let them change to survival.
    private boolean isProhibitedChange(final IUser user, final GameMode to) {
        return user != null && !user.isAuthorized("essence.gamemode.all") && !user.isAuthorized("essence.gamemode." + to.name().toLowerCase());
    }

    private GameMode matchGameMode(String modeString) throws NotEnoughArgumentsException {
        GameMode mode = null;
        modeString = modeString.toLowerCase();
        if (modeString.equalsIgnoreCase("gmc") || modeString.equalsIgnoreCase("egmc") || modeString.contains("creat") || modeString.equalsIgnoreCase("1") || modeString.equalsIgnoreCase("c")) {
            mode = GameMode.CREATIVE;
        } else if (modeString.equalsIgnoreCase("gms") || modeString.equalsIgnoreCase("egms") || modeString.contains("survi") || modeString.equalsIgnoreCase("0") || modeString.equalsIgnoreCase("s")) {
            mode = GameMode.SURVIVAL;
        } else if (modeString.equalsIgnoreCase("gma") || modeString.equalsIgnoreCase("egma") || modeString.contains("advent") || modeString.equalsIgnoreCase("2") || modeString.equalsIgnoreCase("a")) {
            mode = GameMode.ADVENTURE;
        } else if (modeString.equalsIgnoreCase("gmsp") || modeString.equalsIgnoreCase("egmsp") || modeString.contains("spec") || modeString.equalsIgnoreCase("3") || modeString.equalsIgnoreCase("sp")) {
            mode = GameMode.SPECTATOR;
        } else if (!modeString.equalsIgnoreCase("gmt") && !modeString.equalsIgnoreCase("egmt") && !modeString.contains("toggle") && !modeString.contains("cycle") && !modeString.equalsIgnoreCase("t")) {
            throw new NotEnoughArgumentsException();
        }
        return mode;
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            try {
                // Direct command?  Don't ask for the mode
                matchGameMode(commandLabel);
                return getPlayers(sender);
            } catch (final NotEnoughArgumentsException e) {
                return STANDARD_OPTIONS;
            }
        } else if (args.length == 2) {
            return getPlayers(sender);
        } else {
            return Collections.emptyList();
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        boolean isDirectGamemodeCommand;
        try {
            // Direct command?
            matchGameMode(commandLabel);
            isDirectGamemodeCommand = true;
        } catch (final NotEnoughArgumentsException ex) {
            isDirectGamemodeCommand = false;
        }
        if (args.length == 1) {
            if (user.isAuthorized("essence.gamemode.others") && isDirectGamemodeCommand) {
                return getPlayers(user);
            } else {
                return allowedModes(user);
            }
        } else if (args.length == 2 && user.isAuthorized("essence.gamemode.others") && !isDirectGamemodeCommand) {
            return getPlayers(user);
        } else {
            return Collections.emptyList();
        }
    }

    /**
     * The modes {@code isProhibitedChange} allows this sender, plus {@code toggle} when at least one of them is allowed:
     * {@code /gamemode toggle} picks the next mode and is judged by the same check, so it is a usable row exactly when
     * some mode is.
     */
    private List<String> allowedModes(final IUser user) {
        final List<String> options = new ArrayList<>();
        for (final String option : STANDARD_OPTIONS) {
            if (option.equals("toggle")) {
                continue;
            }
            if (!isProhibitedChange(user, GameMode.valueOf(option.toUpperCase(Locale.ENGLISH)))) {
                options.add(option);
            }
        }
        if (!options.isEmpty()) {
            options.add("toggle");
        }
        return options;
    }

    @Override
    protected void updatePlayer(final Server server, final CommandSource sender, final User user, final String[] args) {

    }
}
