# what the memory of the phone is used for (MB): the whole phone, then the six biggest processes (in memory + swapped out)
grep -E "MemAvailable|AnonPages|Shmem:|Slab|SwapFree|Mapped|KernelStack|DmaBuf" /proc/meminfo | while read k v u; do printf "%s%s " $k $((v / 1024)); done; echo
for s in /proc/[0-9]*/status; do
  awk '/^Name/{n=$2} /^Pid:/{p=$2} /^VmRSS/{r=$2} /^RssShmem/{h=$2} /^VmSwap/{w=$2} END{if (r+w > 0) printf "%d %s(%s) rss %d swap %d shared %d\n", (r+w)/1024, n, p, r/1024, w/1024, h/1024}' $s 2>/dev/null
done | sort -rn | head -6 | tr '\n' ';'; echo
