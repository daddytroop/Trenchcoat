#!/bin/bash
# The whole Linux system as one file, and back. Runs inside the container,
# as root; the app streams the file to or from wherever the user picked
# (Downloads, Drive...).
#
#   linx-snapshot.sh --backup     write a .tar.zst of / to standard output
#   linx-snapshot.sh --restore    read one from standard input and unpack it
#                                 over /, then print SNAPSHOT_RESTORED
#
# Left out: what is not the system's own - the phone's folders and Android's
# file systems bound in by proot, /tmp, and caches that are downloaded again
# (apt's packages, thumbnails).
set -o pipefail
cd / || exit 1

EXCLUDES=(
  --exclude=./proc --exclude=./sys --exclude=./dev --exclude=./data
  --exclude=./sdcard --exclude=./storage --exclude=./tmp --exclude=./run
  --exclude=./var/cache/apt/archives/*.deb --exclude=./root/.cache
  --exclude=./var/tmp
  # Where proot keeps what hard links point to (Android has none). tar gets
  # the files through their own names, and cannot open these: one of them -
  # dpkg leaves some with every package - made the whole snapshot fail.
  --exclude=.l2s.*
)

case "${1:-}" in
  --backup)
    tar --numeric-owner --xattrs -cpf - "${EXCLUDES[@]}" . 2>/tmp/linx-snapshot.log \
      | zstd -q -T0 -3
    ;;
  --restore)
    # Over the running system: tar replaces each file (unlink, then write),
    # so programs that are running keep their old copy until they restart.
    # Not the desktop: it writes its settings as they change, and the bar
    # empties its launchers when their files go. The snapshot's settings are
    # set aside, and display-start.sh puts them in at the next start.
    NEXT=/root/.config/xfce4.restored
    rm -rf "$NEXT"
    if zstd -q -d -c | tar --numeric-owner -xpf - -C / \
      --transform="s,^\./root/\.config/xfce4(/|\$),.$NEXT\1,x" 2>/tmp/linx-snapshot.log; then
      echo "SNAPSHOT_RESTORED"
    else
      rm -rf "$NEXT"
      exit 1
    fi
    ;;
  *)
    echo "usage: linx-snapshot.sh --backup|--restore" >&2
    exit 2
    ;;
esac
