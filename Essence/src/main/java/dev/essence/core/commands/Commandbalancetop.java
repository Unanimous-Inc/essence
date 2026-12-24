package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.core.textreader.SimpleTextInput;
import dev.essence.core.textreader.TextPager;
import dev.essence.core.adventure.AdventureUtil;
import dev.essence.core.utils.EnumUtil;
import dev.essence.core.utils.NumberUtil;
import dev.essence.core.utils.VersionUtil;
import com.google.common.collect.Lists;
import dev.essence.api.v2.services.BalanceTop;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.Statistic;
import org.bukkit.command.BlockCommandSender;

import java.math.BigDecimal;
import java.text.DateFormat;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static dev.essence.core.I18n.tlLiteral;

public class Commandbalancetop extends EssenceCommand {
    public static final int MINUSERS = 50;
    private static final int CACHETIME = 2 * 60 * 1000;
    private static SimpleTextInput cache = new SimpleTextInput();

    public Commandbalancetop() {
        super("balancetop");
    }

    private void outputCache(final CommandSource sender, final int page) {
        final Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(ess.getBalanceTop().getCacheAge());
        final DateFormat format = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);
        final Runnable runnable = () -> {
            sender.sendTl("balanceTop", format.format(cal.getTime()));
            new TextPager(cache).showPage(Integer.toString(page), null, "balancetop", sender);
        };
        if (sender.getSender() instanceof BlockCommandSender) {
            ess.scheduleSyncDelayedTask(runnable);
        } else {
            // The page is drawn from the ranking's continuation thread when the cache was just rebuilt, so the send
            // belongs on the primary thread: a command block keeps its delayed task above, one tick later than this.
            sendOnPrimaryThread(runnable);
        }
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (ess.getSettings().isEcoDisabled()) {
            // Answering on the calling thread keeps the refusal in the same place as every other guard in the
            // command; a config switched off after this point is answered by the worker's own guard, which sends the
            // sender the same line.
            throw new TranslatableException("ecoDisabled");
        }
        int page = 0;
        boolean force = false;
        if (args.length > 0) {
            if (args[0].equalsIgnoreCase("force") && (!sender.isPlayer() || ess.getUser(sender.getPlayer()).isAuthorized("essence.balancetop.force"))) {
                force = true;
            } else {
                try {
                    page = Integer.parseInt(args[0]);
                } catch (final NumberFormatException ex) {
                    // "tree" is neither a page nor a refresh: answer with the usage line instead of
                    // quietly showing the first page and leaving the typo unexplained.
                    throw new NotEnoughArgumentsException();
                }
            }
        }

        if (!force && ess.getBalanceTop().getCacheAge() > System.currentTimeMillis() - CACHETIME) {
            outputCache(sender, page);
            return;
        }

        // If there are less than 50 users in our usermap, there is no need to display a warning as these calculations should be done quickly
        if (ess.getUsers().getUserCount() > MINUSERS) {
            sender.sendTl("orderBalances", ess.getUsers().getUserCount());
        }

        ess.runTaskAsynchronously(new Viewer(sender, page, force));
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> options = Lists.newArrayList("1");
            if (!sender.isPlayer() || ess.getUser(sender.getPlayer()).isAuthorized("essence.balancetop.force")) {
                options.add("force");
            }
            return options;
        } else {
            return Collections.emptyList();
        }
    }

    private class Viewer implements Runnable {
        private final transient CommandSource sender;
        private final transient int page;
        private final transient boolean force;

        Viewer(final CommandSource sender, final int page, final boolean force) {
            this.sender = sender;
            this.page = page;
            this.force = force;
        }

        @Override
        public void run() {
            if (ess.getSettings().isEcoDisabled()) {
                if (ess.getSettings().isDebug()) {
                    ess.getLogger().info("Internal economy functions disabled, aborting baltop.");
                }
                // The sender may already have read orderBalances, and the ranking this worker will never build is
                // the list they are waiting for: answer with the same line the synchronous guard throws.
                Commandbalancetop.this.sendOnPrimaryThread(() -> this.sender.sendTl("ecoDisabled"));
                return;
            }

            final boolean fresh = force || ess.getBalanceTop().isCacheLocked() || ess.getBalanceTop().getCacheAge() <= System.currentTimeMillis() - CACHETIME;
            final CompletableFuture<Void> future = fresh ? ess.getBalanceTop().calculateBalanceTopMapAsync() : CompletableFuture.completedFuture(null);
            future.thenRun(() -> {
                if (fresh) {
                    final SimpleTextInput newCache = new SimpleTextInput();
                    newCache.getLines().add(ess.getAdventureFacet().miniToLegacy(tlLiteral("serverTotal", AdventureUtil.parsed(NumberUtil.displayCurrency(ess.getBalanceTop().getBalanceTopTotal(), ess)))));
                    int pos = 1;
                    for (final Map.Entry<UUID, BalanceTop.Entry> entry : ess.getBalanceTop().getBalanceTopCache().entrySet()) {
                        final BigDecimal balance = entry.getValue().getBalance();
                        final User user = ess.getUser(entry.getKey());

                        final Statistic PLAY_ONE_TICK = EnumUtil.getStatistic("PLAY_ONE_MINUTE", "PLAY_ONE_TICK");
                        final boolean offlineStatisticSupported = VersionUtil.getServerBukkitVersion().isHigherThanOrEqualTo(VersionUtil.v1_15_2_R01);
                        final long playtime;
                        if (user.getBase() == null || !user.getBase().isOnline()) {
                            if (offlineStatisticSupported) {
                                playtime = Bukkit.getServer().getOfflinePlayer(entry.getKey()).getStatistic(PLAY_ONE_TICK);
                            } else {
                                playtime = -1;
                            }
                        } else {
                            playtime = user.getBase().getStatistic(PLAY_ONE_TICK);
                        }
                        // Play time in seconds
                        final long playTimeSecs = Math.max(playtime / 20, 0);

                        // Checking if player meets the requirements of minimum balance and minimum playtime to be listed in baltop list
                        if ((ess.getSettings().showZeroBaltop() || balance.compareTo(BigDecimal.ZERO) > 0)
                                && balance.compareTo(ess.getSettings().getBaltopMinBalance()) >= 0 &&
                                // Skip playtime check for offline players on versions below 1.15.2
                                (playtime == -1 || playTimeSecs >= ess.getSettings().getBaltopMinPlaytime())) {
                            newCache.getLines().add(ess.getAdventureFacet().miniToLegacy(tlLiteral("balanceTopLine", pos, entry.getValue().getDisplayName(), AdventureUtil.parsed(NumberUtil.displayCurrency(balance, ess)))));
                        }
                        pos++;
                    }
                    cache = newCache;
                }
                outputCache(sender, page);
            });
        }
    }
}
