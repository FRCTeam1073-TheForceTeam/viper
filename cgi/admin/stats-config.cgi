#!/usr/bin/perl -w

use strict;
use warnings;
use CGI;
use lib '../../pm';
use datafile;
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
	eval {
		my $lock = datafile->lock($fileName);
		$lock->write($conf);
		$lock->unlock();
		1;
	} or $webutil->error("Cannot save $fileName", $@);
}

$webutil->redirect("/stat-config-return.html#$return");
