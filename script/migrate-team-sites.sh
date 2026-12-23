#!/bin/bash

# Moves the viper team sites (the virtual hosts viper<team>.conf) from the checkout to the deployed copy in
# /var/www/viper, on this machine and on the live servers. See team-sites-migrate-host.sh for what changes.
# Release viper first on each machine (make deploy here, make release for the live servers), since the sites then need
# /var/www/viper/www and /var/www/viper/local.conf. Run it again for the team sites that new-hosted-site.sh adds.
#
# Usage: script/migrate-team-sites.sh [--dry-run] [--local] [--live]     (default: both)
#   --dry-run  show what would change, and change nothing
# The password of sudo may be asked for on this machine. The live servers are reached with foreachserver's list and ssh.

set -e

cd "$(dirname "$0")/.."

DRY=""
LOCAL=0
LIVE=0
for arg in "$@"
do
	case "$arg" in
		--dry-run) DRY="--dry-run" ;;
		--local) LOCAL=1 ;;
		--live) LIVE=1 ;;
		*) echo "Unknown argument $arg"; exit 2 ;;
	esac
done
if [ $LOCAL == 0 ] && [ $LIVE == 0 ]
then
	LOCAL=1
	LIVE=1
fi

HOST_SCRIPT=script/team-sites-migrate-host.sh

if [ $LOCAL == 1 ]
then
	echo "=== this machine"
	sudo bash "$HOST_SCRIPT" $DRY
fi

if [ $LIVE == 1 ]
then
	for server in `foreachserver --list --quiet live`
	do
		echo "=== $server"
		ssh -T -o BatchMode=yes "$server" "sudo bash -s -- $DRY" < "$HOST_SCRIPT"
	done
fi
