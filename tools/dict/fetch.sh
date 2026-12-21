#!/bin/bash
# SPDX-License-Identifier: GPL-3.0-only
#
# Fetches the Czech corpora the next-word dictionary is counted from, into a directory you name.
#
#   tools/dict/fetch.sh ~/tactus-czech-corpus
#
# Nothing is ever written inside the working tree: these files are hundreds of megabytes and they
# are not ours to redistribute. Pick a directory outside the repository and keep it there.
#
# The keyboard itself never downloads anything -- it has no INTERNET permission and must not get
# one. This script runs on a development machine, not on the phone.
set -euo pipefail

if [ $# -ne 1 ]; then
    echo "usage: $0 <directory outside the repository>" >&2
    exit 2
fi
dest="$1"
case "$(cd "$(dirname "$dest")" 2>/dev/null && pwd)/$(basename "$dest")" in
    "$(git rev-parse --show-toplevel 2>/dev/null)"/*)
        echo "refusing to write a corpus inside the working tree: $dest" >&2
        exit 2
        ;;
esac
mkdir -p "$dest"
cd "$dest"

# OPUS publishes OpenSubtitles as one monolingual file per language. Check
# https://opus.nlpl.eu/OpenSubtitles/cs&cs/v2018/OpenSubtitles for a newer release than this and
# pass it as OPUS_VERSION= if there is one; the version that was actually used is recorded below.
OPUS_VERSION="${OPUS_VERSION:-v2018}"
subtitles_url="https://object.pouta.csc.fi/OPUS-OpenSubtitles/$OPUS_VERSION/mono/cs.txt.gz"

# The full article dump needs wikiextractor to turn wiki markup into text, which is Python, which
# this machine has not got. Abstracts are the same register, a fiftieth of the size, and come out
# with sed. If you have wikiextractor, the article dump is the better corpus -- see README.md.
wiki_url="https://dumps.wikimedia.org/cswiki/latest/cswiki-latest-abstract.xml.gz"

echo "fetching OpenSubtitles $OPUS_VERSION (cs)..."
curl -fL --retry 3 -o subtitles.txt.gz "$subtitles_url"
gunzip -f subtitles.txt.gz

echo "fetching Czech Wikipedia abstracts..."
curl -fL --retry 3 -o wikipedia-abstract.xml.gz "$wiki_url"
gunzip -c wikipedia-abstract.xml.gz \
    | sed -n 's|.*<abstract>\(.*\)</abstract>.*|\1|p' \
    | sed -e 's/&amp;/\&/g' -e 's/&lt;/</g' -e 's/&gt;/>/g' -e 's/&quot;/"/g' \
    > wikipedia.txt
rm -f wikipedia-abstract.xml.gz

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
    echo "  release  cswiki-latest-abstract, fetched on the date above"
    echo "  licence  CC BY-SA 4.0"
    echo "  lines    $(wc -l < wikipedia.txt)"
} > SOURCES.txt

echo
echo "done. $dest holds:"
ls -lh subtitles.txt wikipedia.txt SOURCES.txt
