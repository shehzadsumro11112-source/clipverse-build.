# what the memory of the phone is used for (MB): the whole phone, then the six biggest processes (in memory + swapped out)
grep -E "MemAvailable|AnonPages|Shmem:|Slab|SwapFree|Mapped|KernelStack|DmaBuf" /proc/meminfo | while read k v u; do printf "%s%s " $k $((v / 1024)); done; echo
for s in /proc/[0-9]*/status; do
  awk '/^Name/{n=$2} /^Pid:/{p=$2} /^VmRSS/{r=$2} /^RssShmem/{h=$2} /^VmSwap/{w=$2} END{if (r+w > 0) printf "%d %s(%s) rss %d swap %d shared %d\n", (r+w)/1024, n, p, r/1024, w/1024, h/1024}' $s 2>/dev/null
done | sort -rn | head -6 | tr '\n' ';'; echo
# buffers that the codecs and the graphics chip share (they belong to no process in the list above); needs root
if [ -d /sys/kernel/dmabuf/buffers ]; then
  cat /sys/kernel/dmabuf/buffers/*/size 2>/dev/null | awk '{n++; s += $1; c[$1]++} END{printf "shared buffers: %d, %d MB; ", n, s/1048576; for (k in c) if (c[k] > 20) printf "%d x %d KB, ", c[k], k/1024; print ""}'
  dmabuf_dump 2>/dev/null | grep -E "^ *[a-z].*:[0-9]+$|PROCESS TOTAL" | paste - - 2>/dev/null | awk '{print $NF, $0}' | sort -rn | head -4 | cut -c1-120 | tr '\n' ';'; echo
fi
