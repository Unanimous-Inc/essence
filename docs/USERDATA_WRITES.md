# `UserData` setters and the write they make

Every `public void` method on `UserData` is in one of three classes, and
`Essence/src/test/java/dev/essence/core/UserDataSetterClassificationTest.java` fails when a new one is written without a
row here and in its list. That case is the guard: read it before adding a setter, and add the row in the same commit.

## 1. Write-and-throw

The setter writes the player's file on the calling thread with `config.writeNow()`, restores what it changed when the
write is refused, and throws `IllegalStateException` naming what could not be written. The caller answers the refusal —
`errorWithMessage` — and sends no message claiming the state first.

This is the shape for anything a player is told about, or that grants or settles something they keep: money, homes,
nicks, mutes, jails, kits, mail, ignores, powertools, god mode, fly mode, teleport toggles, socialspy, unlimited grants,
the mute and jail aggregates.

**Why:** the queued path (`config.save()`) hands the write to a queue that only logs a refusal, so the store would serve
a value the file never took, the player would be told it was theirs, and the next start would silently take it away.

## 2. Documented exemption

The setter keeps the queued write on purpose, and the reason is in the test's list. There are two families:

- **Records that warn rather than throw.** `setLastLocation` and `setLogoutLocation` are the two points `/back` returns
  to. They write through the refusing path and keep the point in memory on a refusal, because a record is neither a
  payment nor a limit: the teleport or the quit is never refused, and the refusal is a `WARNING` naming the player.
- **Bookkeeping with no reply.** `setLastWorldSeen`, `setLastAccountName`, `setGeoLocation`, `setNPC` — recorded by a
  listener or a join, never the subject of a message, and rewritten the next time the player moves, joins or is looked
  up. A refused write costs the accuracy of one of those records, not a claim.
- **Delegates and dead ends.** `setIgnoredPlayerUUIDs`, `setJailed`, `setJailTimeout`, `setOnlineJailedTime`,
  `addPastUsername`, `setConfigPropertyRaw` — either have no caller outside this class (the jail fields are written by
  the `setJailState` aggregate, which does write-and-throw) or exist only for the legacy API surface, which has no
  player waiting on a reply.

`setLastTeleportTimestamp` and `setLastHealTimestamp` are the third family: both **write through the refusing path but
never throw**, because a cooldown is a limit and a limit the file refuses must not cost the player the command. The stamp
stays in memory, the write runs on the primary thread, and a refusal is a `WARNING` naming the player. They are
exemptions because they do not throw, not because they queue — the heal stamp queued until #570, which left its refusal
in a queue that logs without a name.

`_setAfk` is an exemption with a mechanism rather than a preference: it is reached from the move, interact and chat
listeners, the auto-AFK timer and the quit path, so a throw would land in Bukkit's listener and scheduler code on every
step; and the persisted flag is cleared unconditionally by the join flow (`EssencePlayerListener`, `updateActivity(JOIN)`)
before anything reads it, so the file's copy has no consequence to lose.

## 3. No file write

`setMails`, `setIgnoredPlayers`, `setLastMessageReplyRecipient`, `setConfigProperty`, `startTransaction`, `stopTransaction`
either delegate to another row or change only in-memory state; the write belongs to their caller.

## Adding a setter

1. Decide the class by asking what the player is told, and what they lose if the file refuses.
2. Write it in the shape that class calls for.
3. Add the row to the list in `UserDataSetterClassificationTest` and, if it is an exemption, the reason to this file.
4. Run `./gradlew :Essence:test --tests '*UserDataSetterClassificationTest*'`.

The guard lists the *names*: a rename fails it too, deliberately, because a renamed setter is a new decision about which
class it belongs to.

This table proves the decision was made; the write path itself is proven only by that setter's own refusal case, so a
`WRITES` row silently reverted to `config.save()` would keep its row and stay green.
