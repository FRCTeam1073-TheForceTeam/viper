#!/usr/bin/perl -w

use strict;
use warnings;
use CGI;
use Fcntl qw(:flock SEEK_END);
use lib '../../pm';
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
		unlink $file;
	}
	$webutil->redirect("/") if ($file =~ /\.schedule\./);
	$webutil->redirect("/event.html#$event");
} else {
	$csv =~ s/(\r|\n|\r\n)+/\n/g;
	$validate->validateCsv($csv);
	if ($dbh){
		$dbimport->importCsvFile($file, $csv);
	} else {
		my $lockFile = "$file.lock";
		open(my $lock, '>', $lockFile) or $webutil->error("Cannot open $lockFile", "$!\n");
		flock($lock, LOCK_EX) or $webutil->error("Cannot lock $lockFile", "$!\n");
		$webutil->error("Error opening $file for writing", "$!") if (!open my $fh, ">", $file);
		print $fh $csv;
		close $fh;
		$webutil->commitDataFile($file, "edit");
		close $lock;
		unlink($lockFile);
	}

	$webutil->redirect("/event.html#$event");
}
