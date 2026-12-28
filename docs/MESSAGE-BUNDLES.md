# Message bundles: what lags the English base

Every player-facing string the plugin renders comes from `messages_<locale>.properties`, resolved through
`ResourceBundle` with `messages.properties` as the parent. A key that a locale does not have therefore falls back to
the English base text silently — the player sees English, not an error — which is why a bundle can lag by a thousand
keys and nothing in the log says so.

This page records where that stands, what was repaired, and what is waiting on a translator.

## The two shapes of lag

**Missing keys.** A key in `messages.properties` that the bundle does not carry. The bundle resolves it to the English
base, so the locale is partly English.

**Carried English.** A key the bundle *does* carry whose text is byte-for-byte the base's, where the base's text is a
sentence rather than markup. These are the entries a translation misses without leaving a gap: the file looks complete
and the line is still English. Format-only strings (`/<command> [message]`, `{0}. {1}`, `<gray>`) are excluded from the
count — they are untranslated in every language on purpose — and so is anything that starts with `/`.

## Where the bundles stand

45 locale bundles plus the two English ones, base 2602 keys. Counted at `ab631db0a`; a key counts
as carried English when the bundle's value is the base's exactly and the base's value is a sentence, so a
value that starts with `/` or is only placeholders, brackets and colour tags is left out.

| locale | keys | missing | carried English |
| --- | ---: | ---: | ---: |
| `bg` | 851 | 1752 | 0 |
| `bs` | 217 | 2385 | 0 |
| `cs` | 1633 | 970 | 9 |
| `da` | 655 | 1948 | 14 |
| `de` | 1629 | 974 | 17 |
| `el` | 460 | 2143 | 3 |
| `es` | 1571 | 1032 | 19 |
| `et` | 1300 | 1303 | 1 |
| `eu` | 360 | 2243 | 0 |
| `fi` | 959 | 1644 | 9 |
| `fil_PH` | 604 | 1999 | 6 |
| `fr` | 1629 | 974 | 15 |
| `ga_IE` | 1 | 2601 | 0 |
| `gv_IM` | 0 | 2602 | 0 |
| `he` | 829 | 1774 | 0 |
| `hi_IN` | 26 | 2576 | 0 |
| `hr` | 444 | 2159 | 4 |
| `hu` | 1633 | 970 | 10 |
| `is_IS` | 0 | 2602 | 0 |
| `it` | 1629 | 974 | 27 |
| `ja` | 1408 | 1195 | 3 |
| `ko` | 1629 | 974 | 5 |
| `lol_US` | 778 | 1825 | 6 |
| `lt` | 1102 | 1501 | 42 |
| `lv_LV` | 926 | 1677 | 2 |
| `mn_MN` | 1 | 2601 | 0 |
| `nl` | 1221 | 1382 | 12 |
| `no` | 1087 | 1516 | 3 |
| `pl` | 1629 | 974 | 14 |
| `pt` | 1386 | 1217 | 9 |
| `pt_BR` | 1620 | 983 | 22 |
| `ro` | 843 | 1760 | 15 |
| `ru` | 1633 | 970 | 3 |
| `si_LK` | 14 | 2588 | 0 |
| `sk` | 1633 | 970 | 14 |
| `sr` | 12 | 2590 | 0 |
| `sr_CS` | 725 | 1878 | 8 |
| `sv` | 1108 | 1495 | 13 |
| `th` | 582 | 2021 | 1 |
| `tr` | 1269 | 1334 | 1 |
| `uk` | 1629 | 974 | 7 |
| `vi` | 1342 | 1261 | 16 |
| `zh` | 1633 | 970 | 12 |
| `zh_HK` | 1294 | 1309 | 12 |
| `zh_TW` | 1629 | 974 | 4 |


Four of these hold fewer than fifteen keys — `gv_IM` (Manx, 0), `is_IS` (Icelandic, 0), `ga_IE` (Irish, 1),
`mn_MN` (Mongolian, 1) — and `sr` (12) is barely more, so they are empty exports rather than bundles. `lol_US` is
deliberately English by nature.

`en_GB` is complete against the base (2602 keys, 77 of them differing in British spelling), and `en` is complete
too and matches the base value for value once MessageFormat escaping is normalised (39 values differ only in `''`
against `'`). Both are enforced by `MessageBundleParityTest`.

## Repaired here

- **`messages_en_GB`** was missing 122 base keys, and four more that the base grew while this branch was in flight. They were copied in verbatim from the English base: this is an
  English bundle, so the base text *is* its own text, and no player-visible string changed — a missing key already
  resolved to that same text through the parent chain. The file is now held to key completeness by the parity test, so
  a new base key cannot go missing in it again.
- **`messages_no`** carried two values that were not Norwegian and not even the right message: `afkCommandUsage1` held
  `addedToAccount\=\u00a7a{0} has been added to your account.` and `anvilCommandUsage` held a fragment of
  `addedToOthersAccount`. Both are dropped, so those keys fall back to the base's usage line (`/<command> [message]`,
  `/<command>`) instead of rendering escaped garbage, and `MessageBundleShapeTest` now fails on any bundle value that
  carries a literal `\u` escape.

## Waiting on a translator

Nothing in this table was machine-translated and nothing English was pasted into a translation. A missing key falls
back to a sentence the plugin ships and a maintainer wrote; a guessed sentence does not, so the guess is the worse of
the two. Each entry below is real work for someone who speaks the language.

**Carried English, by locale (358 keys).** A value that is byte-for-byte the base's is the one a
translation missed without leaving a gap: the file looks complete and the line still reads English.
The `pong`, `north`/`east`/`south`/`west` family and `chatTypeLocal` are the ones that repeat most.

| locale | keys |
| --- | --- |
| `cs` | `chatTypeLocal`, `helpOp`, `itemId`, `listAfkTag`, `localFormat`, `pingCommandDescription`, `pong`, `recipeGrid`, `whoisUuid` |
| `da` | `banIpJoin`, `banJoin`, `chatTypeLocal`, `east`, `north`, `northEast`, `northWest`, `pong`, `south`, `southEast`, `southWest`, `spectator`, `tempbanJoin`, `west` |
| `de` | `chatTypeLocal`, `itemId`, `localFormat`, `mobsAvailable`, `nearbyPlayersList`, `north`, `northWest`, `pingCommandDescription`, `recipeGrid`, `socialSpyPrefix`, `south`, `southWest`, `versionDevDivergedBranch`, `west`, `whoisOp`, `whoisTop`, `whoisUuid` |
| `el` | `chatTypeLocal`, `chatTypeSpy`, `versionOutputFine` |
| `es` | `banIpJoin`, `chatTypeLocal`, `east`, `errorWithMessage`, `itemId`, `nearbyPlayersList`, `north`, `northEast`, `northWest`, `recipeGrid`, `south`, `southEast`, `southWest`, `tempbanJoin`, `versionOutputFine`, `versionOutputUnsupported`, `versionOutputWarn`, `west`, `whoisWhitelist` |
| `et` | `pong` |
| `fi` | `east`, `north`, `northEast`, `northWest`, `pong`, `south`, `southEast`, `southWest`, `west` |
| `fil_PH` | `consoleName`, `east`, `north`, `northEast`, `northWest`, `pong` |
| `fr` | `chatTypeLocal`, `consoleName`, `east`, `listAfkTag`, `minute`, `minutes`, `nearbyPlayersList`, `north`, `northEast`, `questionFormat`, `recipeGrid`, `serverSnapshot`, `socialSpyPrefix`, `south`, `southEast` |
| `hr` | `cooldownWithMessage`, `godMode`, `listAfkTag`, `pong` |
| `hu` | `chatTypeLocal`, `itemId`, `localFormat`, `nearbyPlayersList`, `pingCommandDescription`, `pong`, `recipeGrid`, `socialSpyPrefix`, `whoisOp`, `whoisUuid` |
| `it` | `broadcast`, `chatTypeLocal`, `consoleName`, `east`, `essenceCommandUsage3Description`, `itemId`, `listAfkTag`, `localFormat`, `nearbyPlayersList`, `north`, `northEast`, `pingCommandDescription`, `pong`, `recipeGrid`, `socialSpyPrefix`, `south`, `southEast`, `tempbanJoin`, `toggleshoutCommandDescription`, `toggleshoutCommandUsage1Description`, `unlimitedCommandUsage1Description`, `unlimitedCommandUsage2Description`, `unlimitedCommandUsage3Description`, `versionDevDivergedBranch`, `versionOutputEconLayer`, `whoisUuid`, `whoisWhitelist` |
| `ja` | `broadcast`, `chatTypeLocal`, `pong` |
| `ko` | `east`, `itemId`, `pong`, `recipeGrid`, `whoisUuid` |
| `lol_US` | `meSender`, `minute`, `none`, `north`, `northEast`, `northWest` |
| `lt` | `alertBroke`, `alertPlaced`, `alertUsed`, `banIpJoin`, `banJoin`, `chatTypeSpy`, `cleaned`, `cleaning`, `commandHelpFailedForPlugin`, `configFileMoveError`, `connectionFailed`, `creatingConfigFromTemplate`, `duplicatedUserdata`, `east`, `essenceHelp1`, `essenceHelp2`, `failedToCloseConfig`, `failedToCreateConfig`, `failedToWriteConfig`, `geoIpUrlEmpty`, `geoIpUrlInvalid`, `invalidNumber`, `is`, `mobSpawnLimit`, `north`, `northEast`, `northWest`, `pong`, `recipeBadIndex`, `recipeNothing`, `south`, `southEast`, `southWest`, `spawned`, `spectator`, `tempbanJoin`, `upgradingFilesError`, `userdataMoveBackError`, `userdataMoveError`, `usingTempFolderForTesting`, `walking`, `west` |
| `lv_LV` | `chatTypeSpy`, `pong` |
| `nl` | `bed`, `bedNull`, `chatTypeLocal`, `consoleName`, `helpOp`, `is`, `itemId`, `north`, `northWest`, `pong`, `spectator`, `west` |
| `no` | `north`, `pong`, `south` |
| `pl` | `chatTypeLocal`, `east`, `itemId`, `localFormat`, `nearbyPlayersList`, `pingCommandDescription`, `pong`, `recipeGrid`, `socialSpyPrefix`, `south`, `southEast`, `southWest`, `west`, `whoisUuid` |
| `pt` | `east`, `north`, `northEast`, `pingCommandDescription`, `pong`, `south`, `southEast`, `southWest`, `west` |
| `pt_BR` | `chatTypeLocal`, `consoleName`, `itemId`, `kits`, `listAfkTag`, `localFormat`, `mobsAvailable`, `nearbyPlayersList`, `north`, `northEast`, `pingCommandDescription`, `pong`, `realName`, `recipeGrid`, `south`, `southEast`, `southWest`, `tempbanJoin`, `warps`, `whoisAFK`, `whoisOp`, `whoisUuid` |
| `ro` | `banIpJoin`, `banJoin`, `east`, `homeRenamed`, `noMetaJson`, `north`, `northEast`, `northWest`, `pong`, `south`, `southEast`, `southWest`, `spectator`, `tempbanJoin`, `west` |
| `ru` | `itemId`, `recipeGrid`, `whoisUuid` |
| `sk` | `chatTypeLocal`, `chatTypeSpy`, `helpOp`, `itemId`, `listAfkTag`, `localFormat`, `nearbyPlayersList`, `pingCommandDescription`, `pong`, `recipeGrid`, `socialSpyPrefix`, `whoisAFK`, `whoisUuid`, `whoisWhitelist` |
| `sr_CS` | `chatTypeSpy`, `east`, `north`, `northEast`, `northWest`, `pong`, `spectator`, `west` |
| `sv` | `banIpJoin`, `banJoin`, `east`, `north`, `northEast`, `northWest`, `pong`, `south`, `southEast`, `southWest`, `spectator`, `tempbanJoin`, `west` |
| `th` | `chatTypeSpy` |
| `tr` | `pong` |
| `uk` | `chatTypeSpy`, `itemId`, `listAfkTag`, `recipeGrid`, `socialSpyPrefix`, `whoisAFK`, `whoisUuid` |
| `vi` | `banJoin`, `chatTypeSpy`, `east`, `itemId`, `localFormat`, `north`, `northEast`, `northWest`, `pingCommandDescription`, `pong`, `recipeGrid`, `south`, `southEast`, `southWest`, `tempbanJoin`, `west` |
| `zh` | `chatTypeLocal`, `east`, `localFormat`, `north`, `northEast`, `northWest`, `recipeGrid`, `socialSpyPrefix`, `south`, `southEast`, `southWest`, `west` |
| `zh_HK` | `banIpJoin`, `banJoin`, `east`, `north`, `northEast`, `northWest`, `south`, `southEast`, `southWest`, `spectator`, `tempbanJoin`, `west` |
| `zh_TW` | `chatTypeLocal`, `localFormat`, `recipeGrid`, `socialSpyPrefix` |

**Missing keys, largest first.** `bs` (2385), `eu` (2243), `hr` (2159), `el` (2143), `th` (2021),
`fil_PH` (1999), `da` (1948), `sr_CS` (1878), `lol_US` (1825), `he` (1774), `ro` (1760), `bg` (1752),
`lv_LV` (1677), `fi` (1644), `no` (1516), `lt` (1501), `nl` (1382), `tr` (1334), `zh_HK` (1309),
`et` (1303), `vi` (1261), `pt` (1217), `ja` (1195). The bundles sitting at 970 or 974 missing are the
ones that tracked the base until a message wave and stopped there: `cs`, `hu`, `ru`, `sk` and `zh` at
970, and `de`, `fr`, `it`, `ko`, `pl`, `uk` and `zh_TW` at 974.

**Argument shapes (57 keys, 20 bundles).** Separate from English text: a translation that passes a different set of
`MessageFormat` arguments than the base renders a value the player needs as nothing, or a missing argument as literal
`{0}`. Most of these are a sentence the translator restructured and are their call; `MessageArgumentParityTest` lists
each one and fails on a new one, so the list is a record rather than a growing silence.

## Checking a change

```
./gradlew :Essence:test --tests '*MessageBundleParityTest' --tests '*MessageArgumentParityTest' --tests '*MessageBundleShapeTest'
```

The parity test holds `en` to the base value by value and `en_GB` key by key, and fails when a new locale file appears
without anyone deciding whether it has to track the base. The argument and shape tests hold the rest.
