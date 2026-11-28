package com.viperscout.viper;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ConfigTest {
	private static final String CONF = """
		DB_SITE_NAME="demo"
		MYSQL_HOST=localhost
		MYSQL_PORT=3306
		MYSQL_DATABASE=viper
		MYSQL_USER=viper
		MYSQL_PASSWORD="secret"
		""";

	@Test
	void parsesQuotedAndUnquotedValues() {
		Config c = Config.parse(CONF);
		assertEquals("demo", c.get("DB_SITE_NAME"));
		assertEquals("secret", c.get("MYSQL_PASSWORD"));
		assertEquals("3306", c.get("MYSQL_PORT"));
		assertTrue(c.hasMysql());
	}

	@Test
	void mysqlRequiresAllFiveKeys() {
		assertFalse(Config.parse("MYSQL_HOST=x\n").hasMysql());
	}

	@Test
	void siteFallsBackToApacheSiteThenWebscout() {
		assertEquals("webscout", Config.parse("").getSite(null, null));
		assertEquals("apache1", Config.parse("APACHE_SITE_NAME=apache1\n").getSite(null, null));
		assertEquals("demo", Config.parse(CONF).getSite("other.example", null));
	}

	@Test
	void wildcardSiteUsesFirstHostLabel() {
		Config c = Config.parse("DB_SITE_NAME=*\n");
		assertEquals("demo", c.getSite("www.Demo.viperscout.com", null));
		assertEquals("abc", c.getSite("abc.example.com", null));
		assertEquals("fromenv", c.getSite(null, "FromEnv"));
	}

	@Test
	void wildcardWithoutHostOrEnvFails() {
		Config c = Config.parse("DB_SITE_NAME=*\n");
		assertThrows(IllegalStateException.class, () -> c.getSite(null, null));
	}
}
