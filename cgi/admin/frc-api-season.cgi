#!/usr/bin/perl -w

use strict;
use warnings;
use CGI;
use lib '../../pm';
use webutil;
use validate;
use frcapi;
use postbody;

my $webutil = webutil->new;
my $validate = validate->new($webutil);
my $frcapi = frcapi->new;
my $cgi = postbody->new->cgi();
my $year = $cgi->param('year') || $cgi->param('season');

$validate->validateYear($year);

my $filesWritten = 0;
$filesWritten += $frcapi->writeFileFromAPI("$year","../data/$year.season.json");
$filesWritten += $frcapi->writeFileFromAPI("$year/events","../data/$year.events.json");
$filesWritten += $frcapi->writeFileFromAPI("$year/districts","../data/$year.districts.json");
$webutil->error("API returned no data") if ($filesWritten==0);

$webutil->redirect("/api-events.html#$year");
