#!/usr/bin/env bash
# README の GIF を作り直す。先に ./gradlew runClientGameTest -Pgametest=ReadmeClipShot で撮る（ffmpeg が要る）。
# コマの並びと秒数は撮影テストが書く clip_*.txt。出力は docs/images/arrows_{ja,en}.gif
set -eu
cd "$(dirname "$0")/.."
shots=build/run/clientGameTest/screenshots
for name in arrows_ja arrows_en; do
	list="$shots/clip_$name.txt"
	# 一覧の最後の秒数は concat では使われないので、最後のコマの長さは -final_delay（1/100 秒）で渡す
	last=$(awk '/^duration/ { d = $2 } END { printf "%d", d * 100 + 0.5 }' "$list")
	# 1280x720 に縮める。縮めるのは area（lanczos は色が増えて大きくなる）。
	# ディザはコマごとの差が増えて大きくなるので使わない
	ffmpeg -v error -y -f concat -safe 0 -i "$list" \
		-vf "scale=1280:720:flags=area,split[a][b];[a]palettegen=max_colors=256:stats_mode=full[p];[b][p]paletteuse=dither=none:diff_mode=rectangle" \
		-fps_mode vfr -loop 0 -final_delay "$last" "docs/images/$name.gif"
	echo "docs/images/$name.gif $(wc -c < "docs/images/$name.gif") bytes"
done
