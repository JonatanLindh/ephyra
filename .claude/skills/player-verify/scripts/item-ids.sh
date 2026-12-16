#!/bin/sh
# The ids of the test server's player items, as one test user sees them (player-verify skill).
#
#   item-ids.sh <user>
#
# Run it where the test server's scripts run (on Windows inside WSL:
# `wsl -d <distro> -- sh .claude/skills/player-verify/scripts/item-ids.sh <user>`), from any
# folder. It asks through tools/test-server/api.py, which signs in without printing a password.
# Ids are per server, so look them up once per server, never copy them from another run.
set -eu
[ $# -eq 1 ] || { sed -n '2,9p' "$0" | sed 's/^# \{0,1\}//'; exit 1; }
cd "$(dirname "$0")/../../../.."
python3 tools/test-server/api.py --as "$1" --pick Id,Type,Name \
  '/Users/{userId}/Items?Recursive=true&IncludeItemTypes=Movie,Episode&SortBy=SortName' |
  grep -E "	(Plain Movie|Short Movie|Long Movie|Broken Movie|q837 (Low|Mid|High) Movie|Versions Movie|Tracks Movie|Image Subs Movie|Hdr Ten Movie|Hevc Movie|Av1 Movie|Resume Show|Test Show - S0[12]|Chapters Show|Tracks Show)" ||
  echo "none of the player items: is this the test server (tools/test-server/setup.sh status)?"
