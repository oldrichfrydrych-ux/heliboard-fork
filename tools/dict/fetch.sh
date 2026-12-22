#!/bin/bash
# SPDX-License-Identifier: GPL-3.0-only
#
# Fetches the Czech corpora the next-word dictionary is counted from, into a directory you name.
#
#   tools/dict/fetch.sh ~/tactus-czech-corpus
#
# Nothing is ever written inside the working tree: these files are gigabytes and they are not ours
# to redistribute. Pick a directory outside the repository and keep it there.
#
# The keyboard itself never downloads anything -- it has no INTERNET permission and must not get
# one. This script runs on a development machine, not on the phone.
set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

if [ $# -ne 1 ]; then
    echo "usage: $0 <directory outside the repository>" >&2
    exit 2
fi
dest="$1"
mkdir -p "$dest"
dest_abs="$(cd "$dest" && pwd)"
top="$(git rev-parse --show-toplevel 2>/dev/null || true)"
if [ -n "$top" ]; then
    # Compare in one form: on Windows, rev-parse answers C:/... while pwd answers /c/...
    norm_dest="$(printf '%s' "$dest_abs" | tr 'A-Z' 'a-z' | sed -E 's|^([a-z]):|/\1|')"
    norm_top="$(printf '%s' "$top" | tr 'A-Z' 'a-z' | sed -E 's|^([a-z]):|/\1|')"
    case "$norm_dest/" in
        "$norm_top"/*)
            echo "refusing to write a corpus inside the working tree: $dest_abs" >&2
            exit 2
            ;;
    esac
fi
cd "$dest_abs"

# OPUS publishes OpenSubtitles as one monolingual file per language. Check
# https://opus.nlpl.eu/OpenSubtitles for a newer release and pass it as OPUS_VERSION= if there is
# one; whatever was actually used is recorded in SOURCES.txt.
OPUS_VERSION="${OPUS_VERSION:-v2018}"
subtitles_url="https://object.pouta.csc.fi/OPUS-OpenSubtitles/$OPUS_VERSION/mono/cs.txt.gz"

# Wikimedia no longer generates abstract dumps -- cswiki-latest-abstract.xml.gz is a 404 -- so this
# takes the article dump and hands it to wiki-text.pl, which strips the markup.
wiki_url="https://dumps.wikimedia.org/cswiki/latest/cswiki-latest-pages-articles.xml.bz2"

echo "fetching OpenSubtitles $OPUS_VERSION (cs), about 1.3 GB compressed..."
curl -fL --retry 3 -C - -o subtitles.txt.gz "$subtitles_url"
gunzip -f subtitles.txt.gz

echo "fetching the Czech Wikipedia article dump, about 1.3 GB compressed..."
curl -fL --retry 3 -C - -o cswiki-pages-articles.xml.bz2 "$wiki_url"

echo "extracting article text (this takes a while)..."
bunzip2 -c cswiki-pages-articles.xml.bz2 | "$script_dir/wiki-text.pl" > wikipedia.txt
rm -f cswiki-pages-articles.xml.bz2

{
    echo "# Corpora for the Tactus Czech next-word dictionary"
    echo "# fetched $(date -u +%Y-%m-%dT%H:%M:%SZ)"
    echo
    echo "subtitles.txt"
    echo "  url      $subtitles_url"
    echo "  release  OpenSubtitles $OPUS_VERSION (OPUS)"
    echo "  licence  see https://opus.nlpl.eu/OpenSubtitles -- attribute opensubtitles.org"
    echo "  lines    $(wc -l < subtitles.txt)"
    echo
    echo "wikipedia.txt"
    echo "  url      $wiki_url"
    echo "  release  cswiki-latest-pages-articles, fetched on the date above"
    echo "  note     markup stripped by tools/dict/wiki-text.pl, not by wikiextractor"
    echo "  licence  CC BY-SA 4.0"
    echo "  lines    $(wc -l < wikipedia.txt)"
} > SOURCES.txt

echo
echo "done. $dest_abs holds:"
ls -lh subtitles.txt wikipedia.txt SOURCES.txt
