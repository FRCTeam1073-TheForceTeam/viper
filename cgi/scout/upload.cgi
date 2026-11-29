#!/usr/bin/perl -w

use strict;
use warnings;
use Data::Dumper;
use File::Temp;
use File::Slurp;
use MIME::Base64;
use Fcntl qw(:flock SEEK_END);
use lib '../../pm';
use csv;
use webutil;
use validate;
use db;
use postbody;

my $webutil = webutil->new;
my $validate = validate->new($webutil);
my $postbody = postbody->new($webutil);
my $db = db->new();

# The body is on disk, one file for each field, so only the field being processed is held in memory.
my $parts = $postbody->readParts();
my $csvPart = $postbody->field($parts, 'csv');
my $uCsv = ($csvPart && $postbody->value($csvPart))||"";
$uCsv = [ map { [ split(/,/, $_, -1) ] } split(/[\r\n]+/, $uCsv) ];
my $csvHeaders;
my $uHead;
my $scoutCsv = {};
my $scoutHeaders = {};
my $pitCsv = {};
my $pitHeaders = {};
my $subjectiveCsv = {};
my $subjectiveHeaders = {};

foreach my $row (@{$uCsv}){
	if ($row->[0] eq 'event'){
		$csvHeaders = $row;
		$uHead = { map { $csvHeaders->[$_] => $_ } 0..(scalar(@{$csvHeaders})-1) };
		$validate->validateUploadHeaders($csvHeaders);
	} else {
		$validate->validateUploadRow($uHead, $row);
		$validate->validateEvent($row->[$uHead->{'event'}]);
		$validate->validateTeam($row->[$uHead->{'team'}]);
		my $eventCsv = $pitCsv;
		my $eventHeaders = $pitHeaders;
		if (exists $uHead->{'match'}){
			$validate->validateMatch($row->[$uHead->{'match'}]);
			$eventCsv = $scoutCsv;
			$eventHeaders = $scoutHeaders;
		} elsif (exists $uHead->{'defense_tips'}){
			$eventCsv = $subjectiveCsv;
			$eventHeaders = $subjectiveHeaders;
		}
		$eventCsv->{$row->[$uHead->{'event'}]} = [] if (! exists  $eventCsv->{$row->[$uHead->{'event'}]});
		$eventHeaders->{$row->[$uHead->{'event'}]} = $csvHeaders;
		push(@{$eventCsv->{$row->[$uHead->{'event'}]}}, $row);
	}
}

my $savedKeys = "";
my $dbh = $db->dbConnection();


my %seenFields;
for my $part (@{$parts}){
	# The first field of each name, ignoring files
	next if ($postbody->isFile($part) or $seenFields{$part->{name}}++);
	my ($season, $photo) = $validate->uploadPhotoField($part->{name});
	if (defined $season){
		my $data = $postbody->value($part);
		$validate->validatePhotoData($data);
		$data = substr($data, length($validate::PHOTO_DATA_PREFIX));
		my $decodedImage = decode_base64($data);
		if ($dbh){
			my ($team, $view) = $photo =~ $validate::TEAM_VIEW;
			my $imageData = {
				year => $season,
				team => $team,
				view => $view||"",
				image => $decodedImage
			};
			$db->upsert('images', $imageData);
			$db->commit();
		} else {
			mkdir "../data/$season" unless -d "../data/$season";
			my $teamPicFile = "../data/$season/$photo.jpg";
			open my $fh, '>:raw', $teamPicFile or die;
			print $fh $decodedImage;
			close $fh;
		}
		$savedKeys .= "," if($savedKeys);
		$savedKeys .= "${season}_photo_${photo}";
	}
}

sub writeCsvData(){
	my ($eventCsv, $eventHeaders, $type) = @_;
	foreach my $event (keys %{$eventCsv}){
		unshift(@{$eventCsv->{$event}}, $eventHeaders->{$event});
		my $newCsv = csv->new($eventCsv->{$event});
		my $fileName = "../data/$event.$type.csv";
		my $lockFile = "$fileName.lock";
		open(my $lock, '>', $lockFile) or $webutil->error("Cannot open $lockFile", "$!\n");
		flock($lock, LOCK_EX) or $webutil->error("Cannot lock $lockFile", "$!\n");
		# Read existing file content BEFORE opening for write to avoid truncation issues
		my $mergedContent = csv->mergeFile($fileName, $newCsv->toString());
		open my $fh, '>:encoding(UTF-8)', $fileName or $webutil->error("Cannot open $fileName", "$!\n");
		$fh->print($mergedContent);
		close $fh;
		$webutil->commitDataFile($fileName, "scouting");
		close $lock;
		unlink($lockFile);
		foreach my $row (1..$newCsv->getRowCount()){
			&appendSavedKey($type, $event, $newCsv->getByName($row,"match"), $newCsv->getByName($row,"team"));
		}
	}
}

sub appendSavedKey(){
	my ($type, $event, $match, $team) = @_;
	$savedKeys .= "," if($savedKeys);
	if ($type eq 'scouting'){
		$savedKeys .= "${event}_${match}_${team}";
	} elsif ($type eq 'pit'){
		$savedKeys .= "${event}_${team}";
	} elsif ($type eq 'subjective'){
		$savedKeys .= "${event}_subjective_${team}";
	}
}

sub writeDbData(){
	my ($eventCsv, $eventHeaders, $type) = @_;
	foreach my $event (keys %{$eventCsv}){
		my ($season) = $event =~ $validate::SEASON_PREFIX;
		$season =~ s/-/_/g;
		my $table = "$season$type";
		$csvHeaders = $eventHeaders->{$event};
		foreach my $row (@{$eventCsv->{$event}}){
			my $data = {};
			@$data{@$csvHeaders} = @$row;
			$db->upsert($table, $data);
			&appendSavedKey($type, $event, $data->{"match"}, $data->{"team"});
		}
		$db->commit();
	}
}

sub writeData(){
	my ($eventCsv, $eventHeaders, $type) = @_;
	if ($dbh){
		&writeDbData($eventCsv,$eventHeaders,$type);
	} else {
		&writeCsvData($eventCsv,$eventHeaders,$type);
	}
}

&writeData($scoutCsv,$scoutHeaders,'scouting');
&writeData($pitCsv,$pitHeaders,'pit');
&writeData($subjectiveCsv,$subjectiveHeaders,'subjective');

$webutil->redirect("/upload-done.html#$savedKeys");
