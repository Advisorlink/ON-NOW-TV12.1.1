#!/usr/bin/env bash
# Packs the big loose git objects (old APK builds) into delta-compressed packs, a few at a time, so the full /app disk never needs more room than it has.
set -u
cd /app
W=/tmp/gp; mkdir -p $W
find .git/objects/[0-9a-f][0-9a-f] -type f | sed 's#.git/objects/##; s#/##' | sort > $W/l.txt
git rev-list --objects --all | awk 'NR==FNR{b[$1]=1;next} ($1 in b)' $W/l.txt - | sort -k2,2 -s > $W/todo.txt
total=$(wc -l < $W/todo.txt); at=1; n=4
while [ $at -le $total ]; do
  free=$(( $(df --output=avail -k /app | tail -1) / 1024 ))
  sed -n "${at},$((at+n-1))p" $W/todo.txt > $W/chunk.txt
  rm -rf $W/o; mkdir -p $W/o/pack
  GIT_OBJECT_DIRECTORY=$W/o GIT_ALTERNATE_OBJECT_DIRECTORIES=/app/.git/objects git pack-objects --window=4 --depth=20 --threads=4 -q $W/o/pack/pack < $W/chunk.txt > /dev/null || { echo "PACK FAILED at $at"; exit 1; }
  p=$(ls $W/o/pack/*.pack); mb=$(( $(stat -c %s $p) / 1048576 + 1 ))
  if [ $mb -gt $((free - 6)) ]; then
    [ $n -le 1 ] && { echo "NO ROOM at $at: need $mb MB, free $free MB"; exit 1; }
    n=$(( n / 2 )); continue
  fi
  b=$(basename $p .pack)
  cp $p .git/objects/pack/$b.pack.part && cp ${p%.pack}.idx .git/objects/pack/$b.idx.part && mv .git/objects/pack/$b.pack.part .git/objects/pack/$b.pack && mv .git/objects/pack/$b.idx.part .git/objects/pack/$b.idx \
    && git verify-pack .git/objects/pack/$b.idx && git prune-packed -q || { echo "INSTALL FAILED at $at"; exit 1; }
  echo "packed $at..$((at+n-1)) of $total -> $mb MB (free was $free MB)"
  at=$(( at + n )); [ $n -lt 24 ] && n=$(( n * 2 ))
done
echo "ALL DONE"; df -h /app | tail -1
