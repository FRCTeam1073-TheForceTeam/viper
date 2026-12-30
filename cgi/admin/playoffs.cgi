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

my $event = $cgi->param('event');
$validate->validateEvent($event);

my $alliancesCsv = $cgi->param('alliancesCsv');
if ($alliancesCsv){
	$alliancesCsv =~ s/\r\n|\r/\n/g;
	$alliancesCsv =~ s/,undefined/,/g;
}
$validate->validateAlliancesCsv($alliancesCsv);

my $newSchedule = $cgi->param('scheduleCsv');
if ($newSchedule){
	$newSchedule =~ s/\r\n|\r/\n/g;
	$validate->validatePlayoffScheduleCsv($newSchedule);
}

my $dbh = $db->dbConnection();

sub writeCsvData(){
	my $fileName = "../data/${event}.alliances.csv";
	my $lock = datafile->lock($fileName);
	$lock->write($alliancesCsv);
	$webutil->commitDataFile($fileName, "playoffs");
	$lock->unlock();

	if ($newSchedule){
		my $rounds = join("|", do { my %seen; grep { !$seen{$_}++ } $newSchedule =~ /^(f|sf|qf|1p|2p|3p|4p|5p)/gm});
		$fileName = "../data/${event}.schedule.csv";
		$lock = datafile->lock($fileName);
		my $schedule = "";
		if (-f $fileName){
			open(my $fh, "<", $fileName) or die "Cannot open $fileName: $!\n";
			local $/;
			$schedule = <$fh>;
			close $fh;
		}
		if (!$schedule){
			$schedule = $newSchedule;
		} else {
			$newSchedule =~ s/^Match.*\n//g;
			if ($schedule =~ /^($rounds)/gm){
				$schedule =~ s/(^($rounds).*\n)+/$newSchedule/gm;
			} else {
				$schedule .= $newSchedule;
			}
		}
		$lock->write($schedule);
		$webutil->commitDataFile($fileName, "playoffs");
		$lock->unlock();
	}
}

sub writeDbData(){
	my $csv = csv->new($alliancesCsv);
	for my $row (1..$csv->getRowCount()){
		my $data = $csv->getRowMap($row);
		$data->{'event'}=$event;
		$db->upsert('alliances', $data);
	}

	if ($newSchedule){
		$csv = csv->new($newSchedule);
		for my $row (1..$csv->getRowCount()){
			my $data = $csv->getRowMap($row);
			$data->{'event'}=$event;
			$db->upsert('schedule', $data);
		}
	}
	$db->commit();
}

if ($dbh){
	&writeDbData();
} else {
	eval { &writeCsvData(); 1 } or $webutil->error("Cannot save the playoffs", $@);
}

$webutil->redirect("/event.html#$event");
