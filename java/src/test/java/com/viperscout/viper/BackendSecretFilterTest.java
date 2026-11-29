package com.viperscout.viper;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BackendSecretFilterTest {
	@Test
	void acceptsOnlyTheConfiguredSecret() {
		assertTrue(BackendSecretFilter.matches("s3cret", "s3cret"));
		assertFalse(BackendSecretFilter.matches("s3cret", "S3cret"));
		assertFalse(BackendSecretFilter.matches("s3cret", "s3cre"));
		assertFalse(BackendSecretFilter.matches("s3cret", "s3cret, s3cret"));
		assertFalse(BackendSecretFilter.matches("s3cret", ""));
		assertFalse(BackendSecretFilter.matches("s3cret", null));
	}

	@Test
	void rejectsEverythingWithoutAConfiguredSecret() {
		assertFalse(BackendSecretFilter.matches(null, null));
		assertFalse(BackendSecretFilter.matches(null, ""));
		assertFalse(BackendSecretFilter.matches("", ""));
		assertFalse(BackendSecretFilter.matches("", null));
	}
}
