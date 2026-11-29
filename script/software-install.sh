#!/bin/bash

set -e

# The Perl installed by XAMPP on Windows. XAMPP_PERL can be set in the environment, for testing.
XAMPP_PERL=${XAMPP_PERL:-/c/xampp/perl/bin/perl.exe}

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
elif [ -e "$XAMPP_PERL" ]
then
	# Windows: install the Perl modules that XAMPP does not include.
	MODULE=HTTP::MultiPartParser
	if ! "$XAMPP_PERL" -M$MODULE -e 1 &> /dev/null
	then
		echo "Installing the Perl module $MODULE..."
		PERL_MM_USE_DEFAULT=1 "$XAMPP_PERL" -MCPAN -e 'CPAN::Shell->install(shift)' $MODULE || true
		# CPAN's exit status does not show whether the install worked, so load the module again.
		if ! "$XAMPP_PERL" -M$MODULE -e 1
		then
			echo "Could not install the Perl module $MODULE. Install it with:"
			echo "	$XAMPP_PERL -MCPAN -e \"install $MODULE\""
			exit 1
		fi
	fi
fi
