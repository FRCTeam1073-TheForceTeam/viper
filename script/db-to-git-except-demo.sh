#!/bin/bash

set -e

# Keeps the team data repositories (local.data/*) in step with the database. Run it from the root of this checkout, where
# the repositories are cloned, for example from cron. The git work (pull, commit, push) happens here, so the web servers
# need no access to the git repositories.
#
# For each repository:
#   demo sites  Pull the repository, then replace the site's database content with it.
#   other sites Export the database content into the repository, then commit and push what changed.
#
# The database tools (script/db-*) run on the machine that has the database connection:
#   by default   here, in the current directory (local.conf points at the database)
#   --host HOST  over ssh on HOST, in WEB_DEPLOY_DIR from local.conf (see web-deploy.sh). VIPER_DB_HOST can name it too.
#
# A site's name in the database is the first part of the host name it is served from (see getSite in pm/db.pm). By
# default that is the name of its repository directory. --strip PREFIX removes a prefix from the directory name first,
# for hosts that name the sites without it (the repository viper1073 is the site 1073 on 1073.example.com).
#
# Usage: script/db-to-git-except-demo.sh [--quiet] [--verbose] [--nocommit] [--host HOST] [--strip PREFIX] [site ...]
#   site  only these repositories, such as viper1073 (default: all of them)

VERBOSE=1
QUIET="--quiet"
COMMIT=1
HOST="$VIPER_DB_HOST"
ONLY=" "
STRIP=""

while [ $# -gt 0 ]
do
	case $1 in
		"-q"|"--quiet" )
		VERBOSE=0
		QUIET="--quiet";;
		"-v"|"--verbose")
		VERBOSE=1
		QUIET="";;
		"--nocommit" )
		COMMIT=0;;
		"--host" )
		shift
		HOST=$1;;
		"--strip" )
		shift
		STRIP=$1;;
		-* )
		echo "Unknown argument $1"
		exit 1;;
		* )
		ONLY="$ONLY$1 ";;
	esac
	shift
done

verboseCommand(){
	if [ "$VERBOSE" -eq 1 ]
	then
		"$@"
	else
		"$@" > /dev/null
	fi
}

veryVerboseCommand(){
	if [ "z$QUIET" == "z" ]
	then
		"$@"
	else
		"$@" > /dev/null
	fi
}

if [ ! -d local.data ]
then
	echo "local.data not found. Run from the repository root."
	exit 1
fi

if [ "z$HOST" != "z" ]
then
	DB_DIR=`(source ./local.conf; echo "$WEB_DEPLOY_DIR")`
	if [ "z$DB_DIR" == "z" ]
	then
		echo "--host needs WEB_DEPLOY_DIR in local.conf, the directory on the host that has the script/db-* tools."
		exit 1
	fi
fi

# Writes the database content of a site into the directory $2 (which exists and is empty).
exportSite(){
	local site=$1
	local dest=$2
	if [ "z$HOST" == "z" ]
	then
		VIPER_DB_SITE="$site" ./script/db-export-site.pl "$dest"
	else
		ssh "$HOST" "d=\`mktemp -d\`; cd '$DB_DIR' && VIPER_DB_SITE='$site' ./script/db-export-site.pl \"\$d\" > /dev/null && tar -C \"\$d\" -cf - .; rc=\$?; rm -rf \"\$d\"; exit \$rc" | tar -C "$dest" -xf -
	fi
}

# Replaces the database content of a site with the files in the directory $2 (named like the site).
importSite(){
	local site=$1
	local dir=$2
	if [ "z$HOST" == "z" ]
	then
		VIPER_DB_SITE="$site" ./script/db-delete-site.pl
		veryVerboseCommand ./script/db-import-site.sh "$dir"
	else
		local remote
		remote=`ssh "$HOST" "mktemp -d"`
		rsync -a --exclude=.git "${dir%/}/" "$HOST:$remote/$site/"
		ssh "$HOST" "cd '$DB_DIR' && VIPER_DB_SITE='$site' ./script/db-delete-site.pl && ./script/db-import-site.sh '$remote/$site'; rc=\$?; rm -rf '$remote'; exit \$rc" > /dev/null
	fi
}

ROOT=`pwd`
for site in local.data/*/
do
	name="${site%/}"
	name="${name##*/}"
	if [ "$ONLY" != " " ] && [[ "$ONLY" != *" $name "* ]]
	then
		continue
	fi
	cd "$ROOT/$site"
	if [ -d .git ]
	then

		verboseCommand echo "CLEANING: $site"
		git checkout $QUIET .
		git clean -d -f -x $QUIET .
		verboseCommand echo "UPDATING: $site"
		git pull $QUIET

		if [[ "$site" == *demo* ]]
		then
			cd "$ROOT"
			verboseCommand echo "REPLACING: $name"
			importSite "${name#$STRIP}" "$site"
		else
			verboseCommand echo "REMOVING FILES $site"
			rm -f *.csv *.png *.js *.css */*.*
			verboseCommand echo "EXPORTING $site"
			exported=`mktemp -d`
			cd "$ROOT"
			exportSite "${name#$STRIP}" "$exported"
			cp -a "$exported/." "$site"
			rm -rf "$exported"
			cd "$ROOT/$site"
			if [ -z "$(git status --porcelain)" ]
			then
				verboseCommand echo "NOTHING TO COMMIT: $site"
			else
				verboseCommand echo "COMMITING $site"
				git add --all .
				if [ "$COMMIT" -eq 0 ]
				then
					verboseCommand git status
					echo "DID NOT COMMIT $site"
				else
					git commit $QUIET . -m 'exported from site'
					git push $QUIET
				fi
			fi
		fi
	fi
done
