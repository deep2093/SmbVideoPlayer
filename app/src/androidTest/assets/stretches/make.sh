#!/bin/bash
# Makes the clips of StretchSourceTest, in this folder: one made-up film of 36 s and two smaller copies of it, as the
# server cuts them (6 s pieces of MPEG-TS, closed at every piece, stereo). A moving test picture and tones: the film has
# three sounds, English with six channels, French, and German as AC-3, which the emulator can't play. Needs ffmpeg.
set -e
cd "$(dirname "$0")"
F="ffmpeg -v error -nostdin -y"
$F -f lavfi -i testsrc=size=1280x720:rate=25:duration=36 -f lavfi -i sine=frequency=330:sample_rate=48000:duration=36 \
  -f lavfi -i sine=frequency=550:sample_rate=48000:duration=36 -f lavfi -i sine=frequency=770:sample_rate=48000:duration=36 \
  -filter_complex "[1:a]pan=5.1|c0=c0|c1=c0|c2=c0|c3=0*c0|c4=c0|c5=c0[a]" -map 0:v -map "[a]" -map 2:a -map 3:a \
  -c:v libx264 -preset slow -crf 40 -pix_fmt yuv420p -bf 3 -g 100 -keyint_min 100 -sc_threshold 0 -c:a:0 aac -b:a:0 96k -c:a:1 aac -ac:a:1 2 -b:a:1 32k \
  -c:a:2 ac3 -ac:a:2 1 -b:a:2 32k -metadata:s:a:0 language=eng -metadata:s:a:1 language=fre -metadata:s:a:2 language=ger \
  -disposition:a:0 default -disposition:a:1 0 -disposition:a:2 0 film.mkv
for size in 640x360 426x240; do
  mkdir -p "$size"
  $F -copyts -i film.mkv -map 0:v -map 0:a:0 -vf "scale=${size/x/:}" -c:v libx264 -preset slow -crf 38 -pix_fmt yuv420p -bf 2 -x264-params open-gop=0 \
    -force_key_frames "expr:gte(t,n_forced*6)" -c:a aac -ac 2 -b:a 48k -avoid_negative_ts disabled -output_ts_offset 10 -f hls -hls_time 6 \
    -hls_segment_type mpegts -hls_list_size 0 -hls_playlist_type vod -hls_flags independent_segments -hls_segment_filename "$size/%d.ts" "$size/index.m3u8"
done
