#!/usr/bin/perl

# Tests the row and column bounds of pm/csv.pm.

use strict;
use warnings;
use FindBin;
use lib "$FindBin::Bin/../../pm";
use Test::More;
use csv;

my $csv = csv->new("a,b,c\n1,2,3\n4,5\n");
is($csv->getHeaderCount(), 3, 'header count');
is_deeply([map { $csv->getItemCount($_) } 0..3], [3, 3, 2, 0], 'item count of the headers, each row, and past the end');
is($csv->getValue(2, 1), 5, 'last row');
is($csv->getValue(3, 0), undef, 'value past the end');
is($csv->getByName(3, 'a'), '', 'named value past the end');
is($csv->getByName(0, 'missing'), '', 'name of a missing column');
is($csv->getRowCount(), 2, 'reading past the end adds no rows');

$csv->append(csv->new("a,d\n7,8\n"));
is_deeply($csv->getData()->[2], [7, '', '', 8], 'an appended row has every column');

done_testing();
