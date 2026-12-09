#!/usr/bin/env bash
set -euo pipefail
umask 077

if [[ $# != 4 ]]; then
    echo 'Usage: bash backup.sh CONTEXT NAMESPACE BACKUP_DIRECTORY PASSPHRASE_FILE' >&2
    exit 2
fi

context=$1
namespace=$2
directory=$3
key=$4
if [[ ! -d "$directory" || ! -s "$key" ]]; then
    echo 'The off-cluster directory and backup passphrase file must already exist.' >&2
    exit 2
fi

timestamp=$(date -u +%Y%m%dT%H%M%SZ)
archive="$directory/smartseat-$timestamp.dump.gpg"
if [[ -e "$archive" ]]; then
    echo 'A backup for this timestamp already exists.' >&2
    exit 2
fi
temporary=$(mktemp "$directory/.smartseat-XXXXXX")
trap 'rm -f -- "$temporary"' EXIT

kubectl --context "$context" --namespace "$namespace" --request-timeout=15m \
    exec deployment/postgres -- sh -ec \
    'exec pg_dump --format=custom --lock-wait-timeout=5s --username="$POSTGRES_USER" --dbname="$POSTGRES_DB"' |
    gpg --batch --yes --pinentry-mode loopback --passphrase-file "$key" \
        --cipher-algo AES256 --symmetric --output "$temporary"

test -s "$temporary"
# Linking refuses to replace an archive if two callers choose the same timestamp.
ln -- "$temporary" "$archive"
sha256sum -- "$archive"
