-- Identical seed for the Perl and Java parity databases. Site is 'parity'.
INSERT INTO sites (site, local_js, local_css, background_image, logo_image)
	VALUES ('parity', 'var ourTeam = 1073;\nvar showScoutingComments = false;\n', 'body { color: #123; }', NULL, NULL);

INSERT INTO event (site, event, name, location, start, end, blue_alliance_id, first_inspires_id, orange_alliance_id) VALUES
	('parity', '2026casf', 'Central Valley', 'Fresno', '2026-03-05', '2026-03-07', 'bl1', '100', NULL),
	('parity', '2026ariz', 'Arizona Regional', 'Tucson', '2026-03-12', '2026-03-14', NULL, NULL, NULL);

INSERT INTO schedule (site, event, `Match`, R1, R2, R3, B1, B2, B3) VALUES
	('parity', '2026casf', 'qm1', '1073', '254', '1678', '118', '148', '973'),
	('parity', '2026casf', 'qm2', '254', '148', '1678', '1073', '118', '973'),
	('parity', '2026casf', 'qm10', '1073', '973', '118', '254', '148', '1678'),
	('parity', '2026casf', 'sf1', '1073', '254', '1678', '118', '148', '973'),
	('parity', '2026casf', 'f1', '254', '1678', '973', '1073', '118', '148');

INSERT INTO alliances (site, event, Alliance, Captain, `First Pick`, `Second Pick`, `Won Finals`) VALUES
	('parity', '2026casf', '1', '1073', '254', '1678', 'Y'),
	('parity', '2026casf', '2', '118', '148', '973', 'N'),
	('parity', '2026casf', '10', '973', '', '', '');

INSERT INTO images (site, year, team, view, image) VALUES
	('parity', '2026', '1073', '', 'JPEGDATA-1073'),
	('parity', '2026', '254', '', 'JPEGDATA-254'),
	('parity', '2026', '254', 'top', 'JPEGDATA-254-top');

INSERT INTO siteconf (site, season, type, conf) VALUES
	('parity', '2026', 'team', '{"fields":["a","b"]}');

INSERT INTO apijson (site, event, file, json) VALUES
	('', '2026casf', 'epa', '{"teams":[{"team":1073,"epa":12.5}]}');

INSERT INTO `2026scouting` (site, event, `match`, team, scouter, comments, review_requested, created, modified) VALUES
	('parity', '2026casf', 'qm1', '1073', 'Ann', 'solid', '', '2026-03-05 10:00:00', '2026-03-05 10:00:00'),
	('parity', '2026casf', 'qm10', '1073', 'Bo', 'fast', 'yes', '2026-03-05 11:00:00', '2026-03-05 11:00:00'),
	('parity', '2026casf', 'qm2', '254', 'Cy', '', '', '2026-03-05 12:00:00', '2026-03-05 12:00:00'),
	('parity', '2026ariz', 'qm1', '973', 'Dee', 'ok', '', '2026-03-12 09:00:00', '2026-03-12 09:00:00');

INSERT INTO `2026pit` (site, event, team, scouter, team_name, bot_name, created, modified) VALUES
	('parity', '2026casf', '1073', 'Ann', 'Viper', 'Venom', '2026-03-05 09:00:00', '2026-03-05 09:00:00'),
	('parity', '2026casf', '254', 'Cy', 'Cheesy', 'Poofs', '2026-03-05 09:30:00', '2026-03-05 09:30:00');
