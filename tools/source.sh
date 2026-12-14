#!/usr/bin/env bash
# Код випущеної версії для сайту (вимога AGPL-3.0, docs/LEGAL.md): архів із мітки git + сторінка hosting/source.html.
# Використання: tools/source.sh 2.18.1 — після мітки vX.Y.Z; далі firebase deploy --only hosting. На сайті лежить лише чинна версія,
# решта — мітками на GitHub. Архів — лише застосунок (android/, LICENSE): саме він потрапляє до людей.
set -e
cd "$(dirname "$0")/.."
V="${1:?версія, напр. 2.18.1}"
git rev-parse -q --verify "refs/tags/v$V" >/dev/null || { echo "немає мітки v$V"; exit 1; }
mkdir -p hosting/source; rm -f hosting/source/*.zip
Z="hosting/source/dvoie-$V-source.zip"
git archive --format=zip --prefix="dvoie-$V/" -o "$Z" "v$V" android LICENSE
M=$(( ($(wc -c < "$Z") + 1048575) / 1048576 ))
sed "s/@V@/$V/g; s/@M@/$M/g" tools/source.tpl.html > hosting/source.html
echo "$Z — $M МБ"
