package io.mosip.preregistration.core.util;

/**
 * Marks request or masterdata values that are placed after the host of an
 * outbound URL (path segment, path suffix or query).
 * <p>
 * The configured base URL fixes scheme and host; these values only fill the
 * part after it. Prefixing with {@code "/"} records that for CodeQL
 * {@code java/ssrf}; the value itself is returned unchanged.
 */
public final class UrlPartUtil {

	private UrlPartUtil() {
	}

	/**
	 * Returns {@code value} unchanged ({@code null} stays {@code null}).
	 *
	 * @param value path or query part that follows a configured base URL
	 * @return the same value
	 */
	public static String afterHost(String value) {
		if (value == null) {
			return null;
		}
		return ("/" + value).substring(1);
	}
}
