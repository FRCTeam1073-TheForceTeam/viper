#!/bin/bash

# Runs as root on ONE web server (migrate-team-sites.sh runs it on this machine and over ssh on the live servers).
# Points the Apache virtual hosts of the viper team sites at the deployed copy in /var/www/viper instead of the
# checkout in a home directory: DocumentRoot and the <Directory> blocks (.../sites/viper/www), and the password file
# of each team (.../sites/viper/local.data/<team>/.htpasswd), which is copied to /var/www/viper/local.data/<team>/.htpasswd
# (root:www-data, 640). Only the password files are needed there. The other files of the team data stay in the checkout.
# It changes only virtual hosts that name a password file under .../sites/viper/local.data/ or a document root under
# .../sites/viper-demo/www (the demo site, which moves to /var/www/viper-demo). viperfile is left alone. It can be run again.
# The old files are kept in /etc/apache2/viper-before-var-www/. If Apache's configuration test fails afterwards, the old
# virtual hosts are put back.
#
# Usage: team-sites-migrate-host.sh [--dry-run]
# Environment (for testing): VIPER_DEPLOY_DIR (default /var/www/viper), VIPER_APACHE_DIR (default /etc/apache2),
# VIPER_HOMES (default /home, the directory with the home directories),
# VIPER_NO_RELOAD=1 to skip the Apache test and reload.

set -e

DRY=0
if [ "$1" == "--dry-run" ]
then
	DRY=1
fi
NEW="${VIPER_DEPLOY_DIR:-/var/www/viper}"
APACHE_DIR="${VIPER_APACHE_DIR:-/etc/apache2}"
CONF_DIR="$APACHE_DIR/sites-available"
BACKUP="$APACHE_DIR/viper-before-var-www"
HOMES="${VIPER_HOMES:-/home}"
DEMO_NEW="${VIPER_DEMO_DEPLOY_DIR:-${NEW%/*}/viper-demo}"
SKIP=" viperfile.conf "

run() {
	if [ $DRY == 1 ]
	then
		echo "  + $*"
	else
		"$@"
	fi
}

if [ ! -d "$NEW/www" ] || [ ! -f "$NEW/local.conf" ]
then
	echo "$NEW/www or $NEW/local.conf is missing on `hostname -s`. Release viper first (make release), and install its local.conf."
	exit 1
fi

CHANGED=()
for conf in "$CONF_DIR"/viper*.conf
do
	[ -f "$conf" ] || continue
	name=`basename "$conf"`
	case "$SKIP" in *" $name "*) continue ;; esac
	grep -qE "^[[:space:]]*(AuthUserFile $HOMES/[^/ ]+/sites/viper/local\\.data/|DocumentRoot $HOMES/[^/ ]+/sites/viper-demo/www)" "$conf" || continue

	# The password files, before the virtual host stops pointing at the old ones.
	for old in `grep -oE "$HOMES/[^/ ]+/sites/viper/local\\.data/[^ \"]+" "$conf" | sort -u`
	do
		if [ ! -f "$old" ]
		then
			echo "$name: $old does not exist, left alone"
			continue 2
		fi
		run install -D -m 640 -o root -g www-data "$old" "$NEW/local.data/${old#*/local.data/}"
	done

	echo "$name"
	run mkdir -p "$BACKUP"
	run cp -p "$conf" "$BACKUP/$name"
	run sed -E -i -e "s#$HOMES/[^/ ]+/sites/viper/(www|local\\.data)#$NEW/\\1#g" -e "s#$HOMES/[^/ ]+/sites/viper-demo/www#$DEMO_NEW/www#g" "$conf"
	CHANGED+=("$name")
done

echo "${#CHANGED[@]} virtual hosts changed on `hostname -s`"
if [ $DRY == 1 ] || [ ${#CHANGED[@]} == 0 ] || [ "$VIPER_NO_RELOAD" == "1" ]
then
	exit 0
fi

if apache2ctl configtest
then
	service apache2 reload
else
	echo "Apache's configuration test failed. Putting the old virtual hosts back."
	for name in "${CHANGED[@]}"
	do
		cp -p "$BACKUP/$name" "$CONF_DIR/$name"
	done
	exit 1
fi
