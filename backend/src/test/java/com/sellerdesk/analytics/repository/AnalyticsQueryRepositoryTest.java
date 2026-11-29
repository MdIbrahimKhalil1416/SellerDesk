package com.sellerdesk.analytics.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.sellerdesk.analytics.service.AnalyticsRange;
import com.sellerdesk.analytics.service.AnalyticsRange.Granularity;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.Map;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;

/**
 * Every analytics pipeline starts with {@code $match} on {@code shopId} (docs/modules/ANALYTICS.md
 * §6): the database only ever reads one shop's documents, through an index that starts with
 * {@code shopId}.
 */
class AnalyticsQueryRepositoryTest {

    private static final String SHOP = new ObjectId().toHexString();
    private final AnalyticsQueryRepository repository = new AnalyticsQueryRepository(null);
    private final AnalyticsRange range = AnalyticsRange.parse("2026-10-01", "2026-10-31",
            Clock.fixed(Instant.parse("2026-11-29T00:00:00Z"), ZoneOffset.UTC));

    @Test
    void everyPipelineStartsWithTheShopAndTheDateRange() {
        Map<String, List<Document>> pipelines = Map.of(
                "salesCreated", repository.salesCreated(SHOP, range, Granularity.WEEK),
                "salesDelivered", repository.salesDelivered(SHOP, range, Granularity.DAY),
                "countDelivered", repository.countFinished(SHOP, "deliveredAt", range),
                "codCollected", repository.codCollected(SHOP, range),
                "topProducts", repository.topProducts(SHOP, range, true, false, 10),
                "funnel", repository.funnel(SHOP, range),
                "sources", repository.sources(SHOP, range),
                "returns", repository.returnsByReason(SHOP, range),
                "couriers", repository.couriers(SHOP, range));
        pipelines.forEach((name, pipeline) -> {
            Document match = pipeline.get(0).get("$match", Document.class);
            assertThat(match).as(name).isNotNull();
            assertThat(match.keySet().iterator().next()).as(name + ": shopId first").isEqualTo("shopId");
            assertThat(match.get("shopId")).as(name).isEqualTo(new ObjectId(SHOP));
            Document dates = (Document) match.values().stream().filter(v -> v instanceof Document d && d.containsKey("$gte"))
                    .findFirst().orElseThrow();
            assertThat(dates.get("$gte")).as(name).isEqualTo(Date.from(range.start()));
            assertThat(dates.get("$lt")).as(name).isEqualTo(Date.from(range.end()));
        });
        assertThat(repository.productNames(SHOP, List.of(new ObjectId())).get(0).get("$match", Document.class)
                .get("shopId")).isEqualTo(new ObjectId(SHOP));
    }

    @Test
    void bucketsAreCutInDhakaAndWeeksStartOnSaturday() {
        Document group = repository.salesCreated(SHOP, range, Granularity.WEEK).get(1).get("$group", Document.class);
        Document trunc = group.get("_id", Document.class).get("$dateTrunc", Document.class);
        assertThat(trunc.getString("timezone")).isEqualTo("Asia/Dhaka");
        assertThat(trunc.getString("unit")).isEqualTo("week");
        assertThat(trunc.getString("startOfWeek")).isEqualTo("saturday");
        Document day = repository.salesCreated(SHOP, range, Granularity.DAY).get(1).get("$group", Document.class)
                .get("_id", Document.class).get("$dateTrunc", Document.class);
        assertThat(day.containsKey("startOfWeek")).isFalse();
    }
}
