#!/bin/bash

set -e

# On Windows there is no www-data group to give access to, and XAMPP's Apache can already write these files.
if [[ "$OSTYPE" == msys* || "$OSTYPE" == cygwin* ]]
then
	exit 0
fi

# With WEB_DEPLOY_DIR, Apache serves the copy that web-deploy.sh made, and it set up that copy's permissions.
if [ -e local.conf ]
then
	WEB_DEPLOY_DIR=`(source ./local.conf; echo "$WEB_DEPLOY_DIR")`
fi
if [ "z$WEB_DEPLOY_DIR" != "z" ]
then
	exit 0
fi

if which sudo &> /dev/null
then
	mkdir -p www/data
	# The web server needs to write to this directory
	sudo chown -R `whoami`:www-data www/data/
	sudo chmod -R ug+rw www/data/
	# Set it so that new files in that directory
	# use the same group user and permissions
	# as the directory itself
	find  www/data/ -type d -exec sudo chmod u-s,u+x,g+sx {} \;

	# The web server needs to write to local.js
	sudo chown `whoami`:www-data www/local.js
	sudo chmod ug+rw www/local.js

	dir=`pwd`
	while [ "z$dir" != "z" ]
	do
		sudo chmod a+x "$dir"
		dir="${dir%/*}"
	done
fi
