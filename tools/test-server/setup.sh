#!/usr/bin/env bash
# Ephyra test Jellyfin server: generated media with edge cases, set up through the API.
#
#   tools/test-server/setup.sh            start or repair (safe to run again; it skips what exists)
#   tools/test-server/setup.sh stop       stop the container, keep everything
#   tools/test-server/setup.sh status     is it up, and what is on it
#   tools/test-server/setup.sh wipe       remove the container and the server's state; keeps the
#                                         media and creds.env, so the next run is quick
#   tools/test-server/setup.sh wipe --media   also remove the generated media
#   tools/test-server/setup.sh https      give the running server a public https address through
#                                         a Cloudflare quick tunnel, and print it
#   tools/test-server/setup.sh https stop close that tunnel
#
# Needs Docker and python3 on the machine that runs it, nothing else: the media is made with the
# ffmpeg inside the Jellyfin image. On Windows, run it inside WSL. docs/dev-environment.md has
# the whole story.
#
# Settings (environment):
#   EPHYRA_TEST_SERVER_DIR    where config, cache, media and creds.env live
#                             (default ~/ephyra-test-server; about 1.5 GB; keep it out of the repo)
#   EPHYRA_TEST_SERVER_PORT   host port (default 8096)
#   EPHYRA_TEST_SERVER_NAME   container name (default ephyra-test-jellyfin)
#   EPHYRA_TEST_SERVER_IMAGE  Jellyfin image (default below: a fixed version, so the server
#                             behaves the same for everyone; raise it on purpose)
#   EPHYRA_TEST_SERVER_TUNNEL_IMAGE  cloudflared image for `https`
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="${EPHYRA_TEST_SERVER_DIR:-$HOME/ephyra-test-server}"
PORT="${EPHYRA_TEST_SERVER_PORT:-8096}"
NAME="${EPHYRA_TEST_SERVER_NAME:-ephyra-test-jellyfin}"
IMAGE="${EPHYRA_TEST_SERVER_IMAGE:-jellyfin/jellyfin:12.4}"
TUNNEL_IMAGE="${EPHYRA_TEST_SERVER_TUNNEL_IMAGE:-cloudflare/cloudflared:latest}"
TUNNEL="$NAME-https"
CREDS="$ROOT/creds.env"
export EPHYRA_TEST_SERVER_DIR="$ROOT"

command -v docker >/dev/null || { echo "docker not found (on Windows: run this inside WSL)" >&2; exit 1; }
command -v python3 >/dev/null || { echo "python3 not found" >&2; exit 1; }

case "${1:-up}" in
  up) ;;
  stop)
    # The tunnel lives in the server's network namespace, so it goes with the server: after a
    # restart it would be public and reach nothing.
    docker rm -f "$TUNNEL" >/dev/null 2>&1 || true
    docker stop "$NAME" >/dev/null && echo "stopped $NAME"; exit 0 ;;
  status)
    docker ps -a --filter "name=^$NAME\$" --format '{{.Names}}: {{.Status}} ({{.Image}})'
    docker ps -a --filter "name=^$TUNNEL\$" --format '{{.Names}}: {{.Status}} (public https tunnel)'
    [ -f "$CREDS" ] && python3 "$HERE/configure.py" --report-only
    exit 0 ;;
  wipe)
    docker rm -f "$TUNNEL" >/dev/null 2>&1 || true
    docker rm -f "$NAME" >/dev/null 2>&1 || true
    # the container writes these folders as its own user, so remove them from inside a container
    docker run --rm --entrypoint sh -v "$ROOT:/root-dir" "$IMAGE" -c \
      "rm -rf /root-dir/config /root-dir/cache; [ '${2:-}' = --media ] && rm -rf /root-dir/media; true"
    echo "wiped $NAME in $ROOT (creds.env kept)"; exit 0 ;;
  https)
    # Players are tested over https too (#960): a quick tunnel needs no account, no certificate
    # and no open port. The address is public for as long as the tunnel runs, and it is a new
    # one every time.
    # An old tunnel goes first, also for a new start. Only "there is none" is fine: a tunnel
    # that could not be removed is still public.
    if docker ps -a --filter "name=^$TUNNEL\$" --format '{{.Names}}' | grep -q .; then
      docker rm -f "$TUNNEL" >/dev/null ||
        { echo "could not remove $TUNNEL: it may still be public" >&2; exit 1; }
    fi
    if [ "${2:-}" = stop ]; then echo "closed $TUNNEL"; exit 0; fi
    docker ps --filter "name=^$NAME\$" --format '{{.Names}}' | grep -q . ||
      { echo "$NAME is not running: run setup.sh first" >&2; exit 1; }
    # In the server's own network namespace, where Jellyfin listens on 8096 whatever the host
    # port is. Host networking would need a setting of its own on Docker Desktop.
    docker run -d --name "$TUNNEL" --network "container:$NAME" "$TUNNEL_IMAGE" \
      tunnel --no-autoupdate --url "http://localhost:8096" >/dev/null
    # First the tunnel has to say it is connected.
    for _ in $(seq 45); do
      docker logs "$TUNNEL" 2>&1 | grep -q 'Registered tunnel connection' && break
      sleep 2
    done
    url=$(docker logs "$TUNNEL" 2>&1 | grep -oE 'https://[a-z0-9-]+\.trycloudflare\.com' | head -1 || true)
    if ! docker logs "$TUNNEL" 2>&1 | grep -q 'Registered tunnel connection' || [ -z "$url" ]; then
      # Not left running: it has no address anyone was told, and it may still get one.
      echo "the tunnel did not connect; its last lines:" >&2
      docker logs --tail 5 "$TUNNEL" >&2 || true
      docker rm -f "$TUNNEL" >/dev/null 2>&1 || echo "and $TUNNEL could not be removed" >&2
      exit 1
    fi
    # The name exists some seconds later. Ask Cloudflare's resolver over https until it does:
    # a lookup through the machine's own resolver before that would be remembered as "not
    # found" for minutes, here and on the emulators.
    python3 - "${url#https://}" <<'PY' || echo "the name does not resolve yet: wait a minute before using it" >&2
import json, sys, time, urllib.request
query = "https://cloudflare-dns.com/dns-query?type=A&name=" + sys.argv[1]
for _ in range(45):
    try:
        request = urllib.request.Request(query, headers={"accept": "application/dns-json"})
        if json.load(urllib.request.urlopen(request, timeout=5)).get("Answer"):
            sys.exit(0)
    except Exception:
        pass
    time.sleep(2)
sys.exit(1)
PY
    echo "$url"
    echo "public until: tools/test-server/setup.sh https stop" >&2
    exit 0 ;;
  *) sed -n '2,24p' "$0"; exit 1 ;;
esac

mkdir -p "$ROOT"/{config,cache,media/movies,media/shows}

# --- credentials: generated once, kept in creds.env, never printed -------------------------
if [ ! -f "$CREDS" ]; then
  umask 077
  pw() { python3 -c "import secrets; print(secrets.token_hex($1))"; }
  {
    echo "JF_URL_HOST=http://localhost:$PORT"
    echo "JF_URL_EMULATOR=http://10.0.2.2:$PORT"
    echo "JF_ADMIN_USER=admin"
    echo "JF_ADMIN_PASS=$(pw 8)"
    echo "JF_TESTER_USER=tester"      # may download
    echo "JF_TESTER_PASS=$(pw 6)"
    echo "JF_NODL_USER=nodownload"    # may not download
    echo "JF_NODL_PASS=$(pw 6)"
    echo "JF_SECOND_USER=second"      # second profile, may download
    echo "JF_SECOND_PASS=$(pw 6)"
    echo "JF_NOPASS_USER=nopass"      # empty password
  } > "$CREDS"
  umask 022
fi
# An existing container keeps the port it was made with: a different EPHYRA_TEST_SERVER_PORT
# would leave creds.env pointing at a port nothing answers on.
if docker ps -a --format '{{.Names}}' | grep -qx "$NAME"; then
  OLD_PORT="$(docker inspect -f '{{range (index .HostConfig.PortBindings "8096/tcp")}}{{.HostPort}}{{end}}' "$NAME")"
  if [ -n "$OLD_PORT" ] && [ "$OLD_PORT" != "$PORT" ]; then
    echo "$NAME exists on port $OLD_PORT, not $PORT: use EPHYRA_TEST_SERVER_PORT=$OLD_PORT, or run 'setup.sh wipe' first" >&2
    exit 1
  fi
fi
# The addresses follow EPHYRA_TEST_SERVER_PORT, also when it changed since creds.env was written.
# A copy rather than sed -i (which differs between GNU and macOS), written under umask 077.
umask 077
sed "s|^JF_URL_HOST=.*|JF_URL_HOST=http://localhost:$PORT|; s|^JF_URL_EMULATOR=.*|JF_URL_EMULATOR=http://10.0.2.2:$PORT|" "$CREDS" > "$CREDS.new"
mv "$CREDS.new" "$CREDS"
umask 022
# shellcheck disable=SC1090
source "$CREDS"

# --- media ---------------------------------------------------------------------------------
docker image inspect "$IMAGE" >/dev/null 2>&1 || docker pull -q "$IMAGE" >/dev/null
if [ ! -f "$ROOT/media/.generated" ]; then
  docker run --rm --entrypoint bash -v "$ROOT/media:/media" "$IMAGE" -c '
    set -e
    FF=/usr/lib/jellyfin-ffmpeg/ffmpeg
    clip() { # clip <out> <seconds> <freq> [extra video args]
      out="$1"; dur="$2"; freq="$3"; shift 3
      mkdir -p "$(dirname "$out")"
      $FF -v error -y -f lavfi -i "testsrc2=size=640x360:rate=24:duration=$dur" \
          -f lavfi -i "sine=frequency=$freq:duration=$dur" \
          -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 48 "$@" -c:a aac -b:a 96k -shortest "$out"
    }
    srt() { # srt <file> <label> <seconds>
      : > "$1"; n=1
      for s in $(seq 0 5 $(( $3 - 5 ))); do
        printf "%d\n00:%02d:%02d,000 --> 00:%02d:%02d,000\n%s line %d\n\n" \
          $n $((s/60)) $((s%60)) $(((s+4)/60)) $(((s+4)%60)) "$2" $n >> "$1"; n=$((n+1))
      done
    }
    M=/media/movies; S=/media/shows

    clip "$M/Plain Movie (2020)/Plain Movie (2020).mkv" 300 440
    clip "$M/Short Movie (2021)/Short Movie (2021).mp4" 20 550
    clip "$M/A Movie With A Really Long Title That Goes On And On To Test How Rows And Pages Wrap It (2019)/A Movie With A Really Long Title That Goes On And On To Test How Rows And Pages Wrap It (2019).mkv" 60 330

    # two audio tracks, two embedded subtitles, one external subtitle
    d="$M/Tracks Movie (2022)"; mkdir -p "$d"
    srt /tmp/en.srt English 120; srt /tmp/nl.srt Nederlands 120; srt "$d/Tracks Movie (2022).de.srt" Deutsch 120
    $FF -v error -y -f lavfi -i "testsrc2=size=640x360:rate=24:duration=120" \
        -f lavfi -i "sine=frequency=440:duration=120" -f lavfi -i "sine=frequency=880:duration=120" \
        -i /tmp/en.srt -i /tmp/nl.srt -map 0:v -map 1:a -map 2:a -map 3 -map 4 \
        -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 48 -c:a:0 aac -c:a:1 ac3 -ac:a:1 6 -c:s srt \
        -metadata:s:a:0 language=eng -metadata:s:a:0 title="English Stereo" \
        -metadata:s:a:1 language=dut -metadata:s:a:1 title="Dutch 5.1" \
        -metadata:s:s:0 language=eng -metadata:s:s:1 language=dut \
        -disposition:s:1 forced "$d/Tracks Movie (2022).mkv"

    # HEVC 10-bit
    clip "$M/Hevc Movie (2023)/Hevc Movie (2023).mkv" 60 660 -c:v libx265 -pix_fmt yuv420p10le -x265-params log-level=error

    # two versions of one movie
    clip "$M/Versions Movie (2018)/Versions Movie (2018) - 360p.mkv" 60 440
    clip "$M/Versions Movie (2018)/Versions Movie (2018) - 720p.mkv" 60 440 -vf scale=1280:720

    # a movie file that is not a video at all (fails to open)
    mkdir -p "$M/Broken Movie (2017)"; head -c 200000 /dev/urandom > "$M/Broken Movie (2017)/Broken Movie (2017).mkv"

    # shows
    for e in 01 02 03 04 05; do clip "$S/Test Show (2020)/Season 01/Test Show - S01E$e - Episode $e.mkv" 90 $((400 + 10#$e * 20)); done
    for e in 01 02; do clip "$S/Test Show (2020)/Season 02/Test Show - S02E$e - Episode $e.mkv" 90 700; done
    mkdir -p "$S/Test Show (2020)/Season 03"                                   # empty season
    clip "$S/Test Show (2020)/Specials/Test Show - S00E01 - Special.mkv" 30 300
    mkdir -p "$S/Empty Show (2021)"                                            # show without seasons
    mkdir -p "$S/Empty Season Show (2022)/Season 01"                           # show with one empty season
    clip "$S/One Episode Show (2023)/Season 01/One Episode Show - S01E01 - Only.mkv" 60 500
    for e in $(seq -w 1 30); do                                               # long season (cheap copies)
      [ "$e" = 01 ] && clip "$S/Long Season Show (2019)/Season 01/Long Season Show - S01E01.mkv" 30 450 \
        || cp "$S/Long Season Show (2019)/Season 01/Long Season Show - S01E01.mkv" "$S/Long Season Show (2019)/Season 01/Long Season Show - S01E$e.mkv"
    done
    chmod -R a+rX /media
  '
  touch "$ROOT/media/.generated"
fi

# --- real titles, test-pattern video: the server fetches posters, overviews and cast ---------
if [ ! -f "$ROOT/media/.generated-meta" ]; then
  docker run --rm --entrypoint bash -v "$ROOT/media:/media" "$IMAGE" -c '
    set -e
    FF=/usr/lib/jellyfin-ffmpeg/ffmpeg
    M=/media/movies-meta; S=/media/shows-meta; mkdir -p "$M" "$S"
    $FF -v error -y -f lavfi -i "testsrc2=size=640x360:rate=24:duration=120" \
        -f lavfi -i "sine=frequency=440:duration=120" \
        -c:v libx264 -preset veryfast -crf 30 -pix_fmt yuv420p -g 48 -c:a aac -b:a 64k -shortest /tmp/clip.mkv
    for t in "Night of the Living Dead (1968)" "Charade (1963)" "His Girl Friday (1940)" \
             "Sintel (2010)" "Big Buck Bunny (2008)" "Tears of Steel (2012)" \
             "The General (1926)" "Nosferatu (1922)" "Metropolis (1927)" "The Kid (1921)" \
             "The Matrix (1999)" "Inception (2010)" "Spirited Away (2001)" "Parasite (2019)"; do
      mkdir -p "$M/$t"; cp /tmp/clip.mkv "$M/$t/$t.mkv"
    done
    eps() { # eps <show folder> <season> <count>
      mkdir -p "$S/$1/Season $2"
      for e in $(seq -w 1 "$3"); do cp /tmp/clip.mkv "$S/$1/Season $2/$1 - S$2E$e.mkv"; done
    }
    eps "Pioneer One (2010)" 01 6
    eps "Breaking Bad (2008)" 01 7; eps "Breaking Bad (2008)" 02 13
    eps "The Office (2005)" 01 6; eps "The Office (2005)" 02 22
    eps "Bluey (2018)" 01 10
    eps "Chernobyl (2019)" 01 5
    chmod -R a+rX /media
  '
  touch "$ROOT/media/.generated-meta"
fi

# --- long items: Jellyfin keeps a resume position only for items of 5 minutes and more -------
if [ ! -f "$ROOT/media/.generated-long" ]; then
  docker run --rm --entrypoint bash -v "$ROOT/media:/media" "$IMAGE" -c '
    set -e
    FF=/usr/lib/jellyfin-ffmpeg/ffmpeg
    $FF -v error -y -f lavfi -i "testsrc2=size=640x360:rate=24:duration=720" \
        -f lavfi -i "sine=frequency=440:duration=720" \
        -c:v libx264 -preset veryfast -crf 30 -pix_fmt yuv420p -g 48 -c:a aac -b:a 64k -shortest /tmp/long.mkv
    mkdir -p "/media/movies/Long Movie (2016)"; cp /tmp/long.mkv "/media/movies/Long Movie (2016)/Long Movie (2016).mkv"
    d="/media/shows/Resume Show (2015)/Season 01"; mkdir -p "$d"
    for e in 01 02 03 04; do cp /tmp/long.mkv "$d/Resume Show - S01E$e - Part $e.mkv"; done
    chmod -R a+rX /media
  '
  touch "$ROOT/media/.generated-long"
fi

# --- HDR10 and an audio track without a language ---------------------------------------------
if [ ! -f "$ROOT/media/.generated-extra" ]; then
  docker run --rm --entrypoint bash -v "$ROOT/media:/media" "$IMAGE" -c '
    set -e
    FF=/usr/lib/jellyfin-ffmpeg/ffmpeg
    src() { # src <seconds> <freq>: the two test inputs
      echo "-f lavfi -i testsrc2=size=640x360:rate=24:duration=$1 -f lavfi -i sine=frequency=$2:duration=$1"
    }
    d="/media/movies/Hdr Ten Movie (2024)"; mkdir -p "$d"                       # HEVC 10-bit, PQ, BT.2020
    # the colour tags have to be set in the filter: as plain output options they do not stick
    $FF -v error -y $(src 60 520) -c:v libx265 -g 48 \
        -vf "format=yuv420p10le,setparams=color_primaries=bt2020:color_trc=smpte2084:colorspace=bt2020nc" \
        -x265-params "log-level=error:hdr10=1:colorprim=bt2020:transfer=smpte2084:colormatrix=bt2020nc" \
        -c:a aac -b:a 96k -shortest "$d/Hdr Ten Movie (2024).mkv"
    # audio tagged "und": it has to be .mp4, Matroska drops the tag
    d="/media/shows/Und Audio Show (2024)/Season 01"; mkdir -p "$d"
    $FF -v error -y $(src 30 480) -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 48 \
        -c:a aac -b:a 96k -metadata:s:a:0 language=und -shortest "$d/Und Audio Show - S01E01 - Undetermined.mp4"
    chmod -R a+rX /media
  '
  touch "$ROOT/media/.generated-extra"
fi

# --- AV1 8-bit and 10-bit (the AV1 profile and bit depth in the device profile, #1029) -------
if [ ! -f "$ROOT/media/.generated-av1" ]; then
  docker run --rm --entrypoint bash -v "$ROOT/media:/media" "$IMAGE" -c '
    set -e
    FF=/usr/lib/jellyfin-ffmpeg/ffmpeg
    av1() { # av1 <title (year)> <pix_fmt> <freq>: a minute of AV1 Main in Matroska
      d="/media/movies/$1"; mkdir -p "$d"
      $FF -v error -y -f lavfi -i "testsrc2=size=640x360:rate=24:duration=60" \
          -f lavfi -i "sine=frequency=$3:duration=60" \
          -c:v libsvtav1 -preset 10 -crf 40 -g 48 -pix_fmt "$2" -svtav1-params verbosity=0 \
          -c:a aac -b:a 96k -shortest "$d/$1.mkv"
    }
    av1 "Av1 Movie (2025)" yuv420p 470
    av1 "Av1 Ten Movie (2025)" yuv420p10le 490
    chmod -R a+rX /media
  '
  touch "$ROOT/media/.generated-av1"
fi

# --- H.264 and HEVC at level 6.0 (above the 5.2 that most decoders advertise, #1061) -----------
# A small picture with a high level in the header: every decoder can play it, but a device profile
# with a VideoLevel limit sends it to a transcode.
if [ ! -f "$ROOT/media/.generated-levels" ]; then
  docker run --rm --entrypoint bash -v "$ROOT/media:/media" "$IMAGE" -c '
    set -e
    FF=/usr/lib/jellyfin-ffmpeg/ffmpeg
    src() { # src <seconds> <freq>: the two test inputs
      echo "-f lavfi -i testsrc2=size=640x360:rate=24:duration=$1 -f lavfi -i sine=frequency=$2:duration=$1"
    }
    d="/media/movies/Level Six Movie (2025)"; mkdir -p "$d"                    # H.264 level 6.0
    $FF -v error -y $(src 60 530) -c:v libx264 -preset ultrafast -level:v 6.0 \
        -pix_fmt yuv420p -g 48 -c:a aac -b:a 96k -shortest "$d/Level Six Movie (2025).mkv"
    d="/media/movies/Hevc Level Six Movie (2025)"; mkdir -p "$d"               # HEVC Main, level 6.0
    $FF -v error -y $(src 60 550) -c:v libx265 -pix_fmt yuv420p -g 48 \
        -x265-params "log-level=error:level-idc=60" \
        -c:a aac -b:a 96k -shortest "$d/Hevc Level Six Movie (2025).mkv"
    chmod -R a+rX /media
  '
  touch "$ROOT/media/.generated-levels"
fi

# --- a series with two audio tracks (the per-series track choice on a transcode, #580) -------
if [ ! -f "$ROOT/media/.generated-tracks-show" ]; then
  docker run --rm --entrypoint bash -v "$ROOT/media:/media" "$IMAGE" -c '
    set -e
    FF=/usr/lib/jellyfin-ffmpeg/ffmpeg
    d="/media/shows/Tracks Show (2025)/Season 01"; mkdir -p "$d"
    for e in 01 02 03; do
      $FF -v error -y -f lavfi -i "testsrc2=size=640x360:rate=24:duration=90" \
          -f lavfi -i "sine=frequency=440:duration=90" -f lavfi -i "sine=frequency=880:duration=90" \
          -map 0:v -map 1:a -map 2:a -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 48 -c:a aac -b:a 96k \
          -metadata:s:a:0 language=eng -metadata:s:a:0 title="English" \
          -metadata:s:a:1 language=dut -metadata:s:a:1 title="Nederlands" \
          -disposition:a:0 default -disposition:a:1 0 "$d/Tracks Show - S01E$e - Episode $e.mkv"
    done
    chmod -R a+rX /media
  '
  touch "$ROOT/media/.generated-tracks-show"
fi

# --- a series with chapters (chapters on the episode a show's Play starts, #594) -------------
if [ ! -f "$ROOT/media/.generated-chapters" ]; then
  docker run --rm --entrypoint bash -v "$ROOT/media:/media" "$IMAGE" -c '
    set -e
    FF=/usr/lib/jellyfin-ffmpeg/ffmpeg
    chapter() { # chapter <start s> <end s> <title>
      printf "[CHAPTER]\nTIMEBASE=1/1000\nSTART=%d\nEND=%d\ntitle=%s\n" $(($1 * 1000)) $(($2 * 1000)) "$3"
    }
    { echo ";FFMETADATA1"; chapter 0 60 Opening; chapter 60 180 "Part One"
      chapter 180 300 "Part Two"; chapter 300 360 Credits; } > /tmp/chapters.txt
    # 6 minutes, so a resume position sticks
    $FF -v error -y -f lavfi -i "testsrc2=size=640x360:rate=24:duration=360" \
        -f lavfi -i "sine=frequency=600:duration=360" -i /tmp/chapters.txt \
        -map 0:v -map 1:a -map_metadata 2 -map_chapters 2 \
        -c:v libx264 -preset veryfast -crf 30 -pix_fmt yuv420p -g 48 -c:a aac -b:a 64k -shortest /tmp/chapters.mkv
    d="/media/shows/Chapters Show (2025)/Season 01"; mkdir -p "$d"
    for e in 01 02; do cp /tmp/chapters.mkv "$d/Chapters Show - S01E$e - Episode $e.mkv"; done
    chmod -R a+rX /media
  '
  touch "$ROOT/media/.generated-chapters"
fi

# --- a movie with image subtitles (what a transcode can deliver as a file, #597) --------------
if [ ! -f "$ROOT/media/.generated-image-subs" ]; then
  # ffmpeg cannot draw an image subtitle from text, so pgs.py writes the PGS stream itself
  work=$(mktemp -d)
  python3 "$HERE/pgs.py" "$work/bar.sup" 120
  chmod -R a+rX "$work"
  docker run --rm --entrypoint bash -v "$ROOT/media:/media" -v "$work:/work:ro" "$IMAGE" -c '
    set -e
    FF=/usr/lib/jellyfin-ffmpeg/ffmpeg
    d="/media/movies/Image Subs Movie (2026)"; mkdir -p "$d"
    # the same picture twice: copied as PGS, and converted to VobSub, which needs an end time
    # for every picture (-fix_sub_duration), or the file claims to last 1193 hours
    $FF -v error -y -f lavfi -i "testsrc2=size=640x360:rate=24:duration=120" \
        -f lavfi -i "sine=frequency=440:duration=120" -i /work/bar.sup -fix_sub_duration -i /work/bar.sup \
        -map 0:v -map 1:a -map 2 -map 3 \
        -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 48 -c:a aac -b:a 96k \
        -c:s:0 copy -c:s:1 dvdsub -s:s:1 640x360 \
        -metadata:s:s:0 language=eng -metadata:s:s:1 language=dut "$d/Image Subs Movie (2026).mkv"
    chmod -R a+rX /media
  '
  rm -rf "$work"
  touch "$ROOT/media/.generated-image-subs"
fi

# --- a large library: the phone's A-Z fast scroller needs one that scrolls a long way (#672) ---
if [ ! -f "$ROOT/media/.generated-big" ]; then
  docker run --rm --entrypoint bash -v "$ROOT/media:/media" "$IMAGE" -c '
    set -e
    FF=/usr/lib/jellyfin-ffmpeg/ffmpeg
    B=/media/movies-big; mkdir -p "$B"
    $FF -v error -y -f lavfi -i "testsrc2=size=320x180:rate=24:duration=5" \
        -f lavfi -i "sine=frequency=440:duration=5" \
        -c:v libx264 -preset ultrafast -pix_fmt yuv420p -c:a aac -b:a 32k -shortest "$B/.clip.mkv"
    add() { # add <title (year)>: a hard link of the one clip, so 600 items cost one file
      mkdir -p "$B/$1"; ln -f "$B/.clip.mkv" "$B/$1/$1.mkv"
    }
    # 10 to 40 titles per letter, X left empty, one "The ..." per letter (sorts under its letter)
    i=0
    for L in A B C D E F G H I J K L M N O P Q R S T U V W Y Z; do
      n=$((10 + (i * 7) % 31)); i=$((i + 1))
      for k in $(seq -w 1 "$n"); do add "${L}ble Movie $k ($((1950 + 10#$k)))"; done
      add "The ${L}ast Movie (2000)"
    done
    # digits and symbols go under #, accents after Z
    for t in "1917 Big (2019)" "12 Big Monkeys (1995)" "2 Big Fast (2003)" "007 Big (1962)" \
             "!Bang Big (2014)" "Émile Big (2010)" "Über Big (2011)" "Ångström Big (2012)" "Ølsen Big (2013)"; do
      add "$t"
    done
    rm "$B/.clip.mkv"
    chmod -R a+rX /media
  '
  touch "$ROOT/media/.generated-big"
fi

# --- Home Videos & Photos and Music Videos libraries (#671) ----------------------------------
if [ ! -f "$ROOT/media/.generated-videos" ]; then
  docker run --rm --entrypoint bash -v "$ROOT/media:/media" "$IMAGE" -c '
    set -e
    FF=/usr/lib/jellyfin-ffmpeg/ffmpeg
    clip() { # clip <out> <seconds> <freq>
      mkdir -p "$(dirname "$1")"
      $FF -v error -y -f lavfi -i "testsrc2=size=640x360:rate=24:duration=$2" \
          -f lavfi -i "sine=frequency=$3:duration=$2" \
          -c:v libx264 -preset veryfast -crf 30 -pix_fmt yuv420p -g 48 -c:a aac -b:a 64k -shortest "$1"
    }
    H=/media/homevideos
    clip "$H/Birthday 2024.mkv" 360 440                     # 6 minutes, so a resume position sticks
    clip "$H/Holiday 2023/Beach.mkv" 30 520
    clip "$H/Holiday 2023/Hike.mkv" 30 560
    # a folder with a photo next to its clip
    clip "$H/Garden/Pond.mkv" 30 600
    $FF -v error -y -f lavfi -i "testsrc2=size=640x360" -frames:v 1 "$H/Garden/Roses.jpg"
    $FF -v error -y -f lavfi -i "testsrc2=size=640x360" -frames:v 1 "$H/Snapshot.jpg"
    V=/media/musicvideos
    clip "$V/Test Artist - First Song.mkv" 60 330
    clip "$V/Test Artist - Second Song.mkv" 60 660
    clip "$V/Other Artist/Other Artist - Only Song.mkv" 60 500
    chmod -R a+rX /media
  '
  touch "$ROOT/media/.generated-videos"
fi

# --- a show whose episodes have two versions, but for two that have only the larger (#1309) ----
if [ ! -f "$ROOT/media/.generated-versions-show" ]; then
  docker run --rm --entrypoint bash -v "$ROOT/media:/media" "$IMAGE" -c '
    set -e
    FF=/usr/lib/jellyfin-ffmpeg/ffmpeg
    clip() { # clip <out> <freq> [extra video args]
      out="$1"; freq="$2"; shift 2
      $FF -v error -y -f lavfi -i "testsrc2=size=640x360:rate=24:duration=60" \
          -f lavfi -i "sine=frequency=$freq:duration=60" \
          -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 48 "$@" -c:a aac -b:a 96k -shortest "$out"
    }
    d="/media/shows/Versions Show (2027)/Season 01"; mkdir -p "$d"
    for e in 01 02 03 04 05; do
      [ "$e" = 02 ] || [ "$e" = 04 ] || clip "$d/Versions Show - S01E$e - 360p.mkv" $((400 + 10#$e * 20))
      clip "$d/Versions Show - S01E$e - 720p.mkv" $((400 + 10#$e * 20)) -vf scale=1280:720
    done
    chmod -R a+rX /media
  '
  touch "$ROOT/media/.generated-versions-show"
fi

# --- container -----------------------------------------------------------------------------
if ! docker ps -a --format '{{.Names}}' | grep -qx "$NAME"; then
  docker run -d --name "$NAME" --restart unless-stopped -p "$PORT:8096" \
    -v "$ROOT/config:/config" -v "$ROOT/cache:/cache" -v "$ROOT/media:/media:ro" "$IMAGE" >/dev/null
else
  docker start "$NAME" >/dev/null
fi
python3 "$HERE/configure.py"
echo "credentials are in $CREDS (emulator address: $JF_URL_EMULATOR)"
