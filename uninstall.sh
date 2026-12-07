#!/system/bin/sh
# Simple Ram and Cache Cleaner - cleanup on uninstall
settings delete global angle_gl_driver_all_angle >/dev/null 2>&1
rm -rf /data/adb/simple_ram_cleaner
