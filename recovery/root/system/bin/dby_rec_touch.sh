#!/system/bin/sh
#
# Copyright (C) 2026 Faxcon
#
# SPDX-License-Identifier: Apache-2.0
#

LOG=/tmp/dby_rec_touch.log
echo "=== dby_rec_touch start $(date) ===" > "$LOG"
ls -la /vendor /vendor/bin/aptouch_daemon /dev/thp /dev/input >> "$LOG" 2>&1

# Wait for LineageOS recovery DRM resume cycle before starting aptouch_daemon
sleep 4

if [ ! -x /vendor/bin/aptouch_daemon ]; then
    echo "ERROR: /vendor/bin/aptouch_daemon missing!" >> "$LOG"
    exit 1
fi

killall aptouch_daemon 2>/dev/null
/vendor/bin/aptouch_daemon </dev/null >> /tmp/aptouch.log 2>&1 &
sleep 2
echo "aptouch_pid=$(pidof aptouch_daemon)" >> "$LOG"
ls -la /dev/input >> "$LOG" 2>&1

# Simple watchdog (matching TWRP v29 cooldown behavior)
cd_cnt=3
while true; do
    sleep 5
    if [ "$cd_cnt" -gt 0 ]; then
        cd_cnt=$((cd_cnt - 1))
    elif ! pidof aptouch_daemon >/dev/null 2>&1; then
        echo "$(date): restarting aptouch_daemon" >> "$LOG"
        /vendor/bin/aptouch_daemon </dev/null >> /tmp/aptouch.log 2>&1 &
        cd_cnt=3
    fi
done
