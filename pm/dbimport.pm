#!/usr/bin/perl

package dbimport;

use strict;
use warnings;
use Data::Dumper;
use lib '.';
use db;
use csv;
use validate;

our $db = db->new();

sub new {
	my ($class) = @_;
	my $self = {};
	bless $self, $class;
	return $self;
}

sub getSite(){
	my($self) = @_;
	return $dbimport::db->getSite();
}

# Dies for any other type than the data file types, so that a file name cannot select another table.
sub getEventAndTable(){
	my($self, $file) = @_;
	my ($season, $event, $table) = $file =~ /^(?:.*\/)?(20[0-9]+(?:-[0-9]{2})?)([^\.]+)\.($validate::CSV_TYPE)\.csv$/;
	die "Unexpected csv file name $file\n" if (!defined $table);
	$event = "$season$event";
	$season =~ s/\-/_/g;
	$table = "$season$table" if ($table =~ /^scouting|pit|subjective$/);
	return $event, $table;
}

sub deleteCsvFile(){
	my($self, $file, $commit) = @_;
	my ($event, $table) = $self->getEventAndTable($file);
	$dbimport::db->deleteEventRows($event, $table);
	$dbimport::db->commit() if ($commit);
}

sub importCsvFile(){
	my ($self, $file, $contents, $shouldDelete) = @_;
	$shouldDelete = 1 unless defined $shouldDelete;  # default to true for backward compatibility
	my ($event, $table) = $self->getEventAndTable($file);
	$self->deleteCsvFile($file, 0) if $shouldDelete;
	my $csv = csv->new($contents);

	for my $row (1..$csv->getRowCount()){
		my $data = $csv->getRowMap($row);
		$data->{'event'}=$event;
		delete $data->{'modified'} if (exists $data->{'modified'} and !$data->{'modified'});
		delete $data->{'created'} if (exists $data->{'created'} and !$data->{'created'});
		eval {
			$dbimport::db->upsert($table, $data);
			1;
		} or do {
			my $error = $@;
			$row+=1;
			print STDERR "Failed on row: $row\n";
			print STDERR Dumper($data);
			die $error;
		}
	}
	$dbimport::db->commit();
}

sub mergeImportCsvFile(){
	my ($self, $file, $contents) = @_;
	$self->importCsvFile($file, $contents, 0);  # 0 = don't delete, just merge
}

sub importImageFile(){
	my ($self, $f, $contents) = @_;

	my ($year, $team, $view) = $f =~ /^(?:.*\/)?(20[0-9]+(?:-[0-9]{2})?)\/([0-9]+)(?:\-([a-z]+))?\.jpg$/;
	my $img = scalar($contents);
	$view = $view||"";

	my $data = {
		'year' => $year,
		'team' => $team,
		'view' => $view,
		'image' => $img
	};
	eval {
		$dbimport::db->upsert('images', $data);
		1;
	} or do {
		my $error = $@;
		$data->{'image'}='---BINARY DATA---';
		print STDERR Dumper($data);
		die $error;
	};
	$dbimport::db->commit();
}

sub importSiteConfFile(){
	my ($self, $f, $contents) = @_;

	my ($season, $type) = $f =~ /^(?:.*\/)?(20[0-9]+(?:-[0-9]{2})?)\/([a-z0-9\-]+)\.json$/;
	my $conf = scalar($contents);

	my $data = {
		'season' => $season,
		'type' => $type,
		'conf' => $conf
	};
	eval {
		$dbimport::db->upsert('siteconf', $data);
		1;
	} or do {
		my $error = $@;
		print STDERR Dumper($data);
		die $error;
	};
	$dbimport::db->commit();
}

sub importLocalJsFile(){
	my ($self, $contents) = @_;
	my $data = {
		'local_js' => scalar($contents)
	};
	eval {
		$dbimport::db->upsert('sites', $data);
		1;
	} or do {
		my $error = $@;
		print STDERR "Failed to store local.js\n";
		print STDERR Dumper($data);
		die $error;
	};
	$dbimport::db->commit();
}

sub importLocalCssFile(){
	my ($self, $contents) = @_;
	my $data = {
		'local_css' => scalar($contents)
	};
	eval {
		$dbimport::db->upsert('sites', $data);
		1;
	} or do {
		my $error = $@;
		print STDERR "Failed to store local.css\n";
		print STDERR Dumper($data);
		die $error;
	};
	$dbimport::db->commit();
}

sub importLocalBackgroundImageFile(){
	my ($self, $contents) = @_;
	my $data = {
		'background_image' => scalar($contents)
	};
	eval {
		$dbimport::db->upsert('sites', $data);
		1;
	} or do {
		my $error = $@;
		print STDERR "Failed to store local background image\n";
		die $error;
	};
	$dbimport::db->commit();
}

sub importLocalLogoImageFile(){
	my ($self, $contents) = @_;
	my $data = {
		'logo_image' => scalar($contents)
	};
	eval {
		$dbimport::db->upsert('sites', $data);
		1;
	} or do {
		my $error = $@;
		print STDERR "Failed to store local logo image\n";
		die $error;
	};
	$dbimport::db->commit();
}

1;
