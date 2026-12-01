#!/bin/bash
# Runs the plain-Java checks of this tree (tools/*Check.java), each compiled the way its header says.
#
#   tools/run-checks.sh [scratch dir]
#
# Output per check: PASS, FAIL, or KNOWN (a failure that predates the tree's current work; see KNOWN below).
# Exit 1 when any check FAILs. Compiled classes and logs go to the scratch dir (a new temp dir by default).
#
# The ModelCheck needs stand-in Minecraft classes: tools/make_stubs.py and tools/stubs1201 are copied to the scratch
# dir, then tools/stubcheck-overlay is copied over them (classes the current code uses that the stubs lack).
#
# KNOWN: FmtCheck needs most of the addon (HotkeyTips reaches RecipeHearts, the event bus and the chain package), which
# the stub set does not cover. LayoutCheck is broken in this tree (docs/known-issues.md, 1.20.1 tree, 2026-11-19).

TOOLS="$(cd "$(dirname "$0")" && pwd)"
TREE="$(cd "$TOOLS/.." && pwd)"
W="${1:-$(mktemp -d)}"
mkdir -p "$W"
cd "$TREE" || exit 1
CH="common/src/main/java/neiaddon/chain/*.java"
fails=0

report() { # name, status, detail
  echo "$2 $1${3:+ ($3)}"
  [ "$2" = FAIL ] && fails=$((fails + 1))
}

# compile and run one check: name, main class, javac sources...
run() {
  local name="$1" cls="$2"; shift 2
  rm -rf "$W/$name"; mkdir -p "$W/$name"
  if ! javac -nowarn -d "$W/$name" "$@" > "$W/$name.javac.log" 2>&1; then
    report "$name" FAIL "javac: $(grep -m1 error "$W/$name.javac.log")"; return 1
  fi
  if java $JOPTS -cp "$W/$name" "$cls" > "$W/$name.run.log" 2>&1; then
    report "$name" PASS "$(tail -1 "$W/$name.run.log")"
  else
    report "$name" FAIL "java exit $?: $(tail -1 "$W/$name.run.log")"; return 1
  fi
}

for c in AutoCraftCheck AutoCraftLogicCheck ChainMathCheck CollapseCheck ContainerCheck PullCheck TreeCheck; do
  run "$c" "$c" $CH "tools/$c.java"
done
run SearchCheck SearchCheck common/src/main/java/neiaddon/search/*.java tools/SearchCheck.java

# stand-in Minecraft classes for the checks that touch the model code
STUBS="$W/stub/src"
rm -rf "$W/stub"; mkdir -p "$STUBS"
python3 tools/make_stubs.py "$STUBS" > /dev/null && cp -R tools/stubs1201/src/. "$STUBS/" && cp -R "$TOOLS/stubcheck-overlay/." "$STUBS/"
# the check writes its config (bookmarks, favorites, tag defaults) to the scratch dir, not to /tmp/stubcheck
JOPTS="-Dneif.checkdir=$W/modelcheck"
run ModelCheck ModelCheck -sourcepath "$STUBS" $CH \
  common/src/main/java/neiaddon/{Bookmarks,RecipeData,RecipeShape,GtChance,RecipeTree,Favorites,TagDefaults}.java tools/ModelCheck.java
JOPTS=

# known failures: reported, not counted
for name in FmtCheck LayoutCheck; do
  if [ $name = FmtCheck ]; then src="common/src/main/java/neiaddon/HotkeyTips.java tools/FmtCheck.java -sourcepath $STUBS";
  else src="$CH common/src/main/java/neiaddon/BookmarkPanel.java tools/LayoutCheck.java -sourcepath $STUBS"; fi
  rm -rf "$W/$name"; mkdir -p "$W/$name"
  # shellcheck disable=SC2086
  if javac -nowarn -d "$W/$name" $src > "$W/$name.javac.log" 2>&1 && java -cp "$W/$name" "$name" > "$W/$name.run.log" 2>&1; then
    report "$name" PASS "$(tail -1 "$W/$name.run.log")"
  else
    report "$name" KNOWN "pre-existing: $(grep -m1 error "$W/$name.javac.log" || tail -1 "$W/$name.run.log")"
  fi
done

echo "scratch: $W"
if [ $fails -gt 0 ]; then echo "FAILED: $fails check(s)"; exit 1; fi
echo "ALL CHECKS PASS (except KNOWN)"
