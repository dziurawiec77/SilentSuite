#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
test -e out/tests.jar || { echo "Run bash build.sh test first."; exit 1; }
d=$(mktemp -d "${TMPDIR:-/tmp}/sg-media-XXXXXXXX")
trap 'rm -rf -- "$d"' EXIT
touch "$d/fixture"
ffmpeg -nostdin -loglevel error -f lavfi -i testsrc2=size=480x270:rate=24 -t 4 -an -pix_fmt yuv420p -c:v libx264 -threads 2 -preset veryfast -crf 21 -movflags +faststart "$d/plansza.mp4"
ffmpeg -nostdin -loglevel error -f lavfi -i anullsrc=r=44100:cl=stereo -t 4 -c:a aac "$d/cisza.m4a"
printf 'Łódź • Zażółć gęślą jaźń\r\nDruga linia 🎬\n' >"$d/Łódź.txt"
java -Xmx192m -cp "out/tests.jar:$SG/bc.jar:$SG/tink.jar:$SG/kotlin/kotlin-stdlib-2.1.21.jar" pl.silentgallery.test.Formats "$d"
for f in plansza.mp4 cisza.m4a; do
 ffprobe -v error -show_entries stream=codec_name,width,height,sample_rate,channels,nb_frames,duration -of compact "$d/out-$f"
 for prefix in '' out-; do
  ffmpeg -xerror -nostdin -loglevel error -threads 2 -i "$d/$prefix$f" -f framemd5 "$d/$prefix$f.hash"
 done
 cmp "$d/$f.hash" "$d/out-$f.hash"
 n=$(grep -c '^0,' "$d/$f.hash")
 [[ "$n" -gt 0 ]]
 echo "PASS FFmpeg decoded $n frames with identical frame checksums for $f"
done
