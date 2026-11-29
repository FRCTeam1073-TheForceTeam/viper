#!/usr/bin/perl

# The tables that a CSV file name may select, in pm/dbimport.pm. DbImportTest.java checks the same names
# against the Java copy. Change both together. No database is used.

use strict;
use warnings;
use FindBin;
use lib "$FindBin::Bin/../../pm";
use Test::More;
use dbimport;

my $dbimport = dbimport->new;

sub selects {
	my ($file, @expected) = @_;
	is_deeply([$dbimport->getEventAndTable($file)], \@expected, "$file selects $expected[1]");
}

foreach my $type (qw(scouting pit subjective)){
	selects("2026casj.$type.csv", '2026casj', "2026$type");
	selects("../data/2026-27usca.$type.csv", '2026-27usca', "2026_27$type");
}
selects("data/2026casj.$_.csv", '2026casj', $_) foreach (qw(event schedule alliances));

foreach my $file (qw(
	2026casj.sites.csv 2026casj.images.csv 2026casj.siteconf.csv 2026casj.apijson.csv data/2026casj.pitx.csv
	data/2026casj.xpit.csv data/2026casj.PIT.csv data/2026casj.x.pit.csv data/2026/lovat.csv 2026casj.csv
)){
	is(eval { $dbimport->getEventAndTable($file); 'accepted' } || $@, "Unexpected csv file name $file\n", "$file is rejected");
}

# The name is checked before the database is used, so none is needed.
my $file = '2026casj.sites.csv';
my %calls = (
	deleteCsvFile => sub { $dbimport->deleteCsvFile($file, 1) },
	importCsvFile => sub { $dbimport->importCsvFile($file, "event,local_js\n2026casj,x\n") },
	mergeImportCsvFile => sub { $dbimport->mergeImportCsvFile($file, "event,local_js\n2026casj,x\n") },
);
foreach my $name (sort keys %calls){
	is(eval { $calls{$name}->(); 'accepted' } || $@, "Unexpected csv file name $file\n", "$name rejects $file");
}

done_testing;
