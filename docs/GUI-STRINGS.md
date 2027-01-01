# Configurable GUI text

`gui.yml` owns the text of the built-in menus. Titles live under `titles:`, item materials under
`items:`, and every row label, button label, hint and refusal under `labels:` or `messages:`.
Changing a value in `gui.yml` and running `/essence reload` (or restarting the server) changes
what players read; no code edit is needed.

## What moved into `gui.yml`

### Fixed labels and buttons (`labels:`)

| Key | Used for |
| --- | --- |
| `labels.nav-previous`, `labels.nav-next` | The paging arrows on any list with more than one page. |
| `labels.nav-back`, `labels.nav-close` | The Back and Close buttons in every menu footer. |
| `labels.button-search`, `labels.button-search-again` | The player picker's search buttons. |
| `labels.button-economy-commands` | The economy picker's command-list button. |
| `labels.button-config-add-entry` | The config list's add-entry button. |

### Row labels (`labels:`)

| Key pattern | Used for |
| --- | --- |
| `labels.main-<entry>` | The rows of the main menu (`homes`, `warps`, `kits`, …). |
| `labels.category-<entry>` | The rows of the command category screen (`economy`, `moderation`, …). |
| `labels.action-<entry>` | The action rows of a player's detail page (`whois`, `ban`, `eco give`, …). Spaces in an id become `-` (for example `labels.action-eco-give`). |
| `labels.economy-<entry>` | The action rows of an economy page (`give`, `take`, `set`). |

If a key is absent (for example on a server that has never replaced its generated `gui.yml`),
the menu falls back to the same text the code shipped before the move.

### Wording fragments (`messages:`)

| Key | Used for |
| --- | --- |
| `messages.config-new-entry-suffix` | Appended to a config path when the prompt asks for a new list entry. |
| `messages.config-condensed-suffix` | Appended to a long value the config browser cuts short. It takes `{count}`. |
| `messages.npc-cooldown-default` | An NPC setting that inherits the module default. It takes `{ms}`. |
| `messages.npc-cooldown-ms` | An NPC's own click cooldown. It takes `{value}`. |
| `messages.sign-unavailable` | The refusal shown when the server cannot open a sign editor and the answer has to go in chat. |

Every shipped default keeps the exact text and colours the menus displayed before the move, so an
untouched server looks the same.

## Strings that stay in code

These are deliberately not in `gui.yml`:

- **Data owned by the player or the world.** Home, warp, kit, jail, hologram, NPC, module, world and
  permission node names, player names, warning and ban reasons, mail senders and bodies, report and
  ticket subjects, and config key paths are rendered as stored. Putting them in `gui.yml` would
  duplicate data the server already lets an owner change at its source.
- **Command names and usage lines.** The `/command` in a command row and the arguments beside it
  come from `GuiCommandRegistry`, which mirrors `plugin.yml`. Renaming a command is a plugin-level
  operation, not a menu label.
- **Item materials.** The `items:` section already maps each row to a Bukkit material name.
- **Placeholder-bearing item names built per view.** Rows that name a numbered record or combine
  stored fields — `#<id> <player>`, `<name>` with an offline marker, truncated mail rows, a
  player's balance card — are assembled from the record each time the page renders.
- **Sign editor layout.** `SignInputSupport` keeps the `? ` question prefix and the `Enter ` word
  because they are part of the fixed 15-character sign line and the listener uses the prefix to
  ignore the question lines when an answer arrives. Only the refusal line is configurable.
- **Code fallbacks.** `MenuManager` still carries the default `input-prompt`, `input-cancelled`
  and `input-timeout` lines as last-resort fallbacks when a key is missing. The shipped values live
  in `gui.yml`, so an owner changes them there. `sign-prompt` is historical: the sign editor shows
  its own question lines from `SignInputSupport`, not that key.
- **Internal diagnostics.** Exceptions, debug log lines and the `GuiCommandRegistry` table-shape
  errors are for operators reading logs, not for players reading menus.
