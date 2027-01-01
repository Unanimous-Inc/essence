# Writing a plugin against Essence

This page is for developers. It lists what Essence publishes to other plugins, the events it fires,
and a short working example of each hook. If you only run a server, you want
[GETTING-STARTED.md](GETTING-STARTED.md) instead.

Essence is a fork of [EssentialsX](https://github.com/EssentialsX/Essentials), so its API is two
generations deep. That is deliberate and it is not going away: the `v2` package is the new surface,
the `legacy` package is the EssentialsX-era surface that existing plugins already compile against, and
both are supported.

## Reaching Essence from your plugin

Essence is a plugin, not a library. Declare the dependency, then cast the plugin instance:

```yaml
# plugin.yml
name: MyPlugin
main: com.example.essencehook.EssenceApiPlugin
version: 1.0.0
api-version: '1.13'
softdepend: [Essence]
```

```java
package com.example.essencehook;

import dev.essence.legacy.api.IEssence;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

/** Grabs the Essence plugin instance once, and refuses to start if Essence is not installed. */
public final class EssenceApiPlugin extends JavaPlugin {

    private IEssence essence;

    @Override
    public void onEnable() {
        final org.bukkit.plugin.Plugin plugin = Bukkit.getPluginManager().getPlugin("Essence");
        if (plugin == null) {
            getLogger().severe("Essence is not installed; disabling.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        this.essence = (IEssence) plugin;
    }

    /** @return the Essence API, or null before {@link #onEnable()} runs */
    public IEssence getEssence() {
        return this.essence;
    }
}
```

Use `depend: [Essence]` instead of `softdepend` if your plugin cannot do anything without it. A
`softdepend` lets your plugin load first, which is what you want when Essence is optional and only
some features need it.

Two rules that save an afternoon:

- **`IEssence`, `IUser`, `IWarps`, `IJails`, `ITeleport`, `IItemDb` and `II18n` exist twice**, once in
  `dev.essence.legacy.api` and once in `dev.essence.core` or `dev.essence.core.api`. The same object
  implements both, so a cast between them is free. Import the `legacy.api` one unless a signature
  hands you the other; mixing them up is the most common cause of "works in the IDE, fails at
  runtime".
- **Nothing here is thread-safe unless it says so.** Call from the server thread, and use
  `runTaskAsynchronously` / the futures the API hands you for anything else.

## The API surface

### Declared API — the part that will not break under you

| Type | Where | What it gives you |
| --- | --- | --- |
| `dev.essence.legacy.api.IEssence` | `IEssence` | The plugin itself: users, settings, i18n, warps, jails, kits, worth, mail, balance top, scheduling, broadcasting |
| `dev.essence.legacy.api.IUser` | `IUser` | One player's data: name, UUID, balance, homes, mails, god mode, fly, vanish, AFK, mute, jail state, permissions |
| `dev.essence.core.api.Economy` | `Economy` | Static economy calls: `getMoneyExact`, `setMoney`, `add`, `subtract`, `hasEnough`, `format` |
| `dev.essence.legacy.api.IWarps` | `IWarps` | Warp store: `getWarp`, `setWarp`, `removeWarp`, `isWarp`, `getList`, `getCount` |
| `dev.essence.legacy.api.IJails` | `IJails` | Jail transactions and counts; the concrete `Jails` adds `getJail`, `setJail`, `removeJail`, `sendToJail` |
| `dev.essence.legacy.api.IItemDb` | `IItemDb` | Item name and ID lookup |
| `dev.essence.legacy.api.II18n` | `II18n` | Per-player translated messages |
| `dev.essence.core.api.IAsyncTeleport` | `IAsyncTeleport` | Teleport with a `CompletableFuture<Boolean>` result |
| `dev.essence.core.ISettings` | `ISettings` | Every value in `config.yml`, as getters |
| `dev.essence.api.v2.*` | `v2` | Events, services, `ChatType` — see below |

`IEssence#getWarps()`, `getJails()`, `getItemDb()` and `getI18n()` are declared with the
`dev.essence.core.api` versions of those interfaces, and those versions are deprecated in favour of
the `legacy.api` aliases that extend them. One object implements both, so either name works on the
value a getter returns; use the `legacy.api` name in your own signatures, and cast when you have to
name the type of what a getter handed you:

```java
final IWarps warps = (IWarps) essence.getWarps();   // IWarps from dev.essence.legacy.api
```

### Services — the part you can reach without the plugin instance

Both are registered with Bukkit's `ServicesManager`, so they load without you touching `IEssence`:

| Service | Interface | What it does |
| --- | --- | --- |
| Mail | `dev.essence.api.v2.services.mail.MailService` | Sends mail to a user, and formats one |
| Balance top | `dev.essence.api.v2.services.BalanceTop` | The `/balancetop` cache: entries, total money, age, recalculation |

```java
final MailService mail = Bukkit.getServicesManager().load(MailService.class);
final BalanceTop top = Bukkit.getServicesManager().load(BalanceTop.class);
```

`load` returns null when Essence is absent or has not finished enabling — check for null rather than
assuming.

### Public in practice, not promised

These types are `public`, reachable from a getter, and not declared API. They work and you may use
them, but they are on the project's **watch list**, not its contract — a change to one is allowed, and
is recorded with a reason in `Essence/src/test/resources/api-surface/incidental-accepted-breaks.txt`
when it happens.

| Type | How you get one |
| --- | --- |
| `NumberUtil` | static; number parsing |
| `Worth` | `getWorth()` — item prices |
| `Jails`, `Kits`, `Warps` | `getJails()`, `getKits()`, `getWarps()` — the concrete stores |
| `User` | `getUser(Player)`, `getUser(UUID)`, `getUser(String)` — the player record itself |
| `I18n` | `getI18n()` |
| `CommandSource` | `TransactionEvent#getRequester()`, and the command pipeline |

`User` is the one that matters most in practice: it is what a getter hands you, so its public methods
are what a plugin calls. Prefer a declared interface where one exists (`IWarps` rather than `Warps`,
`IUser` rather than `User`) and pin your dependency version.

## Events

All events are ordinary Bukkit events: register a `Listener` with
`Bukkit.getPluginManager().registerEvents(listener, plugin)` and annotate your handler with
`@EventHandler`.

### `dev.essence.api.v2.events`

| Event | Fired when | Cancellable | What a handler can change |
| --- | --- | --- | --- |
| `AsyncUserDataLoadEvent` | a player's data finished loading on join — **off the main thread** | no | nothing; read `getUser`, `getJoinMessage`, `isFirstJoin` |
| `HelpopMessageSendEvent` | a `/helpop` is about to be delivered | no | the recipient list; removing everyone suppresses the helpop |
| `HomeModifyEvent` | a home is created, moved, renamed or deleted | yes | cancel it; `getCause()` says which of the four |
| `KitPreExpandItemsEvent` | a kit's items are about to be handed out | no | the `ItemStack` list |
| `PreTransactionEvent` | a balance is about to change | yes | `setAmount`, cancel |
| `TransactionEvent` | a balance has changed (superclass of the above) | no | nothing; read requester, target, amount |
| `TeleportRequestResponseEvent` | a `/tpa` is accepted or denied | yes | cancel |
| `TeleportWarmupCancelledEvent` | a teleport warmup was cancelled | no | nothing; read `getCancelReason` |
| `UserActionEvent` | a broadcast action such as `/me` | no | the recipient collection |
| `UserKickEvent` | a player is kicked by a command | yes | `setReason`, cancel |
| `UserMailEvent` | mail is delivered to a user | yes | cancel |
| `UserTeleportSpawnEvent` | a player is sent to spawn | yes | cancel |
| `WarpModifyEvent` | a warp is created, moved or deleted | yes | cancel; `getCause()` says which |
| `GlobalChatEvent` | a player chats in global chat | yes | `setMessage`, `setFormat`, cancel |
| `LocalChatEvent` | a player chats locally | yes | the same, plus `getRadius` |

`GlobalChatEvent` and `LocalChatEvent` share the abstract `ChatEvent`; a cancel on either stops the
message entirely, and `getChatType()` returns one of `ChatType.SHOUT`, `QUESTION`, `LOCAL`, `SPY`
or `UNKNOWN`.

### `dev.essence.legacy.api.events`

The EssentialsX-era events, unchanged so existing plugins keep working. Cancellable ones are marked.

| Event | Fired when | Cancellable |
| --- | --- | --- |
| `UserBalanceUpdateEvent` | a balance changed; `getCause()` says why | no |
| `UserWarpEvent` | a player teleports to a warp | yes |
| `UserTeleportHomeEvent` | a player teleports home; `getHomeType()` says to which home | yes |
| `UserRandomTeleportEvent` | a random teleport completes | yes |
| `TPARequestEvent` | a `/tpa` request is made, accepted or denied | yes |
| `KitClaimEvent` | a kit is claimed | yes |
| `JailStatusChangeEvent` | a player is jailed or released | no |
| `MuteStatusChangeEvent` | a player is muted or unmuted | no |
| `NickChangeEvent` | a nickname changes | yes |
| `AfkStatusChangeEvent`, `FlyStatusChangeEvent`, `GodStatusChangeEvent`, `VanishStatusChangeEvent` | the matching toggle changes | no |
| `PrivateMessagePreSendEvent` / `PrivateMessageSentEvent` | a `/msg` is about to be sent / was sent | yes / no |
| `LocalChatSpyEvent` | a `/socialspy` message is delivered | no |
| `SignCreateEvent`, `SignBreakEvent`, `SignInteractEvent`, `SignTransactionEvent` | the matching sign action | the transaction and the generic `SignEvent` are |
| `PreTeleportEvent`, `TeleportWarmupEvent` | before a teleport starts, and when its warmup ends | no |
| `IgnoreStatusChangeEvent` | never — retained for binary compatibility, as its javadoc says | no |

## Recipes

Each one is a complete, compiling class. Drop it in, add the imports your IDE asks for.

### Read and change a balance

```java
package com.example.essencehook;

import dev.essence.core.User;
import dev.essence.core.api.Economy;
import dev.essence.legacy.api.IEssence;
import dev.essence.legacy.api.MaxMoneyException;
import dev.essence.core.api.NoLoanPermittedException;
import org.bukkit.entity.Player;

import java.math.BigDecimal;

/** Reads a balance and pays a player, without going through a command. */
public final class BalanceExample {

    /** @return the player's exact balance, or null if Essence has no account for them */
    public BigDecimal balanceOf(final IEssence essence, final Player player) {
        final User user = essence.getUser(player);
        return user == null ? null : user.getMoney();
    }

    /** Pays the player, reporting the two ways a deposit can be refused. */
    public boolean pay(final IEssence essence, final Player player, final BigDecimal amount) {
        final User user = essence.getUser(player);
        if (user == null) {
            return false;
        }
        try {
            Economy.add(user, amount);
            return true;
        } catch (final NoLoanPermittedException | MaxMoneyException e) {
            return false;
        }
    }
}
```

Prefer `BigDecimal` throughout — the `double` overloads still work but round. If another plugin
should share this economy, register Vault's `Economy` service instead of calling Essence directly;
Essence publishes one when Vault is installed.

### Warps

```java
package com.example.essencehook;

import dev.essence.legacy.api.IWarps;
import org.bukkit.Location;

import java.util.ArrayList;
import java.util.List;

/** Copies every warp, and answers where one points. */
public final class WarpExample {

    public List<String> warpNames(final IWarps warps) {
        return new ArrayList<>(warps.getList());
    }

    /** @return the warp's location, or null when no warp has that name */
    public Location warpLocation(final IWarps warps, final String name) {
        if (!warps.isWarp(name)) {
            return null;
        }
        try {
            return warps.getWarp(name);
        } catch (final Exception e) {
            return null;
        }
    }
}
```

`setWarp` and `removeWarp` throw as well, and `setWarp(IUser, String, Location)` records who set it
so `/warpinfo` and the last-owner lookup keep working.

### Jails

```java
package com.example.essencehook;

import dev.essence.core.Jails;
import dev.essence.core.User;
import dev.essence.legacy.api.IEssence;
import org.bukkit.entity.Player;

import java.util.concurrent.CompletableFuture;

/** Counts jails and jails a player. */
public final class JailExample {

    public int jailCount(final IEssence essence) {
        return essence.getJails().getCount();
    }

    /** @return false when no jail of that name exists */
    public boolean removeJail(final IEssence essence, final String jailName) throws Exception {
        return ((Jails) essence.getJails()).removeJailIfPresent(jailName);
    }

    /** @return a future that completes false when the player could not be moved to the jail */
    public CompletableFuture<Boolean> jail(final IEssence essence, final Player player,
                                           final String jailName) throws Exception {
        final User user = essence.getUser(player);
        final CompletableFuture<Boolean> done = new CompletableFuture<>();
        if (user == null) {
            done.complete(false);
            return done;
        }
        ((Jails) essence.getJails()).sendToJail(user, jailName, done);
        return done;
    }
}
```

`sendToJail` is on the concrete `Jails`, not on `IJails`, so ask `essence.getJails()` for the
`IJails` interface and cast when you need it.

### Kits

```java
package com.example.essencehook;

import dev.essence.core.Kits;

import java.util.Map;
import java.util.Set;

/** Lists kits and reads one kit's raw configuration. */
public final class KitExample {

    public Set<String> kitNames(final Kits kits) {
        return kits.getKitKeys();
    }

    /** @return the kit's YAML body, or null when no kit matches (matching is case-insensitive) */
    public Map<String, Object> kitBody(final Kits kits, final String name) {
        final String matched = kits.matchKit(name);
        return matched == null ? null : kits.getKit(matched);
    }
}
```

A kit is handed to a player by the `/kit` command; there is no public "give this kit" call, and
`KitPreExpandItemsEvent` is the hook for changing what a kit contains on the way out.

### Mail

```java
package com.example.essencehook;

import dev.essence.api.v2.services.mail.MailMessage;
import dev.essence.api.v2.services.mail.MailService;
import dev.essence.core.User;
import dev.essence.legacy.api.IEssence;
import org.bukkit.entity.Player;

/** Sends mail that expires in a week, and formats an existing message. */
public final class MailExample {

    private final MailService mail;

    public MailExample(final MailService mail) {
        this.mail = mail;
    }

    /** @return false when the recipient has no Essence account */
    public boolean send(final IEssence essence, final Player recipient, final String text) {
        final User user = essence.getUser(recipient);
        if (user == null) {
            return false;
        }
        final long expiresAt = System.currentTimeMillis() + 7L * 24 * 60 * 60 * 1000;
        this.mail.sendMail(user, user, text, expiresAt);
        return true;
    }

    public String render(final MailMessage message) {
        return this.mail.getMailLine(message);
    }
}
```

The second argument is the `MailSender`, which is anything implementing `MailSender` — a `User` and
the console both do. Pass `0` for the expiry to send mail that never expires.

### Balance top

```java
package com.example.essencehook;

import dev.essence.api.v2.services.BalanceTop;

import java.util.concurrent.CompletableFuture;

/** Recalculates the balance top and reports the total money in the economy. */
public final class BalanceTopExample {

    public CompletableFuture<Void> recalculate(final BalanceTop top) {
        return top.calculateBalanceTopMapAsync();
    }

    /** @return the total money at the last recalculation, or zero if there has never been one */
    public java.math.BigDecimal total(final BalanceTop top) {
        return top.isCacheLocked() ? java.math.BigDecimal.ZERO : top.getBalanceTopTotal();
    }
}
```

The cache is empty until `/balancetop` runs or you call `calculateBalanceTopMapAsync()`, and
`getBalanceTopCache()` is ordered richest first.

### Change what a chat message looks like

```java
package com.example.essencehook;

import dev.essence.api.v2.events.chat.GlobalChatEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

/** Adds a marker to shout chat, and cancels a message that is nothing but whitespace. */
public final class ChatFormatListener implements Listener {

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onGlobalChat(final GlobalChatEvent event) {
        if (event.getMessage().trim().isEmpty()) {
            event.setCancelled(true);
            return;
        }
        if (event.getChatType() == dev.essence.api.v2.ChatType.SHOUT) {
            event.setFormat(event.getFormat() + " &7[shout]");
        }
    }
}
```

`setFormat` takes the format string that `setFormat` in the chat config uses, and throws
`IllegalFormatException` for a format with a bad placeholder — build it from a literal rather than
from untrusted input.

### Change or refuse a kick

```java
package com.example.essencehook;

import dev.essence.api.v2.events.UserKickEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

/** Refuses kicks of staff, and records the reason on every kick that happens. */
public final class KickListener implements Listener {

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onKick(final UserKickEvent event) {
        if (event.getKicked().isAuthorized("mystaff.protected")) {
            event.setCancelled(true);
            return;
        }
        event.setReason(event.getReason() + " (logged)");
    }
}
```

`setReason` replaces the text the kicked player sees and the text written to the server log.

### React to a player's data finishing loading

```java
package com.example.essencehook;

import dev.essence.api.v2.events.AsyncUserDataLoadEvent;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

/** Greets a first join once the user's data is available, then hops back to the server thread. */
public final class JoinListener implements Listener {

    @EventHandler
    public void onUserDataLoaded(final AsyncUserDataLoadEvent event) {
        if (!event.isFirstJoin()) {
            return;
        }
        final String name = event.getUser().getName();
        event.getUser().sendMessage("Welcome to the server, " + name + ".");
        Bukkit.getScheduler().runTask(
                Bukkit.getPluginManager().getPlugin("MyPlugin"),
                () -> Bukkit.getLogger().info(name + " joined for the first time"));
    }
}
```

This event fires **off the main thread**. Reading the user is fine; touching the world, an inventory
or an entity is not — hop back with `runTask` as above.

## The status API

Essence can answer a small read-only HTTP surface for uptime monitors, status pages and anything
else that wants TPS without a Minecraft client. It is not part of the plugin API: it publishes no
Java types, and a monitor reads three JSON documents. It is off unless the `statusapi` module is on.

### Settings

The module switch and the listener settings live in `config.yml`:

```yaml
modules:
  statusapi:
    enabled: true
statusapi:
  # Bind address; 127.0.0.1 serves only this machine.
  host: 127.0.0.1
  # TCP port the status server listens on.
  port: 8099
  # Seconds between the TPS samples kept for '/status/sparkline'.
  sample-seconds: 5
  # How many recent TPS samples '/status/sparkline' returns.
  sparkline-capacity: 60
  # Bearer token every request must send as 'Authorization: Bearer <token>'; empty allows unauthenticated reads.
  token: ''
```

| Key | Default | What it does |
| --- | --- | --- |
| `modules.statusapi.enabled` | `true` | The module toggle; off closes the listener |
| `statusapi.host` | `127.0.0.1` | The address the listener binds. The default serves only the machine the server runs on; `0.0.0.0` opens it to the network |
| `statusapi.port` | `8099` | The TCP port. `0` asks the operating system for a free port, which the console line names; a value outside 0–65535 falls back to 8099 |
| `statusapi.sample-seconds` | `5` | How often a TPS sample is taken for `/status/sparkline`; a value below 1 is read as 1 |
| `statusapi.sparkline-capacity` | `60` | How many samples the ring buffer keeps; a value below 1 is read as 1 |
| `statusapi.token` | empty | When set, every request must send `Authorization: Bearer <token>` |

The listener opens with the plugin when the module is on, follows the toggle on
`/essence reload`, and closes on shutdown. A reload that changes `host` or `port` rebinds on the new
address; a change to `sample-seconds` reschedules the sampling task; `sparkline-capacity` is resized
immediately; a change to `token` applies to the next request without a restart. A bind failure is
reported as `statusapi could not open the listener: <reason>` and the plugin keeps running without
the API.

### Routes

Every route takes `GET`. The response is one line of JSON with
`Content-Type: application/json; charset=utf-8` and `Connection: close`.

| Route | Answers |
| --- | --- |
| `/status` | TPS, the online count, the player cap and how long the listener has been up |
| `/players` | The online player names and their count |
| `/status/sparkline` | The TPS samples kept in the ring buffer, oldest first |

The documents below show the shape each route answers; the field tables give the meaning of each value.

### `GET /status`

```json
{"tps":20.00,"online":3,"maxPlayers":20,"uptimeSeconds":412}
```

| Field | Type | Meaning |
| --- | --- | --- |
| `tps` | number, two decimals | the most recent TPS figure the server reports, clamped to 0–20 |
| `online` | integer | players online |
| `maxPlayers` | integer | the server's player cap |
| `uptimeSeconds` | integer | seconds since the listener opened, never negative |

### `GET /players`

```json
{"count":2,"players":["Alicia","Mika"]}
```

`count` is the length of `players`, which lists the online names in the order the server gives them.

### `GET /status/sparkline`

```json
{"capacity":60,"samples":[19.97,20.00,20.00]}
```

`samples` is the ring buffer oldest first, two decimals each, and `capacity` is
`statusapi.sparkline-capacity`. The array is empty until the first `sample-seconds` interval has
passed.

### Refusals

A refused request answers the same one-line JSON shape with an `error` field and the status code:

| Status | Body | When |
| --- | --- | --- |
| `401` | `{"error":"unauthorized"}` | `statusapi.token` is set and the request does not carry `Authorization: Bearer <token>` with that exact value |
| `405` | `{"error":"method not allowed"}` | the request is not `GET` |
| `404` | `{"error":"not found"}` | the path is none of the three routes above |

The method is checked first, then the token, so an unauthenticated `POST` gets `405` and an
unauthenticated `GET` to an unknown path gets `401` rather than `404` — a monitor without the token
learns nothing about which routes exist.

### Calling it

```sh
curl http://127.0.0.1:8099/status
curl http://127.0.0.1:8099/players
curl http://127.0.0.1:8099/status/sparkline
```

With `statusapi.token` set, add the header:

```sh
curl -H 'Authorization: Bearer <token>' http://127.0.0.1:8099/status
```

The loopback default is reachable only from the server itself; a monitor on another machine needs
`statusapi.host: 0.0.0.0`, a reverse proxy in front of `127.0.0.1:8099`, or the queries run from the
server's own shell.

## The compatibility contract

Essence publishes a pin of its API surface and a test that enforces it, so a change that would break
a plugin fails continuous integration instead of a server. Two files carry it, and they are not the
same promise:

| File | What it is | Rule |
| --- | --- | --- |
| `Essence/src/test/resources/api-surface/official-api.txt` | Every public and protected member of the declared API, recorded from tag `v1.0.4` | **Nothing may be removed or changed.** Adding is fine, except a new abstract method on a type a plugin implements |
| `Essence/src/test/resources/api-surface/official-accepted-breaks.txt` | A declared change to the declared API, one line per member with the reason the release notes must carry | Only a maintainer decision writes a line here, and the entry fails the build once it stops describing a difference |
| `Essence/src/test/resources/api-surface/official-api-reachable-types.txt` | The types the declared API names in a signature | Must stay resolvable and public |
| `Essence/src/test/resources/api-surface/incidental-api.txt` | The five public-in-practice utilities above | Changes are allowed, but must be declared with a reason in `incidental-accepted-breaks.txt` |

The cover is not exhaustive, and it is not meant to be: a method on a class nobody can obtain is not
part of any contract. What it does cover is every member a plugin can name, plus the shape of the
types it receives.

**`dev.essence.api` is not the binary surface.** A public method on a store or service class is part of
it whether or not it lives in an API package, and a change to its return type, its parameter list or
its exception clause is a break even when every call site in this repository still compiles. That is
the failure mode the pin exists for: `Kits#removeKit` and `IJails#removeJail` both changed `void` to
`boolean` in 1.0.5, both compiled everywhere, and both would have thrown `NoSuchMethodError` in some
plugin's console. The declared-API manifest covers the packages named API; the watch list covers the
utilities a plugin reaches by casting what a getter returned; between them the members a plugin can
reach by name are covered. A new public method on a class a plugin can obtain belongs on the watch
list, so add it with `recordIncidentalApiSurface`.

The pin runs by itself. `./gradlew build` runs `:Essence:testApiSurface` before the test suite, and Gradle
stops at the first failing task, so a removed or reshaped member ends a build in about a minute and
names itself in the log instead of hiding under a red suite somebody else caused. To run it alone:

```sh
./gradlew :Essence:testApiSurface
```

If a change trips the declared-API test, the fix is to restore the member — as a deprecated delegate
to whatever replaced it — and to document the migration. Removing a published member is a maintainer
decision, not a side effect of a refactor. Re-record only when a release deliberately moves the
contract forward:

```sh
./gradlew :Essence:recordApiSurface :Essence:recordIncidentalApiSurface
./gradlew :Essence:recordApiSurface -PapiSurfaceBaseline=v1.1.0   # next baseline
```

The manifests are produced by `dev.essence.core.api.ApiSurfaceRecorder` from compiled classes, never
typed by hand.

### The Discord addon

`EssenceDiscord` publishes its own types to plugins and gets the same pin, in
`EssenceDiscord/src/test/resources/api-surface/discord-api.txt`: every public and protected member of
`dev.essence.api` in that module, recorded from tag `v1.0.4` with the same recorder, so the two halves
cannot drift into different ideas of what a published surface is. This is the surface a Discord plugin
actually touches — `DiscordService` from Bukkit's `ServicesManager`, `InteractionCommand` as the
interface a plugin implements to add a slash command, and the `DiscordMessageEvent` family as the
events it listens to.

```sh
./gradlew :EssenceDiscord:test             # the pin
./gradlew :EssenceDiscord:recordApiSurface # re-record after a deliberate change
```

A break here is the same break the core pin exists for, and the fix is the same: restore the member as
a deprecated delegate, or make a maintainer decision and record it. The module also carries behaviour
tests under `EssenceDiscord/src/test` (settings parsing, account linking, role sync, interaction
dispatch and webhook relay) with JDA mocked, so the pin runs alongside them.

## Deprecation policy

Nothing is removed without a `@Deprecated` annotation, a `@deprecated` javadoc tag that names the
replacement, and a release note. A deprecated member keeps working exactly as it did. If you see
`@Deprecated` without a migration note in the javadoc, that is a bug in Essence, not an invitation to
guess.

| Deprecated | Use instead |
| --- | --- |
| `IEssence#getUser(Object)` | `getUser(UUID)` or `getUser(Player)` |
| `IEssence#getUserMap()` | `getUsers()` |
| `IEssence#getVanishedPlayers()` | `IEssence#getVanishedPlayersNew()` |
| `Economy#getMoney(String)` and every other `String` overload | the `UUID` and `User` overloads — names change, UUIDs do not |
| `Economy#format(double)` | `format(BigDecimal)` |
| `Economy#add(String, double)`, `#subtract(String, double)`, `#hasMore(String, double)`, `#hasLess(String, double)` | the `User` and `UUID` overloads; the `double` ones parse through a `String` key that can change under them |
| `dev.essence.core.api.IWarps` | `dev.essence.legacy.api.IWarps` — same interface plus room to grow |
| `dev.essence.core.api.IJails` | `dev.essence.legacy.api.IJails` |
| `dev.essence.core.api.II18n` | `dev.essence.legacy.api.II18n` |
| `dev.essence.core.api.IItemDb` | `dev.essence.legacy.api.IItemDb` |
| `dev.essence.core.api.ITeleport` | `IAsyncTeleport`; the old contract teleports synchronously and cannot report failure |
| `IItemDb#getFromLegacyId(int)` | `IItemDb#getFromLegacy(int, byte)` |
| `IItemDb#getLegacyId(Material)` | nothing — numeric item IDs were removed from the game; use a `Material` name |
| `dev.essence.legacy.api.NoLoanPermittedException` | `dev.essence.core.api.NoLoanPermittedException`, which extends it |
| `MailService#sendLegacyMail` | `sendMail(IUser, MailSender, String)` |
| `IJails#removeJail(String)` | `Jails#removeJailIfPresent(String)`, which reports whether the jail existed |
| `Kits#removeKit(String)` | `Kits#removeKitIfPresent(String)`, which reports whether the kit existed |

## The two remove methods

1.0.5 changed `Kits#removeKit` and `IJails#removeJail` to return whether anything was removed, which is
a binary break: Java cannot keep both descriptors on one method, so a plugin compiled against 1.0.4
gets `NoSuchMethodError` at the first call rather than a compile error. Both are back at their 1.0.4
signatures, and the boolean lives on a second method:

| Method | Signature | Use it when |
| --- | --- | --- |
| `IJails#removeJail(String)` | `void`, `@Deprecated` | you have a 1.0.4 plugin and want it to keep running |
| `Jails#removeJailIfPresent(String)` | `boolean` | you need to know whether that jail existed |
| `Kits#removeKit(String)` | `void`, `@Deprecated` | the same, for kits |
| `Kits#removeKitIfPresent(String)` | `boolean` | you need to know whether that kit existed |

`IJails` gained no members: a new abstract method on an interface a plugin implements is an
`AbstractMethodError` for every implementation written before it, which is the same break in a
different disguise. Both `*IfPresent` methods are on the concrete classes, next to `Jails#sendToJail`.

`false` from either one means exactly that nothing of that name existed. A kit or jail that does exist
but cannot be taken out of its config throws, so a caller reading only the boolean is never told "not
found" about something that is still there.
