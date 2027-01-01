<p align="center"><img src="brand/essence-logo.svg" width="360" alt="Essence"></p>

# Essence

Essence is a rebranded, extended fork of the EssentialsX plugin suite for
Paper and Spigot servers. It keeps the familiar EssentialsX feature set —
160+ commands, homes, warps, kits, economy, moderation, chat and spawn
control — under an independent identity and adds features of its own.

> **Attribution:** Essence is a derivative of
> [EssentialsX](https://github.com/EssentialsX/Essentials), licensed
> GPL-3.0-or-later. See [NOTICE](NOTICE) for the full credits and the list of
> changes. Essence is not affiliated with the EssentialsX project.

## Features

- Full Essence rebrand: plugin name, modules, packages, commands, permissions
  (`essence.*`), configuration and messages.
- All upstream modules are present: the core plugin now also contains
  AntiBuild, Chat, GeoIP and Protect, plus the separate Discord (with
  account linking) and XMPP addons. Spawn is no longer a separate addon: its
  commands and respawn handling are the `spawn` module toggle in the core
  plugin, and `/spawn` teleports to the warp named `spawn` (create it with
  `/setwarp spawn` or `/setspawn`).
- **Native target selectors** — `@a`, `@p`, `@r` and `@s`, implemented in
  Essence itself. Selector filters (`[distance=..8,tag=...]`) require Minecraft
  1.13 or newer and are refused on older servers rather than silently ignored.
  Selector permission nodes default to op, and the command's own permission
  still applies: there is no separate multi-target gate, so a selector may
  stand in for a player name against everyone it matches.
- **Built-in GUI for every command** — `/essence menu` opens configurable
  inventories covering every command the plugin registers, grouped into
  Economy, Moderation, Teleport, Items, Chat, Utilities, World, Fun and Admin
  categories. Entries are permission-aware: a player only sees commands they
  are allowed to run. Commands that need arguments prompt for them on a
  temporary sign (Donut SMP style) — type the value on the sign or in chat, or
  `cancel` to abort; an unanswered prompt times out after 30 seconds. The
  temporary sign is locked to the player who opened it (others cannot click,
  edit or break it) and is removed on submit, cancel, timeout, quit or reload.
  Destructive actions need a second confirming click. The player list opens a
  per-player detail menu where staff can warn, mute, jail, kick, ban, inspect
  inventory, teleport and manage economy for that target.
  `/warn <player> [reason]`, `/warn list <player>` and `/warn clear <player>`
  provide persistent warnings in `warn.yml`. No separate GUI plugin is needed.
- **Cooldown and limit refusals name the wait** — every refusal that makes a
  player wait (`/kit`, teleport warmups for `/home`, `/warp` and `/tpa`,
  `/heal`, `/market`, `/report`, `/ticket`, `/daily`, `/mail`, command
  cooldowns, channel chat, sign use and death bans) says how long is left in
  one compact form: `45s`, `1m 5s`, `2h 3m`, `1d 2h`. `/ah` has no timed
  refusal (only its listing cap), and `/rtp` and `/tpa` carry no cooldown of
  their own.
- **Upgraded sudo** — `/sudo [-s] <player> <command [args]>` forces a target to
  run a command (or several, separated by `|`), while `c:<message>` makes them
  send a chat message. `-s` suppresses the staff confirmation. Exempt players
  can only be overridden with `essence.sudo.bypass`.
- **Holograms** — `/hologram create <id> <text...>` places floating text where
  you stand; `addline`, `setline`, `removeline`, `move`, `delete`, `permission`,
  `list`, `info` and `reload` edit it in game. Every line takes `&` or
  `&#rrggbb` colour codes, `%online%`/`%max_players%` and PlaceholderAPI
  placeholders, re-rendered by a refresh task. Definitions live in
  `holograms.yml` (world, x/y/z, lines, optional per-hologram `permission`),
  survive restarts and are re-read by `/essence reload holograms.yml`; a player
  without a hologram's permission does not see it. Tab completion offers the
  admin words, a hologram's id on an admin word and line numbers on `setline`
  and `removeline` only to a holder of `essence.hologram.admin`; `list` and
  `info` are offered to any holder of `essence.hologram`. The whole feature sits
  behind the `holograms` module toggle and
  `essence.hologram`/`essence.hologram.admin`.
  `%essence_holograms_visible%` counts the holograms the player may see and
  `%essence_holograms_count%` all of them.
- **NPCs** — `/npc create <id> <name...>` places a right-clickable NPC where
  you stand; `rename`, `move`, `command`, `permission`, `skin`, `delete`,
  `list`, `info` and `reload` manage it in game. An NPC runs its `command` as
  the player who clicks it (`%player%` expands to their name), takes
  `&`/`&#rrggbb` colour codes in its name, and can require a `permission` to be
  seen and clicked. An NPC can wear a player skin: `/npc skin <id> <player>`
  sets it and `/npc skin <id> none` clears it. The definition stores the name as
  `skin` in `npcs.yml`; the plugin asks Mojang's profile API for that player's
  texture off the main thread, and the NPC then stands in the world as a
  player-shaped entity wearing it. A server that cannot build one, or a name
  the API does not answer, falls back to the NPC's `type` (logging once) rather
  than failing to spawn. For a name the API cannot answer, store the signed
  texture yourself as `skin-value` with `skin-signature` beside it.
  Definitions live in `npcs.yml` (world, x/y/z, name, `type`, optional
  `command`, `permission` and skin), survive restarts and are re-read by
  `/essence reload npcs.yml`. Tab completion offers the admin words and an NPC's
  id on an admin word only to a holder of `essence.npc.admin`; `list` and `info`
  are offered to any holder of `essence.npc`. The whole feature sits behind the
  `npcs` module toggle and `essence.npc`/`essence.npc.admin`.
  `%essence_npcs_visible%` counts the NPCs the player may see and
  `%essence_npcs_count%` all of them.
- **Auction house** — `/ah sell <price>` lists the item in your hand; `/ah
  browse`, `buy <id>`, `cancel <id>`, `claim`, `info <id>` and `reload` work the
  listings in game. A sale pays the seller through the user economy and hands
  the item over; a listing that runs out of time moves its item to the seller's
  claim box. Listings live in `auction-house.yml`, re-read by
  `/essence reload auction-house.yml`; the `auction-house:` section of
  `config.yml` (`max-lots-per-player`, `listing-fee-percent`, `sale-tax-percent`,
  `default-duration-hours`, `expire-check-seconds`) tunes them. PlaceholderAPI exposes
  `%essence_auction_lots%`, `%essence_auction_claims%`,
  `%essence_auction_total%`, `%essence_auction_max_lots%`,
  `%essence_auction_expiring%` and `%essence_auction_value%`. The whole feature sits behind the
  `auction-house` module toggle and `essence.auctionhouse.use`/
  `essence.auctionhouse.sell`/`essence.auctionhouse.admin`. `/ah browse` lists
  every listing to a player holding `essence.auctionhouse.use`; a player
  without that node sees only their own listings and is told which node
  reveals the rest, and `/ah info <id>` answers the same way for another
  player's listing. Tab completion offers only the subcommands the viewer's
  nodes admit, and listing ids only where the subcommand's permissions and
  ownership allow it. Every `essence.auctionhouse.*` node also grants the
  dispatch node `essence.ah`, so one family grant admits the command.
- **Chest shops** — `/chestshop create <price>` on the chest you are looking at,
  while holding the item to sell, registers it as a shop; `remove`, `info`, `list`
  and `reload` manage it. Right-clicking a shop chest buys one item out of the
  chest: the buyer pays the owner the price minus `chest-shops.tax-percent`, and
  the chest loses one matching item; a buyer who cannot afford it is refused and
  the chest keeps its stock. Shops live in `chest-shops.yml`, re-read by
  `/essence reload chest-shops.yml`; the `chest-shops:` section of `config.yml`
  (`tax-percent`, `min-price`, `max-price`) tunes them. PlaceholderAPI exposes
  `%essence_chestshop_count%`, `%essence_chestshop_total%` and
  `%essence_chestshop_value%`. The whole
  feature sits behind the `chest-shops` module toggle and `essence.chestshops.use`/
  `essence.chestshops.create`/`essence.chestshops.admin`. `/chestshop list`
  shows every shop to a player holding `essence.chestshops.use`; a player
  without that node sees only their own shops and is told which node reveals
  the rest, and `/chestshop info` refuses another player's shop the same way.
  Tab completion offers `create` only to a holder of
  `essence.chestshops.create` and `reload` only to a holder of
  `essence.chestshops.admin`. Every `essence.chestshops.*` node also grants the
  dispatch node `essence.chestshop`, so one family grant admits the command.
- **Player market** — `/market` opens a browse screen of every listing you may
  see; clicking one opens a confirmation screen that shows the item, its price
  and the seller before the purchase settles. `/market sell <price>` lists the
  item in your hand, `buy <id>`, `cancel <id>`, `claim`, `mine`, `browse [page]`,
  `permission <id> <node|none>` and `reload` work the same listings from chat.
  A sale takes `market.tax-percent` from the seller's proceeds and pays the rest
  through the user economy; a refunded write puts the listing, the item and the
  buyer's money back. A buyer is refused for a configured cooldown after each
  purchase (`market.buy-cooldown-seconds`) and told how long is left. A listing
  with a `permission` is hidden from and unbuyable by players without that node,
  and the browse screen lists every listing a player with `essence.market` may
  see while a player without it sees only their own rows and is told which node
  reveals the rest. A listing that has expired is collected with
  `/market claim`. Listings live in `market.yml`, re-read by
  `/essence reload market.yml`; the `market:` section of `config.yml`
  (`max-lots-per-player`, `listing-fee-percent`, `tax-percent`,
  `default-duration-hours`, `expire-check-seconds`, `buy-cooldown-seconds`)
  tunes them. `%essence_market_listings%` (listings you may
  see), `%essence_market_lots%` (your own listings),
  `%essence_market_cooldown%` (seconds until you may buy again),
  `%essence_market_total%` (all listings) and `%essence_market_value%` (the
  total asking price of your own listings) expose the same state through
  PlaceholderAPI. Tab completion offers only the subcommands the viewer's nodes
  admit, hides listing ids whose per-listing permission node bars the viewer
  from `buy`, and offers `cancel`/`permission` ids only to the listing's owner
  or an admin. The whole feature sits behind the `market`
  module toggle and `essence.market`/`essence.market.sell`/`essence.market.use`/
  `essence.market.admin`.
- **Warp menu** — `/warps` opens a paged menu whose first screen is the
  categories declared under `warps.categories` in `config.yml` (each with a
  `title` and an `icon` material); clicking a category lists the warps in it and
  clicking a warp teleports through the same charge and per-warp permission that
  `/warp <name>` uses. `/warps list [category]`, `categories`, `info <warp>`
  print the same view from chat; `/warps category|icon|title <warp> ...` and
  `sign <warp> [x y z]` (admin) write a warp's category, icon and title into its
  warp file and bind a sign to a warp, writing `[Warp]` and the warp name so
  right-clicking it runs the `[Warp]` sign path. A warp whose own `permission`
  node (or, with `per-warp-permission`, whose `essence.warps.<name>` node) a
  viewer lacks is left out of the listing, the menu and tab completion, and
  `/warps info <warp>` and `/warpinfo <warp>` treat it as a missing warp, and
  its category is hidden when nothing in it is visible. `%essence_warps%` and
  `%essence_warp_categories%` list what the player may use through
  PlaceholderAPI. Completion offers the admin actions (`category`, `icon`,
  `title`, `sign`, `reload`) only to a holder of `essence.warps.admin`. The
  whole feature sits behind the `warps` module toggle and
  `essence.warps`/`essence.warps.admin`.
- **Punishment history** — every ban, tempban, kick, mute, warning and jail
  records one entry in `punishments.yml` (staff, target, reason, when issued,
  when it ends), written before the store serves it and trimmed to
  `punishments.history-limit` entries per player. `/punishments [player]` prints
  that history and `/punishments menu [player]` opens it as a paged screen (also
  offered from `/essence menu`); an entry recorded by another staff member is
  shown only to a viewer holding `essence.punishments.view.all`, and the count of
  hidden entries is named. Rows are also filtered by status: `essence.punishments.view`
  covers every status, while `essence.punishments.view.active`, `.expired` and
  `.permanent` cover one each — an entry still in force, one whose end has passed,
  and one issued without an end — and the command and its row in `/essence menu`
  open for a holder of any of them. `/punishments template list|add|remove` keeps named
  templates in the same file and `/punishments template apply <name> <player>
  confirm` applies one, refusing without the confirming word while
  `punishments.confirm-apply` is on. Nodes: `essence.punishments`,
  `essence.punishments.view` (the command and its menu row check it or a status
  node for your own history), `essence.punishments.view.others`, `essence.punishments.view.all`,
  `essence.punishments.view.active`, `essence.punishments.view.expired`,
  `essence.punishments.view.permanent`, `essence.punishments.admin`; PlaceholderAPI exposes
  `%essence_punishments_total%`, `%essence_punishments_active%`,
  `%essence_punishments_last%` and `%essence_punishments_last_reason%`; the
  whole feature sits behind the `punishments` module toggle and `/essence reload punishments.yml` re-reads the file.
- **Mob stacking and custom spawners** — a mob that spawns within
  `mobstack.radius` blocks of a stack of its own type joins it until the stack
  holds `mobstack.max-stack` mobs, and the stack shows its count on the mob's
  name in `mobstack.name-format` (`{type}`, `{count}`). A mob with a name of its
  own is left alone, and killing one mob of a stack leaves the rest standing.
  The `/spawner` command is owned by the `mobs` module toggle, while the
  spawner blocks, stacking, upgrades and drops below are owned by `mobstack`;
  the `/spawner set|remove|info|give|upgrade` actions ask for both modules on.
  `/spawner` lists and completes only the mobs the viewer holds
  `essence.spawner.<mob-type>` for; `upgrade` completes for a holder of
  `essence.spawner.upgrade`, and the admin actions (`set`, `remove`, `info`,
  `give`) and their arguments only for `essence.spawner.admin`.
  Custom spawners are spawner blocks registered with `/spawner set <mob>
  [ticks]`, removed with `/spawner remove` and read with `/spawner info` on the
  block you look at, behind `essence.spawner.admin`; they are kept in
  `spawners.yml`, written before the store serves them, and a repeating task
  spawns each one on its interval (the `mobstack.spawner-interval` default when
  none was given) while the `mobstack` module is on. `/essence reload
  spawners.yml` re-reads the file. `%essence_spawners_count%` counts the
  configured spawners, `%essence_spawners_world%` those in the player's world,
  `%essence_spawners_owned%` those the player placed and `%essence_spawners_stack%`
  the total stack size of the player's own spawners.
  A placed spawner block cycles on its `mobstack.spawner-interval` ticks (an
  explicit `/spawner set` interval overrides it), spawning
  `mobstack.spawner.spawn-count` mobs up to `mobstack.spawner.radius` blocks
  from the block — 0 puts them on the block — and pausing once
  `mobstack.spawner.max-mobs` of that type are alive
  around it (0 means no limit). `mobstack.spawner.contained: true` puts a stray
  mob back inside the radius. `mobstack.spawner.worlds.<world>: false` refuses
  spawners in that world, and a `mobstack.spawner.regions.<name>` box (its
  `world`, `min-x`/`min-y`/`min-z`, `max-x`/`max-y`/`max-z` and `allow`) allows
  or refuses the spawners inside it, the first box holding the block deciding.
  Nothing spawns while the chunk is unloaded or the block is broken. The spawner
  item carries its mob type and the player who placed it: placing one registers
  it, and mining the block drops the same item back with both intact.
  Placing another spawner of the same type on an existing spawner block raises
  the block's stack up to `mobstack.spawner.stack-cap` (16; further placements
  are refused), and the cycle speeds up with the stack: each spawner past the
  first shaves `mobstack.spawner.stack-speed-percent` (10) of the base interval,
  never below `mobstack.spawner.stack-min-interval` (20 ticks), so a stack of
  `n` runs every `max(min, base - base * percent * (n - 1) / 100)` ticks. A
  stack of two or more floats a hologram above the block in
  `mobstack.spawner.stack-hologram-format` when `mobstack.spawner.stack-hologram`
  is true (the `holograms` module must also be on for the hologram to render,
  and switching that module off removes the stack's hologram until it is
  switched back on),
  and mining the block drops one spawner item per stack, each named in
  `mobstack.spawner.stack-name-format` with `mobstack.spawner.stack-lore-format`
  and `mobstack.spawner.owner-lore-format` lore and its type and owner on the
  item. An explosion that breaks the block drops the same spawners, and a
  switched-off `mobstack` module neither stacks, drops nor holograms.
  A spawner can also be upgraded, when `mobstack.spawner.upgrades.enabled` is
  true, through tiers priced under `mobstack.spawner.upgrades`: `/spawner upgrade` (behind
  `essence.spawner.upgrade`) or right-clicking a registered spawner block opens
  the upgrade screen, showing the current tier and the next one with its price
  and what it changes. Tier `<n>` costs
  `mobstack.spawner.upgrades.tiers.<n>.cost` in money, or `item` and
  `item-amount` of a material instead; a player who cannot pay is refused with
  nothing written and nothing charged. The tier is stored on the spawner's entry
  in `spawners.yml` (`tier:`) and carried on the dropped item
  (`essence:spawner-tier` and the
  `mobstack.spawner.upgrades.tier-lore-format` line). `speed-percent` shaves the
  cycle after the stack curve (never below `stack-min-interval`),
  `drop-multiplier` scales that tier's drops and `capacity` replaces `max-mobs`
  while it is above zero.
  A spawner item can also be obtained with
  `mobstack.spawner.obtaining.recipe.enabled: true`, which registers a shaped
  recipe from `mobstack.spawner.obtaining.recipe.pattern` rows and its `items`
  mapping (each pattern key mapped to a Bukkit material); the recipe's `type`
  is the mob the crafted spawner carries. The recipe is registered only while
  the `mobstack` module is on and the switch is true, and is removed on reload
  or module-off; an unknown material logs the offending key and refuses the
  recipe rather than registering an empty one.
  `mobstack.spawner.obtaining.shop.price` sets the shop price and the optional
  `per-type` map (for example `ZOMBIE: 250.0`) overrides it per mob.
  `/spawner give <player> <mob> [stack]` gives a spawner item carrying its mob
  type and the recipient as owner, with a stack from 1 to 64, behind
  `essence.spawner.admin`.
  A mob a spawner block spawned is marked, and its death rolls the table in
  `mobstack.spawner.drops.<TYPE>`: each entry is `MATERIAL:count` or
  `MATERIAL:count:chance` (a percent, 100 when left off), and an entry naming a
  material that is unknown or not an item is refused with a logged warning and
  skipped while the rest of the table rolls. `mobstack.spawner.drops.mode`
  (`replace`, the default, or `add`) decides whether the table replaces the
  mob's own drops or joins them, and `mobstack.spawner.drops.keep-on-ground:
  false` puts the rolled drops straight into the killer's inventory instead of
  the ground. `mobstack.spawner.economy.money-per-kill.<TYPE>` pays the killer
  through the economy on each kill and `mobstack.spawner.economy.xp.<TYPE>`
  sets the experience the death drops, both 0 by default.
  Placing a spawner block takes `essence.spawner.place` (including a
  placement that stacks onto a registered one), breaking one takes
  `essence.spawner.break` and buying an upgrade tier takes
  `essence.spawner.upgrade`, with `essence.spawner.admin` carrying all three;
  place and break default to op while `essence.spawner.upgrade` defaults to
  true, and a missing node cancels the action and names the node. With
  `mobstack.spawner.limits.enabled: true` a player may own at most
  `mobstack.spawner.limits.default` placed spawner blocks (default 10), counted
  from the owner each block carries in `spawners.yml`; the highest
  `essence.spawner.limit.<n>` node they hold raises that cap when it is larger,
  `essence.spawner.limit.bypass` (default false) lifts it, and a placement past
  it is refused with the cap in the message. Breaking a spawner or upgrading one
  that is already registered frees or keeps the slot rather than taking a second
  one.
- **Stats** — `/stats` prints your kills, deaths, playtime and blocks mined;
  `/stats <player>` prints another player's (`essence.stats.others`) and
  `/stats top <kills|deaths|playtime|blocks-mined>` lists the leaderboard.
  Counters are kept in `stats.yml`, served only after they are written, flushed
  for playtime on leave and shutdown, and re-read by `/essence reload stats.yml`.
  PlaceholderAPI exposes
  `%essence_stats_kills%`, `%essence_stats_deaths%`,
  `%essence_stats_kd_ratio%`, `%essence_stats_playtime%`,
  `%essence_stats_playtime_seconds%` and `%essence_stats_blocks_mined%`.
  The whole feature sits behind the `stats` module toggle, and `stats.track.*` in
  `config.yml` picks which counters are recorded.
- **Rewards** — `/daily` pays a login reward once per cooldown, growing with
  the consecutive days claimed and capped by `rewards.daily.max-streak-days`;
  `/votes` shows a player's vote count and `/votes give <player>` is the hook a
  voting plugin calls to credit one vote and pay `rewards.vote.money`. Records
  live in `rewards.yml`, re-read by `/essence reload rewards.yml`. The whole
  feature sits behind the `rewards` module toggle and
  `essence.daily`/`essence.votes`/`essence.votes.give`/`essence.votes.others`.
  `/votes top [limit]` lists the top voters; a player holding
  `essence.rewards.multiplier.<name>`
  is paid the matching `rewards.multipliers.<name>` on both payouts; `/essence
  menu` has a **Rewards** screen that edits the daily and vote settings through
  the config editor; `%essence_daily_streak%`, `%essence_votes%` and
  `%essence_daily_ready%` expose the streak, vote count and readiness to
  PlaceholderAPI.
- **Voting** — the built-in vote listener runs on the JDK's own HTTP server
  when the `voting` module is on and `voting.listener.enabled` is true, so no
  voting plugin is needed. Both ship off: the module, the listener, a loopback
  `127.0.0.1` host and an empty token. Binding a non-loopback host with an
  empty or placeholder token (`change-me`, `token`, `secret`, `changeme`,
  `password`) is refused with a logged reason instead of starting. A site calls
  `GET /essence/vote?player=<name>&site=<site>&token=<token>` on
  `voting.listener.host`:`voting.listener.port`; a wrong or missing token is
  answered 403 and grants nothing, an unknown `site` is answered 404, and a
  valid vote runs the site's `voting.sites.<site>.commands` from the console
  with `{player}` and `{site}` replaced, counts the vote in `votes.yml` and
  grows the player's daily streak. Each site counts once per player per day: a
  second callback that day grants nothing and logs that it was ignored. A vote
  for a player who is offline is queued in `votes.yml` and its reward runs on
  their next join; the queue entry is cleared on disk before the reward is
  paid, and a refused write leaves it queued. `/vote` (`essence.vote`) lists
  the sites from `voting.sites.<site>.url` and the `voting.reward-lines`,
  `/vote top` shows the top voters, and `/vote reset <player>`
  (`essence.vote.admin`) clears one player's record. `%essence_votes_total%`,
  `%essence_votes_streak%`, `%essence_votes_pending%`, `%essence_votes_sites%`,
  `%essence_votes_top%` and `%essence_votes_top_total%` expose the player's
  votes, the queued rewards, the configured sites and the top voter to
  PlaceholderAPI. The whole feature sits behind the `voting` module toggle.

  ```yaml
  modules:
    voting:
      enabled: true # ships false
  voting:
    listener:
      enabled: true # ships false
      host: 0.0.0.0 # ships 127.0.0.1; needs a real token below to open up
      port: 8123
      token: '' # ships empty; a placeholder token is refused on a public host
    reward-lines:
      - '&7Every vote counts once per site per day.'
    sites:
      example:
        url: https://example.com/vote
        commands:
          - 'give {player} diamond 1'
  ```
- **Claims** — `/claim wand` gives a stick that selects two corners, and
  `/claim create <name>` protects the area between them for
  `claims.price-per-block` times its block count, up to `claims.max-area`.
  `delete`, `info`, `list`, `trust <player> [build|containers]`, `untrust`,
  `flag <build|containers|pvp> <true|false>`, `sell <price>` and `buy <claim>`
  manage the claim; untrusted players cannot build, open containers or fight
  inside it, and a sale moves the claim and the asking price through the user
  economy. Claims live in `claims.yml`, re-read by `/essence reload claims.yml`.
  The whole feature sits behind the `claims` module toggle and
  `essence.claim` (plus `essence.claim.admin`/`essence.claim.bypass`).
- **Item factory** — `/itemfactory` (alias `/items`) stores named item templates
  in `items.yml`: `create <id> [material]`, `edit <id>`, `name`, `lore`, `enchant`,
  `glow`, `unbreakable`, `delete` and `give <player> <id>`, gated by
  `essence.itemfactory.admin` and `essence.itemfactory.give`. `menu` shows only
  the templates a viewer holds `essence.itemfactory.template.<id>` for, and
  `item-factory` in `config.yml` tunes the menu title and template limit. The
  whole feature sits in the `items` module toggle.

- **Mail attachments** — `/mail send <player> <message> -item` attaches the
  item in your hand and `-money <amount>` attaches money, gated by
  `essence.mail.attach.item`/`essence.mail.attach.money` and the
  `mail.attachments` section in `config.yml` (`enabled`, `item-enabled`,
  `money-enabled`, `max-money`). `/mail read` shows the attachment with the
  message and `/mail claim` delivers it (`essence.mail.claim`): money through
  the economy and items after an inventory room check. A refused mailbox write
  leaves the item or money with the sender. `/mail read` and `/mail clear` of
  your own mailbox require `essence.mail`, which ships with `default: true`;
  naming another player with `/mail clear <player>` needs
  `essence.mail.clear.others`, and completion offers `read`/`clear` only to a
  holder of `essence.mail`.
- **Crates** — crate keys and weighted loot boxes. `/crates` lists the crates,
  `/crates preview <crate>` opens a GUI showing every drop with its chance,
  `/crates give <player> <crate> [amount]` issues keys, and `/crates set <crate>`
  binds the block you are looking at to a crate (with `/crates remove` to
  unbind it). Using a matching key on a bound block consumes the key and opens
  the crate with its roll animation before the weighted reward is handed over.
  Definitions and loot tables live in `crates.yml`, re-read by
  `/essence reload crates.yml`; `crates.animation.*`, `crates.close-delay-ticks`
  and `crates.max-give-amount` in `config.yml` tune openings. The whole feature
  sits behind the `crates` module toggle and
  `essence.crates`/`essence.crates.open`/`essence.crates.preview`/
  `essence.crates.give`/`essence.crates.set`. The menu's crates row and
  `/crates preview` require `essence.crates.preview`, and tab completion offers
  a subcommand's arguments only to a viewer holding that subcommand's node.
  PlaceholderAPI exposes `%essence_crate_count%`, `%essence_crate_list%`,
  `%essence_crate_keys_<crate>%` and `%essence_crate_key_total%`.
- **Enchantments** — custom enchantments defined in `enchants.yml` (trigger:
  `hit`, `block-break` or `bow-shot`; percent chance; level range; effects:
  `damage`, `ignite`, `slow`, `heal`, `exp`). `/customenchants` lists them,
  `/customenchants give <player> <enchant> [level]` issues an enchanted book and
  `/customenchants apply <enchant> [level]` stamps the item in your hand, with
  the enchantment and level shown in the item's lore. A matching hit, bow shot
  or broken block rolls the chance and applies the effects; `/customenchants set
  <enchant> <chance>` edits a chance and writes `enchants.yml`, re-read by
  `/essence reload enchants.yml`. The whole feature sits behind the `enchants`
  module toggle and `essence.customenchants`/`essence.enchants.give`/
  `essence.enchants.apply`/`essence.enchants.admin`.
- **Chat channels** — every chat line is formatted by the channel its sender
  speaks in. Channel definitions live under `chat.channels:` in `config.yml`,
  shipping `global`, `local` (only players in the sender's world receive it)
  and `trade`; each takes a `format` (`{CHANNEL}`, `{GROUP}`, `{WORLD}`,
  `{DISPLAYNAME}`, `{MESSAGE}`; empty keeps `chat.format`), a `permission`, a
  `cooldown-seconds`, a `repeat-window-seconds` that refuses the same line
  repeated inside the window, and a `local` flag. A refusal names the permission, the remaining
  cooldown in seconds or the repeated line. `/channel` lists the channels and
  the one you are in, `/channel <name>` switches you, and tab completion lists
  the names. The whole feature sits behind the `channels` module toggle and
  `essence.channel`/`essence.channel.local`/`essence.channel.trade`. `%essence_channel%`
  names the channel the player currently speaks in.

- **Anti-cheat hooks and staff tools** — `/freeze [player]` freezes a player in
  place: the frozen player cannot move while they are shown the configured
  freeze title (`anticheat.freeze.title`, `.subtitle` and `.repeat-seconds`),
  and `/freeze` again releases them (`essence.freeze` for yourself,
  `essence.freeze.others` for another player, `essence.freeze.exempt` keeps a
  player free). At enable the module detects the common anti-cheat plugins
  (`anticheat.hooks.plugins`, soft-depended on but never required) and
  `/anticheat status` lists which are hooked while `/anticheat reload` detects
  them again (`essence.anticheat`/`essence.anticheat.admin`). `/essence menu`
  has a **Staff** screen (`essence.anticheat.staff`) listing online players
  with freeze, vanish and teleport buttons gated on their nodes; a vanished
  player is left off the list unless the viewer holds `essence.vanish.see`,
  and the vanish button fires the same vanish event and per-rank visibility as
  `/vanish`. PlaceholderAPI exposes `%essence_anticheat_frozen%`,
  `%essence_anticheat_frozen_count%` and `%essence_anticheat_hooks%`. The
  whole feature sits behind the `anticheat` module toggle.
- **Reports** — `/report <player> <reason>` files a player report for staff
  (`essence.report`), refusing with the time left while the reporter is still on
  cooldown (`reports.cooldown-seconds`) and capping the reason at
  `reports.max-reason-length` characters. A reporter may have only one report
  waiting for staff per reported player: a second report about the same player
  is refused, naming them, until the first is closed or dismissed.
  `/reports list [open|claimed|closed|dismissed]`,
  `/reports info <id>`, `/reports claim <id>`, `/reports close <id>` and
  `/reports dismiss <id>` are the staff queue: `essence.reports.list` lists,
  `essence.reports.view` (or the per-status `essence.reports.view.<status>`)
  decides which reports are visible, and `essence.reports.manage` claims and
  resolves them. A report outside a staff member's visible statuses is answered
  exactly like one that does not exist, and the id and `list` status
  completions offer only what they hold the node for. Each report is written to `reports.yml` before staff are shown
  it, and a refused write puts the queue back and tells the reporter it was not
  sent. The whole feature sits behind the `reports` module toggle, `/essence
  menu` has a **Reports** screen listing the queue, and `%essence_reports_open%`
  exposes how many reports still wait for a staff member, `%essence_reports_mine%`
  how many the player filed and `%essence_reports_cooldown%` the seconds until
  they may report again.
- **Tickets** — `/ticket create <message>` opens a staff help ticket, refusing
  with the time left while the creator is on cooldown
  (`tickets.cooldown-seconds`) and capping the message at
  `tickets.max-message-length` characters. `/ticket list`, `/ticket info <id>`,
  `/ticket claim <id>`, `/ticket reply <id> <message>` and `/ticket close <id>`
  work the queue: `essence.tickets.view` (or the per-status
  `essence.tickets.view.<status>`) decides which tickets are visible, and
  `essence.tickets.claim`, `essence.tickets.reply` and `essence.tickets.close`
  move one along. A ticket whose status the sender holds no node for is refused
  like an id that matches nothing by `info`, `claim`, `reply` and `close` alike.
  Completion offers each subcommand only to a holder of its own node
  (`essence.tickets.create`; a view node for `list`; a view node or a ticket
  the sender filed for `info`; `essence.tickets.claim`, `.reply` and `.close`)
  and a ticket id only on the subcommands the sender's node admits, including
  the creator's own ticket on `info`. Each ticket is written to `tickets.yml`
  before staff are shown it, and a refused write puts the queue back and tells
  the player it was not saved. The whole feature sits behind the `tickets` module toggle, `/essence
  menu` has a **Tickets** screen listing the queue with claim and close buttons,
  and `%essence_tickets_open%`, `%essence_tickets_mine%` and
  `%essence_tickets_cooldown%` expose the queue size, the player's own waiting
  tickets and the seconds until they may file again.
- **Taxing** — a scheduled run on `taxing.interval-seconds` taxes every stored
  balance above `taxing.tax.exempt-below` by `taxing.tax.percent` plus
  `taxing.tax.flat`, capped at `taxing.tax.cap`, and pays `taxing.payout.amount`
  to every stored player, or only the online ones with
  `taxing.payout.online-only: true`. The plan is computed off the balances on
  the main thread and the run is recorded in `taxing.yml` before any coin moves,
  so a refused write leaves every balance untouched; one snapshot pass means a
  player, online or offline, is taxed exactly once per run. `/tax` lists the
  last run's counts and totals and when the next is due, and `/tax run` runs one
  on demand (`essence.tax.admin`). The whole feature sits behind the `taxing`
  module toggle, and right-clicking **taxing** on the Modules screen edits its
  `taxing.*` keys through the config editor. `%essence_taxing_interval%`,
  `%essence_taxing_next_run%`, `%essence_taxing_percent%`,
  `%essence_taxing_payout%`, `%essence_taxing_last_taxed%`,
  `%essence_taxing_last_tax_total%`, `%essence_taxing_last_paid%` and
  `%essence_taxing_last_payout_total%` expose the schedule and the last run to
  PlaceholderAPI.
- **Timed ranks** — each rank in `timedranks.yml` is a permission node
  granted to a player for a limited time (`permission`, `duration-hours` and
  an optional `price`). Grants live in the same file with their expiry,
  are handed out on join and removed by the timer once they run out.
  `/ranks` lists the ranks you hold with the time left, `/ranks <player>`
  lists another player's (`essence.ranks.others`), `/ranks list` shows the
  ranks on sale, `/ranks buy <rank>` charges the rank's price through the
  economy first and refuses when you cannot afford it, and
  `/ranks give <player> <rank> [duration]` hands one out
  (`essence.ranks.give`). `%essence_rank_expiry%`, `%essence_rank_count%` and
  `%essence_rank_list%` expose the remaining time and the held ranks through
  PlaceholderAPI. The whole feature sits behind the `timedranks`
  module toggle and `essence.ranks`/`essence.ranks.others`/`essence.ranks.give`.

- **Random events** — `events.yml` defines random events, each an `airdrop`
  or a `meteor` with a `type`, an optional `permission`, a `weight`, the
  landing `radius`, `fall-seconds`, `despawn-seconds`, a `flare-message`
  (`{world}`, `{x}`, `{y}`, `{z}`) and a weighted `rewards` table of materials
  with an amount range. `/events` lists them, `/events start <id>`
  (`essence.events.start`) runs one now, and `settings.interval-seconds` /
  `settings.chance-percent` drive the automatic roll, which only runs while
  the `events` module is on. The flare is announced to players holding the
  event's permission, the chest lands after the fall time with loot drawn
  from the table and is removed after the despawn time. PlaceholderAPI exposes
  `%essence_events_count%`, `%essence_events_list%`,
  `%essence_events_interval%` and `%essence_events_chance%`. The whole feature
  sits behind the `events` module toggle and
  `essence.events`/`essence.events.start`;
  the shipped meteor event asks for `essence.events.meteor` to see its flare.

- **Block log** — every completed block placement and break is recorded with
  the player, block type, coordinates and time in `blocklog.yml`, written before
  it is served and kept within `blocklog.max-entries`, `blocklog.retention-hours`
  and `blocklog.lookup-limit`; `/blocklog lookup [player]` lists entries and
  `/blocklog rollback <player> <minutes>` previews restoring broken blocks and
  clearing placed ones, applying only after `/blocklog confirm` (or
  `/blocklog cancel`). Entries survive restart and are re-read by
  `/essence reload blocklog.yml`. PlaceholderAPI exposes
  `%essence_blocklog_count%` and `%essence_blocklog_player%`. The whole feature
  sits behind the `blocklog` module toggle and `essence.blocklog`/`essence.blocklog.lookup`/
  `essence.blocklog.rollback`: `lookup` rows are shown only to a holder of
  `essence.blocklog.lookup`, a sender without that node sees none of them, and
  completion offers only the actions the sender holds nodes for.
- **Per-world spawns** — `/worldspawn set [world]` stores the spawn point of a
  world (your current position for the world you stand in, the world's own
  spawn otherwise) in `perworld.yml`, `/worldspawn clear [world]` removes it
  and `/worldspawn info [world]` reports it; joining or respawning players are
  sent to their world's stored spawn while the module is on.
  `%essence_world_spawn%` exposes the spawn's coordinates through
  PlaceholderAPI. `/gamerule <world> <rule> <true|false>` changes a
  whitelisted boolean game rule in that world and refuses an unknown world,
  an unknown rule or a value other than true/false. The whole feature sits
  behind the `perworld` module toggle and
  `essence.worldspawn`/`essence.gamerule`. `spawn-on-join` and
  `spawn-on-respawn` in `perworld.yml` (both true by default) switch off the
  join and respawn redirects separately.

- **Quests and achievements** — `/quests` opens a progress screen of
  every quest and achievement, `/quests <player>` lists another player's
  (`essence.quests.others`) and `/quests reset <player>` clears one
  (`essence.quests.reset`); `/achievements [player]` shows what is unlocked
  (`essence.achievements.others` names another player).
  Definitions live in `quests.yml` (break-block, kill-mob and reach-place
  objectives with amount, reward money and completion) and progress in
  `quest-data.yml`, re-read by `/essence reload quests.yml`. An unlocked
  achievement is announced to players holding `essence.quests.notify` unless
  `quests.announce-achievements` is false. PlaceholderAPI exposes
  `%essence_quests_completed%`, `%essence_quests_total%`,
  `%essence_quests_progress_<id>%`, `%essence_achievements_completed%`,
  `%essence_achievements_total%`, `%essence_achievements_progress_<id>%` and
  `%essence_achievements_<id>%`. The menu row and progress screen require
  `essence.quests`; completion offers `reset` and its player names with
  `essence.quests.reset`, and player names directly after `/quests` only with
  `essence.quests.others`. The whole feature sits
  behind the `quests` module toggle and `essence.quests`/`essence.achievements`.

- **HUD** — `hud.yml` defines per-permission scoreboard sidebars, a boss bar
  (title, progress, colour, duration) and a tab list header/footer, refreshed by
  a task that runs only while the `hud` module is on. Lines resolve the built-in
  placeholders (`%player_name%`, `%online%`, `%essence_balance%`, …) and every
  PlaceholderAPI placeholder when PlaceholderAPI is installed. `/hud` toggles
  all sections, `/hud <scoreboard|bossbar|tablist> [on|off]` toggles one, and
  `/hud status` reports what is showing; each player's choice is written to
  `hud.yml` before it is served. Each section is gated by its configured
  permission node, `/essence reload hud.yml` re-reads the file, and
  `%essence_hud_visible%` exposes whether the player sees any HUD section. The
  whole feature sits behind the `hud` module toggle and `essence.hud` plus
  `essence.hud.scoreboard`/`essence.hud.bossbar`/`essence.hud.tablist`/
  `essence.hud.staff`.

- **PvP control** — `pvp.yml` holds a `default` state and per-world overrides;
  `/pvp <world> <on|off>` (gated on `essence.pvp`, changes need
  `essence.pvp.admin`) writes a world's entry before it is served. A damage
  listener cancels player-versus-player hits where the world's PvP is off, a
  claim's own `pvp` flag decides inside a claim when the claims module is on,
  and a holder of `essence.pvp.bypass` still hits. `%essence_pvp_<world>%`
  exposes a world's state through PlaceholderAPI. The feature sits behind the
  `pvp` module toggle.
- **Status API** — a small read-only HTTP server for uptime monitors.
  `/status` answers TPS, online count, max players and uptime, `/players`
  the online names and their count, and `/status/sparkline` the recent TPS
  samples kept in a ring buffer. It binds `127.0.0.1` only by default
  (`statusapi.host` and `statusapi.port`, with `statusapi.sample-seconds`
  and `statusapi.sparkline-capacity` for the series); to reach it from
  another machine set `statusapi.host: 0.0.0.0` (or put a reverse proxy in
  front of the loopback port) and open `statusapi.port`, then request
  `curl http://127.0.0.1:8099/status`. Setting `statusapi.token` requires
  `Authorization: Bearer <token>` on every request. The listener follows
  `modules.statusapi.enabled`: a reload that turns the module off closes the
  port and one that turns it back on opens it; a reload that changes `host` or
  `port` rebinds it and one that changes `sample-seconds` reschedules the
  sampling task, and shutdown closes it. `0` as the port asks the operating
  system for a free one. `%essence_statusapi_running%` and
  `%essence_statusapi_port%` expose the listener state and port to
  PlaceholderAPI. The JSON documents, the refusal codes and the sample
  responses are in [docs/API.md](docs/API.md).
- Compiled against Paper API `26.4.build.66-alpha` while keeping the 1.8 and
  1.12 provider paths, so one jar covers the server versions listed below.

- **Banks** — secondary currencies beside the primary economy. Each currency
  is declared under `currencies:` in `banks.yml` with a `symbol`,
  `starting-balance`, its `rate` in primary money, and its interest
  (`interest-percent`, `interest-cap`). `/bank` shows your wallets,
  `/bank balance <currency> <player>` shows another player's with
  `essence.banks.others`, `/bank deposit <currency> <amount>` buys currency at
  the currency's rate and `/bank withdraw <currency> <amount>` sells it back.
  Every wallet is written to `banks.yml` before its new balance is served, and
  a refused write moves nothing. Interest pays on the schedule set by
  `banks.interest-interval-minutes` (with `banks.interest-enabled`), capped per
  payout by the currency's `interest-cap` (or in `config.yml` under `banks:`);
  `/bank interest [currency]` shows the schedule and cap. The whole feature
  sits behind the `banks` module toggle and `essence.bank`, and
  `%essence_bank_<currency>%` exposes a player's balance to PlaceholderAPI.
- **Boss bars** — `/bossbar set <id> <text> [-g <gradient>] [-c <colour>] [-s <style>]`
  creates or updates a persistent boss bar shown to every player, with an
  optional gradient preset or `rainbow`, a bar colour and a bar style;
  `/bossbar remove <id>` removes one and `/bossbar list` prints the defined
  bars. Definitions live in `bossbars.yml` and are re-read by
  `/essence reload bossbars.yml`. The whole feature sits behind the `bossbar`
  module toggle and `essence.bossbar`.

## Permissions

Every command is gated by its `essence.<command>` permission (the `/r` alias uses
`essence.msg`). `plugin.yml` is the full list, including `essence.ah` for `/ah` and
`essence.chestshop` for `/chestshop`; the table below records the broader nodes that
also grant narrower nodes. `/ah` and `/chestshop` additionally check the
`essence.auctionhouse.*` and `essence.chestshops.*` nodes named in their feature
sections, and each of those family nodes also grants its command's dispatch node, so
a grant of either family admits the command.

| Broader node | Also grants |
| --- | --- |
| `essence.tax` | `essence.tax.admin` |
| `essence.pvp` | `essence.pvp.admin` |
| `essence.reports.view` | `essence.reports.view.open`, `essence.reports.view.claimed`, `essence.reports.view.closed`, `essence.reports.view.dismissed` |
| `essence.tickets.view` | `essence.tickets.view.open`, `essence.tickets.view.claimed`, `essence.tickets.view.closed` |
| `essence.gamemode.*` | `essence.gamemode`, `essence.gamemode.others`, `essence.gamemode.all` |
| `essence.gui.permissions.edit` | `essence.gui.permissions` |
| `essence.seen.extra` | `essence.seen.ip`, `essence.seen.location`, `essence.seen.uuid`, `essence.seen.firstlogin`, `essence.seen.whitelist` |
| `essence.exempt` | `essence.invsee.preventmodify`, `essence.ban.exempt`, `essence.kick.exempt`, `essence.mute.exempt`, `essence.chat.ignoreexempt`, `essence.sudo.exempt`, `essence.tempban.exempt`, `essence.warn.exempt`, `essence.exempt.protect`, `essence.editsign.waxed.exempt` |
| `essence.spawner.admin` | `essence.spawner.place`, `essence.spawner.break`, `essence.spawner.upgrade`, `essence.spawner.limit.bypass` |
| `essence.exempt.protect` | `essence.protect.alerts.notrigger`, `essence.protect.exemptbreak`, `essence.protect.exemptplacement`, `essence.protect.exemptusage` |
| `essence.auctionhouse.use` | `essence.ah` |
| `essence.auctionhouse.sell` | `essence.ah` |
| `essence.auctionhouse.admin` | `essence.ah` |
| `essence.chestshops.use` | `essence.chestshop` |
| `essence.chestshops.create` | `essence.chestshop` |
| `essence.chestshops.admin` | `essence.chestshop` |

Legacy alias nodes `essence.warp.otherplayers`, `essence.potion.<potion-name>` and
`essence.give.item-<item-name>` are kept for existing grants and continue to be
checked alongside their newer counterparts.

Some declared nodes are grant-only: no command checks them because they exist to hand
over a whole family at once. `essence.*` is the operator root, and
`essence.gamemode.*`, `essence.kits.*`, `essence.spawner.*`,
`essence.spawnerconvert.*`, `essence.spawnmob.*` and `essence.warp.overwrite.*` are
wildcard grants over data-driven families. `essence.exempt`, `essence.exempt.protect`
and `essence.seen.extra` are grouping parents whose children carry the actual checks.
`DeclaredPermissionCheckAuditTest` scans the permission gates the code runs and fails
when a declared node is neither checked nor listed there with its reason, so a stale
declaration cannot sit quietly in `plugin.yml`.

Two per-player overrides let a permission grant replace a configured limit or
cooldown without editing `config.yml` or `kits.yml`. The highest held
`essence.homes.limit.<n>` sets that player's home limit directly, taking
precedence over both `sethome-multiple` rank sets and the default of one;
`essence.homes.limit.unlimited` (and its alias `essence.homes.limit.bypass`,
plus the existing `essence.sethome.multiple.unlimited`) removes the cap. With
`world-home-permissions` on, `/home` leaves a home in a world the viewer does
not hold `essence.worlds.<world>` for out of its listing, tab completion and
the homes screen, matching the teleport gate. For
kits, the smallest held `essence.kits.cooldown.<seconds>` replaces every kit's
configured delay for that player (`0` makes kits immediately reusable), while
`essence.kits.cooldown.bypass` (and the existing `essence.kit.exemptdelay`)
skips cooldowns altogether. A one-time kit with a negative delay stays
one-time under a cooldown override. Both overrides are reflected in the
refusal the player reads and in `%essence_kit_cooldown_<kit>%`.

Tab completion compares each family's words and arguments against the node
their own run checks, across kits, jail, warps, homes, holograms, NPCs,
spawners, tickets, mail and reports (`CompletionGateParityTest`). `/kit` offers
a kit only to a holder of `essence.kits.<kit>` and player names only with
`essence.kit.others`; `/home` offers `bed` only with `essence.home.bed` and
another player's homes only with `essence.home.others`, and `/delhome` and
`/renamehome` follow their `.others` nodes; `/mail` offers each word only with
its node; `/reports` offers a status, an id and its actions only with the nodes
its queue checks; and `/togglejail` and `/deljail` complete only what those
commands accept.

## Placeholders

Essence registers a PlaceholderAPI expansion with the identifier `essence`, so
every `%essence_*%` placeholder below resolves in scoreboards, holograms, tab
lists, chat and any other PlaceholderAPI-compatible plugin once
[PlaceholderAPI](https://modrinth.com/plugin/placeholderapi) is installed. A
placeholder that belongs to a module stops there while the module is switched
off: most are left unanswered, while a few answer a neutral value instead —
`%essence_crate_count%`, `%essence_crate_key_total%`,
`%essence_crate_keys_<crate>%`, `%essence_enchant_count%`,
`%essence_enchant_level_<enchant>%`, `%essence_market_listings%`,
`%essence_market_lots%`, `%essence_market_cooldown%`, `%essence_market_total%`,
`%essence_market_value%`, `%essence_votes_total%`, `%essence_votes_streak%`,
`%essence_tickets_open%` and `%essence_command_uses_<command>%` answer `0`, and
`%essence_crate_list%`, `%essence_enchant_list%`, `%essence_warps%` and
`%essence_warp_categories%` answer an empty string. The placeholders that read
their store without checking the module switch — `%essence_balance%`,
`%essence_kit_count%`, `%essence_reports_open%` and `%essence_blocklog_count%`
among them — keep answering while their module is switched off.

| Module | Placeholders |
| --- | --- |
| player and economy | `%essence_name%`, `%essence_balance%` (alias `%essence_money%`), `%essence_balance_formatted%`, `%essence_home_count%`, `%essence_home_list%`, `%essence_last_seen%`, `%essence_god%`, `%essence_fly%`, `%essence_afk%`, `%essence_vanished%`, `%essence_jailed%`, `%essence_muted%`, `%essence_nickname%` (alias `%essence_display_name%`), `%essence_mail_count%`, `%essence_bounty%`, `%essence_warn_count%` |
| warps | `%essence_warp_count%`, `%essence_warp_list%`, `%essence_warps%` (warps the player may use), `%essence_warp_categories%` |
| kits | `%essence_kit_count%`, `%essence_kit_list%`, `%essence_kit_cooldown_<kit>%` (seconds until the player can use that kit again: `0` ready, `-1` a one-time kit already used) |
| worth | `%essence_worth_multiplier%` (the player's sell multiplier), `%essence_worth_hand%` (the worth of the item in the player's hand) |
| trade | `%essence_trade_pending%` (an incoming request), `%essence_trade_outgoing%`, `%essence_trade_trading%` (in a trade session) |
| jails | `%essence_jail_name%`, `%essence_jail_remaining%` (seconds left of the sentence) |
| warnings | `%essence_warn_last_reason%`, `%essence_warn_last_issuer%` |
| bounties | `%essence_bounty_count%`, `%essence_bounty_top%` (richest pool's holder), `%essence_bounty_top_amount%` |
| channels | `%essence_channel%` (the player's selected channel) |
| mobstack | `%essence_spawners_count%`, `%essence_spawners_world%` (spawners in the player's world), `%essence_spawners_owned%` (spawners the player placed), `%essence_spawners_stack%` (total stack size of the player's own spawners) |
| claims | `%essence_claim_count%`, `%essence_claim_blocks%`, `%essence_claim_at%` |
| crates | `%essence_crate_count%`, `%essence_crate_list%`, `%essence_crate_keys_<crate>%` (keys of one crate held in the inventory), `%essence_crate_key_total%` (all crate keys held) |
| enchants | `%essence_enchant_count%`, `%essence_enchant_list%`, `%essence_enchant_level_<enchant>%` (level on the held item) |
| market | `%essence_market_listings%` (listings the player may see), `%essence_market_lots%` (own listings), `%essence_market_cooldown%` (seconds until the player may buy again), `%essence_market_total%` (all listings), `%essence_market_value%` (total asking price of the player's own listings) |
| stats | `%essence_stats_kills%`, `%essence_stats_deaths%`, `%essence_stats_kd_ratio%` (two decimals), `%essence_stats_playtime%` (such as `1m 30s`), `%essence_stats_playtime_seconds%`, `%essence_stats_blocks_mined%` |
| auction house | `%essence_auction_lots%` (own listings), `%essence_auction_claims%` (items waiting to claim), `%essence_auction_total%` (all listings), `%essence_auction_max_lots%`, `%essence_auction_expiring%` (seconds until the player's soonest listing expires), `%essence_auction_value%` (total asking price of the player's own lots) |
| chest shops | `%essence_chestshop_count%` (shops the player owns), `%essence_chestshop_total%`, `%essence_chestshop_value%` (total price of the player's own shops) |
| punishments | `%essence_punishments_total%`, `%essence_punishments_active%`, `%essence_punishments_last%` (type of the newest entry, or `none`), `%essence_punishments_last_reason%` |
| reports | `%essence_reports_open%` (queue size), `%essence_reports_mine%` (filed by the player), `%essence_reports_cooldown%` (seconds until the player may report again) |
| tickets | `%essence_tickets_open%` (the staff queue size), `%essence_tickets_mine%` (the player's own tickets still waiting), `%essence_tickets_cooldown%` (seconds until the player may file again) |
| voting | `%essence_votes_total%` (the player's total votes), `%essence_votes_streak%` (their current streak), `%essence_votes_pending%` (votes queued for their next join), `%essence_votes_sites%` (configured vote sites), `%essence_votes_top%` and `%essence_votes_top_total%` (the top voter and their count) |
| timed ranks | `%essence_rank_expiry%` (time left on the longest-running rank), `%essence_rank_count%`, `%essence_rank_list%` |
| rewards | `%essence_daily_streak%`, `%essence_votes%` (alias `%essence_vote_count%`), `%essence_daily_ready%` |
| taxing | `%essence_taxing_interval%` (seconds), `%essence_taxing_next_run%` (seconds until the next run, `0` while the task is off), `%essence_taxing_percent%`, `%essence_taxing_payout%`, `%essence_taxing_last_taxed%`, `%essence_taxing_last_tax_total%`, `%essence_taxing_last_paid%`, `%essence_taxing_last_payout_total%` |
| random events | `%essence_events_count%`, `%essence_events_list%`, `%essence_events_interval%` (seconds), `%essence_events_chance%` (percent) |
| death | `%essence_death_corpse%` (true/false), `%essence_death_corpse_items%`, `%essence_death_ban%`, `%essence_death_ban_remaining%` |
| holograms | `%essence_holograms_visible%` (holograms this player may see), `%essence_holograms_count%` |
| npcs | `%essence_npcs_visible%` (NPCs this player may see), `%essence_npcs_count%` |
| block log | `%essence_blocklog_count%` (all entries), `%essence_blocklog_player%` (entries recorded for the player) |
| per-world spawns | `%essence_world_spawn%` (the player's world spawn coordinates) |
| quests and achievements | `%essence_quests_completed%`, `%essence_quests_total%`, `%essence_quests_progress_<id>%`, `%essence_achievements_completed%`, `%essence_achievements_total%`, `%essence_achievements_progress_<id>%`, `%essence_achievements_<id>%` |
| HUD | `%essence_hud_visible%` (alias `%essence_hud_enabled%`: whether the player sees any HUD section) |
| PvP | `%essence_pvp_<world>%` (whether PvP is allowed in that world) |
| command statistics | `%essence_command_uses_<command>%` (the player's own run count) |
| anticheat | `%essence_anticheat_frozen%` (whether the player is frozen), `%essence_anticheat_frozen_count%` (online players frozen), `%essence_anticheat_hooks%` (anti-cheat plugins hooked) |
| banks | `%essence_bank_<currency>%` (the player's balance in that currency) |
| status API | `%essence_statusapi_running%` (whether the listener is bound), `%essence_statusapi_port%` (the bound port, or the configured port while it is stopped) |

## Modules

Every feature is a module that can be switched off in `config.yml` under
`modules:`. A disabled module does not register its commands, listeners or
scheduled tasks: its commands and every alias of them answer as disabled and
stay out of tab completion and the help list, a command class already loaded
before the switch is released on reload, its listeners stop hearing events and
its tasks stop running. Every module except `voting` ships enabled, so a default config behaves as before.

To turn a module off, set its `enabled` switch to `false` and run
`/essence reload`, or open `/essence menu` and click **Modules**: the screen
lists every module with its live on/off state, writes and reloads
`config.yml` through the same validated editor as the configs page, and
refuses with the store's reason when the write fails. It is gated on
`essence.config.config.yml`.

Right-clicking **holograms** or **npcs** on that screen opens the module's
settings page (`essence.hologram.admin` / `essence.npc.admin`). Holograms can
be created, edited line by line, re-coloured, permission-gated, moved to your
position and deleted; NPCs can be created and have their entity type, name,
click command, permission and per-NPC click cooldown changed, moved or
deleted. Each edit writes the module's own file through the same store the
commands use, so its messages and its refusal on a failed write are the same.
A **Config settings** row on each of those two screens opens the module's key
screen: `holograms.line-spacing`, `holograms.max-lines` and
`holograms.refresh-seconds`, or `npcs.default-type` and
`npcs.click-cooldown-ms`, from `config.yml`.

The same right-click opens **kits** (`essence.createkit`) and **warps**
(`essence.setwarp`): a kit's items and cooldown can be created, changed,
added, removed and deleted, and a warp can be created at your position with
its category, permission node, position and deletion edited there. A warp's
own permission node, when set, is the node `/warp` checks instead of
`essence.warps.<name>`.

Right-clicking **channels**, **timedranks**, **events**, **perworld**, **pvp**,
**economy**, **crates**, **enchants**, **items**, **death**, **cmdstats**,
**quests** or **blocklog** opens that module's key screen: `chat.channels.<name>.<field>`,
`timedranks.default-duration-hours`, `crates.*`, `enchants.*`, `item-factory.*`,
every `death.*` key including the `death.worlds.<world>.*` overrides and
`cmdstats.*` from `config.yml`, `events.yml`'s
`settings.*` and per-event `radius`/`fall-seconds`/`despawn-seconds`/`weight`/
`permission`/`enabled`, `perworld.yml`'s `spawn-on-join` and `spawn-on-respawn`,
`pvp.yml`'s `default` plus any `worlds.<world>` override, and `config.yml`'s
`currency-symbol`, `currency-symbol-suffix`, `starting-balance`,
`show-zero-baltop`, `baltop-entry-limit`, `quests.announce-achievements`,
`blocklog.max-entries`, `blocklog.retention-hours`, `blocklog.lookup-limit` and
`blocklog.confirm-seconds`. Each row shows the live value the
plugin is serving and a click writes the new one through the config editor, so
a value the file refuses leaves it untouched and shows the reason; the screen is
gated on the file's own `essence.config.<file>` node. Economy answers are
checked before the file is touched: a currency symbol must be one non-digit
character, a starting balance a number of zero or more, and a baltop size a
positive count or `-1` for no limit. The hologram screen takes a line spacing
from 0.05 to 10, a max-lines count from 1 and a refresh from 0 to 3600 seconds;
the NPC screen takes a spawnable entity type and a cooldown of zero or more
milliseconds; `quests.announce-achievements` is `true` or `false`; and the
block log takes a max-entries and retention-hours count from 1, a lookup limit
from 1 to 100 and a confirm window from 1 second. A list row such as `cmdstats.excluded` is
shown read-only and says it is edited in `config.yml`.

Right-clicking **homes** or **spawn** opens that module's key screen, and the
**kits** and **warps** list screens each carry a **Module settings** row that
opens theirs. Homes lists `world-home-permissions`, `compass-towards-home-perm`,
`spawn-if-no-home`, `confirm-home-overwrite` and every
`sethome-multiple.<rank>` count; warps lists `per-warp-permission` and each
`warps.categories.<id>.title` and `.icon`; spawn lists `spawn-on-join`,
`respawn-at-home`, `respawn-at-home-bed`, `respawn-at-anchor`,
`random-spawn-location`, `random-respawn-location`,
`respawn-listener-priority` and `spawn-join-listener-priority`; kits lists
`kit-auto-equip`, `skip-used-one-time-kits-from-kit-list`,
`pastebin-createkit` and `use-nbt-serialization-in-createkit`. Switches take
`true` or `false`, a home limit a whole number of 1 or more, the two listener
priorities one of `none`, `lowest`, `low`, `normal`, `high` or `highest`, and
the two random locations a name or `none`; anything else is refused before
`config.yml` is touched. A `spawn-on-join` written as a group list is shown
read-only, and the screen still edits while its module is switched off.

Right-clicking **warnings**, **moderation**, **chat** or **afk** opens its key
screen from `config.yml`: warnings lists `warnings.notify-staff`; moderation
lists `max-mute-time`, `max-tempban-time`, `mute-commands`, `socialspy-commands`
and the socialspy switches; chat lists `chat.radius`, the shout and question
switches, `chat.paper-chat-events` and the last-message-reply settings; and afk
lists `auto-afk`, `auto-afk-timeout`, its cancel, freeze and sleep switches,
`afk-list-name`, `broadcast-afk-message` and `afk-timeout-commands` when set.
Durations accept a whole number of seconds from 1 or `-1` for no limit, the
chat radius and reply timeout accept zero or more whole seconds, and switches
accept `true` or `false`. List settings such as `mute-commands` and `afk-timeout-commands`
are shown read-only and say they are edited in `config.yml`. The
`chat.format`, `chat.group-formats` and `chat.world-aliases` tables stay
read-only and are edited in `config.yml`; the `chat.channels.*` keys are edited
on the **channels** screen.

The same key screen opens **auction-house**, **chest-shops** and **market**
from `config.yml`: auction house lists `max-lots-per-player`,
`listing-fee-percent`, `sale-tax-percent`, `default-duration-hours` and
`expire-check-seconds`; chest shops lists `tax-percent`, `min-price` and
`max-price`; market lists `max-lots-per-player`, `listing-fee-percent`,
`tax-percent`, `default-duration-hours`, `expire-check-seconds` and
`buy-cooldown-seconds`. Percentages accept 0 to 100, lot counts a whole
number from 1, hours any number from 1, prices any number from 0 and the second
intervals a whole number from 0, so a value outside them is refused before the
file is written.

The same key screen opens **worth**, **bounties**, **trade** and **mobstack**.
**mobstack** lists `config.yml`'s `mobstack.max-stack`, `mobstack.radius`,
`mobstack.name-format` and `mobstack.spawner-interval`, plus the spawner
block's `mobstack.spawner.spawn-count`, `radius`, `max-mobs`, `contained`,
`stack-cap`, `stack-speed-percent`, `stack-min-interval`, `stack-hologram`,
the `stack-hologram-format`, `stack-name-format`, `stack-lore-format`,
`owner-lore-format`, `upgrades.enabled`, `upgrades.tier-lore-format`,
`drops.mode`, `drops.keep-on-ground`, `limits.enabled`, `limits.default`,
`obtaining.recipe.enabled`, `obtaining.recipe.type` and
`obtaining.shop.price` keys. Its numbered upgrade tiers, per-mob loot tables,
per-mob payouts and experience, per-world switches, region boxes, recipe
pattern and ingredient map and per-mob shop prices are tables the screen
cannot edit: they are documented read-only in `ModuleSettingChecks` and edited
in `config.yml`.
**trade** lists
`trade.request-timeout-seconds`, the seconds a `/trade` request stays pending
before the target can no longer answer it. **worth** lists every price under
`worth:` in `worth.yml` and **bounties** every player pool
`bounties.<player>.total` in `bounties.yml`. A worth price takes any number
from `-1` (not sellable) up, a bounty pool any number from zero, the trade
timeout a whole number of seconds from 1 to 3600, the stack limit, spawner
count and stack cap a whole number from 1, max-mobs and the limits default a
whole number from zero, the stack speed percent a whole percent from 0 to 100, the stack
minimum interval and spawner interval a whole number of ticks from 1 to 72000,
the drops mode `replace` or `add`, the recipe type a spawnable entity type, the
shop price a number from zero, the radius any number from zero and the formats
a non-empty string. A value outside them is refused before the file
is drafted; a list row is shown read-only and says so. All four screens stay
available while their module is switched off, and are gated on their file's own
`essence.config.<file>` node.
Right-clicking **help**, **selectors**, **protect** or **antibuild** opens that
module's key screen on `config.yml`: help lists `non-ess-in-help` and
`hide-permissionless-help`; selectors lists `selectors.max-dispatches` and the
`selectors.deny` and `selectors.other-plugins` lists, which are shown read-only
and edited in `config.yml`; protect lists every `protect.prevent.*` and
`protect.disable.*` switch except the AntiBuild ones, plus
`protect.creeper.max-height` and `protect.enderdragon-fakeexplosions`;
antibuild lists `protect.disable.build`, `protect.disable.use` and
`protect.disable.warn-on-build-disallow`. The `protect.alert.*` and
`protect.blacklist.*` block lists stay read-only and are edited in
`config.yml`. The dispatch limit takes a whole
number of 1 or more and the creeper max height a whole number of -1 or more (a
minus one lets creepers explode at any height); anything else is refused before
`config.yml` is touched.

Right-clicking **signs**, **mobs**, **utilities** or **fun** opens that
module's key screen on `config.yml`: signs lists `sign-use-per-second`,
`allow-old-id-signs` and the `enabledSigns` and `unprotected-sign-names` lists,
which are shown read-only and edited in `config.yml`; mobs lists
`spawnmob-limit`; utilities lists `heal-cooldown`, `remove-effects-on-heal`,
`near-radius`, `send-fly-enable-on-join`, `world-time-permissions`,
`max-walk-speed` and `max-fly-speed`; fun lists `warn-on-smite`,
`max-projectile-speed`, `tree-command-range-limit` and
`milk-bucket-easter-egg`. The sign rate takes a whole number from 1 to 20, the
spawn limit a whole number of 1 or more, the heal cooldown a whole number of
seconds of zero or more, the near radius a whole number of 1 or more, the two
speeds a number from 0.1 to 1.0, the projectile speed a number of 0.1 or more
and the tree range a whole number of 1 or more; anything else is refused before
`config.yml` is touched.

The same key screen opens **punishments**, **mail**, **tickets** and **jails**
from `config.yml`: `punishments.history-limit` (a whole number from 0) and
`punishments.confirm-apply` (true or false); `mail.attachments.enabled`,
`item-enabled` and `money-enabled` (true or false) with
`mail.attachments.max-money` (a number from 0); `tickets.cooldown-seconds` (a
whole number of seconds from 0) and `tickets.max-message-length` (a whole number
from 1); and `jail-online-time` (true or false) with `teleport-when-freed` (back,
off or a policy name).

```yaml
modules:
  bounties:
    enabled: false
  # every other module has the same entry; see config.yml for the full list
```

Right-clicking **rewards**, **reports**, **banks** or **stats** opens its key
screen from `config.yml`: rewards lists `daily.money-per-day`,
`daily.max-streak-days`, `daily.cooldown-hours`, `daily.grace-hours`, `vote.money`
and `vote.leaderboard-size`; reports lists `cooldown-seconds` and
`max-reason-length`; banks lists `interest-enabled` and
`interest-interval-minutes`; stats lists the four `track.*` switches,
`leaderboard-size` and `playtime-flush-seconds`. The
`rewards.multipliers.<group>` map stays read-only and is edited in
`config.yml`. Payouts are whole amounts from
0, streak and reason-length counts a whole number from 1, hours a number from 0,
the interval and flush keys whole numbers from 0, and the switches `true` or
`false`; anything else is refused before the file is written.

Right-clicking **statusapi**, **geoip**, **gui** or **bossbar** closes the set:
statusapi lists `statusapi.host`, `statusapi.port`, `statusapi.sample-seconds`
and `statusapi.sparkline-capacity` from `config.yml` (a port must be 1–65535 and
a host must be a name or address the machine can bind; the bearer token stays
file-only); geoip lists `database.show-cities`, `database.download-if-missing`,
`database.update.enable`, `database.update.by-every-x-days`, `show-on-login`,
`show-on-whois` and `enable-locale` from `geoip.yml`, which now reloads through
the same service as the other module files; gui and bossbar list their
`gui.yml` and `bossbars.yml` rows read-only: `gui.yml` is not a reload target
and the config editor does not edit either file. Every module that offers a settings screen now opens one on right-click; the
`voting` module's `voting:` section stays a `config.yml` edit only.

Right-clicking **claims** opens its settings screen for `claims.max-area` and
`claims.price-per-block`; right-clicking **hud** opens one for the refresh in
seconds and the `scoreboard-enabled`, `bossbar.enabled` and `tablist.enabled`
section switches. Both use the same validated config editor as every module
settings screen, so an invalid value or a refused write leaves the file
untouched and reports the refusal.

Right-clicking **teleport** opens the safety and timing keys of `config.yml`:
`teleport-safety`, `force-disable-teleport-safety`, `force-safe-teleport-location`,
`consider-world-height-for-teleport-safety`, `is-water-safe`,
`teleport-passenger-dismount`, `force-passenger-teleportation`,
`teleport-cooldown`, `teleport-delay`, `teleport-invulnerability` and
`teleport-to-center`. The three times take a whole number of seconds from 0 to
3600 and the switches take `true` or `false`, both checked before the draft.
**backup** offers `backup.interval` (whole minutes from 1 to 10080),
`backup.always-run` and `backup.command` when the file holds it.
**random-teleport** reads `tpr.yml`: `default-location` cannot be empty, and the
`excluded-biomes` list is shown read-only. **worlds** reads `worlds.yml` and
lists `default-world` plus every `worlds.<world>.*` key the file holds; the
view distance accepts 2 to 32, difficulty one of `PEACEFUL`, `EASY`, `NORMAL`
or `HARD`, gamemode one of `SURVIVAL`, `CREATIVE`, `ADVENTURE` or `SPECTATOR`,
and the `pvp`, `keep-spawn-loaded` and `enforce-gamemode` switches `true` or
`false`. All four screens still open while their module is switched off, so a
server can be configured before it is enabled.

A coverage guard keeps those screens honest: every key in a named module
section of the shipped `config.yml` is either shown by a module settings screen
or documented read-only with its reason in `ModuleSettingChecks`.

Every saved row takes effect in the running plugin; no restart is needed for a
settings screen edit. A row that sets the interval of a repeating task — the
`events` roll, the `auction-house` and `market` expiry checks, the `banks`
interest payout, the `hud` refresh and the rest — also reschedules the task
that is already ticking, so the new period is the one the server runs on.

The shipped `config.yml` lists each module with its id and what it owns:
`homes`, `warps`, `spawn`, `kits`, `teleport`, `random-teleport`, `economy`,
`auction-house`, `chest-shops`, `market`, `worth`, `bounties`, `trade`, `bossbar`, `jails`, `warnings`, `moderation`,
`punishments`, `mobstack`,
`chat`, `channels`, `mail`, `death`, `afk`, `backup`, `worlds`, `signs`, `items`, `mobs`,
`utilities`, `fun`, `help`, `holograms`, `npcs`, `stats`, `cmdstats`, `rewards`, `claims`, `reports`, `crates`, `quests`, `enchants`, `timedranks`,
`events`, `blocklog`, `perworld`, `anticheat`, `hud`, `pvp`, `tickets`, `taxing`, `statusapi`, `gui`, `banks`,
`selectors`, `protect`, `antibuild`, `geoip` and `voting`. A module that has no entry in the file stays enabled, and a value
that is not `true` or `false` is reported on the console and ignored. Core
plumbing (`/essence` itself, permissions, user storage) is not a module;
the update check, anonymous metrics and crash reporting already have their
own top-level switches in `config.yml` and `sentry.enabled`.

A switch also stops the background work that belongs to its module: the
`afk` switch ends the automatic away status, `moderation` stops the timer's
mute-expiry pass and `jails` the sentence-expiry pass, and `chat` stops the
mute hold and ignore filter the shared player listener applied to chat.
Records that outlive the module keep applying: a ban written while
`moderation` was on is still enforced at login, because the ban records exist
independently of the module switch.

### Death handling

The `death` module decides what a dying player keeps, what is stored and
whether they can rejoin:

- **Keep XP and keep inventory**: `essence.death.keepxp` keeps the player's
  level and experience, `essence.death.keepinv` keeps their whole inventory.
  `death.keep-xp: true` and `death.keep-inventory: true` grant the same to
  every player.
- **Corpses**: with `death.corpse.enabled: true` (the default) the drops are
  written to `deaths.yml` before anything is cleared, and `/death claim`
  (`essence.death.corpse`) returns them. One corpse is kept per player: dying
  again before claiming leaves the new drops on the ground and tells the
  player to claim first, and a write `deaths.yml` refuses leaves the drops on
  the ground as well.
- **Death ban**: `death.ban.seconds` bars a player from joining for that many
  seconds after dying; the refused join names the time left. `/death unban
  <player>` (`essence.death.admin`) lifts the ban, and `/death status`
  (`essence.death`) shows the caller whether they are banned. PlaceholderAPI
  exposes `%essence_death_corpse%`, `%essence_death_corpse_items%`,
  `%essence_death_ban%` and `%essence_death_ban_remaining%`.

Every key applies to all worlds. `death.worlds.<world>.keep-xp`,
`.keep-inventory`, `.corpse.enabled` and `.ban-seconds` override it for one
world. `config.yml` carries the section commented with the defaults.

### Command statistics

The `cmdstats` module counts every Essence command a player or the console
runs, per command and per player, coalesced in memory and written to
`cmdstats.yml` on the flush `cmdstats.flush-seconds` schedules (0 writes only
at shutdown). A write the file refuses keeps the pending counts for the next
flush.

- `/cmdstats` (`essence.cmdstats`, default op) prints how many commands and
  runs have been counted; `/cmdstats top [limit]` lists the most used commands
  and `/cmdstats <command>` one command's count. Every view and the completion
  require `essence.cmdstats`; a viewer also sees only the commands their own
  `essence.<command>` permissions allow, so a player denied `essence.cmdstats`
  sees none of the rows.
- `cmdstats.excluded` names the commands that are never counted; it lists
  `cmdstats` itself by default.
- With PlaceholderAPI installed, `%essence_command_uses_<command>%` returns
  the player's own run count for that command, or 0 when the module is off or
  the player lacks the command's permission.

## Crash reporting

Essence can report its own crashes to Sentry. It is **off by default**: with the shipped
`sentry.enabled: false` and an empty `sentry.dsn`, no client is started, no connection is opened and
nothing leaves your server.

Turn it on by setting `sentry.enabled: true` and putting the DSN of your own Sentry project in
`sentry.dsn` in `config.yml`. Then, when a command, listener, scheduled task or async job started by
Essence throws, the stack trace is sent to that project so the cause can be found and fixed. An
exception that has no frame in Essence's own code — one thrown inside another plugin, the server or a
library — is dropped before it leaves the server.

A report contains the stack trace, the plugin version, the server software and Minecraft version, the
name of the command or feature that failed, and a random install id that Essence writes to
`plugins/Essence/install-id.txt` on first use. It never contains player names, UUIDs, IPs, chat, mail
or command contents, world names or file paths. Tracing, session tracking and breadcrumbs are off, and
at most 20 reports are sent per hour.

Both lines are read on `/essence reload`, so switching reporting on or off needs no restart. This is
the only switch: nothing is read from `SENTRY_*` environment variables.

```yaml
sentry:
  enabled: false   # nothing is sent until this is true and dsn is set
  dsn: ""
```

## Supported servers

- Paper is recommended; Spigot and CraftBukkit are supported where the API
  allows. Folia is **not** supported.
- Minecraft 1.8.8, 1.9.4, 1.10.2, 1.11.2, 1.12.2, 1.13.2, 1.14.4, 1.15.2,
  1.16.5, 1.17.1, 1.18.2, 1.19.4, 1.20.6, 1.21.11, 26.1.2, 26.2, 26.3 and **26.4**.
- Java 8 or newer at runtime.
- Vault is recommended for prefixes, suffixes and group support; LuckPerms is
  the recommended permissions plugin.
- [PlaceholderAPI](https://modrinth.com/plugin/placeholderapi) is **strongly
  recommended** and should be installed alongside Essence. It exposes
  Essence's `%essence_*%` placeholders — balance, homes, warps, kits, AFK,
  vanish, jails, mutes, warnings and more — to scoreboards, chat, tab lists and
  any other PlaceholderAPI plugin, and lets holograms and the Discord addon
  render placeholders from every installed PlaceholderAPI expansion. Install it
  from its official Modrinth page (or [placeholderapi.com](https://placeholderapi.com/),
  which links there).

## Building

The build uses the Gradle wrapper and a JDK 25 toolchain (auto-downloaded by
the foojay resolver); the produced jars target Java 8.

```sh
./gradlew build          # jars are written to jars/
./gradlew test           # unit tests
./gradlew :runServer     # development test server (use the leading colon)
```

New to Essence? [docs/GETTING-STARTED.md](docs/GETTING-STARTED.md) walks a server from
nothing to a working install and then lists what a new administrator usually gets wrong.
Writing a plugin against Essence? [docs/API.md](docs/API.md) lists what it publishes, the
events it fires, and a working example of each hook.

Other references: [docs/UPGRADING.md](docs/UPGRADING.md) for changes existing servers notice
and the EssentialsX import, [docs/WORTH.md](docs/WORTH.md) for the `worth.yml` rules,
[docs/GUI-STRINGS.md](docs/GUI-STRINGS.md) for the `gui.yml` keys,
[docs/MESSAGE-BUNDLES.md](docs/MESSAGE-BUNDLES.md) for message bundle coverage and parity,
[docs/USERDATA_WRITES.md](docs/USERDATA_WRITES.md) for the `UserData` write classes,
[docs/ANALYTICS.md](docs/ANALYTICS.md) for the bStats charts and opt-outs, and
[docs/CODEBASE_INDEX.md](docs/CODEBASE_INDEX.md) for the package and test map.

## Downloading

You do not have to build Essence to run it. Every release on the
[GitHub releases page](https://github.com/Unanimous-Inc/essence/releases/latest)
carries the ready-made jars:

- `Essence-<version>.jar` — the core plugin. This is the one to install.
- `EssenceDiscord-<version>.jar` — the Discord addon, if you use Discord.
- `EssenceXMPP-<version>.jar` — the XMPP addon, if you use XMPP.

Pick a `v*` release for a tested build; the `latest` release is a rolling
development build of `main` and may be unstable. Drop `Essence-<version>.jar`
and any addons you want into your server's `plugins/` directory and restart.
**Java 8 or newer** is required at runtime, and the server versions covered are
listed under [Supported servers](#supported-servers). Also install
[PlaceholderAPI](https://modrinth.com/plugin/placeholderapi) — it is strongly
recommended: it unlocks Essence's `%essence_*%` placeholders for scoreboards,
chat and other plugins, and lets holograms and the Discord addon render
PlaceholderAPI placeholders. The assets are attached by
[release.yml](.github/workflows/release.yml) on each `v*` tag.

## Upgrading from EssentialsX

The plugin data folder is now `plugins/Essence/`, and permissions use the
`essence.*` namespace.

Install Essence beside your existing EssentialsX folder, start the server once,
then read what an import would do:

```
/essence migrate essentials --dry-run
```

The dry run reads `plugins/Essentials/` and prints, per store, how many values it
would create, update, leave alone and refuse - and writes nothing. When those
counts look right, run the same command without `--dry-run`:

```
/essence migrate essentials
```

It merges the config, kits, warps, jail cells, item prices and every player
record - homes, balances, nicknames, mail, mute and jail state, ignore lists -
into Essence's own storage, copies every file it replaces into
`plugins/Essence/migration-backups/` first, and writes the full list of values it
could not carry over to `plugins/Essence/migration-report.txt`. It is safe to
repeat: a second run reports nothing created or updated and leaves every data
file byte-identical. Restart the server (or run `/essence reload`) to apply the
imported `config.yml` values. `--from <folder>` reads a folder other than
`plugins/Essentials`.

The addon folders still move by hand:

- `plugins/EssentialsChat/` → merge into `plugins/Essence/` (chat settings live in the core config)
- `plugins/EssentialsDiscord/` and `plugins/EssentialsDiscordLink/` →
  `plugins/EssenceDiscord/` (an existing `plugins/EssenceDiscordLink/config.yml` and
  `accounts.json` are migrated automatically on first start)
- `plugins/EssentialsGeoIP/config.yml` → `plugins/Essence/geoip.yml` (an existing
  `plugins/EssenceGeoIP/config.yml` is migrated automatically on first start)
- `plugins/EssentialsXMPP/` → `plugins/EssenceXMPP/`

Then replace `essentials.` permission nodes with `essence.` in your permissions
plugin. Back up your data before upgrading.

`NickChangeEvent` and `VanishStatusChangeEvent` now report affected and
controller consistently: `getAffected()` is the player changed and
`getController()` is the command sender (null for console). Listeners ported
mechanically from EssentialsX must swap their reads.

## License

GPL-3.0-or-later. You may use, modify and redistribute Essence under the same
license, including commercially, provided the license and source-access
obligations are met. The upstream files that carry a "version 3 or any later
version" header say the same thing. It cannot be relicensed under MIT while it
builds on GPL-licensed upstream code. See [LICENSE](LICENSE) and [NOTICE](NOTICE).
