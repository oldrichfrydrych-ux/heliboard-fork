#!/usr/bin/perl
# SPDX-License-Identifier: GPL-3.0-only
#
# Turns a MediaWiki XML dump on stdin into one plain-text line per paragraph on stdout.
#
#   bunzip2 -c cswiki-latest-pages-articles.xml.bz2 | tools/dict/wiki-text.pl > wikipedia.txt
#
# Wikimedia stopped generating abstract dumps, and wikiextractor is Python, which this machine has
# not got. So this does the job instead -- crudely, and that is safe here: anything it leaves behind
# is thrown away downstream, because Counting keeps a token only when every one of its characters is
# a Czech or basic-Latin letter, and a discarded token breaks the run of words rather than joining
# its neighbours. Leftover markup becomes dropped tokens, never dictionary words.
#
# It works an article at a time rather than a line at a time: refs, templates and tables all span
# lines, and a line-at-a-time filter leaks their contents as if they were prose.

use strict;
use warnings;

my $in_text = 0;
my $buffer = '';

while (my $line = <STDIN>) {
    if (!$in_text) {
        next unless $line =~ s/.*<text[^>]*>//s;
        $in_text = 1;
        $buffer = '';
    }
    if ($line =~ s|</text>.*||s) {
        $in_text = 0;
        emit($buffer . $line);
        next;
    }
    $buffer .= $line;
}

sub emit {
    my ($text) = @_;

    # A redirect has no prose in it at all.
    return if $text =~ /^\s*#(REDIRECT|PŘESMĚRUJ)/i;

    # Entities come first, before any markup is touched. In the XML the wikitext is escaped, so a
    # ref is `&lt;ref&gt;` and a tag filter would not see it; `&amp;nbsp;` is escaped twice over, so
    # `&amp;` has to be decoded before the named entities it was hiding.
    $text =~ s/&lt;/</gs;
    $text =~ s/&gt;/>/gs;
    $text =~ s/&quot;/"/gs;
    $text =~ s/&#0?39;/'/gs;
    $text =~ s/&apos;/'/gs;
    $text =~ s/&amp;/&/gs;
    $text =~ s/&nbsp;/ /gs;
    $text =~ s/&ndash;/-/gs;
    $text =~ s/&mdash;/-/gs;
    $text =~ s/&#(\d+);/chr($1)/ges;

    $text =~ s/<!--.*?-->//gs;
    $text =~ s/<ref[^>]*\/>//gs;
    $text =~ s/<ref\b.*?<\/ref>//gs;
    $text =~ s/<math\b.*?<\/math>//gs;
    $text =~ s/<gallery\b.*?<\/gallery>//gs;
    $text =~ s/<timeline\b.*?<\/timeline>//gs;
    $text =~ s/<syntaxhighlight\b.*?<\/syntaxhighlight>//gs;

    # Tables and templates nest, so strip the innermost ones until none are left. The counter stops
    # a pathological page from spinning here.
    my $guard = 0;
    while ($text =~ s/\{\|[^{}]*?\|\}//gs) { last if ++$guard > 50; }
    $guard = 0;
    while ($text =~ s/\{\{[^{}]*\}\}//gs) { last if ++$guard > 50; }

    $text =~ s/<[^>]+>//gs;

    # Resolve the innermost links first, so a caption's own links survive their file link's removal.
    $guard = 0;
    while ($text =~ s/\[\[[^\[\]|]*\|([^\[\]|]*)\]\]/$1/gs) { last if ++$guard > 50; }
    $text =~ s/\[\[([^\[\]|]*)\]\]/$1/gs;
    # What is left of a file or category link is its own name, which is not Czech prose.
    $text =~ s/^\s*(File|Image|Soubor|Kategorie|Category)\s*:.*$//gmi;

    $text =~ s/\[(?:https?|ftp):\/\/\S+\s+([^\]]*)\]/$1/gs;
    $text =~ s/\[(?:https?|ftp):\/\/\S+\]//gs;
    $text =~ s/(?:https?|ftp):\/\/\S+//gs;

    $text =~ s/'{2,5}//gs;
    $text =~ s/[\[\]{}|]//gs;

    for my $paragraph (split /\n/, $text) {
        # Structure, not prose: list items, table remnants, headings, definition lines.
        next if $paragraph =~ /^\s*[*#:;!=]/;
        $paragraph =~ s/\s+/ /g;
        $paragraph =~ s/^ //;
        $paragraph =~ s/ $//;
        next unless $paragraph =~ /[A-Za-z]/;
        next unless $paragraph =~ / .* /;   # at least three words
        print "$paragraph\n";
    }
}
