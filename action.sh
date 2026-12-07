#!/system/bin/sh
# Simple Ram Cleaner - Action button: quick "Kill apps"
# Author: MaveYusril

case "$0" in
  */*) MODDIR=${0%/*} ;;
  *) MODDIR=. ;;
esac
echo "Simple Ram Cleaner"
sh "$MODDIR/ramclean.sh" kill | grep -v '^@@'
