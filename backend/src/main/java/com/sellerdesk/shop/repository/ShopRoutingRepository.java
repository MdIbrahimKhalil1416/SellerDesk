package com.sellerdesk.shop.repository;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;

/**
 * <b>Exception to the tenant rule</b> (docs/SECURITY.md §4, docs/modules/NOTIFICATIONS.md §4): the
 * only read of {@code shops} across all shops. Background jobs have no logged-in user; this class
 * tells them <b>which</b> shops exist. It returns ids only, nothing else; every job then works on
 * one shop at a time inside {@code SystemActorScope}, with the normal shopId repositories.
 */
@Repository
@RequiredArgsConstructor
public class ShopRoutingRepository {

    private final MongoTemplate mongoTemplate;

    /**
     * Active shops after {@code afterId} (exclusive; {@code null} = from the start), sorted by id,
     * at most {@code limit}. Paging by id (not skip) stays correct while shops are added.
     */
    public List<String> activeShopIds(String afterId, int limit) {
        Criteria criteria = Criteria.where("status").is("ACTIVE");
        if (afterId != null) {
            criteria = criteria.and("_id").gt(new ObjectId(afterId));
        }
        Query query = new Query(criteria).with(Sort.by("_id")).limit(limit);
        query.fields().include("_id");
        return mongoTemplate.find(query, Document.class, "shops").stream()
                .map(d -> d.getObjectId("_id").toHexString())
                .toList();
    }
}
