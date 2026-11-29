#!/bin/bash

set -e

# Checks BACKEND_SECRET, which the Java backend requires Apache to send. Sourced, not run.
# Used by java-install.sh and htaccess-setup.sh, after they source local.conf.

# The allowed characters mean the same thing to the shell, to .htaccess and to the Java config reader.
require_backend_secret() {
	if [[ ! "$BACKEND_SECRET" =~ ^[A-Za-z0-9_-]{32,}$ ]]
	then
		echo "TOMCAT_BACKEND_URL needs BACKEND_SECRET in local.conf: at least 32 letters, digits, '_' or '-'."
		echo "To generate one, run:"
		echo "  echo \"BACKEND_SECRET=\\\"\$(openssl rand -hex 32)\\\"\" >> local.conf"
		return 1
	fi
}
