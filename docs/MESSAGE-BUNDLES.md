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

44 locale bundles plus the two English ones, base 1737 keys. Counted after the repairs in this page.

| locale | keys | missing | carried English |
| --- | ---: | ---: | ---: |
| `bg` | 851 | 886 | 0 |
| `bs` | 217 | 1520 | 0 |
| `cs` | 1633 | 104 | 0 |
| `da` | 655 | 1082 | 3 |
| `de` | 1629 | 108 | 1 |
| `el` | 460 | 1277 | 0 |
| `es` | 1571 | 166 | 2 |
| `et` | 1300 | 437 | 0 |
| `eu` | 360 | 1377 | 0 |
| `fi` | 959 | 778 | 0 |
| `fil_PH` | 604 | 1133 | 0 |
| `fr` | 1629 | 108 | 1 |
| `ga_IE` | 1 | 1736 | 0 |
| `gv_IM` | 0 | 1737 | 0 |
| `he` | 829 | 908 | 0 |
| `hi_IN` | 26 | 1711 | 0 |
| `hr` | 444 | 1293 | 1 |
| `hu` | 1633 | 104 | 0 |
| `is_IS` | 0 | 1737 | 0 |
| `it` | 1629 | 108 | 9 |
| `ja` | 1408 | 329 | 0 |
| `ko` | 1629 | 108 | 0 |
| `lol_US` | 778 | 959 | 0 |
| `lt` | 1102 | 635 | 24 |
| `lv_LV` | 926 | 811 | 0 |
| `mn_MN` | 1 | 1736 | 0 |
| `nl` | 1221 | 516 | 0 |
| `no` | 1087 | 650 | 0 |
| `pl` | 1629 | 108 | 0 |
| `pt` | 1386 | 351 | 0 |
| `pt_BR` | 1620 | 117 | 1 |
| `ro` | 843 | 894 | 5 |
| `ru` | 1633 | 104 | 0 |
| `si_LK` | 14 | 1723 | 0 |
| `sk` | 1633 | 104 | 0 |
| `sr` | 12 | 1725 | 0 |
| `sr_CS` | 725 | 1012 | 0 |
| `sv` | 1108 | 629 | 3 |
| `th` | 582 | 1155 | 0 |
| `tr` | 1269 | 468 | 0 |
| `uk` | 1629 | 108 | 0 |
| `vi` | 1342 | 395 | 2 |
| `zh` | 1633 | 104 | 0 |
| `zh_HK` | 1294 | 443 | 3 |
| `zh_TW` | 1629 | 108 | 0 |


Two of these are not translation work at all: `gv_IM` (Manx), `is_IS` (Icelandic), `mn_MN` (Mongolian), `ga_IE`
(Irish) and `sr` hold between 0 and 12 keys, so they are empty exports rather than bundles. `lol_US` is deliberately
English by nature.

`en_GB` is complete against the base (1737 keys, 77 of them differing in British spelling), and `en` mirrors the base
exactly. Both are enforced by `MessageBundleParityTest`.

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

**Carried English, by locale (55 keys).** The ban-refusal lines are the ones players see most: `banJoin`,
`banIpJoin` and `tempbanJoin` are English in `da`, `es`, `lt`, `pt_BR`, `ro`, `sv`, `vi` and `zh_HK`.

| locale | keys |
| --- | --- |
| `da` | `banIpJoin`, `banJoin`, `tempbanJoin` |
| `de` | `versionDevDivergedBranch` |
| `es` | `banIpJoin`, `tempbanJoin` |
| `fr` | `serverSnapshot` |
| `hr` | `godMode` |
| `it` | `essenceCommandUsage3Description`, `tempbanJoin`, `toggleshoutCommandDescription`, `toggleshoutCommandUsage1Description`, `unlimitedCommandUsage1Description`, `unlimitedCommandUsage2Description`, `unlimitedCommandUsage3Description`, `versionDevDivergedBranch`, `versionOutputEconLayer` |
| `lt` | `banIpJoin`, `banJoin`, `cleaned`, `cleaning`, `commandHelpFailedForPlugin`, `configFileMoveError`, `connectionFailed`, `creatingConfigFromTemplate`, `duplicatedUserdata`, `essenceHelp1`, `essenceHelp2`, `failedToCloseConfig`, `failedToCreateConfig`, `failedToWriteConfig`, `geoIpUrlEmpty`, `geoIpUrlInvalid`, `invalidNumber`, `mobSpawnLimit`, `recipeBadIndex`, `tempbanJoin`, `upgradingFilesError`, `userdataMoveBackError`, `userdataMoveError`, `usingTempFolderForTesting` |
| `pt_BR` | `tempbanJoin` |
| `ro` | `banIpJoin`, `banJoin`, `homeRenamed`, `noMetaJson`, `tempbanJoin` |
| `sv` | `banIpJoin`, `banJoin`, `tempbanJoin` |
| `vi` | `banJoin`, `tempbanJoin` |
| `zh_HK` | `banIpJoin`, `banJoin`, `tempbanJoin` |

**Missing keys, largest first.** `bs` (1520), `eu` (1377), `hr` (1293), `el` (1277), `th` (1155), `fil_PH` (1133),
`da` (1082), `sr_CS` (1012), `lol_US` (959), `he` (908), `ro` (894), `bg` (886), `lv_LV` (811), `fi` (778),
`vi` (395), `pt` (351), `ja` (329). The bundles sitting at exactly 104 missing are the ones that tracked the base
until the 26.4 message wave and stopped there.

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
