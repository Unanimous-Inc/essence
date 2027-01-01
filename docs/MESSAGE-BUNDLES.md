# Message bundles: which keys each pack carries

Every player-facing string the plugin renders comes from `messages_<locale>.properties`, resolved through
`ResourceBundle` with `messages.properties` as the parent. A key that a locale does not have therefore falls back to
the English base text silently — the player sees English, not an error.

This page is the audit of what each shipped pack carries and the rules `MessageBundleParityTest` enforces.

## Which packs must stay complete

The three English-serving bundles — `messages.properties`, `messages_en` and `messages_en_GB` — carry every key. For
`messages_en` the values are compared too, after normalising the escaping the Crowdin export adds, and the three agree
on the numbered `/essence` usage chain.

The 45 locale packs are **partial translations on purpose**. A key a locale does not translate falls back to the base
text at runtime, which is a sentence the repository wrote and a player sees in English; a guessed translation would be
worse. Missing keys in those packs are therefore not defects.

What is a defect is a key a non-English pack *carries* that `messages.properties` does not define: a misspelled key is
never looked up, so the translator's line is dead, and key completeness cannot see it. The parity suite fails on those
unless the name is one of the keys the base dropped earlier and a translation still retains — see "Keys the base
dropped" below.

## Where the bundles stand

Base `messages.properties` has **2770 keys**; the table was counted at `f962a1611`. "Carried" is how many of those
base keys the pack defines, "missing" is the rest (which fall back to the base sentence), and "stale" is keys the pack
carries that the base no longer defines.

| locale | carried | missing | stale |
| --- | ---: | ---: | ---: |
| `bg` | 830 | 1940 | 21 |
| `bs` | 211 | 2559 | 6 |
| `cs` | 1608 | 1162 | 25 |
| `da` | 634 | 2136 | 21 |
| `de` | 1604 | 1166 | 25 |
| `el` | 444 | 2326 | 16 |
| `es` | 1546 | 1224 | 25 |
| `et` | 1276 | 1494 | 24 |
| `eu` | 347 | 2423 | 13 |
| `fi` | 937 | 1833 | 22 |
| `fil_PH` | 588 | 2182 | 16 |
| `fr` | 1604 | 1166 | 25 |
| `ga_IE` | 1 | 2769 | 0 |
| `gv_IM` | 0 | 2770 | 0 |
| `he` | 813 | 1957 | 16 |
| `hi_IN` | 26 | 2744 | 0 |
| `hr` | 427 | 2343 | 17 |
| `hu` | 1608 | 1162 | 25 |
| `is_IS` | 0 | 2770 | 0 |
| `it` | 1604 | 1166 | 25 |
| `ja` | 1384 | 1386 | 24 |
| `ko` | 1604 | 1166 | 25 |
| `lol_US` | 759 | 2011 | 19 |
| `lt` | 1084 | 1686 | 18 |
| `lv_LV` | 904 | 1866 | 22 |
| `mn_MN` | 1 | 2769 | 0 |
| `nl` | 1198 | 1572 | 23 |
| `no` | 1065 | 1705 | 22 |
| `pl` | 1604 | 1166 | 25 |
| `pt` | 1363 | 1407 | 23 |
| `pt_BR` | 1595 | 1175 | 25 |
| `ro` | 823 | 1947 | 20 |
| `ru` | 1608 | 1162 | 25 |
| `si_LK` | 14 | 2756 | 0 |
| `sk` | 1608 | 1162 | 25 |
| `sr` | 12 | 2758 | 0 |
| `sr_CS` | 704 | 2066 | 21 |
| `sv` | 1086 | 1684 | 22 |
| `th` | 562 | 2208 | 20 |
| `tr` | 1246 | 1524 | 23 |
| `uk` | 1604 | 1166 | 25 |
| `vi` | 1318 | 1452 | 24 |
| `zh` | 1608 | 1162 | 25 |
| `zh_HK` | 1271 | 1499 | 23 |
| `zh_TW` | 1604 | 1166 | 25 |

Some packs hold almost nothing: `gv_IM` and `is_IS` carry 0 base keys, `ga_IE` and `mn_MN` carry 1, `sr` 12 and
`si_LK` 14. `lol_US` is deliberately English by nature.

## Keys the base dropped

These 25 names are defined in some translation files but no longer in `messages.properties`. They are recorded in
`KNOWN_BASE_DROPPED_KEYS` so the typo guard tolerates the translations that still carry them; any other key a pack
carries that the base does not define fails the build.

`couldNotFindTemplate`, `creatingEmptyConfig`, `deleteFileError`, `deletingHomes`, `deletingHomesWorld`, `essChatNoSecureMsg`, `essenceHelp1`, `essenceHelp2`, `failedToCloseConfig`, `godDisabledFor`, `godEnabledFor`, `insufficientFunds`, `is`, `kickedAll`, `mailDelay`, `mailFormat`, `minimumBalanceError`, `nickDisplayName`, `requestTimedOut`, `resetBal`, `resetBalAll`, `spawnSet`, `teleportNewPlayerError`, `tptoggleCommandUsageDescription`, `usingTempFolderForTesting`

## Repaired here

- **Retired the lagging-bundle allowance.** `MessageBundleParityTest` used to list every non-English pack in
  `LAGGING_BUNDLES` and skip it, so nothing checked those files at all. The list is gone; the new guard discovers every
  pack on the classpath and fails when a pack carries a key the base does not define.
- **`messages_en_GB`** was missing 122 base keys, and four more that the base grew while that branch was in flight. They were copied in verbatim from the English base: this is an
  English bundle, so the base text *is* its own text, and no player-visible string changed — a missing key already
  resolved to that same text through the parent chain. The file is now held to key completeness by the parity test, so
  a new base key cannot go missing in it again.
- **`messages_no`** carried two values that were not Norwegian and not even the right message: `afkCommandUsage1` held
  `addedToAccount\=\u00a7a{0} has been added to your account.` and `anvilCommandUsage` held a fragment of
  `addedToOthersAccount`. Both are dropped, so those keys fall back to the base's usage line (`/<command> [message]`,
  `/<command>`) instead of rendering escaped garbage, and `MessageBundleShapeTest` now fails on any bundle value that
  carries a literal `\u` escape.

## Waiting on a translator

The missing-key counts above are the backlog: a key a pack does not carry renders the English base text for players on
that locale, and the guard keeps the key sets from acquiring typos while translators close the gap. Replacing English
lines that already sit in a translation is real work for someone who speaks the language.

**Argument shapes (57 keys, 20 bundles).** Separate from English text: a translation that passes a different set of
`MessageFormat` arguments than the base renders a value the player needs as nothing, or a missing argument as literal
`{0}`. Most of these are a sentence the translator restructured and are their call; `MessageArgumentParityTest` lists
each one and fails on a new one, so the list is a record rather than a growing silence.

## Checking a change

```
./gradlew :Essence:test --tests '*MessageBundleParityTest' --tests '*MessageArgumentParityTest' --tests '*MessageBundleShapeTest'
```

The parity test holds `en` to the base value by value, `en_GB` key by key, and every other pack to the unknown-key
rule: a pack key the base never defined is reported, while a missing translation is left to fall back to the base
sentence. Fixture cases beside those guards fail if the reporter itself stops naming a missing English key or a typo
key. The argument and shape tests hold the rest.
