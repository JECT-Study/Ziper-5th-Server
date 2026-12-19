package com.ject.ziper.global.observability;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Pattern;

final class QueryTemplate {
	private static final int MAX_LENGTH = 4096;
	private static final Pattern STATEMENT = Pattern.compile("(?i)\\s*(select|with|insert|update|delete|merge)\\b");
	private static final Pattern UNSUPPORTED = Pattern.compile("--|/\\*|[;\"$\\\\]");
	private static final String STRING_LITERAL = "'(?:''|[^']++)*+'";
	private static final String NUMBER = "(?<![a-z_0-9])(?:0[xob][0-9a-f_]++|"
			+ "(?:[0-9][0-9_]*+(?:\\.[0-9_]*+)?|\\.[0-9][0-9_]*+)(?:e[+-]?[0-9][0-9_]*+)?)";
	private static final Pattern LITERAL = Pattern.compile(STRING_LITERAL + "|" + NUMBER + "|\\b(?:true|false)\\b",
			Pattern.CASE_INSENSITIVE);

	private QueryTemplate() {
	}

	static String description(String sql) {
		if (sql == null || sql.length() > MAX_LENGTH || !STATEMENT.matcher(sql).lookingAt()
				|| UNSUPPORTED.matcher(sql).find()) {
			return "JDBC " + fingerprint(sql);
		}
		String template = LITERAL.matcher(sql).replaceAll("?");
		return template.indexOf('\'') >= 0 ? "JDBC " + fingerprint(sql) : template.strip();
	}

	static String fingerprint(String statement) {
		if (statement == null) {
			return "unknown";
		}
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(statement.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest).substring(0, 16);
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("JVM must support SHA-256", exception);
		}
	}
}
