#!/system/bin/sh
# Simple Ram and Cache Cleaner - mark the boot as successful
# Author: MaveYusril

DATA=/data/adb/simple_ram_cleaner
until [ "$(getprop sys.boot_completed)" = "1" ]; do sleep 5; done
sleep 30
rm -f "$DATA/.render_boot"
