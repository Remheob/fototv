cd ~/host; AA=$(ls /tmp/lib/android-all-9*.jar)
timeout 80 python3 sender.py ~/work/out/classes:$AA; echo "rc $?"; tail -15 native.log
for f in src empfangen; do ffmpeg -v error -i $f.h264 -vsync 0 -f framemd5 - 2>$f.err | grep -v '^#' | awk '{print $NF}' > $f.md5; wc -l < $f.md5; head -3 $f.err; done; [ -s src.md5 ] && cat src.md5 src.md5 | diff -q - empfangen.md5 && echo BILDGLEICH
