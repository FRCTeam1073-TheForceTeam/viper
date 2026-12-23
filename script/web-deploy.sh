#!/bin/bash

# Copies the web app into WEB_DEPLOY_DIR (local.conf), so Apache serves a deployed copy instead of this checkout.
# install.sh runs this after it has generated .htaccess and the CGI links. With WEB_DEPLOY_DIR empty, nothing happens
# and Apache serves www/ from the repository, as before.
#
# The deployed directory has the same layout as the repository, since the CGI scripts find their modules and
# local.conf by relative paths (www/x.cgi -> ../cgi/x.cgi, ../pm, ../local.conf):
#   $WEB_DEPLOY_DIR/www/        what Apache serves (DocumentRoot)
#   $WEB_DEPLOY_DIR/cgi/ pm/    the Perl CGI scripts and modules
#   $WEB_DEPLOY_DIR/script/     the database tools (script/db-*), which run there with ./pm and ./local.conf
#   $WEB_DEPLOY_DIR/local.conf  a copy of local.conf, readable by the web server only (it holds the passwords)
# The web server writes to $WEB_DEPLOY_DIR/www/data/ and www/local.js, so a deploy never overwrites or deletes those.
# One checkout can only deploy to one directory. Run several copies of the repository, each with its own local.conf, to
# keep several deployments.
#
# Environment: WEB_DEPLOY_SUDO (default: sudo if installed) is used to create the directory and set its permissions.

set -e

cd "$(dirname "$0")/.."

if [ ! -e local.conf ]
then
	echo "local.conf not found. Run from the repository root."
	exit 1
fi
source ./local.conf

if [ "z$WEB_DEPLOY_DIR" == "z" ]
then
	echo "WEB_DEPLOY_DIR is not set; Apache serves www/ from this checkout."
	exit 0
fi
case "$WEB_DEPLOY_DIR" in
	/*[!/]) ;;
	*) echo "WEB_DEPLOY_DIR must be an absolute directory, such as /var/www/viper"; exit 1 ;;
esac
case "$WEB_DEPLOY_DIR" in
	*[!A-Za-z0-9._/-]*|*..*) echo "WEB_DEPLOY_DIR has unsupported characters: $WEB_DEPLOY_DIR"; exit 1 ;;
esac
if [ "$WEB_DEPLOY_DIR" == "`pwd`" ] || [ "$WEB_DEPLOY_DIR" == "`pwd`/www" ]
then
	echo "WEB_DEPLOY_DIR is this checkout. Choose another directory."
	exit 1
fi
if [ ! -e www/.htaccess ]
then
	echo "www/.htaccess is missing. Run ./script/install.sh (or htaccess-setup.sh) first."
	exit 1
fi

SUDO="${WEB_DEPLOY_SUDO-}"
if [ -z "${WEB_DEPLOY_SUDO+x}" ]
then
	SUDO=""
	if [[ "$OSTYPE" != msys* && "$OSTYPE" != cygwin* ]] && which sudo &> /dev/null
	then
		SUDO=sudo
	fi
fi

if [ ! -d "$WEB_DEPLOY_DIR" ]
then
	$SUDO mkdir -p "$WEB_DEPLOY_DIR"
	$SUDO chown "`id -un`:`id -gn`" "$WEB_DEPLOY_DIR"
fi
mkdir -p "$WEB_DEPLOY_DIR/www/data"

# Everything the web server serves or runs. Its own files are left alone: the data directory (but not the
# .htaccess that protects it), and local.js, which the admin pages write. local.js is only created the first time.
# --chmod makes the files readable by everyone, and keeps executable files (the .cgi links) executable.
RSYNC="rsync -a --no-owner --no-group --chmod=ugo=rX,u+w"
$RSYNC --delete-after --delay-updates \
	--include=/www/data/.htaccess --exclude='/www/data/*' --exclude=/www/local.js \
	--include=/www/*** --include=/cgi/*** --include=/pm/*** --include=/script/ '--exclude=/script/db-to-git*' '--include=/script/db-*' --exclude='*' \
	./ "$WEB_DEPLOY_DIR/"
if [ -e www/local.js ]
then
	$RSYNC --ignore-existing www/local.js "$WEB_DEPLOY_DIR/www/local.js"
fi
echo "Copied www/, cgi/, pm/ and script/db-* to $WEB_DEPLOY_DIR"

# local.conf has the database password, so it is not world-readable.
if [ -z "$SUDO" ]
then
	install -m 640 local.conf "$WEB_DEPLOY_DIR/local.conf"
else
	$SUDO install -m 640 -o "`id -un`" -g www-data local.conf "$WEB_DEPLOY_DIR/local.conf"
fi

# The web server writes to the data directory and to local.js.
if [ -n "$SUDO" ]
then
	$SUDO chown -R "`id -un`:www-data" "$WEB_DEPLOY_DIR/www/data/"
	$SUDO chmod -R ug+rw "$WEB_DEPLOY_DIR/www/data/"
	find "$WEB_DEPLOY_DIR/www/data/" -type d -exec $SUDO chmod u-s,u+x,g+sx {} \;
	$SUDO chown "`id -un`:www-data" "$WEB_DEPLOY_DIR/www/local.js"
	$SUDO chmod ug+rw "$WEB_DEPLOY_DIR/www/local.js"
fi
