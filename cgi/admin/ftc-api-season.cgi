#!/usr/bin/perl -w

use strict;
use warnings;
use CGI;
use lib '../../pm';
use webutil;
use validate;
use ftcapi;
use postbody;

my $webutil = webutil->new;
my $validate = validate->new($webutil);
my $ftcapi = ftcapi->new;
my $cgi = postbody->new->cgi();
my $season = $cgi->param('season');

$validate->validateFtcSeason($season);
my ($year) = $season =~ /^(20[0-9]{2})/;

my $filesWritten = 0;
$filesWritten += $ftcapi->writeFileFromAPI("$year","../data/$season.season.json");
$filesWritten += $ftcapi->writeFileFromAPI("$year/events","../data/$season.events.json");
$webutil->error("API returned no data") if ($filesWritten==0);

$webutil->redirect("/api-events.html#$season");
