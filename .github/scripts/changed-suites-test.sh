#!/usr/bin/env bash
# The classifier's own cases. Run as the first step of the build job, so a change to
# .github/ (which routes to everything) cannot land an unrouted or over-routed diff
# without this failing first.
#
#   bash .github/scripts/changed-suites-test.sh
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
gate="$here/changed-suites.sh"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

fail=0
pass=0

# expect <name> <paths-as-$'...' or ""> <expected stdout> [expected exit]
expect() {
  local name="$1" paths="$2" want="$3" want_exit="${4:-0}"
  printf '%s' "$paths" >"$tmp/paths"
  local got rc=0
  got=$(bash "$gate" "$tmp/paths" 2>"$tmp/report") || rc=$?
  if [ "$rc" != "$want_exit" ]; then
    echo "FAIL $name: exit $rc, wanted $want_exit"
    echo "  stdout: $got"
    echo "  report: $(head -5 "$tmp/report")"
    fail=$((fail + 1)); return
  fi
  if [ "$got" != "$want" ]; then
    echo "FAIL $name: verdict"
    echo "  got:  $got"
    echo "  want: $want"
    fail=$((fail + 1)); return
  fi
  pass=$((pass + 1))
}

expect "core only" $'Essence/src/main/java/dev/essence/Foo.java\n' \
  $'core=true\ndiscord=true\nxmpp=true'
expect "providers only" $'providers/PaperProvider/src/main/java/Foo.java\n' \
  $'core=true\ndiscord=true\nxmpp=true'
expect "build-logic only" $'build-logic/src/main/groovy/x.groovy\n' \
  $'core=true\ndiscord=true\nxmpp=true'
expect "root build file" $'settings.gradle.kts\n' \
  $'core=true\ndiscord=true\nxmpp=true'
expect "workflow change" $'.github/workflows/build-pr.yml\n' \
  $'core=true\ndiscord=true\nxmpp=true'
expect "discord only" $'EssenceDiscord/src/main/java/dev/essence/discord/Foo.java\nEssenceDiscord/src/test/java/FooTest.java\n' \
  $'core=false\ndiscord=true\nxmpp=false'
expect "xmpp only" $'EssenceXMPP/src/main/java/dev/essence/xmpp/Foo.java\n' \
  $'core=false\ndiscord=false\nxmpp=true'
expect "both addons, no core" $'EssenceDiscord/src/a.java\nEssenceXMPP/src/b.java\n' \
  $'core=false\ndiscord=true\nxmpp=true'
expect "core beside an addon" $'Essence/src/a.java\nEssenceDiscord/src/b.java\n' \
  $'core=true\ndiscord=true\nxmpp=true'
expect "docs only runs nothing" $'docs/guides/commands.md\nREADME.md\nCHANGELOG.md\n' \
  $'core=false\ndiscord=false\nxmpp=false'
expect "an unowned path runs everything" $'assets/icon.png\n' \
  $'core=true\ndiscord=true\nxmpp=true'
expect "an empty list runs everything" '' \
  $'core=true\ndiscord=true\nxmpp=true'
expect "crlf list" $'EssenceXMPP/src/a.java\r\n' \
  $'core=false\ndiscord=false\nxmpp=true'

# The one answer this script must never give silently: no suite for a diff that is not
# documentation. The `*` fallback is what prevents it, so delete that arm in a copy and
# prove the guard fires — otherwise a future edit that removes the fallback has nothing
# watching it.
mutated="$tmp/mutated.sh"
awk '
  /^    \*\)$/ { in_fallback = 1; next }
  in_fallback && /^      ;;$/ { in_fallback = 0; next }
  !in_fallback { print }
' "$gate" >"$mutated"
if grep -q 'no rule claims this path' "$mutated"; then
  echo "FAIL guard: the mutation did not remove the fallback arm"
  fail=$((fail + 1))
else
  printf 'assets/icon.png\n' >"$tmp/paths"
  rc=0
  bash "$mutated" "$tmp/paths" >"$tmp/out" 2>"$tmp/err" || rc=$?
  if [ "$rc" = 1 ] && grep -q 'no suite was selected for a diff outside docs/' "$tmp/err"; then
    pass=$((pass + 1))
  else
    echo "FAIL guard: an unrouted non-docs path exited $rc instead of 1"
    echo "  stderr: $(tail -2 "$tmp/err")"
    fail=$((fail + 1))
  fi
fi

echo "changed-suites: $pass passed, $fail failed"
[ "$fail" -eq 0 ]
