package io.mosip.preregistration.core.util.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import io.mosip.preregistration.core.util.UrlPartUtil;

public class UrlPartUtilTest {

	@Test
	public void afterHostReturnsValueUnchanged() {
		for (String value : new String[] { "", "10001", "eng/10001/2026", "@#@$W#", "/a/b?x=1", "a b%20" }) {
			assertEquals(value, UrlPartUtil.afterHost(value));
		}
	}

	@Test
	public void afterHostKeepsNull() {
		assertNull(UrlPartUtil.afterHost(null));
	}
}
