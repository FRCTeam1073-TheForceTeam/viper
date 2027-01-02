#!/usr/bin/perl -w

# Deletes all of the csv files associated with an event, from the database when configured or from the data directory otherwise

use strict;
use warnings;
use CGI;
use lib '../../pm';
use datafile;
use webutil;
use validate;
use db;
use dbimport;
use postbody;

my $webutil = webutil->new;
my $validate = validate->new($webutil);
my $cgi = postbody->new->cgi();
my $db = db->new();
my $dbimport = dbimport->new;

$validate->validatePost(scalar $cgi->request_method);
my $event = $cgi->param('event');
$validate->validateEvent($event);
$validate->validateConfirmation($event, scalar $cgi->param('confirm'));

my @types = qw(event schedule alliances pit subjective scouting);

my $dbh = $db->dbConnection();

if ($dbh){
	for my $type (@types){
		$dbimport->deleteCsvFile("$event.$type.csv", 0);
	}
	$db->commit();
} else {
	for my $type (@types){
		my $file = "../data/$event.$type.csv";
		next if (! -e $file);
		eval {
			my $lock = datafile->lock($file);
			unlink($file);
			$lock->unlock();
			1;
		} or $webutil->error("Cannot delete $file", $@);
	}
}

$webutil->redirect("/");
