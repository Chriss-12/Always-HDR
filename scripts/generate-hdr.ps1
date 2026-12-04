$ErrorActionPreference = 'Stop'
$target = Join-Path $PSScriptRoot '../app/src/main/res/raw/hdr10_test.mp4'
# ST 2084: luminance 0.01–1000 cd/m², encoded directly to 10-bit limited-range PQ.
$expr = '64+876*pow((0.8359375+18.8515625*pow((1000*pow(X/(W-1),2)+0.01)/10000,0.1593017578125))/(1+18.6875*pow((1000*pow(X/(W-1),2)+0.01)/10000,0.1593017578125)),78.84375)'
ffmpeg -hide_banner -y -f lavfi -i "nullsrc=s=512x512:r=24:d=4,format=yuv420p10le,geq=lum='$expr':cb=512:cr=512" -c:v libx265 -profile:v main10 -pix_fmt yuv420p10le -color_range tv -color_primaries bt2020 -color_trc smpte2084 -colorspace bt2020nc -x265-params 'lossless=1:colorprim=bt2020:transfer=smpte2084:colormatrix=bt2020nc:hdr10=1:repeat-headers=1:master-display=G(8500,39850)B(6550,2300)R(35400,14600)WP(15635,16450)L(10000000,1):max-cll=1000,334:log-level=error' -movflags +write_colr -tag:v hvc1 -an $target
if ($LASTEXITCODE -ne 0) { throw 'FFmpeg failed' }
ffprobe -v error -select_streams v:0 -show_streams -show_frames -read_intervals '%+#1' -of json $target
if ($LASTEXITCODE -ne 0) { throw 'FFprobe failed' }
