#!/usr/bin/perl -w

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
my $db = db->new;
my $dbimport = dbimport->new;

my $webutil = webutil->new;
my $validate = validate->new($webutil);
my $cgi = postbody->new->cgi();
my $csv = $cgi->param('csv');
my $file = $cgi->param('file');
my $delete = $cgi->param('delete');

$validate->validateCsvFileName($file);
my $event = $file;
$event =~ s/\.[a-z]+\.csv$//g;
$file = "../data/${file}";

my $dbh = $db->dbConnection();

if ($delete){
	if ($dbh){
		$dbimport->deleteCsvFile($file, 1);
	} else {
		my $lock = eval { datafile->lock($file) } or $webutil->error("Cannot delete $file", $@);
		unlink $file;
		$lock->unlock();
	}
	$webutil->redirect("/") if ($file =~ /\.schedule\./);
	$webutil->redirect("/event.html#$event");
} else {
	$csv =~ s/(\r|\n|\r\n)+/\n/g;
	$validate->validateCsv($csv);
	if ($dbh){
		$dbimport->importCsvFile($file, $csv);
	} else {
		eval {
			my $lock = datafile->lock($file);
			$lock->write($csv);
			$webutil->commitDataFile($file, "edit");
			$lock->unlock();
			1;
		} or $webutil->error("Cannot save $file", $@);
	}

	$webutil->redirect("/event.html#$event");
}
