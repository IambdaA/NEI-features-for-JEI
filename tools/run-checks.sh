#!/bin/bash
# Runs the plain-Java checks of this tree (tools/*Check.java) without Minecraft. This file is the same in all four
# trees; tools/check-all.sh in the project folder runs it in each of them and fails if the copies differ.
#
#   tools/run-checks.sh [scratch dir]
#
# Output per check: PASS, FAIL, or KNOWN (a check that cannot run in this tree yet; listed, not counted).
# Exit 1 when any check FAILs. Compiled classes and logs go to the scratch dir (a new temp dir by default).
# Every tools/*Check.java runs: a new check is compiled with the chain package unless it is named below.
#
# ModelCheck needs stand-in Minecraft classes: tools/make_stubs.py, then tools/stubs1201 and tools/stubcheck-overlay
# over them. Only the 1.20.1 tree has those two folders; elsewhere ModelCheck is KNOWN.
# FmtCheck (HotkeyTips reaches RecipeHearts, the event bus and the chain package) and LayoutCheck (BookmarkPanel) need
# more of the addon than the stubs cover: KNOWN in every tree (docs/known-issues.md, 1.20.1 tree, 2026-11-19).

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
  # shellcheck disable=SC2068
  if ! javac -nowarn -d "$W/$name" $@ > "$W/$name.javac.log" 2>&1; then
    report "$name" FAIL "javac: $(grep -m1 error "$W/$name.javac.log")"; return 1
  fi
  if java $JOPTS -cp "$W/$name" "$cls" > "$W/$name.run.log" 2>&1; then
    report "$name" PASS "$(tail -1 "$W/$name.run.log")"
  else
    report "$name" FAIL "java exit $?: $(grep -m1 FAIL "$W/$name.run.log" || tail -1 "$W/$name.run.log")"; return 1
  fi
}

# stand-in Minecraft classes, 1.20.1 only
STUBS="$W/stub/src"
have_stubs=0
if [ -d tools/stubs1201 ] && [ -d tools/stubcheck-overlay ]; then
  rm -rf "$W/stub"; mkdir -p "$STUBS"
  python3 tools/make_stubs.py "$STUBS" > /dev/null && cp -R tools/stubs1201/src/. "$STUBS/" \
    && cp -R tools/stubcheck-overlay/. "$STUBS/" && have_stubs=1
fi

for f in tools/*Check.java; do
  c=$(basename "$f" .java)
  case "$c" in
    SearchCheck) run "$c" "$c" common/src/main/java/neiaddon/search/*.java "$f" ;;
    ModelCheck)
      if [ $have_stubs = 1 ]; then
        # the check writes its config (bookmarks, favorites, tag defaults) to the scratch dir, not to /tmp/stubcheck
        JOPTS="-Dneif.checkdir=$W/modelcheck"
        run "$c" "$c" -sourcepath "$STUBS" $CH \
          common/src/main/java/neiaddon/{Bookmarks,RecipeData,RecipeShape,GtChance,RecipeTree,Favorites,TagDefaults}.java "$f"
        JOPTS=
      else
        report "$c" KNOWN "no tools/stubs1201 in this tree"
      fi ;;
    FmtCheck|LayoutCheck) report "$c" KNOWN "needs more of the addon than the stubs cover" ;;
    *) run "$c" "$c" $CH "$f" ;;
  esac
done

echo "scratch: $W"
if [ $fails -gt 0 ]; then echo "FAILED: $fails check(s)"; exit 1; fi
echo "ALL CHECKS PASS (except KNOWN)"
