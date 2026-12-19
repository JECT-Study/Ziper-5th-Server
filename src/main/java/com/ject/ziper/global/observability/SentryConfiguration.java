package com.ject.ziper.global.observability;

import java.net.URI;
import java.net.URISyntaxException;
import java.sql.SQLException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.ErrorResponse;

import com.ject.ziper.global.error.BusinessException;

import io.sentry.SentryEvent;
import io.sentry.SentryOptions;
import io.sentry.protocol.SentrySpan;
import io.sentry.protocol.Request;

@Configuration(proxyBeanMethods = false)
public class SentryConfiguration {
	@Bean
	SentryOptions.BeforeSendCallback privacyBeforeSend() {
		return (event, hint) -> {
			if (event.getThrowable() instanceof BusinessException) {
				return null;
			}
			if (event.getThrowable() instanceof ErrorResponse error && error.getStatusCode().is4xxClientError()) {
				return null;
			}
			event.setUser(null);
			redactRequest(event.getRequest());
			redactDatabaseError(event);
			return event;
		};
	}

	@Bean
	SentryOptions.TracesSamplerCallback healthTracesSampler() {
		return context -> {
			var custom = context.getCustomSamplingContext();
			Object request = custom == null ? null : custom.get("request");
			String url = request instanceof HttpServletRequest servlet
					? servlet.getRequestURI()
					: request instanceof Request sentry ? sentry.getUrl() : null;
			return isHealth(url) || isHealth(context.getTransactionContext().getName()) ? 0.0 : null;
		};
	}

	@Bean
	SentryOptions.BeforeSendTransactionCallback tracePrivacy() {
		return (transaction, hint) -> {
			transaction.setUser(null);
			redactRequest(transaction.getRequest());
			if (transaction.getBreadcrumbs() != null) {
				transaction.getBreadcrumbs()
						.removeIf(crumb -> QueryBreadcrumbListener.CATEGORY.equals(crumb.getCategory()));
			}
			transaction.getSpans().replaceAll(span -> span.getOp().startsWith("db.") ? safeQuerySpan(span) : span);
			return transaction;
		};
	}

	private static void redactDatabaseError(SentryEvent event) {
		var seen = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
		for (Throwable cause = event.getThrowable(); cause != null && seen.add(cause); cause = cause.getCause()) {
			if (cause instanceof SQLException sql) {
				event.setMessage(null);
				if (event.getExceptions() != null) {
					event.getExceptions().forEach(exception -> exception.setValue(null));
				}
				if (sql.getSQLState() != null && sql.getSQLState().matches("[A-Z0-9]{5}")) {
					event.setTag("db.sqlstate", sql.getSQLState());
				}
				return;
			}
		}
	}

	private static void redactRequest(Request request) {
		if (request == null) {
			return;
		}
		request.setData(null);
		request.setCookies(null);
		request.setHeaders(null);
		request.setQueryString(null);
		request.setFragment(null);
		request.setEnvs(null);
		request.setOthers(null);
		request.setUnknown(null);
		request.setUrl(safeUrl(request.getUrl()));
	}

	private static SentrySpan safeQuerySpan(SentrySpan span) {
		String fingerprint = QueryTemplate.fingerprint(span.getDescription());
		String description = "db.query".equals(span.getOp()) && "auto.db.jdbc".equals(span.getOrigin())
				? QueryTemplate.description(span.getDescription())
				: "JDBC " + fingerprint;
		return new SentrySpan(span.getStartTimestamp(), span.getTimestamp(), span.getTraceId(), span.getSpanId(),
				span.getParentSpanId(), span.getOp(), description, span.getStatus(), span.getOrigin(), Map.of(),
				span.getMeasurements(), Map.of("db.query.fingerprint", fingerprint));
	}

	private static boolean isHealth(String value) {
		if (value == null) {
			return false;
		}
		String path = value.contains(" ") ? value.substring(value.indexOf(' ') + 1) : value;
		try {
			path = URI.create(path).getPath();
		} catch (IllegalArgumentException exception) {
			return false;
		}
		return "/livez".equals(path) || "/readyz".equals(path) || "/actuator/health".equals(path)
				|| (path != null && path.startsWith("/actuator/health/"));
	}

	private static String safeUrl(String url) {
		if (url == null) {
			return null;
		}
		try {
			URI uri = URI.create(url);
			return new URI(uri.getScheme(), null, uri.getHost(), uri.getPort(), uri.getPath(), null, null).toString();
		} catch (URISyntaxException | IllegalArgumentException exception) {
			return null;
		}
	}
}
