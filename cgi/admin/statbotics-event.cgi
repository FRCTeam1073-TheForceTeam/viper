#!/usr/bin/perl -w

use strict;
use warnings;
use CGI;
use File::Slurp;
use JSON;
use LWP::UserAgent;
use lib '../../pm';
use datafile;
use webutil;
use validate;
use db;
use postbody;

my $webutil = webutil->new;
my $validate = validate->new($webutil);
my $db = db->new();
my $cgi = postbody->new->cgi();
my $event = $cgi->param('event');
my $sbevent = $cgi->param('sbevent');

$validate->validateEvent($event);
$validate->validateSbEvent($sbevent);
$sbevent = lc($sbevent);

my $ua = LWP::UserAgent->new;
$ua->agent('Viper Scouting');

# STATBOTICS_BASE is an optional local.conf override, used by the parity tests.
my $base = db::getConfig()->{'STATBOTICS_BASE'} || 'https://api.statbotics.io/v3';
my $url = "$base/team_events?event=$sbevent&limit=1000";

my $req = HTTP::Request->new('GET', $url);
my $response = $ua->request($req);

$webutil->error("Statbotics API Error", "Error fetching $url: " . $response->message() . "\n\nRefresh this page to try fetching from the API again.")
	if ($response->is_error());

my $content = $response->content();
my $data = eval { decode_json($content) };

$webutil->error("Statbotics API Error", "Invalid JSON response from Statbotics API")
	if ($@);

if (!defined $data || (ref($data) eq 'ARRAY' && scalar(@$data) == 0)) {
	$webutil->error("Statbotics API Error", "No data returned for event $sbevent from Statbotics API. Verify the event code is correct.");
}

# Write the EPA data to database or file
my $filepath = "../data/$event.epa.json";

if ($db->dbConnection()) {
	$db->upsert('apijson', {
		'event' => $event,
		'file' => 'epa',
		'json' => $content,
	});
	$db->commit();
} else {
	eval {
		my $lock = datafile->lock($filepath);
		$lock->write($content);
		$lock->unlock();
		1;
	} or $webutil->error("Cannot save $filepath", $@);
}

$webutil->redirect("/event.html#$event");
