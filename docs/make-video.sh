#!/usr/bin/env bash
# README の動画（60fps の mp4）を作り直す。先に ./gradlew runClientGameTest -Pgametest=ReadmeVideoShot で撮る（ffmpeg が要る）。
# 出力は build/video/tickreel_{ja,en}.mp4（大きいのでリポジトリには入れない。GitHub に添付して使う）
set -eu
cd "$(dirname "$0")/.."
shots=build/run/clientGameTest/screenshots
out=build/video
# GitHub の添付の上限（10 MB）に余裕を持って収める
limit=9000000
mkdir -p "$out"
for lang in ja en; do
	file="$out/tickreel_$lang.mp4"
	# 文字が読める画質を優先する。{幅 crf} を順に試して、上限に収まった最初のものを使う
	for try in "1920 20" "1920 23" "1280 20" "1280 23"; do
		read -r width crf <<<"$try"
		# HD の動画は BT.709 として再生されるので、その行列で変換して、タグも付ける（付けないと色が少しずれる）
		ffmpeg -v error -y -framerate 60 -i "$shots/video_${lang}_%05d.png" \
			-vf "scale=$width:-2:flags=area:out_color_matrix=bt709:out_range=tv,format=yuv420p" \
			-c:v libx264 -preset slow -crf "$crf" \
			-colorspace bt709 -color_primaries bt709 -color_trc bt709 \
			-movflags +faststart -an "$file"
		size=$(wc -c < "$file")
		[ "$size" -le "$limit" ] && break
	done
	echo "$file $size bytes (width $width, crf $crf)"
	[ "$size" -le "$limit" ] || { echo "$file が $limit bytes を超える" >&2; exit 1; }
done
