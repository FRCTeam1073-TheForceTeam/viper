#!/bin/bash

set -e

# Where XAMPP is installed on Windows. XAMPP_DIR can be set in the environment, for testing.
XAMPP_DIR=${XAMPP_DIR:-/c/xampp}
XAMPP_PERL="$XAMPP_DIR/perl/bin/perl.exe"
# The winget package. Each XAMPP branch is a separate package.
XAMPP_PACKAGE=ApacheFriends.Xampp.8.2

if which apt &> /dev/null
then
	# When changing this list of installed software
	# PLEASE ALSO UPDATE the similar list in Dockerfile
	sudo apt-get install -y \
		apache2 \
		apache2-utils \
		git \
		imagemagick \
		libdbd-mysql-perl \
		libcgi-pm-perl \
		libdbi-perl \
		libfile-flock-perl \
		libfile-slurp-perl \
		libfile-touch-perl \
		libhtml-escape-perl \
		libhtml-parser-perl \
		libhttp-multipartparser-perl \
		libjpeg-turbo-progs \
		libjson-perl \
		libjson-pp-perl \
		libmime-base64-perl \
		libwww-perl \
		perl \
		simple-revision-control \
		;
elif [[ "$OSTYPE" == msys* || "$OSTYPE" == cygwin* ]]
then
	# Windows, in Git Bash. XAMPP provides Apache and Perl. An existing installation is left as it is.
	if [ ! -e "$XAMPP_DIR" ]
	then
		if ! which winget &> /dev/null
		then
			echo "winget was not found. Install XAMPP into C:\\xampp from https://www.apachefriends.org/ and run this again."
			exit 1
		fi
		echo "Installing XAMPP..."
		# winget can report a failure after installing, so the result is checked below.
		winget install --exact --id $XAMPP_PACKAGE --source winget --accept-source-agreements --accept-package-agreements || true
	fi
	if [ ! -e "$XAMPP_PERL" ]
	then
		echo "XAMPP's Perl was not found at $XAMPP_PERL"
		echo "Install XAMPP into C:\\xampp, including its Perl option, and run this again."
		exit 1
	fi

	# Install the Perl module that XAMPP does not include. XAMPP's Perl has no make tool, which CPAN
	# needs, but the module is a single Perl file, so copy it from the CPAN archive into place.
	MODULE=HTTP::MultiPartParser
	if ! "$XAMPP_PERL" -M$MODULE -e 1 &> /dev/null
	then
		echo "Installing the Perl module $MODULE..."
		# To change the version, also change the checksum, as listed in the CHECKSUMS file beside the archive.
		ARCHIVE=HTTP-MultiPartParser-0.02
		ARCHIVE_URL=https://cpan.metacpan.org/authors/id/C/CH/CHANSEN/$ARCHIVE.tar.gz
		ARCHIVE_SHA256=5eddda159f54d16f868e032440ac2b024e55aac48931871b62627f1a16d00b12
		DOWNLOAD_DIR=`mktemp -d`
		trap 'rm -rf "$DOWNLOAD_DIR"' EXIT
		curl -fsSL -o "$DOWNLOAD_DIR/$ARCHIVE.tar.gz" "$ARCHIVE_URL"
		echo "$ARCHIVE_SHA256  $DOWNLOAD_DIR/$ARCHIVE.tar.gz" | sha256sum -c --quiet -
		tar -xzf "$DOWNLOAD_DIR/$ARCHIVE.tar.gz" -C "$DOWNLOAD_DIR" "$ARCHIVE/lib/HTTP/MultiPartParser.pm"
		mkdir -p "$XAMPP_DIR/perl/site/lib/HTTP"
		cp "$DOWNLOAD_DIR/$ARCHIVE/lib/HTTP/MultiPartParser.pm" "$XAMPP_DIR/perl/site/lib/HTTP/"
		if ! "$XAMPP_PERL" -M$MODULE -e 1
		then
			echo "Could not install the Perl module $MODULE from $ARCHIVE_URL"
			exit 1
		fi
	fi
fi
