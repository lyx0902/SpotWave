#!/bin/sh
set -eu

# Docker Desktop can publish both gateway addresses even on IPv4-only networks.
# Prefer the host-gateway IPv4 entry without hard-coding a Docker subnet.
host=$(awk '$2 == "host.docker.internal" && $1 ~ /^[0-9.]+$/ { print $1; exit }' /etc/hosts)
conf=/usr/local/openresty/nginx/conf/nginx.conf
sed "s/server host\.docker\.internal:8081;/server ${host:-host.docker.internal}:8081;/" \
    /etc/spotwave/nginx.conf.template > "$conf"
openresty -t
exec openresty -g 'daemon off;'
