package com.ject.ziper.global.observability;

import java.sql.SQLException;

import org.springframework.web.context.request.RequestContextHolder;

import com.p6spy.engine.common.StatementInformation;
import com.p6spy.engine.event.SimpleJdbcEventListener;

import io.sentry.Breadcrumb;
import io.sentry.Sentry;
import io.sentry.SentryLevel;

public final class QueryBreadcrumbListener extends SimpleJdbcEventListener {
	static final String CATEGORY = "db.query";

	@Override
	public void onAfterAnyExecute(StatementInformation statement, long elapsedNanos, SQLException failure) {
		if (RequestContextHolder.getRequestAttributes() == null || !Sentry.isEnabled()) {
			return;
		}
		var breadcrumb = Breadcrumb.query(QueryTemplate.description(statement.getSql()));
		breadcrumb.setCategory(CATEGORY);
		breadcrumb.setLevel(failure == null ? SentryLevel.INFO : SentryLevel.ERROR);
		breadcrumb.setData("duration_ms", elapsedNanos / 1_000_000.0);
		breadcrumb.setData("status", failure == null ? "ok" : "error");
		Sentry.addBreadcrumb(breadcrumb);
	}
}
