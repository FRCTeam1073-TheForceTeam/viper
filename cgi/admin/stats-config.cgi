#!/usr/bin/perl -w

use strict;
use warnings;
use CGI;
use Fcntl qw(:flock SEEK_END);
use lib '../../pm';
use webutil;
use validate;
use db;
use csv;
use postbody;

my $webutil = webutil->new;
my $validate = validate->new($webutil);
my $cgi = postbody->new->cgi();
my $db = db->new();

my $return = $cgi->param('return') || "/";
$validate->validateReturnPath($return);

my $season = $cgi->param('season');
$validate->validateSeason($season);

my $type = $cgi->param('type');
$validate->validateStatsType($type);

my $conf = $cgi->param('conf');
$validate->validateStatsConf($type, $conf);

my $dbh = $db->dbConnection();
if ($dbh){
	$db->upsert('siteconf', {
		'season'=>$season,
		'type'=>$type,
		'conf'=>$conf,
	});
	$db->commit();
} else {
	my $fileName = "../data/$season/$type.json";
	$webutil->error("Error opening $fileName for writing", "$!") if (!open my $fh, ">", $fileName);
	print $fh $conf;
	close $fh;
}

$webutil->redirect("/stat-config-return.html#$return");
