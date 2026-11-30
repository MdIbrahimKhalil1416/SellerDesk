package com.sellerdesk.profit.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.sellerdesk.analytics.service.AnalyticsRange;
import com.sellerdesk.profit.dto.ProfitResponses;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;

/**
 * Tenant isolation at the pipeline level: every profit pipeline starts with {@code $match} on the
 * shop, and the shipments {@code $lookup} matches the shop too (docs/modules/PROFIT.md §5).
 */
class ProfitQueryRepositoryTest {

    private static final String SHOP = new ObjectId().toHexString();
    private static final AnalyticsRange RANGE = AnalyticsRange.parse("2026-11-01", "2026-11-30",
            Clock.fixed(Instant.parse("2026-12-05T00:00:00Z"), ZoneOffset.UTC));

    @Test
    void everyPipelineStartsWithTheShop() {
        Map<String, List<Document>> pipelines = Map.of(
                "groups", ProfitQueryRepository.deliveredGroupsPipeline(SHOP, RANGE),
                "excluded", ProfitQueryRepository.excludedOrdersPipeline(SHOP, RANGE, null, 0, 20),
                "excludedCost", ProfitQueryRepository.excludedOrdersPipeline(SHOP, RANGE, ProfitResponses.Reason.COST_UNKNOWN, 0, 20),
                "returns", ProfitQueryRepository.returnsPipeline(SHOP, RANGE),
                "pending", ProfitQueryRepository.pendingReturnsPipeline(SHOP),
                "expenses", ProfitQueryRepository.expensesPipeline(SHOP, RANGE),
                "productsCosted", ProfitQueryRepository.productsPipeline(SHOP, RANGE, "product", true),
                "productsUncosted", ProfitQueryRepository.productsPipeline(SHOP, RANGE, "variant", false));
        pipelines.forEach((name, pipeline) -> {
            Document first = pipeline.get(0).get("$match", Document.class);
            assertThat(first).as(name).isNotNull();
            assertThat(first.get("shopId")).as(name).isEqualTo(new ObjectId(SHOP));
        });
    }

    @Test
    void theShipmentLookupMatchesTheShop() {
        Document lookup = ProfitQueryRepository.deliveredGroupsPipeline(SHOP, RANGE).stream()
                .filter(d -> d.containsKey("$lookup")).findFirst().orElseThrow().get("$lookup", Document.class);
        Document match = lookup.getList("pipeline", Document.class).get(0).get("$match", Document.class);
        assertThat(match.get("shopId")).isEqualTo(new ObjectId(SHOP));
        assertThat(match.get("status")).isEqualTo("DELIVERED");
    }

    @Test
    void deliveredOrdersAreChosenByDeliveryDateInDhakaDays() {
        Document match = ProfitQueryRepository.deliveredGroupsPipeline(SHOP, RANGE).get(0).get("$match", Document.class);
        Document range = match.get("deliveredAt", Document.class);
        // 2026-11-01 00:00 Dhaka = 2026-10-31T18:00Z; up to 2026-12-01 00:00 Dhaka = 2026-11-30T18:00Z.
        assertThat(range.getDate("$gte").toInstant()).isEqualTo(Instant.parse("2026-10-31T18:00:00Z"));
        assertThat(range.getDate("$lt").toInstant()).isEqualTo(Instant.parse("2026-11-30T18:00:00Z"));
        assertThat(match.get("status")).isEqualTo("DELIVERED");
    }
}
