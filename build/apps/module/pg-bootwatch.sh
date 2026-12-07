#!/system/bin/sh
# Restart a phone that has not finished starting after 15 minutes (see pg-bootwatch.rc).
sleep 900
[ "$(getprop sys.boot_completed)" = 1 ] && exit 0
echo "pg_bootwatch: not started after 15 minutes, restarting" > /dev/kmsg
setprop sys.powerctl reboot
