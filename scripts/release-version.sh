#!/bin/bash
# The version a push to main releases (.github/workflows/android-release.yml, docs/releases.md).
#
# usage: scripts/release-version.sh <VERSION file's version> <today, YYYY.MM.DD> < the released tags, one a line
#
# The VERSION file's version when it is higher than every release (raised by scripts/bump-version.sh); else today's date,
# or the next number after the highest release when that is today's (2026.12.26, 2026.12.26.2, 2026.12.26.3, ...).
# Phones update only to a higher versionCode, so the answer is always higher than every release before it.
set -euo pipefail

pattern='^(20[0-9][0-9])\.([0-9]{2})\.([0-9]{2})(\.([0-9]{1,2}))?$'

# 2026.12.26.2 -> 2026122602, as androidApp/build.gradle.kts and the app count it; nothing for anything else.
code() {
    [[ "$1" =~ $pattern ]] || return 0
    echo $((10#${BASH_REMATCH[1]}${BASH_REMATCH[2]}${BASH_REMATCH[3]} * 100 + 10#${BASH_REMATCH[5]:-0}))
}

file="$(code "$1")"
today="$(code "$2")"
if [ -z "$file" ] || [ -z "$today" ]; then
    echo "Versions are YYYY.MM.DD[.N], such as 2026.12.26.2, not '$1' or '$2'" >&2
    exit 1
fi

highest=0
while read -r tag; do
    released="$(code "${tag#v}")"
    if [ -n "$released" ] && [ "$released" -gt "$highest" ]; then highest="$released"; fi
done

if [ "$file" -gt "$highest" ]; then
    echo "$1"
elif [ "$today" -gt "$highest" ]; then
    echo "$2"
else
    # The highest release's day, one number on (the second version of a day is .2).
    n=$((highest % 100 + 1))
    if [ "$n" -eq 1 ]; then n=2; fi
    if [ "$n" -gt 99 ]; then
        echo "At most 99 versions a day" >&2
        exit 1
    fi
    day=$((highest / 100))
    echo "${day:0:4}.${day:4:2}.${day:6:2}.$n"
fi
