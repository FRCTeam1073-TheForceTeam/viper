# Updates and publishes the deployment this checkout belongs to.
#   make deploy        build, and copy to WEB_DEPLOY_DIR (local.conf) on this machine
#   make release       push the web app to the live servers over ssh (script/release-web.sh, settings in local.conf)
#   make release-war   push the Java backend (only if the live servers use TOMCAT_BACKEND_URL)

.DEFAULT_GOAL := help

.PHONY: help
help:
	@echo "make deploy        build, and copy to WEB_DEPLOY_DIR (local.conf) on this machine"
	@echo "make release       push the web app to the live servers (local.conf)"
	@echo "make release-war   push the Java backend to the live servers"

.PHONY: deploy
deploy:
	./script/deploy.sh

.PHONY: release
release:
	./script/release-web.sh

.PHONY: release-war
release-war:
	./script/release-war.sh
