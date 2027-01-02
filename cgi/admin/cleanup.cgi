#!/usr/bin/perl -w

use strict;
use warnings;
use lib '../../pm';
use datafile;

print "Content-type: text/html; charset=UTF-8\n\n";
print "<html><body><h1>Checking for bad data to clean up...</h1><pre>\n";

for my $file (glob("../data/RCS ../data/*.lock ../data/20*/*.lock")){
	next if (! -e $file);
	my $deleted = $file =~ /\.lock$/ ? datafile->deleteStaleLock($file) : unlink($file);
	print $deleted ? "Deleted $file\n" : "Skipped $file, which is in use\n";
}
print "... Done</pre></body></html>\n";
