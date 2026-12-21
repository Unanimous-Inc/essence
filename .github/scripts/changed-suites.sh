#!/usr/bin/env bash
# Which Gradle projects a diff needs.
#
#   changed-suites.sh [file]     reads changed paths (one per line) from file or stdin
#
# stdout carries the verdict CI acts on, three machine lines:
#
#   core=true|false     the :Essence suite (its tests are ~14 of a build's 15 minutes)
#   discord=true|false  :EssenceDiscord
#   xmpp=true|false     :EssenceXMPP
#
# stderr carries the report a person reads: every changed path, one RUN or SKIP line per
# suite with the path that decided it, and one `notice: ` line for the run annotation. A
# skipped suite is never silent — that is the whole point of printing this.
#
# The mapping:
#
#   Essence/**, providers/**, build-logic/**,
#   build.gradle, settings.gradle.kts, gradle.properties,
#   gradle/**, gradlew, gradlew.bat, .github/**   -> everything
#   EssenceDiscord/**                             -> the Discord suite
#   EssenceXMPP/**                                -> the XMPP suite
#   docs/**, *.md, LICENSE                        -> nothing: markdown cannot break a build
#   anything else (assets/, brand/, a path no arm
#     claims)                                     -> everything
#
# Core and build-logic changes run everything because every module compiles against
# :Essence and every project is configured by build-logic; a Discord-only or XMPP-only
# diff runs that module's build, which still compiles :Essence but does not run its
# suite.
#
# The fallback is deliberately "everything". A wrong RUN costs minutes on a hosted
# runner; a wrong SKIP ships an unproven change behind a green check that never ran.
set -euo pipefail

src=/dev/stdin
if [ "$#" -gt 0 ]; then
  src=$1
fi

core=false
discord=false
xmpp=false
core_why=""
discord_why=""
xmpp_why=""
count=0
non_docs=""
non_docs_any=false
paths=""

while IFS= read -r path || [ -n "$path" ]; do
  path=${path%$'\r'}
  [ -n "$path" ] || continue
  count=$((count + 1))
  paths="${paths}  ${path}"$'\n' 

  case "$path" in
    docs/* | *.md | LICENSE | .github/ISSUE_TEMPLATE/*) ;;
    *) non_docs_any=true; non_docs=${non_docs:-"$path"} ;;
  esac

  case "$path" in
    .github/*)
      core=true; core_why=${core_why:-"$path (the gate's own logic)"}
      discord=true; discord_why=${discord_why:-"$path (the gate's own logic)"}
      xmpp=true; xmpp_why=${xmpp_why:-"$path (the gate's own logic)"}
      ;;
    Essence/* | providers/* | build-logic/* | build.gradle | settings.gradle.kts | \
      gradle.properties | gradle/* | gradlew | gradlew.bat)
      core=true; core_why=${core_why:-"$path (core, shared by every module)"}
      discord=true; discord_why=${discord_why:-"$path (core, shared by every module)"}
      xmpp=true; xmpp_why=${xmpp_why:-"$path (core, shared by every module)"}
      ;;
    EssenceDiscord/*)
      discord=true; discord_why=${discord_why:-"$path"}
      ;;
    EssenceXMPP/*)
      xmpp=true; xmpp_why=${xmpp_why:-"$path"}
      ;;
    docs/* | *.md | LICENSE | .github/ISSUE_TEMPLATE/*)
      ;;
    *)
      # An unowned path is an unknown path: run everything rather than guess.
      core=true; core_why=${core_why:-"$path (no rule claims this path)"}
      discord=true; discord_why=${discord_why:-"$path (no rule claims this path)"}
      xmpp=true; xmpp_why=${xmpp_why:-"$path (no rule claims this path)"}
      ;;
  esac
done <"$src"

if [ "$count" -eq 0 ]; then
  # A range this script cannot read is not a reason to skip anything.
  core=true; core_why="the changed-path list was empty"
  discord=true; discord_why="the changed-path list was empty"
  xmpp=true; xmpp_why="the changed-path list was empty"
fi

runs=""
skips=""
[ "$core" = true ] && runs="${runs}:Essence" || skips="${skips} :Essence"
[ "$discord" = true ] && runs="${runs}:EssenceDiscord" || skips="${skips} :EssenceDiscord"
[ "$xmpp" = true ] && runs="${runs}:EssenceXMPP" || skips="${skips} :EssenceXMPP"

{
  echo "changed paths ($count):"
  printf '%s' "$paths"
  echo
  echo "suites this diff needs:"
  if [ "$core" = true ]; then echo "  RUN  :Essence        <- $core_why"; else echo "  SKIP :Essence        <- nothing in Essence/, providers/ or build-logic/ changed"; fi
  if [ "$discord" = true ]; then echo "  RUN  :EssenceDiscord <- $discord_why"; else echo "  SKIP :EssenceDiscord <- no EssenceDiscord/ path and no core change"; fi
  if [ "$xmpp" = true ]; then echo "  RUN  :EssenceXMPP    <- $xmpp_why"; else echo "  SKIP :EssenceXMPP    <- no EssenceXMPP/ path and no core change"; fi
  echo
} >&2

if [ "$core" = false ] && [ "$discord" = false ] && [ "$xmpp" = false ]; then
  if [ "$non_docs_any" = true ]; then
    echo "no suite was selected for a diff outside docs/ (first such path: $non_docs)" >&2
    exit 1
  fi
  notice="nothing executed: documents-only diff ($count files) — this run certifies nothing compiled, and that is correct for markdown"
else
  notice="running${runs} (skipped:${skips:- none})"
fi

echo "core=$core"
echo "discord=$discord"
echo "xmpp=$xmpp"
echo "notice: $notice" >&2
